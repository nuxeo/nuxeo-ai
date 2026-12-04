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

import org.apache.commons.lang3.StringUtils;
import org.nuxeo.common.xmap.annotation.XNode;
import org.nuxeo.common.xmap.annotation.XObject;
import org.nuxeo.runtime.model.Descriptor;

/**
 * Connection settings of a Hyland Content Intelligence Knowledge Enrichment configuration, contributed to the
 * {@code knowledgeEnrichment} extension point of {@link ContentIntelligenceService}. The element names are the ones
 * of the Content Intelligence connector, so an existing contribution only needs a new {@code target}.
 * <p>
 * Contributions with the same name are merged field by field: a later contribution only needs the fields it changes,
 * e.g. the {@code clientSecret} of the {@code default} configuration filled from the {@code nuxeo.hyland.cic.*}
 * properties.
 *
 * @since 5.0.5
 */
@XObject("knowledgeEnrichment")
public class ContentIntelligenceDescriptor implements Descriptor {

    @XNode("name")
    protected String name;

    @XNode("authenticationBaseUrl")
    protected String authenticationBaseUrl;

    @XNode("baseUrl")
    protected String baseUrl;

    @XNode("tokenGrantType")
    protected String tokenGrantType;

    @XNode("tokenScope")
    protected String tokenScope;

    @XNode("clientId")
    protected String clientId;

    @XNode("clientSecret")
    protected String clientSecret;

    /** Number of times the results are polled, blank to use the {@code nuxeo.hyland.cic.pullResultsMaxTries} one. */
    @XNode("pullResultsMaxTries")
    protected String pullResultsMaxTries;

    /**
     * Interval in milliseconds between two polls, blank to use the {@code nuxeo.hyland.cic.pullResultsSleepInterval}
     * one.
     */
    @XNode("pullResultsSleepInterval")
    protected String pullResultsSleepInterval;

    @Override
    public String getId() {
        return name;
    }

    public String getName() {
        return name;
    }

    public String getAuthenticationBaseUrl() {
        return authenticationBaseUrl;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public String getTokenGrantType() {
        return tokenGrantType;
    }

    public String getTokenScope() {
        return tokenScope;
    }

    public String getClientId() {
        return clientId;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    public String getPullResultsMaxTries() {
        return pullResultsMaxTries;
    }

    public String getPullResultsSleepInterval() {
        return pullResultsSleepInterval;
    }

    @Override
    public Descriptor merge(Descriptor o) {
        ContentIntelligenceDescriptor other = (ContentIntelligenceDescriptor) o;
        ContentIntelligenceDescriptor merged = new ContentIntelligenceDescriptor();
        merged.name = other.name != null ? other.name : name;
        merged.authenticationBaseUrl = StringUtils.defaultIfBlank(other.authenticationBaseUrl, authenticationBaseUrl);
        merged.baseUrl = StringUtils.defaultIfBlank(other.baseUrl, baseUrl);
        merged.tokenGrantType = StringUtils.defaultIfBlank(other.tokenGrantType, tokenGrantType);
        merged.tokenScope = StringUtils.defaultIfBlank(other.tokenScope, tokenScope);
        merged.clientId = StringUtils.defaultIfBlank(other.clientId, clientId);
        merged.clientSecret = StringUtils.defaultIfBlank(other.clientSecret, clientSecret);
        merged.pullResultsMaxTries = StringUtils.defaultIfBlank(other.pullResultsMaxTries, pullResultsMaxTries);
        merged.pullResultsSleepInterval = StringUtils.defaultIfBlank(other.pullResultsSleepInterval,
                pullResultsSleepInterval);
        return merged;
    }

    /** @return {@code true} when the name, the endpoints and the client credentials are all set */
    public boolean hasAllValues() {
        return StringUtils.isNoneBlank(name, authenticationBaseUrl, baseUrl, clientId, clientSecret);
    }
}
