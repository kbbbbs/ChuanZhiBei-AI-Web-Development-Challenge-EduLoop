package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@Component
public class R19SampleCatalog {
    private static final String RESOURCE_DIRECTORY = "learning-content/r19/";
    private static final int MAX_RESOURCE_BYTES = 128_000;
    private static final String SAFE_FALLBACK = "此活动暂时无法运行，请继续阅读本课时。";

    private final ObjectMapper mapper;
    private final ObjectReader reader;

    public R19SampleCatalog(ObjectMapper mapper) {
        this.mapper = mapper;
        this.reader = mapper.reader()
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public Map<String, Object> loadParameterExperiment() {
        return load(Sample.PARAMETER_EXPERIMENT);
    }

    public Map<String, Object> loadSpatialInteraction() {
        return load(Sample.SPATIAL_INTERACTION);
    }

    public Map<String, Object> loadRelationshipStructure() {
        return load(Sample.RELATIONSHIP_STRUCTURE);
    }

    private Map<String, Object> load(Sample sample) {
        requireCatalogEntry(read("catalog.json"), sample);
        JsonNode lesson = read(sample.exampleResource());
        ObjectNode projected = mapper.createObjectNode().put("schemaVersion", 2)
                .put("lessonId", requiredText(lesson, "lessonId"))
                .put("lessonReleaseId", "preview-" + sample.componentId)
                .put("title", requiredText(lesson, "title"));
        JsonNode lessonBlocks = lesson.path("blocks");
        if (!lessonBlocks.isArray() || lessonBlocks.isEmpty()) throw invalidSample();
        var projectedBlocks = projected.putArray("blocks");
        JsonNode config = null;
        for (JsonNode block : lessonBlocks) {
            ObjectNode projectedBlock = projectBlock(block, sample);
            if (projectedBlock.has("config")) {
                if (config != null) throw invalidSample();
                config = projectedBlock.get("config");
            }
            projectedBlocks.add(projectedBlock);
        }
        if (config == null) throw invalidSample();
        List<R19ParameterEvaluator.Output> initialOutputs = switch (sample) {
            case PARAMETER_EXPERIMENT -> R19ParameterEvaluator.evaluate(config, Map.of());
            case SPATIAL_INTERACTION -> {
                R19VisualConfigValidator.validateSpatial(config);
                yield List.of();
            }
            case RELATIONSHIP_STRUCTURE -> {
                R19VisualConfigValidator.validateRelationship(config);
                yield List.of();
            }
        };
        return Map.of("lesson", projected, "limits", read("limits.json"), "initialOutputs", initialOutputs);
    }

    private void requireCatalogEntry(JsonNode catalog, Sample sample) {
        JsonNode components = catalog.path("components");
        if (!components.isArray()) throw invalidSample();
        var matching = components.valueStream()
                .filter(entry -> sample.componentId.equals(entry.path("id").textValue()))
                .toList();
        if (matching.size() != 1) throw invalidSample();
        JsonNode entry = matching.getFirst();
        if (!hasVersion(entry, "version", 1) || !sample.exampleResource().equals(entry.path("example").textValue())
                || !entry.path("graded").isBoolean() || entry.path("graded").booleanValue()) throw invalidSample();
    }

    private ObjectNode projectBlock(JsonNode block, Sample sample) {
        JsonNode origins = block.path("origins");
        if (!origins.isArray() || origins.size() != 1 || !origins.get(0).isObject()
                || origins.get(0).size() != 1 || !"teaching-example".equals(origins.get(0).path("type").textValue())) {
            throw invalidSample();
        }
        String type = requiredText(block, "type");
        ObjectNode result = mapper.createObjectNode().put("id", requiredText(block, "id"))
                .put("title", requiredText(block, "title")).put("type", type);
        result.set("origins", origins);
        if ("markdown".equals(type)) return result.put("content", requiredText(block, "content"));
        if (!"activity".equals(type) || !sample.componentId.equals(block.path("componentId").textValue())
                || !hasVersion(block, "activityVersion", 1) || !hasVersion(block, "componentVersion", 1)
                || !block.path("config").isObject() || !block.path("completion").isObject()
                || block.path("completion").size() != 1 || !"confirm".equals(block.path("completion").path("mode").textValue())) {
            throw invalidSample();
        }
        result.put("componentId", sample.componentId).put("componentVersion", 1).put("activityVersion", 1)
                .put("objective", requiredText(block, "objective"))
                .put("instructions", requiredText(block, "instructions")).put("fallback", SAFE_FALLBACK);
        JsonNode config = block.get("config");
        if (sample == Sample.PARAMETER_EXPERIMENT) {
            var parameterConfig = mapper.createObjectNode();
            for (String field : List.of("controls", "constants", "iteration", "sampling", "outputs")) {
                if (config.has(field)) parameterConfig.set(field, config.get(field));
            }
            config = parameterConfig;
        }
        result.set("config", config);
        result.putObject("completion").put("mode", "confirm");
        return result;
    }

    private JsonNode read(String path) {
        try (var stream = new ClassPathResource(RESOURCE_DIRECTORY + path).getInputStream()) {
            byte[] data = stream.readNBytes(MAX_RESOURCE_BYTES + 1);
            if (data.length > MAX_RESOURCE_BYTES) throw invalidSample();
            JsonNode root = reader.readTree(data);
            if (root == null || !root.isObject() || !hasVersion(root, "schemaVersion", 2)) throw invalidSample();
            return root;
        } catch (IOException e) {
            throw new IllegalStateException("R19 预览样例无法读取", e);
        }
    }

    private static boolean hasVersion(JsonNode node, String field, int version) {
        JsonNode value = node.path(field);
        return value.isIntegralNumber() && value.canConvertToInt() && value.intValue() == version;
    }

    private static String requiredText(JsonNode node, String field) {
        String text = node.path(field).textValue();
        if (text == null || text.isBlank()) throw invalidSample();
        return text;
    }

    private static IllegalStateException invalidSample() {
        return new IllegalStateException("R19 预览样例不符合固定内容约束");
    }

    private enum Sample {
        PARAMETER_EXPERIMENT("parameter-experiment"),
        SPATIAL_INTERACTION("spatial-interaction"),
        RELATIONSHIP_STRUCTURE("relationship-structure");

        private final String componentId;

        Sample(String componentId) {
            this.componentId = componentId;
        }

        String exampleResource() {
            return "examples/" + componentId + ".json";
        }
    }
}
