# Nuxeo AI Content Intelligence integration

An enrichment provider that calls the [Hyland Content Intelligence](https://hyland.com/) Knowledge Enrichment APIs from
the Content Innovation Cloud and maps the response onto Nuxeo document metadata (`dc:description` + tags). It calls the
API through the Hyland CIC Java SDK (`org.hyland.sdk:cic-ke`) and integrates with the standard `nuxeo-ai-core` pipeline.

Currently, provides the following enrichment services:

* `ai.contentintelligence` - Image pipeline. Calls Hyland CI for `image-description` and
  `named-entity-recognition-image`. Writes the description to `dc:description` and the entities as tags.
* `ai.contentintelligence.documents` - Document pipeline (PDF / Word / Excel / PowerPoint / plain text). Calls Hyland
  CI for `text-summarization` and `named-entity-recognition-text`. Writes the summary to
  `dc:description` and the entities as tags.
* `ai.contentintelligence.all` - Optional full-feature image provider (`image-description`, `image-embeddings`).
  Disabled by default.

## Architecture

The diagram below shows the runtime path from an upload event through the Nuxeo AI pipelines, the
`ContentIntelligenceEnrichmentProvider` call against the Hyland Content Intelligence SaaS (presigned upload → POST
`/content/process` → poll `GET /content/process/{id}/results`), and the final persistence step in
`StoreContentIntelligenceMetadata` / `ContentIntelligenceDescriptionListener`.

![Content Intelligence runtime path](runtime-path.png)

#### Credentials

Credentials are consumed from the Content Innovation Cloud application configuration and set in `nuxeo.conf`:

```
nuxeo.hyland.cic.auth.baseUrl=https://YOUR_CIC_AUTH_BASE_URL
nuxeo.hyland.cic.contextEnrichment.baseUrl=https://YOUR_CIC_ENRICHMENT_BASE_URL
nuxeo.hyland.cic.enrichment.clientId=YOUR_CLIENT_ID
nuxeo.hyland.cic.enrichment.clientSecret=YOUR_CLIENT_SECRET
```

## Installation

#### Quick start

1. Install the nuxeo-ai-content-intelligence package. `./bin/nuxeoctl mp-install nuxeo-ai-content-intelligence`

2. Add the following parameters to `nuxeo.conf`.

```
nuxeo.ai.images.enabled=true
nuxeo.ai.contentintelligence.enabled=true
nuxeo.ai.contentintelligence.documents.enabled=true
nuxeo.enrichment.save.facets=true
nuxeo.enrichment.raiseEvent=true
nuxeo.hyland.cic.auth.baseUrl=https://YOUR_CIC_AUTH_BASE_URL
nuxeo.hyland.cic.contextEnrichment.baseUrl=https://YOUR_CIC_ENRICHMENT_BASE_URL
nuxeo.hyland.cic.enrichment.clientId=YOUR_CLIENT_ID
nuxeo.hyland.cic.enrichment.clientSecret=YOUR_CLIENT_SECRET
```

3. Start Nuxeo and upload an image or a document.
4. Wait a few seconds (text actions can take 60-120s) then look at the document's `dc:description` and `dc:tags`.

##### Coexistence with other providers

When you run this addon alongside AWS / GCP / Sightengine and set `nuxeo.enrichment.save.tags=true`, the upstream
`StoreLabelsAsTags` consumer handles tag persistence for every provider, including Hyland CI. In that case the addon's
own `StoreContentIntelligenceMetadata` consumer is automatically disabled (see
`ai-content-intelligence-config.xml.nxftl`) to avoid duplicate tags with slightly different sanitization. The long-form
description is always persisted to `dc:description` by `ContentIntelligenceDescriptionListener`, regardless of the
`nuxeo.enrichment.save.tags` value, because the description deliberately never travels through the labels stream.

### Configuration Parameters

You can set these in your `nuxeo.conf`.
<div class="table-scroll">
<table class="hover">
<tbody>
<tr>
<th width="250" colspan="1">Parameter</th>
<th colspan="1">Description</th>
<th width="250" colspan="1">Default value</th>
<th width="150" colspan="1">Since</th>
</tr>
<tr>
<td colspan="1"><code>nuxeo.hyland.cic.auth.baseUrl</code></td>
<td colspan="1">Base URL of the Hyland CIC authentication endpoint.</td>
<td colspan="1"></td>
<td colspan="1">Since 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.hyland.cic.contextEnrichment.baseUrl</code></td>
<td colspan="1">Base URL of the Hyland CIC Knowledge Enrichment endpoint.</td>
<td colspan="1"></td>
<td colspan="1">Since 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.hyland.cic.enrichment.clientId</code></td>
<td colspan="1">OAuth client id used to obtain a token against the CIC auth endpoint.</td>
<td colspan="1"></td>
<td colspan="1">Since 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.hyland.cic.enrichment.clientSecret</code></td>
<td colspan="1">OAuth client secret used to obtain a token against the CIC auth endpoint.</td>
<td colspan="1"></td>
<td colspan="1">Since 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.hyland.cic.enrichment.auth.grantType</code></td>
<td colspan="1">OAuth grant type used to obtain a token against the CIC auth endpoint.</td>
<td colspan="1"><code>client_credentials</code></td>
<td colspan="1">Since 5.0.5</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.hyland.cic.enrichment.auth.scope</code></td>
<td colspan="1">OAuth scope requested with the token.</td>
<td colspan="1"><code>environment_authorization</code></td>
<td colspan="1">Since 5.0.5</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.hyland.cic.pullResultsMaxTries</code></td>
<td colspan="1">Number of polling attempts against <code>GET /content/process/{id}/results</code>, for the configurations that do not set <code>pullResultsMaxTries</code>. An invalid value is logged and the default is used.</td>
<td colspan="1"><code>60</code></td>
<td colspan="1">Since 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.hyland.cic.pullResultsSleepInterval</code></td>
<td colspan="1">Sleep interval (ms) between two polling attempts, for the configurations that do not set <code>pullResultsSleepInterval</code>. An invalid value is logged and the default is used.</td>
<td colspan="1"><code>3000</code></td>
<td colspan="1">Since 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.ai.enrichment.call.timeout.seconds</code></td>
<td colspan="1">Per-call Failsafe timeout (s) around a single enrichment provider invocation. Raised above the platform default for this addon because text actions routinely take more than 60 s.</td>
<td colspan="1"><code>180</code></td>
<td colspan="1">Since 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.ai.contentintelligence.enabled</code></td>
<td colspan="1">Master switch for the image pipeline (<code>ai.contentintelligence</code>).</td>
<td colspan="1"><code>true</code></td>
<td colspan="1">Since 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.ai.contentintelligence.actions</code></td>
<td colspan="1">Comma-separated Knowledge Enrichment actions requested by the image provider.</td>
<td colspan="1"><code>image-description,named-entity-recognition-image</code></td>
<td colspan="1">Since 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.ai.contentintelligence.maxSize</code></td>
<td colspan="1">Removed. The provider no longer enforces a client-side blob size cap: <code>ContentIntelligenceEnrichmentProvider#supportsSize()</code> always returns <code>true</code> so every eligible blob reaches the Hyland CI API, and CIC enforces its own ceiling. Remove this property from your <code>nuxeo.conf</code>.</td>
<td colspan="1">&mdash;</td>
<td colspan="1">Removed in 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.ai.contentintelligence.documents.enabled</code></td>
<td colspan="1">Master switch for the document pipeline (<code>ai.contentintelligence.documents</code>).</td>
<td colspan="1"><code>true</code></td>
<td colspan="1">Since 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.ai.contentintelligence.documents.actions</code></td>
<td colspan="1">Comma-separated Knowledge Enrichment actions requested by the document provider.</td>
<td colspan="1"><code>text-summarization,named-entity-recognition-text</code></td>
<td colspan="1">Since 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.ai.contentintelligence.documents.mimeTypes</code></td>
<td colspan="1">Comma-separated MIME types routed into the document CI pipeline. Single source of truth for both the pipe filter regex and the enrichment descriptor's <code>&lt;mimeTypes&gt;</code> entries.</td>
<td colspan="1">PDF / Word / Excel / PowerPoint / text/plain</td>
<td colspan="1">Since 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.ai.contentintelligence.documents.maxSize</code></td>
<td colspan="1">Removed. Same rationale as <code>nuxeo.ai.contentintelligence.maxSize</code> above &mdash; no client-side cap is enforced for the document provider either. Remove this property from your <code>nuxeo.conf</code>.</td>
<td colspan="1">&mdash;</td>
<td colspan="1">Removed in 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.ai.contentintelligence.all</code></td>
<td colspan="1">Enables the optional secondary <code>ai.contentintelligence.all</code> provider that also requests <code>image-embeddings</code>.</td>
<td colspan="1"><code>false</code></td>
<td colspan="1">Since 5.0.2</td>
</tr>
<tr>
<td colspan="1"><code>nuxeo.ai.contentintelligence.description.maxLength</code></td>
<td colspan="1">Caps the description length written to <code>dc:description</code>. Empty, zero, or negative values disable the cap.</td>
<td colspan="1"></td>
<td colspan="1">Since 5.0.2</td>
</tr>
</tbody>
</table>
</div>

#### Several configurations

The `nuxeo.hyland.cic.*` properties fill the `default` configuration of the `knowledgeEnrichment` extension point of
`org.nuxeo.ai.contentintelligence.ContentIntelligenceService`. Other configurations can be contributed and selected with
the `configName` option of a Content Intelligence enrichment provider:

```xml
<extension target="org.nuxeo.ai.contentintelligence.ContentIntelligenceService" point="knowledgeEnrichment">
  <knowledgeEnrichment>
    <name>other</name>
    <authenticationBaseUrl>https://YOUR_CIC_AUTH_BASE_URL</authenticationBaseUrl>
    <baseUrl>https://YOUR_CIC_ENRICHMENT_BASE_URL</baseUrl>
    <tokenGrantType>client_credentials</tokenGrantType>
    <tokenScope>environment_authorization</tokenScope>
    <clientId>YOUR_CLIENT_ID</clientId>
    <clientSecret>YOUR_CLIENT_SECRET</clientSecret>
    <!-- optional, default to nuxeo.hyland.cic.pullResultsMaxTries and nuxeo.hyland.cic.pullResultsSleepInterval -->
    <pullResultsMaxTries>60</pullResultsMaxTries>
    <pullResultsSleepInterval>3000</pullResultsSleepInterval>
  </knowledgeEnrichment>
</extension>
```

Contributions with the same `name` are merged field by field: to change only the secret of the `default`
configuration, contribute a `knowledgeEnrichment` with `<name>default</name>` and `<clientSecret>` only. A
configuration that is still incomplete or has a non-http(s) URL is skipped with a warning naming the problem.

#### Failures

* HTTP 429 and 5xx answers, network failures and unreadable answers may succeed later: they are reported to the
  enrichment stream, which counts them for its circuit breaker.
* Other HTTP 4xx answers, an unknown or incomplete `configName`, and a result that cannot be read would fail the same
  way again: the document is skipped with a warning.

#### Provider options

* `actions`: comma-separated Knowledge Enrichment actions, in the configuration form (`image-description`) or the API
  form (`imageDescription`).
* `similarMetadata`: JSON array of objects with string values, sent as `kSimilarMetadata`.
* `extraJsonPayload`: JSON object; `maxWordCount`, `model`, `category` and `instructions` configure the actions,
  `saveResultInContentLakeRepository` the request. Other keys are ignored with a warning.

Knowledge Enrichment accepts each of these properties only on some actions, and rejects the whole request with
HTTP 400 when one is sent on an action that does not accept it. Each property is therefore only sent on the actions
that accept it, and the ones it is dropped from are logged once, when the provider is initialized:

| Property | Actions that accept it |
| --- | --- |
| `maxWordCount` | `imageDescription`, `textSummarization` |
| `category` | `pretrainedClassification` |
| `kSimilarMetadata` | `imageMetadataGeneration`, `textMetadataGeneration`, which require it |
| `model`, `instructions` | every action except `imageEmbeddings` and `textEmbeddings` |

So `{"maxWordCount": 50}` on the default image provider shortens the description and is simply not sent to
`namedEntityRecognitionImage`, instead of making every image fail.

`model` is optional, and the actions of a provider all receive the same one. Each action only accepts the models
offered for it, so the value has to suit them: the image actions take fewer models than the text ones. Knowledge
Enrichment lists the models it allows when it refuses one, and
[Model Selection](https://hyland.github.io/ContentIntelligence-Docs/KnowledgeEnrichment/overview/model-selection)
documents the current set:

```
Model 'openai-gpt-oss-120b' is not available for action 'imageDescription'. Allowed models:
bedrock-claude-haiku-4-5, openai-gpt-5-6-luna, google-gemma-4-e2b, google-gemma-4-26b-a4b, google-gemma-4-31b
```

Leaving `model` out lets Knowledge Enrichment pick its default, which is the recommended choice: it is the only
case where an action falls back to a backup model if the first one fails.

Two action configurations can only ever be answered with an HTTP 400, so they are refused when the provider is
initialized rather than failing one document at a time:

* `imageMetadataGeneration` or `textMetadataGeneration` without `similarMetadata`: Knowledge Enrichment answers
  *"When imageMetadataGeneration action is specified as object, kSimilarMetadata property must be provided"*.
* `imageClassification` and `textClassification`: they require a `classes` property, of at least two distinct
  classes, which `extraJsonPayload` does not support. Use `pretrained-classification`, which needs no `classes`.

An unknown action or a malformed `similarMetadata` / `extraJsonPayload` fails the provider initialization, and with it
the start of the Nuxeo AI component: check the server log after changing these options.

#### Upgrading to 5.0.5

The add-on no longer uses `nuxeo-content-intelligence-connector-core`: it calls the Knowledge Enrichment API (v2)
through the Hyland CIC Java SDK, whose jars are shipped in `nxserver/lib`.

* The `nuxeo.hyland.cic.*` properties are unchanged.
* The package no longer installs the connector bundle and its `HylandKE.*` automation operations: install the Hyland
  Content Intelligence connector package if you use them. When both are installed they share the SDK jars of
  `nxserver/lib`, so keep compatible SDK versions.
* Contributions to the connector `knowledgeEnrichment` extension point used by this add-on must now target
  `org.nuxeo.ai.contentintelligence.ContentIntelligenceService`.
* `extraJsonPayload` only supports the keys listed above (other keys were previously sent as-is), and an unknown
  action or malformed option now fails at startup instead of on the first document.
* `similarMetadata` and the `extraJsonPayload` action properties are no longer sent with every action, only with the
  actions that accept them (see the table above). The connector sent them with every action, which the Knowledge
  Enrichment v2 API rejects with HTTP 400.
* A metadata generation action now requires `similarMetadata`, and the `imageClassification` / `textClassification`
  actions are refused, both at startup: the v2 API rejects these configurations on every document. The
  `ai.contentintelligence.all` provider therefore no longer requests `image-metadata-generation`, which it sent
  without the example metadata the API requires; contribute your own provider with an action and a
  `similarMetadata` option to use it.
* The Knowledge Enrichment answer is mapped by the SDK: only the actions it models (`imageDescription`, `textSummary`,
  named entities, classifications, metadata, embeddings) produce tags, and an answer it cannot map fails the call.
* The raw enrichment JSON stored for each result keeps the `response` object of the API, without the connector's
  `responseCode`, `responseMessage` and `objectKeysMapping` envelope.
* Enrichment cache keys change once, so documents enriched before the upgrade are sent again when re-enriched.

# License

[Apache License, Version 2.0](http://www.apache.org/licenses/LICENSE-2.0.html)

# About Nuxeo

Nuxeo dramatically improves how content-based applications are built, managed and deployed, making customers more agile,
innovative and successful. Nuxeo provides a next generation, enterprise ready platform for building traditional and
cutting-edge content oriented applications. Combining a powerful application development environment with SaaS-based
tools and a modular architecture, the Nuxeo Platform and Products provide clear business value to some of the most
recognizable brands including Verizon, Electronic Arts, Netflix, Sharp, FICO, the U.S. Navy, and Boeing. Nuxeo is
headquartered in New York and Paris. More information is available at www.nuxeo.com.
