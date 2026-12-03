/*
 * (C) Copyright 2026 Hyland (http://hyland.com/) and others.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.nuxeo.ai.contentintelligence;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hyland.sdk.cic.http.client.CICSdkException;
import org.hyland.sdk.cic.http.client.CICServiceException;
import org.hyland.sdk.cic.http.client.auth.AuthenticationHttpClient;
import org.hyland.sdk.cic.http.client.mapper.object.CICBlob;
import org.hyland.sdk.cic.ke.KEHttpClient;
import org.hyland.sdk.cic.ke.KEService;
import org.hyland.sdk.cic.ke.object.EnrichmentResult;
import org.hyland.sdk.cic.ke.object.ObjectKey;
import org.hyland.sdk.cic.ke.object.PresignedUrl;
import org.hyland.sdk.cic.ke.object.ProcessRequest;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.NuxeoException;

/**
 * {@link ContentIntelligenceService} backed by one SDK client per complete {@code knowledgeEnrichment}
 * configuration. Every SDK failure is wrapped in a {@link NuxeoException} keeping the SDK exception as cause: the
 * message itself never repeats the SDK one, which can hold a presigned URL or a remote answer.
 *
 * @since 5.0.5
 */
public class ContentIntelligenceServiceImpl implements ContentIntelligenceService, AutoCloseable {

    private static final Logger log = LogManager.getLogger(ContentIntelligenceServiceImpl.class);

    protected static final String STATUS_PROCESSING = "PROCESSING";

    /** Configuration used when no (or a blank) configuration name is given. */
    public static final String DEFAULT_CONFIG_NAME = "default";

    protected static final String DEFAULT_GRANT_TYPE = "client_credentials";

    protected static final String DEFAULT_SCOPE = "environment_authorization";

