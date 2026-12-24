package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class R19DraftEditorTest {
    private final ObjectMapper json = new ObjectMapper();
    private final R19Contract contract = new R19Contract(json);
    private final R19DraftEditor editor = new R19DraftEditor(contract, json);

    @Test
    void editingAndRestoringOneActivityKeepsTeacherConclusionAndStableIdentity() {
        var original = draft();
        var confirmed = editor.review(original);
        ObjectNode config = (ObjectNode) original.sections().getFirst().activities().getFirst().block().path("config").deepCopy();
        ((ObjectNode) config.path("controls").get(0)).put("initial", -2);
        var changed = editor.edit(confirmed, List.of(
                new R19DraftEditor.Operation("edit-section", "conclusion", null, null, null, "教师修改后的结论", null),
                new R19DraftEditor.Operation("edit-activity", "experiment", null, null, null, null,
                        json.createObjectNode().set("config", config))));
        var activity = changed.sections().getFirst().activities().getFirst();
        assertEquals("experiment", activity.id());
        assertEquals(2, activity.block().path("activityVersion").asInt());
        assertEquals(1, R19ParameterEvaluator.evaluate(activity.block().path("config"), Map.of()).getFirst().values().get(1));
        assertFalse(editor.isReviewed(changed));
        assertTrue(changed.editorial().protectedEdits());

        var restored = editor.restore(changed, original, "experiment", null, null);
        assertEquals("教师修改后的结论", restored.sections().getLast().markdown());
        assertEquals(3, restored.sections().getFirst().activities().getFirst().block().path("activityVersion").asInt());
        assertFalse(editor.isReviewed(restored));
    }

    @Test
    void movingAndDeletingAnActivityKeepsIdentityAndRequiresValidRestoreAnchor() {
        var original = draft();
        var moved = editor.edit(original, List.of(
                new R19DraftEditor.Operation("move-activity", "experiment", "conclusion", null, null, null, null)));
        assertTrue(moved.sections().getFirst().activities().isEmpty());
        assertEquals("experiment", moved.sections().getLast().activities().getFirst().id());
        var removed = editor.edit(moved, List.of(
                new R19DraftEditor.Operation("delete-section", "introduction", null, null, null, null, null),
                new R19DraftEditor.Operation("delete-activity", "experiment", null, null, null, null, null)));
        assertTrue(removed.editorial().activityVersions().containsKey("experiment"));
        assertThrows(IllegalArgumentException.class, () -> editor.restore(removed, original, "experiment", null, null));
        var restored = editor.restore(removed, original, "experiment", "conclusion", null);
        assertEquals("experiment", restored.sections().getFirst().activities().getFirst().id());
    }

    @Test
    void sectionRewriteDoesNotReplaceNeighborAndWholeLessonRestoreCreatesFreshReview() {
        var original = editor.review(draft());
        var proposed = new R19Generation.Draft("lesson-1", "学习率", List.of(
                new R19Generation.Section("model-generated-new-identity", "新讲解", "更换例子", List.of(), List.of())));
        var changed = editor.rewriteSections(original, proposed, "introduction");
        assertEquals("introduction", changed.sections().getFirst().id());
        assertEquals("更换例子", changed.sections().getFirst().markdown());
        assertEquals(original.sections().getLast(), changed.sections().getLast());
        assertTrue(changed.editorial().confirmed().contains("conclusion"));
        assertFalse(editor.isReviewed(changed));
        var restored = editor.restore(changed, original, null, null, null);
        assertEquals(2, restored.sections().getFirst().activities().getFirst().block().path("activityVersion").asInt());
        assertTrue(restored.editorial().confirmed().isEmpty());
    }

    private R19Generation.Draft draft() {
        var block = (ObjectNode) contract.read("examples/parameter-experiment.json").path("blocks").get(1);
        block.put("id", "experiment");
        var slot = new R19Generation.Activity("experiment", block.path("title").asText(), "parameter-experiment",
                block.path("objective").asText(), "观察变化", block.path("origins").valueStream().toList(), "GENERATED",
                block, List.of(), 0, 0);
        return new R19Generation.Draft("lesson-1", "学习率", List.of(
                new R19Generation.Section("introduction", "讲解", "复现两步梯度下降", List.of(), List.of(slot)),
                new R19Generation.Section("conclusion", "结论", "原结论", List.of(), List.of())));
    }
}
