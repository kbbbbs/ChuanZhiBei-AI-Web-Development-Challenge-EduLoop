package com.cupk.aiacademy.assessment;

import com.cupk.aiacademy.common.Result;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/assessment-drafts")
public class AssessmentDraftController {
    private final AssessmentDraftService drafts;

    public AssessmentDraftController(AssessmentDraftService drafts) {
        this.drafts = drafts;
    }

    @GetMapping
    public Result list(@RequestParam(required=false) String kind, @RequestParam(required=false) Integer courseId,
                       @RequestParam(required=false) Integer classId,
                       @RequestParam(defaultValue="false") boolean includeUnassigned) {
        return Result.success(drafts.list(kind,courseId,classId,includeUnassigned));
    }

    @PostMapping
    public Result create(@RequestBody JsonNode body) {
        return Result.success(drafts.create(body));
    }

    @GetMapping("/{id}")
    public Result get(@PathVariable long id) {
        return Result.success(drafts.get(id));
    }

    @PutMapping("/{id}")
    public Result update(@PathVariable long id, @RequestBody JsonNode body) {
        return Result.success(drafts.update(id,body));
    }

    @PostMapping("/{id}/discard")
    public Result discard(@PathVariable long id, @RequestBody JsonNode body) {
        return Result.success(drafts.discard(id,body));
    }

    @ExceptionHandler(AssessmentDraftService.DraftException.class)
    public Result reject(AssessmentDraftService.DraftException exception) {
        return Result.error(exception.code,exception.getMessage(),exception.details);
    }
}
