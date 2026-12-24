package com.cupk.aiacademy.rag;

import com.cupk.aiacademy.common.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CourseLibraryOverviewController {
    private final CourseLibraryOverviewService overview;

    public CourseLibraryOverviewController(CourseLibraryOverviewService overview) {
        this.overview = overview;
    }

    @GetMapping("/api/teacher/course-libraries")
    public Result list(@RequestParam(name = "keyword", defaultValue = "") String keyword,
                       @RequestParam(name = "page", defaultValue = "1") int page,
                       @RequestParam(name = "size", defaultValue = "12") int size) {
        return Result.success(overview.list(keyword, page, size));
    }
}
