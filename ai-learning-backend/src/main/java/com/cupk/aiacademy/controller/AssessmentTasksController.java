package com.cupk.aiacademy.controller;

import com.cupk.aiacademy.common.Result;
import com.cupk.aiacademy.service.AssessmentGradingTasks;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AssessmentTasksController {
    private final AssessmentGradingTasks tasks;

    public AssessmentTasksController(AssessmentGradingTasks tasks) {
        this.tasks = tasks;
    }

    @GetMapping("/api/assessment-tasks/grading")
    public Result grading(@RequestParam(required = false) Integer courseId,
                          @RequestParam(required = false) Integer classId) {
        return Result.success(tasks.list(courseId, classId));
    }
}