    protected static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);

    /** Bounds every request, including the upload of large documents. */
    protected static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(120);

    protected static final Pattern UPLOAD_STATUS = Pattern.compile("status code: (\\d{3})");

    protected static final String TOKEN_PATH = "/connect/token";

    /** Status of the {@link NuxeoException} reporting a failed call that is not a client error of the request. */
    protected static final int DOWNSTREAM_FAILURE_STATUS = 502;

    /** A usable configuration: its SDK client and its polling settings. */
    protected record Configuration(KEHttpClient client, int maxTries, Duration pollInterval) {
    }

    protected final Map<String, Configuration> configurations;

    /** Polling settings of the configurations that do not set their own. */
    protected final int maxTries;

    protected final Duration pollInterval;

    /**
     * @param maxTries number of polls of the configurations that do not set {@code pullResultsMaxTries}
     * @param pollInterval interval between polls of the configurations that do not set {@code pullResultsSleepInterval}
     */
    public ContentIntelligenceServiceImpl(List<ContentIntelligenceDescriptor> descriptors, int maxTries,
            Duration pollInterval) {
        this.maxTries = Math.max(1, maxTries);
        this.pollInterval = pollInterval == null || pollInterval.isNegative() ? Duration.ZERO : pollInterval;
        Map<String, Configuration> configurationsByName = new HashMap<>();
        for (ContentIntelligenceDescriptor desc : descriptors) {
            Configuration configuration = toConfiguration(desc);
            if (configuration != null) {
                configurationsByName.put(desc.getName(), configuration);
            }
        }
        configurations = Map.copyOf(configurationsByName);
    }

    /**
     * @return the configuration, or {@code null} (logged, without its URLs or credentials) when it cannot be used
     */
    protected Configuration toConfiguration(ContentIntelligenceDescriptor desc) {
        String name = desc.getName();
        List<String> problems = new ArrayList<>();
        if (StringUtils.isBlank(name)) {
            problems.add("name is missing");
        }
        if (StringUtils.isBlank(desc.getAuthenticationBaseUrl())) {
            problems.add("authentication URL is missing");
        } else if (!isHttpUrl(desc.getAuthenticationBaseUrl())) {
            problems.add("authentication URL is not an http(s) URL");
        }
        if (StringUtils.isBlank(desc.getBaseUrl())) {
            problems.add("base URL is missing");
        } else if (!isHttpUrl(desc.getBaseUrl())) {
            problems.add("base URL is not an http(s) URL");
        }
        if (StringUtils.isBlank(desc.getClientId())) {
            problems.add("client id is missing");
        }
        if (StringUtils.isBlank(desc.getClientSecret())) {
            problems.add("client secret is missing");
        }
        if (!problems.isEmpty()) {
            log.warn("Knowledge Enrichment configuration '{}' is not usable ({}), Content Intelligence calls using it "
                    + "will fail", name, String.join(", ", problems));
            return null;
        }
        int configMaxTries = toInt(desc.getPullResultsMaxTries(), 1, maxTries,
                "pullResultsMaxTries of Knowledge Enrichment configuration '" + name + "'");
        int configInterval = toInt(desc.getPullResultsSleepInterval(), 0, (int) pollInterval.toMillis(),
                "pullResultsSleepInterval of Knowledge Enrichment configuration '" + name + "'");
        try {
            return new Configuration(buildClient(desc), configMaxTries, Duration.ofMillis(configInterval));
        } catch (RuntimeException e) {
            // skip only this configuration: nothing was built for it, and the other ones keep working
            log.warn("Knowledge Enrichment configuration '{}' could not be created ({}), Content Intelligence calls "
                    + "using it will fail", name, e.getClass().getName());
            log.debug("Knowledge Enrichment configuration '{}' creation failure", name, e);
            return null;
        }
    }

    /**
     * @return the integer held by {@code value}, or {@code fallback} (with a warning if the value is invalid) when it
     *         is blank, not an integer or lower than {@code min}
     */
    protected static int toInt(String value, int min, int fallback, String what) {
        if (StringUtils.isBlank(value)) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(value.trim());
            if (parsed >= min) {
                return parsed;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        log.warn("Invalid {} '{}': expected an integer >= {}, using {}", what, value, min, fallback);
        return fallback;
    }

    protected static boolean isHttpUrl(String url) {
        try {
            URI uri = new URI(url.trim());
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && StringUtils.isNotBlank(uri.getHost());
        } catch (URISyntaxException e) {
            return false;
        }
    }

    protected static String withoutTrailingSlash(String url) {
        String trimmed = url.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    protected KEHttpClient buildClient(ContentIntelligenceDescriptor desc) {
        String tokenUrl = withoutTrailingSlash(desc.getAuthenticationBaseUrl()) + TOKEN_PATH;
        var auth = AuthenticationHttpClient.from(tokenUrl)
                                           .clientId(desc.getClientId())
                                           .clientSecret(desc.getClientSecret())
                                           .grantType(StringUtils.defaultIfBlank(desc.getTokenGrantType(),
                                                   DEFAULT_GRANT_TYPE))
                                           .scope(StringUtils.defaultIfBlank(desc.getTokenScope(), DEFAULT_SCOPE))
                                           .connectTimeout(CONNECT_TIMEOUT)
                                           .requestTimeout(REQUEST_TIMEOUT);
        return KEHttpClient.from(withoutTrailingSlash(desc.getBaseUrl()), auth)
                           .connectTimeout(CONNECT_TIMEOUT)
                           .requestTimeout(REQUEST_TIMEOUT)
                           .build();
    }

    @Override
    public EnrichmentResult enrich(String configName, Blob blob, ContentIntelligenceRequest request) {
        String name = StringUtils.defaultIfBlank(configName, DEFAULT_CONFIG_NAME);
        Configuration configuration = configurations.get(name);
        if (configuration == null) {
            throw new NuxeoException(String.format(
                    "No complete Knowledge Enrichment configuration '%s': check the nuxeo.hyland.cic.* properties "
                            + "or the knowledgeEnrichment contributions",
                    name));
        }
        KEHttpClient client = configuration.client();
        // the steps of KEService#sendForEnrichment, run one by one to report the status of a failed upload
        CICBlob cicBlob = prepare("blob preparation", name, () -> toCICBlob(blob));
        String contentType = cicBlob.getContentType().orElse("application/octet-stream");
        PresignedUrl presignedUrl = callCIC("presigned URL request", name, () -> client.getPresignedUrl(contentType));
        ProcessRequest processRequest = prepare("enrichment request", name, () -> {
            ProcessRequest.Builder builder = ProcessRequest.builder();
            request.configure(builder);
            return builder.objectKeys(List.of(ObjectKey.forPath(presignedUrl.objectKey()))).build();
        });
        callCIC("upload", name, () -> {
            upload(client, presignedUrl.presignedUrl(), cicBlob);
            return null;
        });
        String processingId = callCIC("enrichment request", name, () -> client.process(processRequest));
        return pollResults(name, configuration, processingId);
    }

    /**
     * The SDK reports a non-2xx upload answer (after its own retries) as a plain {@link CICSdkException} with the
     * status in its message: turn it into a {@link CICServiceException} so callers can tell client from server errors.
     */
    protected static void upload(KEHttpClient client, String presignedUrl, CICBlob blob) {
        try {
            client.upload(presignedUrl, blob);
        } catch (CICServiceException e) {
            throw e;
        } catch (CICSdkException e) {
            Matcher matcher = UPLOAD_STATUS.matcher(StringUtils.defaultString(e.getMessage()));
            int code = matcher.find() ? Integer.parseInt(matcher.group(1)) : -1;
            if (code >= 400 && code < 600) {
                CICServiceException status = new CICServiceException(e.getMessage(), code);
                status.initCause(e);
                throw status;
            }
            throw e;
        }
    }

    /**
     * Polls with the client instead of {@link KEService#pollResults(String)}, which throws the same exception for an
     * exhausted budget as for a failure. A result still flagged in progress keeps being polled.
     */
    protected EnrichmentResult pollResults(String configName, Configuration configuration, String processingId) {
        KEHttpClient client = configuration.client();
        int tries = configuration.maxTries();
        for (int attempt = 1; attempt <= tries; attempt++) {
            EnrichmentResult result = callCIC("results retrieval", configName,
                    () -> client.getResultsIfReady(processingId));
            if (result != null && !result.inProgress() && !STATUS_PROCESSING.equalsIgnoreCase(result.status())) {
                return result;
            }
            if (attempt < tries) {
                sleep(configuration.pollInterval());
            }
        }
        log.debug("Knowledge Enrichment results of {} not ready after {} tries", processingId, tries);
        return new EnrichmentResult(processingId, null, List.of(), STATUS_PROCESSING, true);
    }

    protected void sleep(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NuxeoException("Interrupted while waiting for Knowledge Enrichment results", e);
        }
    }

    protected static CICBlob toCICBlob(Blob blob) {
        CICBlob.Builder builder = CICBlob.builder(() -> {
            try {
                return blob.getStream();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        if (StringUtils.isNotBlank(blob.getMimeType())) {
            builder.contentType(blob.getMimeType());
        }
        if (StringUtils.isNotBlank(blob.getFilename())) {
            builder.name(blob.getFilename());
        }
        if (StringUtils.isNotBlank(blob.getDigest())) {
            builder.digest(blob.getDigest());
        }
        return builder.build();
    }

    /**
     * Runs a step that only prepares a call (blob, request): a failure there is an error of the blob, the request or
     * the configuration, and is reported as it is.
     */
    protected static <T> T prepare(String operation, String configName, Supplier<T> step) {
        return callCIC(operation, configName, step, false);
    }

    /**
     * Runs a step that exchanges with Knowledge Enrichment. An unexpected runtime failure there (e.g. a
     * {@link ClassCastException} from the SDK mappers) means its answer could not be read: it is reported as a
     * {@link CICSdkException}, like the other downstream failures.
     */
    protected static <T> T callCIC(String operation, String configName, Supplier<T> call) {
        return callCIC(operation, configName, call, true);
    }

    protected static <T> T callCIC(String operation, String configName, Supplier<T> call, boolean remote) {
        // the SDK loads its JSON serializer and mappers with ServiceLoader, i.e. from the thread context class loader:
        // make sure it sees this bundle's classes whatever the calling (stream) thread is
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(ContentIntelligenceServiceImpl.class.getClassLoader());
        try {
            return call.get();
        } catch (CICServiceException e) {
            int code = e.statusCode();
            throw new NuxeoException(String.format("Content Intelligence %s failed for configuration '%s' (HTTP %d)",
                    operation, configName, code), e, isClientError(code) ? code : DOWNSTREAM_FAILURE_STATUS);
        } catch (CICSdkException e) {
            // network failure, unreadable answer, or a failed upload without a known status
            throw new NuxeoException(String.format("Content Intelligence %s failed for configuration '%s'", operation,
                    configName), e, DOWNSTREAM_FAILURE_STATUS);
        } catch (RuntimeException e) {
            // never let it escape unwrapped, the enrichment retry policy would replay the whole upload
            String message = String.format("Content Intelligence %s failed for configuration '%s'", operation,
                    configName);
            if (remote && !(e instanceof UncheckedIOException)) {
                // the SDK could not read the answer: keep the original failure as the cause
                throw new NuxeoException(message,
                        new CICSdkException("Unreadable Knowledge Enrichment answer", e), DOWNSTREAM_FAILURE_STATUS);
            }
            // UncheckedIOException from the blob, or a request the SDK refuses to build
            throw new NuxeoException(message, e);
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    protected static boolean isClientError(int code) {
        return code >= 400 && code < 500;
    }

    @Override
    public void close() {
        configurations.values().forEach(configuration -> configuration.client().close());
    }
}
