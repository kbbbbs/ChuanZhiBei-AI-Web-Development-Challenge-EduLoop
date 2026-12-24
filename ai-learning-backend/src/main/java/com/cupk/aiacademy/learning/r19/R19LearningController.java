package com.cupk.aiacademy.learning.r19;

import com.cupk.aiacademy.common.Result;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/courses/{courseId}/r19")
public class R19LearningController {
    private final R19LearningService learning;

    public R19LearningController(R19LearningService learning) {
        this.learning = learning;
    }

    @PostMapping("/events")
    public ResponseEntity<Result> event(@PathVariable int courseId, @RequestBody JsonNode event) {
        return response(learning.record(courseId, event));
    }

    @GetMapping("/classes/{classId}/analytics")
    public ResponseEntity<Result> analytics(@PathVariable int courseId, @PathVariable int classId,
                                            @RequestParam(required = false) String periodId) {
        return response(learning.analytics(courseId, classId, periodId));
    }

    @GetMapping("/classes/{classId}/attempts")
    public ResponseEntity<Result> attempts(@PathVariable int courseId, @PathVariable int classId,
                                          @RequestParam(required = false) String periodId,
                                          @RequestParam(required = false) String lessonReleaseId,
                                          @RequestParam(required = false) String activityId,
                                          @RequestParam(required = false) Integer activityVersion,
                                          @RequestParam(required = false) Integer studentId,
                                          @RequestParam(required = false) Long before,
                                          @RequestParam(defaultValue = "20") int limit) {
        return response(learning.classAttempts(courseId, classId, periodId, lessonReleaseId, activityId,
                activityVersion, studentId, before, limit));
    }

    @GetMapping("/my-attempts")
    public ResponseEntity<Result> myAttempts(@PathVariable int courseId,
                                            @RequestParam(required = false) Integer classId,
                                            @RequestParam(required = false) String lessonReleaseId,
                                            @RequestParam(required = false) String activityId,
                                            @RequestParam(required = false) Integer activityVersion,
                                            @RequestParam(required = false) Long before,
                                            @RequestParam(defaultValue = "20") int limit) {
        return response(learning.myAttempts(courseId, classId, lessonReleaseId, activityId, activityVersion, before, limit));
    }

    @ExceptionHandler(R19LearningService.Failure.class)
    public ResponseEntity<Result> failure(R19LearningService.Failure failure) {
        return ResponseEntity.status(failure.status).cacheControl(CacheControl.noStore()).body(
                Result.error(String.valueOf(failure.status), failure.getMessage(), Map.of("errorCode", failure.code)));
    }

    @ExceptionHandler(R19ActivityRules.Rejected.class)
    public ResponseEntity<Result> invalid(R19ActivityRules.Rejected failure) {
        return failure(new R19LearningService.Failure(422, "INVALID_BINDING", failure.getMessage()));
    }

    private static ResponseEntity<Result> response(Object data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.success(data));
    }
}
