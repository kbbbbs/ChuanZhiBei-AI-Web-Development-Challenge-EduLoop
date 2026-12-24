package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class R19StudentProjectionTest {
    private final ObjectMapper json = new ObjectMapper();
    private final R19Contract contract = new R19Contract(json);
    private final R19StudentProjection projection = new R19StudentProjection(contract, json);

    @Test
    void independentlyAppliesTheThreeRevocationRules() {
        var lesson = (ObjectNode) contract.read("examples/parameter-experiment.json");
        var blocks = lesson.putArray("blocks");
        blocks.add(markdown("citation", "独立讲解", "citation-only"));
        var experiment = ((ObjectNode) contract.read("examples/parameter-experiment.json").path("blocks").get(1)).deepCopy();
        experiment.put("id", "experiment").put("title", "受限实验标签").put("fallback", "受限替代说明");
        experiment.putArray("origins").add(origin("restricted-data", "runtime-data"));
        blocks.add(experiment);
        blocks.add(markdown("excerpt", "受限摘录标记", "embedded-content"));
        blocks.add(markdown("independent", "独立小结", null));

        var result = projection.project("release-1", lesson, reference -> null);
        var projected = result.lesson().path("blocks");
        assertEquals("独立讲解", projected.get(0).path("content").asText());
        assertTrue(projected.get(0).path("origins").isEmpty());
        assertTrue(result.disabledCitations().contains("citation"));
        assertEquals("unavailable", projected.get(1).path("type").asText());
        assertEquals("unavailable", projected.get(2).path("type").asText());
        assertEquals("独立小结", projected.get(3).path("content").asText());
        assertFalse(result.toString().contains("受限"));
        assertTrue(result.initialOutputs().isEmpty());
    }

    @Test
    void publicResponsesNeverContainStandardAnswersOrInternalDocumentIdentifiers() {
        var lesson = (ObjectNode) contract.read("examples/prediction-feedback.json");
        ((ObjectNode) lesson.path("blocks").get(1)).putArray("origins").add(origin("private-document", "citation-only"));
        var result = projection.project("release-1", lesson, reference -> "课程资料 · 第 1 页");
        var activity = result.lesson().path("blocks").get(1);
        assertFalse(activity.path("config").has("grading"));
        assertTrue(activity.path("config").path("options").isArray());
        assertTrue(activity.path("origins").get(0).has("refId"));
        assertFalse(result.toString().contains("private-document"));
        assertFalse(result.toString().contains("correctOptionId"));
    }

    private ObjectNode markdown(String id, String content, String dependency) {
        var block = json.createObjectNode().put("type", "markdown").put("id", id).put("title", id).put("content", content);
        var refs = block.putArray("origins");
        if (dependency != null) refs.add(origin("source-" + id, dependency));
        return block;
    }

    private ObjectNode origin(String documentId, String dependency) {
        var origin = json.createObjectNode().put("type", "reference").put("documentId", documentId)
                .put("documentVersion", "1").put("dependency", dependency);
        origin.putObject("locator").put("kind", "chunk").put("chunkId", "chunk-" + documentId);
        return origin;
    }
}
