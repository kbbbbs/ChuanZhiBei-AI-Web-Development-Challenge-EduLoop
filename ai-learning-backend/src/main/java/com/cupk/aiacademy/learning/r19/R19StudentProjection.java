package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

@Component
public class R19StudentProjection {
    private static final List<String> COMMON_ACTIVITY = List.of("id", "type", "title", "objective", "instructions",
            "componentId", "componentVersion", "activityVersion", "completion", "fallback");
    private final R19Contract contract;
    private final ObjectMapper json;

    public R19StudentProjection(R19Contract contract, ObjectMapper json) {
        this.contract = contract;
        this.json = json;
    }

    public Projection project(String releaseId, JsonNode canonical, Function<Reference, String> authorize) {
        if (canonical.path("schemaVersion").asInt() != 2) throw new IllegalArgumentException("课时版本暂不可用");
        var lesson = json.createObjectNode().put("schemaVersion", 2).put("lessonReleaseId", releaseId);
        lesson.set("lessonId", canonical.path("lessonId"));
        lesson.set("title", canonical.path("title"));
        var projected = lesson.putArray("blocks");
        var disabledCitations = new ArrayList<String>();
        var references = new LinkedHashMap<String, Reference>();
        var outputs = new LinkedHashMap<String, List<R19ParameterEvaluator.Output>>();
        for (var source : canonical.path("blocks")) {
            String id = source.path("id").textValue();
            var permitted = json.createArrayNode();
            var allowedReferences = new LinkedHashMap<String, Reference>();
            boolean hidden = false;
            boolean citationDisabled = false;
            for (var origin : source.path("origins")) {
                if ("teaching-example".equals(origin.path("type").textValue())) {
                    permitted.addObject().put("type", "teaching-example");
                    continue;
                }
                Reference ref = Reference.from(origin);
                String label = authorize.apply(ref);
                if (label == null) {
                    if ("citation-only".equals(ref.dependency())) citationDisabled = true;
                    else hidden = true;
                } else {
                    String refId = ref.id(releaseId);
                    var view = json.createObjectNode().put("type", "reference").put("refId", refId)
                            .put("label", label.substring(0, Math.min(240, label.length())));
                    if (!permitted.valueStream().anyMatch(view::equals)) permitted.add(view);
                    allowedReferences.put(refId, ref);
                }
            }
            if (hidden) {
                projected.add(unavailable(id));
                continue;
            }
            ObjectNode block = json.createObjectNode();
            if ("markdown".equals(source.path("type").textValue())) {
                copy(source, block, List.of("id", "type", "title", "content"));
            } else if ("activity".equals(source.path("type").textValue())) {
                try {
                    var component = contract.getComponentSpec(source.path("componentId").textValue(),
                            source.path("componentVersion").asInt()).component();
                    copy(source, block, COMMON_ACTIVITY);
                    var config = ((ObjectNode) source.path("config")).deepCopy();
                    config.remove("grading");
                    block.set("config", config);
                    if ("parameter-experiment".equals(component.id())) {
                        outputs.put(id, R19ParameterEvaluator.evaluate(config, Map.of()));
                    }
                } catch (IllegalArgumentException | ClassCastException invalid) {
                    projected.add(unavailable(id));
                    continue;
                }
            } else {
                projected.add(unavailable(id));
                continue;
            }
            if (citationDisabled) disabledCitations.add(id);
            block.set("origins", permitted);
            projected.add(block);
            references.putAll(allowedReferences);
        }
        contract.validateStudentLesson(lesson);
        // Reference resolver state contains server-only identifiers and isn't part of the response DTO.
        return new Projection(lesson, List.copyOf(disabledCitations), Map.copyOf(outputs), Map.copyOf(references));
    }

    public List<Reference> requiredSources(JsonNode canonical) {
        return canonical.path("blocks").valueStream().flatMap(block -> block.path("origins").valueStream())
                .filter(origin -> "reference".equals(origin.path("type").textValue()))
                .map(Reference::from).filter(ref -> !"citation-only".equals(ref.dependency())).distinct().toList();
    }

    private ObjectNode unavailable(String id) {
        return json.createObjectNode().put("type", "unavailable").put("id", id)
                .put("title", "本段暂不可用").put("message", "请继续阅读本课时的其他内容。");
    }

    private static void copy(JsonNode from, ObjectNode to, List<String> fields) {
        for (String field : fields) to.set(field, from.path(field));
    }

    public record Projection(ObjectNode lesson, List<String> disabledCitations,
                             Map<String, List<R19ParameterEvaluator.Output>> initialOutputs,
                             @com.fasterxml.jackson.annotation.JsonIgnore Map<String, Reference> resolvedReferences) {
        @Override public String toString() {
            return "Projection[lesson=" + lesson + ", disabledCitations=" + disabledCitations + ", initialOutputs=" + initialOutputs + "]";
        }
    }

    public record Reference(String documentId, int version, String chunkId, Integer page, String dependency) {
        static Reference from(JsonNode source) {
            var locator = source.path("locator");
            return new Reference(source.path("documentId").textValue(), source.path("documentVersion").asInt(),
                    locator.path("chunkId").textValue(), locator.has("page") ? locator.path("page").asInt() : null,
                    source.path("dependency").textValue());
        }

        String id(String releaseId) {
            String key = String.join("|", releaseId, documentId, String.valueOf(version), Objects.toString(chunkId, ""),
                    Objects.toString(page, ""), dependency);
            return "ref-" + UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
        }
    }
}
