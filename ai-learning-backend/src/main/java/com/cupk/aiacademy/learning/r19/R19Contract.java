package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.PathType;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion.VersionFlag;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

@Component
public class R19Contract {
    private static final String DIRECTORY = "learning-content/r19/";
    private static final String SCHEMA_ID = "https://schemas.eduloop.invalid/interactive/v2/";
    private static final int MAX_RESPONSE_BYTES = 250_000;
    private final ObjectMapper mapper;
    private final ObjectReader reader;
    private final JsonSchema lessonSchema;
    private final JsonSchema studentLessonSchema;
    private final JsonSchema learningEventSchema;
    private final List<ComponentEntry> components;
    private final Map<String, ComponentSpec> specs;
    private final JsonNode limits;

    public R19Contract(ObjectMapper mapper) {
        this.mapper = mapper;
        var json = mapper.copy();
        json.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
                .maxNestingDepth(80).maxNumberLength(64).maxStringLength(100_000).build());
        this.reader = json.reader().with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        var factory = JsonSchemaFactory.getInstance(VersionFlag.V202012,
                builder -> builder.schemaMappers(mappers -> mappers.mapPrefix(SCHEMA_ID, "classpath:" + DIRECTORY)));
        lessonSchema = factory.getSchema(SchemaLocation.of(SCHEMA_ID + "lesson.schema.json"),
                SchemaValidatorsConfig.builder().pathType(PathType.JSON_POINTER).build());
        studentLessonSchema = factory.getSchema(SchemaLocation.of(SCHEMA_ID + "student-lesson.schema.json"),
                SchemaValidatorsConfig.builder().pathType(PathType.JSON_POINTER).build());
        learningEventSchema = factory.getSchema(SchemaLocation.of(SCHEMA_ID + "learning-event.schema.json"));
        limits = read("limits.json");
        var registered = new LinkedHashMap<String, ComponentSpec>();
        for (var entry : read("catalog.json").required("components")) {
            var component = mapper.convertValue(entry, ComponentEntry.class);
            var example = read(component.example()).path("blocks").valueStream()
                    .filter(block -> component.id().equals(block.path("componentId").textValue()))
                    .findFirst().orElseThrow().path("config");
            var spec = new ComponentSpec(component, read(component.configSchema()), example, limits);
            if (registered.put(component.id(), spec) != null) throw new IllegalStateException("R19 组件 ID 重复");
        }
        components = registered.values().stream().map(ComponentSpec::component).toList();
        specs = Map.copyOf(registered);
    }

    public List<ComponentEntry> findComponents() {
        return components;
    }

    public JsonNode limits() { return limits.deepCopy(); }

    public boolean validLearningEvent(JsonNode event) {
        return event != null && event.toString().length() <= 8192 && learningEventSchema.validate(event).isEmpty();
    }

    public void validateStudentLesson(JsonNode lesson) {
        if (!studentLessonSchema.validate(lesson).isEmpty()) {
            throw invalid("INVALID_STRUCTURE", "", "课时的公开内容暂不可用");
        }
    }

    public ComponentSpec getComponentSpec(String id, int version) {
        var spec = specs.get(id == null ? "" : id);
        if (spec == null) throw invalid("UNSUPPORTED_COMPONENT", "/componentId", "未登记的互动组件");
        if (spec.component().version() != version) {
            throw invalid("UNSUPPORTED_VERSION", "/componentVersion", "未登记的互动组件版本");
        }
        return new ComponentSpec(spec.component(), spec.schema().deepCopy(), spec.exampleConfig().deepCopy(), limits());
    }

    public JsonNode parseModelJson(String text) {
        if (text == null || text.length() > MAX_RESPONSE_BYTES
                || text.getBytes(StandardCharsets.UTF_8).length > MAX_RESPONSE_BYTES) {
            throw invalid("DATA_LIMIT", "", "模型输出超过内容上限");
        }
        try {
            return reader.readTree(text);
        } catch (IOException error) {
            throw invalid("INVALID_STRUCTURE", "", "模型输出必须是合法 JSON");
        }
    }

    public void validateLesson(JsonNode lesson) {
        if (!lesson.path("schemaVersion").isIntegralNumber() || lesson.path("schemaVersion").asInt() != 2) {
            throw invalid("UNSUPPORTED_VERSION", "/schemaVersion", "未登记的课时内容版本");
        }
        forEachActivity(lesson, this::validateActivityEnvelope);
        requireStructure(lesson, "");
        uniqueIds(lesson.path("blocks"), "/blocks");
        forEachActivity(lesson, this::validateConfig);
    }

    private static void forEachActivity(JsonNode lesson, Consumer<JsonNode> validate) {
        JsonNode blocks = lesson.path("blocks");
        for (int index = 0; blocks.isArray() && index < blocks.size(); index++) {
            var block = blocks.get(index);
            if (!"activity".equals(block.path("type").textValue())) continue;
            String prefix = "/blocks/" + index;
            try {
                validate.accept(block);
            } catch (ContractException ex) {
                throw new ContractException(ex.errors().stream()
                        .map(error -> new ValidationError(error.code(), prefix + error.path(), error.message()))
                        .toList());
            }
        }
    }

    public void validateActivity(JsonNode activity) {
        validateActivityEnvelope(activity);
        var lesson = mapper.createObjectNode().put("schemaVersion", 2).put("lessonId", "validation").put("title", "校验");
        lesson.putArray("blocks").add(activity);
        requireStructure(lesson, "/blocks/0");
        validateConfig(activity);
    }

    private void validateActivityEnvelope(JsonNode activity) {
        if (!"activity".equals(activity.path("type").textValue())) {
            throw invalid("INVALID_STRUCTURE", "/type", "目标必须是互动活动");
        }
        getComponentSpec(activity.path("componentId").textValue(), activity.path("componentVersion").intValue());
        var config = activity.path("config").toString();
        int maxConfigBytes = limits.path("content").path("maxActivityConfigUtf8Bytes").intValue();
        if (config.length() > maxConfigBytes || config.getBytes(StandardCharsets.UTF_8).length > maxConfigBytes) {
            throw invalid("DATA_LIMIT", "/config", "互动配置超过体积上限");
        }
    }

    private void requireStructure(JsonNode lesson, String prefix) {
        var messages = lessonSchema.validate(lesson);
        if (messages.isEmpty()) return;
        List<ValidationError> errors = messages.stream()
                .map(error -> {
                    var path = error.getInstanceLocation().toString();
                    if (path.startsWith(prefix)) path = path.substring(prefix.length());
                    // Keep model-controlled values and field names out of the diagnostic message.
                    return new ValidationError("INVALID_STRUCTURE", path, "内容与已登记的结构规范不符");
                })
                .distinct().sorted(Comparator.comparing(ValidationError::path)).limit(20).toList();
        throw new ContractException(errors);
    }

    private void validateConfig(JsonNode activity) {
        JsonNode config = activity.path("config");
        String id = activity.path("componentId").textValue();
        try {
            switch (id) {
                case "parameter-experiment" -> validateParameter(config);
                case "spatial-interaction" -> R19VisualConfigValidator.validateSpatial(config);
                case "relationship-structure" -> R19VisualConfigValidator.validateRelationship(config);
                case "condition-comparison" -> validateComparison(config);
                case "step-sequence" -> uniqueIds(config.path("steps"), "/config/steps");
                case "sort-match" -> validateSort(config);
                case "prediction-feedback" -> validatePrediction(config);
                default -> throw invalid("UNSUPPORTED_COMPONENT", "/componentId", "未登记的互动组件");
            }
            var targets = activity.path("completion").path("targetIds");
            if (targets.isArray() && !R19ActivityRules.subjects(activity).containsAll(targets.valueStream().map(JsonNode::asText).toList())) {
                throw invalid("INVALID_BINDING", "/completion/targetIds", "完成条件须引用可操作的组件对象");
            }
        } catch (ContractException ex) {
            throw ex;
        } catch (IllegalArgumentException ex) {
            throw invalid("INVALID_BINDING", "/config", "互动配置中的对象、范围或引用无效");
        }
    }

    private static void validateParameter(JsonNode config) {
        try {
            R19ParameterEvaluator.evaluate(config, Map.of());
            for (JsonNode control : config.path("controls")) {
                double min = control.path("min").doubleValue();
                double max = control.path("max").doubleValue();
                double step = control.path("step").doubleValue();
                double last = Math.min(max, min + Math.floor((max - min) / step + 1e-10) * step);
                String name = control.path("id").textValue();
                R19ParameterEvaluator.evaluate(config, Map.of(name, min));
                R19ParameterEvaluator.evaluate(config, Map.of(name, last));
            }
        } catch (R19ParameterEvaluator.EvaluationException ex) {
            throw invalid(ex.code(), "/config" + ex.path(), "参数或公式无法在规定范围内运行");
        }
    }

    private static void validateComparison(JsonNode config) {
        var metrics = uniqueIds(config.path("metrics"), "/config/metrics");
        uniqueIds(config.path("cases"), "/config/cases");
        for (JsonNode condition : config.path("cases")) {
            if (!fields(condition.path("values")).equals(metrics)) {
                throw invalid("INVALID_BINDING", "/config/cases", "每种条件须为全部指标提供对应值");
            }
        }
    }

    private static void validateSort(JsonNode config) {
        var items = uniqueIds(config.path("items"), "/config/items");
        String mode = config.path("mode").textValue();
        var grading = config.path("grading");
        if (mode.equals("order")) {
            var order = grading.path("correctOrder");
            var ids = order.valueStream().map(JsonNode::textValue).toList();
            if (ids.size() != items.size() || !new HashSet<>(ids).equals(items)) {
                throw invalid("INVALID_BINDING", "/config/grading/correctOrder", "标准顺序须包含每个对象一次");
            }
            return;
        }
        var targets = uniqueIds(config.path("targets"), "/config/targets");
        var answers = grading.path("correctTargets");
        var used = new HashSet<>(answers.valueStream().map(JsonNode::textValue).toList());
        if (!fields(answers).equals(items) || !targets.containsAll(used) || mode.equals("match") && used.size() != items.size()) {
            throw invalid("INVALID_BINDING", "/config/grading/correctTargets", "标准答案须覆盖全部对象并指向有效目标");
        }
    }

    private static void validatePrediction(JsonNode config) {
        var options = uniqueIds(config.path("options"), "/config/options");
        var grading = config.path("grading");
        if (!options.contains(grading.path("correctOptionId").textValue())) {
            throw invalid("INVALID_BINDING", "/config/grading/correctOptionId", "正确选项不在题目中");
        }
        if (!fields(grading.path("feedbackByOption")).equals(options)) {
            throw invalid("INVALID_BINDING", "/config/grading/feedbackByOption", "每个选项须有对应反馈");
        }
    }

    private static Set<String> uniqueIds(JsonNode items, String path) {
        var ids = new HashSet<String>();
        for (JsonNode item : items) {
            if (!ids.add(item.path("id").textValue())) throw invalid("INVALID_BINDING", path, "标识必须唯一");
        }
        return ids;
    }

    private static Set<String> fields(JsonNode object) {
        var names = new HashSet<String>();
        object.fieldNames().forEachRemaining(names::add);
        return names;
    }

    JsonNode read(String resource) {
        try (var stream = new ClassPathResource(DIRECTORY + resource).getInputStream()) {
            return reader.readTree(stream);
        } catch (IOException ex) {
            throw new IllegalStateException("R19 契约文件无法加载", ex);
        }
    }

    private static ContractException invalid(String code, String path, String message) {
        return new ContractException(List.of(new ValidationError(code, path, message)));
    }

    public record ComponentEntry(String id, int version, String title, String configSchema, String example,
                                 String participationTrigger, String completionMode, boolean graded) {}

    public record ComponentSpec(ComponentEntry component, JsonNode schema, JsonNode exampleConfig, JsonNode limits) {}

    public record ValidationError(String code, String path, String message) {}

    public static final class ContractException extends IllegalArgumentException {
        private final List<ValidationError> errors;

        ContractException(List<ValidationError> errors) {
            super(errors.getFirst().message());
            this.errors = List.copyOf(errors);
        }

        public List<ValidationError> errors() { return errors; }
    }
}
