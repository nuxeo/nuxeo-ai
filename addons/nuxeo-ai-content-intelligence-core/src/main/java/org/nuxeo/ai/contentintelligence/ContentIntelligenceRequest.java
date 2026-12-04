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

import static org.nuxeo.ai.contentintelligence.ContentIntelligenceJson.readObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hyland.sdk.cic.ke.object.Action;
import org.hyland.sdk.cic.ke.object.ActionConfig;
import org.hyland.sdk.cic.ke.object.ProcessRequest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The Knowledge Enrichment request of an enrichment provider, parsed once from its options so that a wrong
 * configuration fails when the provider is initialized, not on the first document.
 * <ul>
 * <li>actions accept the API names ({@code imageDescription}) and the kebab-case form used in the Nuxeo AI
 * configuration ({@code image-description});</li>
 * <li>{@code similarMetadata} is a JSON array of string maps, sent as {@code kSimilarMetadata};</li>
 * <li>{@code extraJsonPayload} supports {@code maxWordCount}, {@code model}, {@code category},
 * {@code instructions} and {@code saveResultInContentLakeRepository}; other keys are ignored with a warning.</li>
 * </ul>
 * Knowledge Enrichment accepts each of these properties only on some actions, and rejects the whole request with
 * HTTP 400 when one is sent on an action that does not accept it. Each property is therefore only sent on the
 * actions that accept it, and the ones it is dropped from are logged once, when the provider is initialized:
 * <ul>
 * <li>{@code maxWordCount}: {@code imageDescription} and {@code textSummarization};</li>
 * <li>{@code category}: {@code pretrainedClassification};</li>
 * <li>{@code kSimilarMetadata}: {@code imageMetadataGeneration} and {@code textMetadataGeneration}, which require
 * it;</li>
 * <li>{@code model} and {@code instructions}: every action except {@code imageEmbeddings} and
 * {@code textEmbeddings}.</li>
 * </ul>
 * Instances are immutable and built with {@link #of(String, String, String)}.
 *
 * @since 5.0.5
 */
public final class ContentIntelligenceRequest {

    private static final Logger log = LogManager.getLogger(ContentIntelligenceRequest.class);

    private static final String KEY_MAX_WORD_COUNT = "maxWordCount";

    private static final String KEY_MODEL = "model";

    private static final String KEY_CATEGORY = "category";

    private static final String KEY_INSTRUCTIONS = "instructions";

    private static final String KEY_SAVE_RESULT = "saveResultInContentLakeRepository";

    private static final String KEY_SIMILAR_METADATA = "kSimilarMetadata";

    private static final Set<String> SUPPORTED_EXTRA_KEYS = Set.of(KEY_MAX_WORD_COUNT, KEY_MODEL, KEY_CATEGORY,
            KEY_INSTRUCTIONS, KEY_SAVE_RESULT);

    /**
     * Knowledge Enrichment rejects the whole request, with HTTP 400, when a property is sent on an action that does
     * not accept it, so each property is only sent on the actions below. The lists come from the v2 API itself: it
     * answers "&lt;action&gt; action does not support the following properties: ..." for every offending action.
     */
    private static final Set<Action> EMBEDDINGS_ACTIONS = EnumSet.of(Action.IMAGE_EMBEDDINGS, Action.TEXT_EMBEDDINGS);

    private static final Set<Action> MAX_WORD_COUNT_ACTIONS = EnumSet.of(Action.IMAGE_DESCRIPTION,
            Action.TEXT_SUMMARIZATION);

    private static final Set<Action> CATEGORY_ACTIONS = EnumSet.of(Action.PRETRAINED_CLASSIFICATION);

    private static final Set<Action> SIMILAR_METADATA_ACTIONS = EnumSet.of(Action.IMAGE_METADATA_GENERATION,
            Action.TEXT_METADATA_GENERATION);

    /** {@code model} and {@code instructions} are accepted everywhere but on the embeddings actions. */
    private static final Set<Action> MODEL_ACTIONS = EnumSet.complementOf(EnumSet.copyOf(EMBEDDINGS_ACTIONS));

    /** Action names, in both API (camelCase) and Nuxeo AI configuration (kebab-case) spelling. */
    private static final Map<String, Action> ACTIONS_BY_NAME = actionsByName();

    private final List<Action> actions;

    /** One configuration per action, holding only the properties that action accepts. */
    private final Map<Action, ActionConfig> actionConfigs;

    private final boolean saveResultInContentLakeRepository;

    private ContentIntelligenceRequest(List<Action> actions, List<Map<String, String>> similarMetadata,
            ExtraPayload extra) {
        this.actions = List.copyOf(actions);
        this.saveResultInContentLakeRepository = extra.saveResultInContentLakeRepository();
        Map<Action, ActionConfig> configs = new EnumMap<>(Action.class);
        // the actions each property had to be dropped from, reported once, when the provider is initialized
        Map<String, List<Action>> dropped = new LinkedHashMap<>();
        for (Action action : this.actions) {
            ActionConfig.Builder config = ActionConfig.builder();
            apply(action, KEY_SIMILAR_METADATA, SIMILAR_METADATA_ACTIONS, similarMetadata, config::kSimilarMetadata,
                    dropped);
            apply(action, KEY_MAX_WORD_COUNT, MAX_WORD_COUNT_ACTIONS, extra.maxWordCount(), config::maxWordCount,
                    dropped);
            apply(action, KEY_MODEL, MODEL_ACTIONS, extra.model(), config::model, dropped);
            apply(action, KEY_CATEGORY, CATEGORY_ACTIONS, extra.category(), config::category, dropped);
            apply(action, KEY_INSTRUCTIONS, MODEL_ACTIONS, extra.instructions(), config::instructions, dropped);
            configs.put(action, config.build());
        }
        this.actionConfigs = Map.copyOf(configs);
        dropped.forEach((property, rejectedBy) -> log.warn(
                "Knowledge Enrichment action(s) {} do not accept '{}': it is not sent for them, only for the other "
                        + "configured actions. Sending it anyway would make Knowledge Enrichment reject the request.",
                rejectedBy.stream().map(Action::value).toList(), property));
    }

    /** Sets {@code value} on the action configuration, or records that the action does not accept the property. */
    private static <T> void apply(Action action, String property, Set<Action> acceptedBy, T value, Consumer<T> setter,
            Map<String, List<Action>> dropped) {
        if (value == null) {
            return;
        }
        if (acceptedBy.contains(action)) {
            setter.accept(value);
        } else {
            dropped.computeIfAbsent(property, k -> new ArrayList<>()).add(action);
        }
    }

    /** The {@code extraJsonPayload} values, before they are spread over the actions that accept them. */
    private record ExtraPayload(Integer maxWordCount, String model, String category, Map<String, String> instructions,
            boolean saveResultInContentLakeRepository) {

        private static final ExtraPayload EMPTY = new ExtraPayload(null, null, null, null, false);
    }

    private static Map<String, Action> actionsByName() {
        Map<String, Action> map = new HashMap<>();
        for (Action action : Action.values()) {
            map.put(action.value(), action);
            map.put(action.name().toLowerCase(Locale.ROOT).replace('_', '-'), action);
        }
        return Map.copyOf(map);
    }

    /**
     * @throws IllegalArgumentException if no action, an unknown action or a malformed JSON option is given
     */
    public static ContentIntelligenceRequest of(String actionsCsv, String similarMetadataJson,
            String extraJsonPayload) {
        List<Map<String, String>> similarMetadata = StringUtils.isBlank(similarMetadataJson) ? null
                : parseSimilarMetadata(similarMetadataJson);
        ExtraPayload extra = StringUtils.isBlank(extraJsonPayload) ? ExtraPayload.EMPTY
                : parseExtraPayload(parseObject(extraJsonPayload, "extraJsonPayload"));
        return new ContentIntelligenceRequest(parseActions(actionsCsv), similarMetadata, extra);
    }

    private static List<Action> parseActions(String actionsCsv) {
        Set<Action> actions = new LinkedHashSet<>();
        List<String> unknown = new ArrayList<>();
        for (String name : StringUtils.defaultString(actionsCsv).split(",")) {
            String trimmed = name.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            Action action = ACTIONS_BY_NAME.get(trimmed);
            if (action == null) {
                unknown.add(trimmed);
            } else {
                actions.add(action);
            }
        }
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException(String.format(
                    "Unknown Knowledge Enrichment action(s) %s, expected one of %s (or their API names, e.g. %s)",
                    unknown,
                    Arrays.stream(Action.values())
                          .map(a -> a.name().toLowerCase(Locale.ROOT).replace('_', '-'))
                          .collect(Collectors.toList()),
                    Action.IMAGE_DESCRIPTION.value()));
        }
        if (actions.isEmpty()) {
            throw new IllegalArgumentException("At least one Knowledge Enrichment action is required");
        }
        return new ArrayList<>(actions);
    }

    private static List<Map<String, String>> parseSimilarMetadata(String json) {
        JsonNode node;
        try {
            node = ContentIntelligenceJson.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("similarMetadata is not valid JSON: " + e.getOriginalMessage(), e);
        }
        if (!(node instanceof ArrayNode array)) {
            throw new IllegalArgumentException("similarMetadata must be a JSON array of objects");
        }
        List<Map<String, String>> metadata = new ArrayList<>();
        for (JsonNode item : array) {
            metadata.add(toStringMap(item, "similarMetadata"));
        }
        return metadata;
    }

    private static ObjectNode parseObject(String json, String option) {
        ObjectNode object;
        try {
            object = readObject(json);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(option + " is not valid JSON: " + e.getOriginalMessage(), e);
        }
        if (object == null) {
            throw new IllegalArgumentException(option + " must be a JSON object");
        }
        return object;
    }

    private static ExtraPayload parseExtraPayload(ObjectNode payload) {
        JsonNode maxWordCountNode = payload.get(KEY_MAX_WORD_COUNT);
        Integer maxWordCount = maxWordCountNode == null || maxWordCountNode.isNull() ? null
                : toInt(maxWordCountNode, "extraJsonPayload." + KEY_MAX_WORD_COUNT);
        JsonNode instructionsNode = payload.get(KEY_INSTRUCTIONS);
        Map<String, String> instructions = instructionsNode == null || instructionsNode.isNull() ? null
                : toStringMap(instructionsNode, "extraJsonPayload." + KEY_INSTRUCTIONS);
        for (Map.Entry<String, JsonNode> field : payload.properties()) {
            if (!SUPPORTED_EXTRA_KEYS.contains(field.getKey())) {
                log.warn("Ignoring unsupported extraJsonPayload key '{}', supported keys are {}", field.getKey(),
                        SUPPORTED_EXTRA_KEYS);
            }
        }
        return new ExtraPayload(maxWordCount, textOrNull(payload, KEY_MODEL), textOrNull(payload, KEY_CATEGORY),
                instructions, ContentIntelligenceJson.optBoolean(payload, KEY_SAVE_RESULT, false));
    }

    /** Accepts an integral JSON number or a string holding one. */
    private static int toInt(JsonNode value, String option) {
        if (value.isIntegralNumber() && value.canConvertToInt()) {
            return value.intValue();
        }
        if (value.isTextual()) {
            try {
                return Integer.parseInt(value.textValue().trim());
            } catch (NumberFormatException e) {
                // fall through
            }
        }
        throw new IllegalArgumentException(option + " must be an integer");
    }

    private static String textOrNull(ObjectNode payload, String key) {
        JsonNode value = payload.get(key);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isValueNode()) {
            throw new IllegalArgumentException("extraJsonPayload." + key + " must be a string");
        }
        return value.asText();
    }

    private static Map<String, String> toStringMap(JsonNode node, String option) {
        if (!(node instanceof ObjectNode object)) {
            throw new IllegalArgumentException(option + " must contain JSON objects");
        }
        Map<String, String> map = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> field : object.properties()) {
            if (!field.getValue().isValueNode() || field.getValue().isNull()) {
                throw new IllegalArgumentException(option + "." + field.getKey() + " must be a string");
            }
            map.put(field.getKey(), field.getValue().asText());
        }
        return map;
    }

    /** Applies the actions and their configuration to a Knowledge Enrichment process request. */
    void configure(ProcessRequest.Builder builder) {
        for (Action action : actions) {
            builder.action(action, actionConfigs.get(action));
        }
        if (saveResultInContentLakeRepository) {
            builder.saveResultInContentLakeRepository(true);
        }
    }

    /** @return the API names of the actions, sorted, e.g. to fingerprint the request */
    public List<String> actionNames() {
        return actions.stream().map(Action::value).sorted().toList();
    }

    // SDK types stay out of the public API: package-private accessors, for tests

    List<Action> actions() {
        return actions;
    }

    /** @return the configuration sent for {@code action}, holding only the properties that action accepts */
    ActionConfig actionConfig(Action action) {
        return actionConfigs.get(action);
    }

    boolean saveResultInContentLakeRepository() {
        return saveResultInContentLakeRepository;
    }

    @Override
    public String toString() {
        return "ContentIntelligenceRequest[actions=" + actionNames() + ", saveResultInContentLakeRepository="
                + saveResultInContentLakeRepository + "]";
    }
}
