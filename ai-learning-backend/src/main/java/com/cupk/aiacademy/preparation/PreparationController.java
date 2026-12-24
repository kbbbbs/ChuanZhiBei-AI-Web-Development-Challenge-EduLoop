package com.cupk.aiacademy.preparation;

import com.cupk.aiacademy.common.Result;
import com.cupk.aiacademy.learning.r19.R19Contract;
import com.cupk.aiacademy.learning.r19.R19DraftEditor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/preparations")
public class PreparationController {
    private final PreparationService preparationService;

    public PreparationController(PreparationService preparationService) {
        this.preparationService = preparationService;
    }

    @PostMapping
    public Result create(@Valid @RequestBody PreparationModels.Config config) {
        return Result.success(preparationService.create(config));
    }

    @GetMapping
    public Result list(@RequestParam(required = false) Integer courseId) {
        return Result.success(preparationService.list(courseId));
    }

    @GetMapping("/{id}")
    public Result get(@PathVariable Long id) {
        return Result.success(preparationService.get(id));
    }

    @PutMapping("/{id}/config")
    public Result updateConfig(@PathVariable Long id, @Valid @RequestBody PreparationModels.Config config) {
        return Result.success(preparationService.updateConfig(id, config));
    }

    @PostMapping(value = "/{id}/sources", consumes = "multipart/form-data")
    public Result uploadSources(@PathVariable Long id,
                                @RequestPart(value = "files", required = false) List<MultipartFile> files,
                                @RequestParam(value = "file", required = false) MultipartFile file) {
        if (files == null) files = new java.util.ArrayList<>();
        if (file != null && !file.isEmpty()) files.add(file);
        return Result.success(preparationService.uploadSources(id, files));
    }

    @PostMapping("/{id}/generate-outline")
    public Result generateOutline(@PathVariable Long id) {
        return Result.success(preparationService.startOutline(id), "章节骨架生成任务已启动");
    }

    @PutMapping("/{id}/outline")
    public Result saveOutline(@PathVariable Long id, @RequestBody PreparationModels.Outline outline) {
        return Result.success(preparationService.saveOutline(id, outline));
    }

    @PostMapping("/{id}/generate-lessons")
    public Result generateLessons(@PathVariable Long id, @RequestParam(defaultValue = "all") String mode) {
        return Result.success(preparationService.startLessons(id, mode), "课时内容生成任务已启动");
    }

    @PostMapping("/{id}/lessons/{lessonKey}/regenerate")
    public Result regenerateLesson(@PathVariable Long id, @PathVariable String lessonKey) {
        return Result.success(preparationService.regenerateLesson(id, lessonKey), "课时重写任务已启动");
    }

    @GetMapping("/{id}/r19/drafts/{lessonKey}")
    public Result getInteractiveDraft(@PathVariable Long id, @PathVariable String lessonKey) {
        return Result.success(preparationService.getInteractiveDraft(id, lessonKey));
    }

    public record RetryActivity(@Positive int expectedRevision) {}
    public record DraftEdit(@Positive int expectedRevision, List<R19DraftEditor.Operation> operations) {}

    @PatchMapping("/{id}/r19/drafts/{lessonKey}")
    public Result editDraft(@PathVariable Long id, @PathVariable String lessonKey, @Valid @RequestBody DraftEdit request) {
        return Result.success(preparationService.editInteractiveDraft(id, lessonKey, request.expectedRevision(), request.operations()));
    }

    @PostMapping("/{id}/r19/drafts/{lessonKey}/review")
    public Result reviewDraft(@PathVariable Long id, @PathVariable String lessonKey, @Valid @RequestBody RetryActivity request) {
        return Result.success(preparationService.reviewInteractiveDraft(id, lessonKey, request.expectedRevision()));
    }

    @GetMapping("/{id}/r19/drafts/{lessonKey}/history")
    public Result draftHistory(@PathVariable Long id, @PathVariable String lessonKey) {
        return Result.success(preparationService.interactiveHistory(id, lessonKey));
    }

    @GetMapping("/{id}/r19/components/{componentId}")
    public Result interactiveComponent(@PathVariable Long id, @PathVariable String componentId) {
        return Result.success(preparationService.interactiveComponent(id, componentId));
    }

