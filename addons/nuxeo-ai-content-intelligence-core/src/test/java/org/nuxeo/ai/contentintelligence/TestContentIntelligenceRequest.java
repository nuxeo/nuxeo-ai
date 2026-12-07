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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.hyland.sdk.cic.ke.object.Action;
import org.hyland.sdk.cic.ke.object.ActionConfig;
import org.hyland.sdk.cic.ke.object.ProcessRequest;
import org.junit.Test;

public class TestContentIntelligenceRequest {

    /** The actions that cannot be configured on their own: they require a property of their own. */
    private static final List<Action> ACTIONS_NEEDING_PROPERTIES = List.of(Action.IMAGE_CLASSIFICATION,
            Action.TEXT_CLASSIFICATION, Action.IMAGE_METADATA_GENERATION, Action.TEXT_METADATA_GENERATION);

    private static final String METADATA = "[{\"title\":\"Invoice\"}]";

    @Test
    public void shouldAcceptApiAndConfigurationActionNames() {
        for (Action action : Action.values()) {
            if (ACTIONS_NEEDING_PROPERTIES.contains(action)) {
                continue;
            }
            String kebab = action.name().toLowerCase(Locale.ROOT).replace('_', '-');
            assertEquals(kebab, List.of(action), ContentIntelligenceRequest.of(kebab, null, null).actions());
            assertEquals(action.value(), List.of(action),
                    ContentIntelligenceRequest.of(action.value(), null, null).actions());
        }
        // the metadata generation actions are accepted in both spellings too, once their examples are given
        for (Action action : List.of(Action.IMAGE_METADATA_GENERATION, Action.TEXT_METADATA_GENERATION)) {
            String kebab = action.name().toLowerCase(Locale.ROOT).replace('_', '-');
            assertEquals(kebab, List.of(action), ContentIntelligenceRequest.of(kebab, METADATA, null).actions());
            assertEquals(action.value(), List.of(action),
                    ContentIntelligenceRequest.of(action.value(), METADATA, null).actions());
        }
    }

    /**
     * Knowledge Enrichment answers "When imageMetadataGeneration action is specified as object, kSimilarMetadata
     * property must be provided" and rejects the whole request, so every document would be dropped one by one.
     */
    @Test
    public void shouldRefuseMetadataGenerationWithoutSimilarMetadata() {
        for (Action action : List.of(Action.IMAGE_METADATA_GENERATION, Action.TEXT_METADATA_GENERATION)) {
            IllegalArgumentException e = assertThrows(action.value(), IllegalArgumentException.class,
                    () -> ContentIntelligenceRequest.of(action.value(), null, null));
            assertTrue(e.getMessage(), e.getMessage().contains(action.value()));
            assertTrue(e.getMessage(), e.getMessage().contains("similarMetadata"));
        }
        // it is also refused when only one of several actions needs it
        assertThrows(IllegalArgumentException.class,
                () -> ContentIntelligenceRequest.of("image-description,image-metadata-generation", null, null));
    }

    /**
     * Knowledge Enrichment requires a {@code classes} property for the classification actions, which
     * {@code extraJsonPayload} does not support, so they could only ever fail with an HTTP 400 per document.
     */
    @Test
    public void shouldRefuseClassificationActions() {
        for (Action action : List.of(Action.IMAGE_CLASSIFICATION, Action.TEXT_CLASSIFICATION)) {
            IllegalArgumentException e = assertThrows(action.value(), IllegalArgumentException.class,
                    () -> ContentIntelligenceRequest.of(action.value(), null, null));
            assertTrue(e.getMessage(), e.getMessage().contains(action.value()));
            assertTrue(e.getMessage(), e.getMessage().contains("classes"));
        }
        assertThrows(IllegalArgumentException.class,
                () -> ContentIntelligenceRequest.of("image-description,image-classification", null, null));
        // pretrainedClassification needs no classes and stays accepted
        assertEquals(List.of(Action.PRETRAINED_CLASSIFICATION),
                ContentIntelligenceRequest.of("pretrained-classification", null, null).actions());
    }

    @Test
    public void shouldMapTheActionsUsedByTheNuxeoAiConfiguration() {
        ContentIntelligenceRequest request = ContentIntelligenceRequest.of(
                "image-description, named-entity-recognition-image,text-summarization,named-entity-recognition-text,"
                        + "image-embeddings,image-metadata-generation",
                METADATA, null);
        assertEquals(List.of(Action.IMAGE_DESCRIPTION, Action.NAMED_ENTITY_RECOGNITION_IMAGE,
                Action.TEXT_SUMMARIZATION, Action.NAMED_ENTITY_RECOGNITION_TEXT, Action.IMAGE_EMBEDDINGS,
                Action.IMAGE_METADATA_GENERATION), request.actions());
    }

