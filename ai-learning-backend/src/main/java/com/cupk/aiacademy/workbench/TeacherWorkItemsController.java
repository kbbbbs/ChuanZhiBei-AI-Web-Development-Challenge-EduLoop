package com.cupk.aiacademy.workbench;

import com.cupk.aiacademy.common.Result;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TeacherWorkItemsController {
    private final TeacherWorkItems items;

    public TeacherWorkItemsController(TeacherWorkItems items) {
        this.items = items;
    }

    @GetMapping("/api/teacher/work-items")
    public Result list(@RequestParam(required=false) Integer courseId,
                       @RequestParam(required=false) Integer classId,
                       @RequestParam(defaultValue="TODO") String bucket,
                       @RequestParam(required=false) String cursor,
                       @RequestParam(defaultValue="10") int size) {
        return Result.success(items.list(courseId, classId, bucket, cursor, size));
    }

    @ExceptionHandler(TeacherWorkItems.Invalid.class)
    public Result invalid(TeacherWorkItems.Invalid error) {
        return Result.error(error.code, error.getMessage());
    }
}
