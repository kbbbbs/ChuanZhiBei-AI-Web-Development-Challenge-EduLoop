package com.cupk.aiacademy.assessment;

import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.common.ForbiddenException;
import com.cupk.aiacademy.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/assessment-drafts")
public class AssessmentPublishController {
    private final AssessmentPublishService publications;

    public record PreviewRequest(Long expectedRevision) {}

    @PostMapping("/{id}/preview")
    public Result preview(@PathVariable long id, @RequestBody PreviewRequest request) {
        return Result.success(publications.preview(id,request.expectedRevision()));
    }

    @PostMapping("/{id}/publish")
    public Result publish(@PathVariable long id, @RequestBody AssessmentPublishService.Publication request) {
        return Result.success(publications.publish(id,request));
    }

    @ExceptionHandler(AssessmentPublishService.Rejected.class)
    Result rejected(AssessmentPublishService.Rejected error) {
        return Result.error(error.code,error.getMessage(),error.data);
    }

    @ExceptionHandler(ForbiddenException.class)
    Result forbidden(ForbiddenException error) {
        return Result.error("403",error.getMessage());
    }

    @ExceptionHandler(BusinessException.class)
    Result invalid(BusinessException error) {
        return Result.error("400",error.getMessage());
    }
}
