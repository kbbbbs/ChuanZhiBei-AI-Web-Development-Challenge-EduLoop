package com.cupk.aiacademy.rag.graph;

import com.cupk.aiacademy.common.Result;

import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Objects;

@RestController
@RequestMapping("/api/courses/{courseId}/knowledge-graph")
public class CourseKnowledgeGraphController {
    private final CourseKnowledgeGraphService graphs;

    public CourseKnowledgeGraphController(CourseKnowledgeGraphService graphs) {
        this.graphs = graphs;
    }

    @GetMapping
    public Result read(@PathVariable int courseId) {
        return Result.success(graphs.read(courseId));
    }

    @PostMapping("/generate")
    public Result generate(@PathVariable int courseId, @RequestBody Map<String, Object> input) {
        return Result.success(
                graphs.generate(courseId, Objects.toString(input.get("requestId"), null)));
    }

    @PostMapping("/jobs/{jobId}/cancel")
    public Result cancel(@PathVariable int courseId, @PathVariable String jobId) {
        return Result.success(graphs.cancel(courseId, jobId));
    }
}
