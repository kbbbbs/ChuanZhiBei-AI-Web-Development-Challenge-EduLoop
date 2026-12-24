package com.cupk.aiacademy.learning.r19;

import com.cupk.aiacademy.common.Result;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;

@RestController
public class R19PublicationController {
    private final R19ReleaseWorkflow workflow;
    private final R19StudentLearning students;
    private final R19ClassPreview preview;

    public R19PublicationController(R19ReleaseWorkflow workflow, R19StudentLearning students, R19ClassPreview preview) {
        this.workflow = workflow;
        this.students = students;
        this.preview = preview;
    }

    @PutMapping("/api/preparations/{id}/save-draft")
    public Result saveDraft(@PathVariable long id, @RequestBody R19ReleaseWorkflow.SaveDraft request) {
        return Result.success(workflow.saveDraft(id, request));
    }

    @GetMapping("/api/preparations/{id}/r19/application")
    public Result application(@PathVariable long id) {
        return Result.success(workflow.application(id));
    }

    @PostMapping("/api/preparations/{id}/r19/apply-preview")
    public Result applyPreview(@PathVariable long id, @RequestBody R19ReleaseWorkflow.Options options) {
        return Result.success(workflow.previewApply(id, options));
    }

    @PostMapping("/api/preparations/{id}/r19/apply")
    public Result apply(@PathVariable long id, @RequestBody R19ReleaseWorkflow.Confirm request) {
        return Result.success(workflow.apply(id, request));
    }

    @PostMapping("/api/preparations/{id}/r19/withdraw")
    public Result withdraw(@PathVariable long id, @RequestParam(required = false) String releaseId) {
        return Result.success(workflow.withdraw(id, releaseId));
    }

    @GetMapping("/courses/{courseId}/r19/publications/classes/{classId}")
    public Result classVersions(@PathVariable int courseId, @PathVariable int classId) {
        return Result.success(workflow.classVersions(courseId, classId));
    }

    @GetMapping("/courses/{courseId}/r19/publications/classes/{classId}/preview")
    public ResponseEntity<Result> preview(@PathVariable int courseId, @PathVariable int classId,
                                          @RequestParam int pointerVersion, @RequestParam(required = false) Long projectId,
                                          @RequestParam(required = false) String versionKey) {
        return noStore(preview.read(courseId, classId, pointerVersion, projectId, versionKey));
    }

    @PostMapping("/courses/{courseId}/r19/publications/classes/{classId}/preview/answer")
    public ResponseEntity<Result> trialAnswer(@PathVariable int courseId, @PathVariable int classId,
                                              @RequestParam int pointerVersion, @RequestParam(required = false) Long projectId,
                                              @RequestParam(required = false) String versionKey,
                                              @RequestBody R19ClassPreview.Answer answer) {
        return noStore(preview.answer(courseId, classId, pointerVersion, projectId, versionKey, answer));
    }

    @PostMapping("/courses/{courseId}/r19/publications/classes/{classId}")
    public Result switchVersion(@PathVariable int courseId, @PathVariable int classId,
                                @RequestBody R19ReleaseWorkflow.SwitchVersion request) {
        return Result.success(workflow.switchVersion(courseId, classId, request));
    }

    @GetMapping("/courses/{courseId}/r19/publications")
    public Result publications(@PathVariable int courseId) {
        return Result.success(workflow.publication(courseId));
    }

    @PostMapping("/courses/{courseId}/r19/publications/preview")
    public Result publishPreview(@PathVariable int courseId, @RequestBody R19ReleaseWorkflow.PublishOptions request) {
        return Result.success(workflow.previewPublish(courseId, request));
    }

    @PostMapping("/courses/{courseId}/r19/publications")
    public Result publish(@PathVariable int courseId, @RequestBody R19ReleaseWorkflow.Confirm request) {
        return Result.success(workflow.publish(courseId, request, false));
    }

    @PostMapping("/courses/{courseId}/r19/publications/rollback")
    public Result rollback(@PathVariable int courseId, @RequestBody R19ReleaseWorkflow.Confirm request) {
        return Result.success(workflow.publish(courseId, request, true));
    }

    @GetMapping("/courses/{courseId}/r19/lessons/{lessonId}")
    public ResponseEntity<Result> detail(@PathVariable int courseId, @PathVariable int lessonId,
                                        @RequestParam(required = false) Integer classId) {
        return noStore(students.detail(courseId, lessonId, classId));
    }

    @GetMapping("/courses/{courseId}/r19/lessons/{lessonId}/sources/{refId}")
    public ResponseEntity<Result> source(@PathVariable int courseId, @PathVariable int lessonId, @PathVariable String refId,
                                        @RequestParam(required = false) Integer classId) {
        return noStore(students.source(courseId, lessonId, classId, refId));
    }

    @GetMapping("/courses/{courseId}/r19/lessons/{lessonId}/sources/{refId}/download")
    public ResponseEntity<Resource> download(@PathVariable int courseId, @PathVariable int lessonId, @PathVariable String refId,
                                             @RequestParam(required = false) Integer classId) {
        var result = students.download(courseId, lessonId, classId, refId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(result.mimeType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(result.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff").body(new FileSystemResource(result.path()));
    }

    private static ResponseEntity<Result> noStore(Object payload) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.success(payload));
    }
}