    @PostMapping("/{id}/r19/drafts/{lessonKey}/restore")
    public Result restoreDraft(@PathVariable Long id, @PathVariable String lessonKey,
                               @RequestBody PreparationService.InteractiveRestore request) {
        return Result.success(preparationService.previewInteractiveRestore(id, lessonKey, request));
    }

    @PostMapping("/{id}/r19/regenerate")
    public Result regenerateInteractive(@PathVariable Long id, @RequestBody PreparationService.InteractiveRewrite request) {
        return Result.success(preparationService.previewInteractiveRewrite(id, request));
    }

    @GetMapping("/{id}/r19/changes/{token}")
    public Result interactiveChange(@PathVariable Long id, @PathVariable String token) {
        return Result.success(preparationService.interactiveChange(id, token));
    }

    @PostMapping("/{id}/r19/changes/{token}/apply")
    public Result applyInteractiveChange(@PathVariable Long id, @PathVariable String token) {
        return Result.success(preparationService.applyInteractiveChange(id, token));
    }

    @ExceptionHandler(R19DraftStore.RevisionConflict.class)
    public ResponseEntity<Result> revisionConflict(R19DraftStore.RevisionConflict conflict) {
        var latest = new java.util.LinkedHashMap<String, Object>();
        latest.put("lessonKey", conflict.lessonKey());
        latest.put("currentRevision", conflict.currentRevision());
        latest.put("errors", List.of(new R19Contract.ValidationError("VERSION_CONFLICT", "", conflict.getMessage())));
        return ResponseEntity.status(409).body(Result.error("409", conflict.getMessage(), latest));
    }

    @ExceptionHandler(R19Contract.ContractException.class)
    public ResponseEntity<Result> invalidContract(R19Contract.ContractException failure) {
        return ResponseEntity.unprocessableEntity().body(Result.error("422", failure.getMessage(), Map.of("errors", failure.errors())));
    }

    @ExceptionHandler(R19DraftEditor.EditException.class)
    public ResponseEntity<Result> invalidEdit(R19DraftEditor.EditException failure) {
        return ResponseEntity.unprocessableEntity().body(Result.error("422", failure.getMessage(),
                Map.of("errors", List.of(new R19Contract.ValidationError("INVALID_STRUCTURE", "", failure.getMessage())))));
    }

    @PostMapping("/{id}/r19/drafts/{lessonKey}/activities/{activityId}/retry")
    public Result retryActivity(@PathVariable Long id, @PathVariable String lessonKey, @PathVariable String activityId,
                                @Valid @RequestBody RetryActivity request) {
        return Result.success(preparationService.retryInteractiveActivity(id, lessonKey, activityId, request.expectedRevision()),
                "互动活动重试已启动");
    }

    @PutMapping("/{id}/lessons")
    public Result saveLessons(@PathVariable Long id, @RequestBody List<PreparationModels.LessonDraft> lessons) {
        return Result.success(preparationService.saveLessons(id, lessons));
    }

    @PostMapping("/{id}/generate-questions")
    public Result generateQuestions(@PathVariable Long id, @RequestParam(defaultValue = "all") String mode) {
        return Result.success(preparationService.startQuestions(id, mode), "题目生成任务已启动");
    }

    @PostMapping("/{id}/questions/{chapterKey}/regenerate")
    public Result regenerateQuestions(@PathVariable Long id, @PathVariable String chapterKey) {
        return Result.success(preparationService.regenerateQuestions(id, chapterKey), "章节题目重写任务已启动");
    }

    @PostMapping("/{id}/generate-all")
    public Result generateAll(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean restart) {
        return Result.success(preparationService.startAll(id, restart), "完整草稿生成任务已启动");
    }

    @PostMapping("/{id}/ready")
    public Result markReady(@PathVariable Long id) {
        return Result.success(preparationService.markReady(id), "备课内容已检查，可以发布");
    }

    @PutMapping("/{id}/questions")
    public Result saveQuestions(@PathVariable Long id,
                                @RequestBody List<PreparationModels.ChapterQuestions> questions) {
        return Result.success(preparationService.saveQuestions(id, questions));
    }

    @PostMapping("/{id}/publish")
    public Result publish(@PathVariable Long id) {
        return Result.success(preparationService.publish(id), "课程草稿发布成功");
    }
}
