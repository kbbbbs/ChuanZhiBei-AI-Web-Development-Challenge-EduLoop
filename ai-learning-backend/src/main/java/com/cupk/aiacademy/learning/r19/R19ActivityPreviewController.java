package com.cupk.aiacademy.learning.r19;

import com.cupk.aiacademy.common.Result;
import com.cupk.aiacademy.preparation.PreparationService;
import com.cupk.aiacademy.rag.RagAccessException;
import com.cupk.aiacademy.service.PermissionService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class R19ActivityPreviewController {
    private final PermissionService permissions;
    private final PreparationService preparations;
    private final R19StudentProjection projection;
    private final R19Contract contract;
    private final R19ActivityRules rules;

    public R19ActivityPreviewController(PermissionService permissions, PreparationService preparations,
                                        R19StudentProjection projection, R19Contract contract, R19ActivityRules rules) {
        this.permissions = permissions;
        this.preparations = preparations;
        this.projection = projection;
        this.contract = contract;
        this.rules = rules;
    }

    @GetMapping("/learning-content/r19/preview/{sample}")
    public Result sample(@PathVariable String sample) {
        var view = projection.project("preview-" + sample, example(sample), reference -> null);
        return Result.success(Map.of("lesson", view.lesson(), "limits", contract.limits(), "initialOutputs", List.of()));
    }

    @PostMapping("/learning-content/r19/preview/{sample}/answer")
    public ResponseEntity<Result> sampleAnswer(@PathVariable String sample, @RequestBody Answer request) {
        var activity = example(sample).path("blocks").valueStream().filter(block -> matches(block, request.activityId()))
                .findFirst().orElseThrow(() -> new RagAccessException("404", "样例活动不存在"));
        return feedback(activity, request);
    }

    @PostMapping("/api/preparations/{id}/r19/drafts/{lessonKey}/preview/answer")
    public ResponseEntity<Result> draftAnswer(@PathVariable Long id, @PathVariable String lessonKey, @RequestBody Answer request) {
        var current = preparations.getInteractiveDraft(id, lessonKey).snapshot();
        if (current == null || current.revision() != request.revision()) throw new RagAccessException("409", "草稿已更新，请重新试用");
        var activity = current.draft().sections().stream().flatMap(section -> section.activities().stream())
                .filter(slot -> "GENERATED".equals(slot.status()) && slot.block() != null && matches(slot.block(), request.activityId()))
                .map(R19Generation.Activity::block).findFirst().orElseThrow(() -> new RagAccessException("404", "草稿活动不存在"));
        return feedback(activity, request);
    }

    private JsonNode example(String sample) {
        permissions.requireTeacherOrAdmin();
        var entry = contract.findComponents().stream().filter(candidate -> candidate.id().equals(sample))
                .findFirst().orElseThrow(() -> new RagAccessException("404", "样例活动不存在"));
        return contract.read(entry.example());
    }

    private static boolean matches(JsonNode block, String id) {
        return "activity".equals(block.path("type").asText()) && block.path("id").asText().equals(id);
    }

    private ResponseEntity<Result> feedback(JsonNode activity, Answer request) {
        if (request.answer() == null || request.answer().toString().length() > 8192) throw new R19ActivityRules.Rejected("试用答案格式无效");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.success(rules.grade(activity, request.answer())));
    }

    @ExceptionHandler(R19ActivityRules.Rejected.class)
    public ResponseEntity<Result> invalid(R19ActivityRules.Rejected failure) {
        return ResponseEntity.unprocessableEntity().body(Result.error("422", failure.getMessage()));
    }

    public record Answer(String activityId, int revision, JsonNode answer) {}
}