    @Test
    public void shouldRemoveDuplicateActions() {
        assertEquals(List.of(Action.IMAGE_DESCRIPTION),
                ContentIntelligenceRequest.of("image-description,imageDescription, image-description", null, null)
                                          .actions());
    }

    @Test
    public void shouldRefuseUnknownOrMissingActions() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ContentIntelligenceRequest.of("image-description,imageTelepathy", null, null));
        assertTrue(e.getMessage(), e.getMessage().contains("imageTelepathy"));
        assertThrows(IllegalArgumentException.class, () -> ContentIntelligenceRequest.of(null, null, null));
        assertThrows(IllegalArgumentException.class, () -> ContentIntelligenceRequest.of(" , ", null, null));
    }

    @Test
    public void shouldSortActionNamesForFingerprinting() {
        assertEquals(List.of("imageDescription", "namedEntityRecognitionImage"),
                ContentIntelligenceRequest.of("named-entity-recognition-image,image-description", null, null)
                                          .actionNames());
    }

    @Test
    public void shouldMapSimilarMetadata() {
        ContentIntelligenceRequest request = ContentIntelligenceRequest.of("text-metadata-generation",
                "[{\"title\":\"Invoice\",\"pages\":3},{\"title\":\"Contract\"}]", null);
        assertEquals(ActionConfig.builder()
                                 .kSimilarMetadata(List.of(Map.of("title", "Invoice", "pages", "3"),
                                         Map.of("title", "Contract")))
                                 .build(),
                request.actionConfig(Action.TEXT_METADATA_GENERATION));
    }

    /**
     * Knowledge Enrichment answers "<action> action does not support the following properties: kSimilarMetadata" for
     * every action but the metadata generation ones, and rejects the whole request.
     */
    @Test
    public void shouldSendSimilarMetadataOnlyToMetadataGenerationActions() {
        ContentIntelligenceRequest request = ContentIntelligenceRequest.of(
                "image-metadata-generation,image-description,named-entity-recognition-image,image-embeddings",
                "[{\"title\":\"Invoice\"}]", null);
        List<Map<String, String>> metadata = List.of(Map.of("title", "Invoice"));
        assertEquals(metadata, request.actionConfig(Action.IMAGE_METADATA_GENERATION).kSimilarMetadata());
        for (Action action : List.of(Action.IMAGE_DESCRIPTION, Action.NAMED_ENTITY_RECOGNITION_IMAGE,
                Action.IMAGE_EMBEDDINGS)) {
            assertEquals(action.value(), ActionConfig.empty(), request.actionConfig(action));
        }
    }

    @Test
    public void shouldRefuseMalformedSimilarMetadata() {
        assertThrows(IllegalArgumentException.class,
                () -> ContentIntelligenceRequest.of("image-description", "{\"title\":\"x\"}", null));
        assertThrows(IllegalArgumentException.class,
                () -> ContentIntelligenceRequest.of("image-description", "[{\"title\":{\"a\":1}}]", null));
        assertThrows(IllegalArgumentException.class,
                () -> ContentIntelligenceRequest.of("image-description", "[{bad", null));
    }

    @Test
    public void shouldMapSupportedExtraPayloadKeys() {
        ContentIntelligenceRequest request = ContentIntelligenceRequest.of("text-summarization", null,
                "{\"maxWordCount\":50,\"model\":\"m1\",\"category\":\"legal\",\"instructions\":{\"tone\":\"formal\"},"
                        + "\"saveResultInContentLakeRepository\":true,\"unsupported\":1}");
        // category is only accepted by pretrainedClassification, so it is not sent for textSummarization
        assertEquals(ActionConfig.builder()
                                 .maxWordCount(50)
                                 .model("m1")
                                 .instruction("tone", "formal")
                                 .build(),
                request.actionConfig(Action.TEXT_SUMMARIZATION));
        assertTrue(request.saveResultInContentLakeRepository());
    }

    @Test
    public void shouldSendCategoryOnlyToPretrainedClassification() {
        ContentIntelligenceRequest request = ContentIntelligenceRequest.of(
                "pretrained-classification,text-summarization", null, "{\"category\":\"MediaType\"}");
        assertEquals("MediaType", request.actionConfig(Action.PRETRAINED_CLASSIFICATION).category());
        assertEquals(ActionConfig.empty(), request.actionConfig(Action.TEXT_SUMMARIZATION));
    }

    /** The embeddings actions accept none of the extraJsonPayload properties. */
    @Test
    public void shouldSendNothingToEmbeddingsActions() {
        ContentIntelligenceRequest request = ContentIntelligenceRequest.of("text-embeddings,image-embeddings", null,
                "{\"maxWordCount\":50,\"model\":\"m1\",\"category\":\"legal\",\"instructions\":{\"tone\":\"formal\"}}");
        assertEquals(ActionConfig.empty(), request.actionConfig(Action.TEXT_EMBEDDINGS));
        assertEquals(ActionConfig.empty(), request.actionConfig(Action.IMAGE_EMBEDDINGS));
    }

    /** The provider logs these under its own name, so an operator can tell which configuration is at fault. */
    @Test
    public void shouldReportThePropertiesDroppedFromActions() {
        ContentIntelligenceRequest request = ContentIntelligenceRequest.of(
                "image-description,named-entity-recognition-image,image-metadata-generation", METADATA,
                "{\"maxWordCount\":20,\"category\":\"legal\"}");
        assertEquals(Map.of("kSimilarMetadata", List.of("imageDescription", "namedEntityRecognitionImage"),
                "maxWordCount", List.of("namedEntityRecognitionImage", "imageMetadataGeneration"), "category",
                List.of("imageDescription", "namedEntityRecognitionImage", "imageMetadataGeneration")),
                request.droppedProperties());
    }

    @Test
    public void shouldReportNothingDroppedWhenEveryActionAcceptsTheProperties() {
        assertEquals(Map.of(), ContentIntelligenceRequest.of("image-description", null, "{\"maxWordCount\":20}")
                                                         .droppedProperties());
    }

    /**
     * {@code model} and {@code instructions} are accepted by every action but the embeddings ones; this is an
     * explicit list, so a new SDK action is dropped and reported rather than silently sent and rejected.
     */
    @Test
    public void shouldSendModelAndInstructionsToEveryNonEmbeddingsAction() {
        ContentIntelligenceRequest request = ContentIntelligenceRequest.of(
                "image-description,named-entity-recognition-image,named-entity-recognition-text,text-summarization,"
                        + "pretrained-classification,image-metadata-generation,text-metadata-generation",
                METADATA, "{\"model\":\"m1\",\"instructions\":{\"tone\":\"formal\"}}");
        for (Action action : request.actions()) {
            assertEquals(action.value(), "m1", request.actionConfig(action).model());
            assertEquals(action.value(), Map.of("tone", "formal"), request.actionConfig(action).instructions());
        }
        assertFalse(request.droppedProperties().containsKey("model"));
        assertFalse(request.droppedProperties().containsKey("instructions"));
    }

    @Test
    public void shouldRefuseMalformedExtraPayload() {
        assertThrows(IllegalArgumentException.class,
                () -> ContentIntelligenceRequest.of("text-summarization", null, "[1]"));
        assertThrows(IllegalArgumentException.class,
                () -> ContentIntelligenceRequest.of("text-summarization", null, "{\"maxWordCount\":\"many\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> ContentIntelligenceRequest.of("text-summarization", null, "{\"instructions\":[\"x\"]}"));
    }

    @Test
    public void shouldAcceptNumericStringMaxWordCount() {
        assertEquals(ActionConfig.builder().maxWordCount(50).build(),
                ContentIntelligenceRequest.of("text-summarization", null, "{\"maxWordCount\":\" 50\"}")
                                          .actionConfig(Action.TEXT_SUMMARIZATION));
    }

    @Test
    public void shouldRefuseNonScalarModelOrCategory() {
        assertThrows(IllegalArgumentException.class,
                () -> ContentIntelligenceRequest.of("text-summarization", null, "{\"model\":{\"id\":\"m1\"}}"));
        assertThrows(IllegalArgumentException.class,
                () -> ContentIntelligenceRequest.of("text-summarization", null, "{\"category\":[\"legal\"]}"));
    }

    @Test
    public void shouldConfigureProcessRequest() {
        ContentIntelligenceRequest request = ContentIntelligenceRequest.of(
                "image-description,named-entity-recognition-image", null, "{\"maxWordCount\":20}");
        ProcessRequest.Builder builder = ProcessRequest.builder().objectPath("path/ok1");
        request.configure(builder);
        ProcessRequest processRequest = builder.build();

        // namedEntityRecognitionImage does not accept maxWordCount: sending it there makes Knowledge Enrichment
        // reject the whole request with HTTP 400, which drops the blob of every document
        assertEquals(Map.of("imageDescription", ActionConfig.builder().maxWordCount(20).build(),
                "namedEntityRecognitionImage", ActionConfig.empty()), processRequest.actions());
        assertFalse(processRequest.saveResultInContentLakeRepository());
    }
}
