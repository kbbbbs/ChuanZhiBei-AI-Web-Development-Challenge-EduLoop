package com.cupk.aiacademy.controller;

import com.cupk.aiacademy.common.ApiResponse;
import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.common.Difficulty;
import com.cupk.aiacademy.common.QuestionType;
import com.cupk.aiacademy.common.RecordStatus;
import com.cupk.aiacademy.dto.GenerateQuestionsFromKbRequest;
import com.cupk.aiacademy.dto.QuestionRequestDTO;
import com.cupk.aiacademy.dto.QuestionResponseDTO;
import com.cupk.aiacademy.service.AdminTeacherNames;
import com.cupk.aiacademy.service.QuestionService;
import com.cupk.aiacademy.service.PermissionService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/questions")
public class ApiQuestionController {
    private static final Logger log = LoggerFactory.getLogger(ApiQuestionController.class);
    private final QuestionService questionService;
    private final AdminTeacherNames teacherNames;
    private final PermissionService permissionService;

    public ApiQuestionController(QuestionService questionService, PermissionService permissionService,
                              AdminTeacherNames teacherNames) {
        this.teacherNames = teacherNames;
        this.questionService = questionService;
        this.permissionService = permissionService;
    }

    @PostMapping
    public ApiResponse<QuestionResponseDTO> create(@Valid @RequestBody QuestionRequestDTO request) {
        return ApiResponse.success(questionService.create(request));
    }

    @PutMapping("/{id}")
    public ApiResponse<QuestionResponseDTO> update(@PathVariable Long id, @Valid @RequestBody QuestionRequestDTO request) {
        return ApiResponse.success(questionService.update(id, request));
    }

    @GetMapping("/{id}")
    public ApiResponse<QuestionResponseDTO> getById(@PathVariable Long id) {
        return ApiResponse.success(questionService.getById(id));
    }

    @GetMapping
    public ApiResponse<Page<QuestionResponseDTO>> list(
            @RequestParam(required = false) QuestionType type,
            @RequestParam(required = false) Difficulty difficulty,
            @RequestParam(required = false) RecordStatus status,
            @RequestParam(required = false) Long courseId,
            @RequestParam(required = false) Long teacherId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        var rows = questionService.list(type, difficulty, status, courseId, teacherId, keyword, page, size);
        teacherNames.attach(rows.getContent(), QuestionResponseDTO::getTeacherId, QuestionResponseDTO::setTeacherName);
        return ApiResponse.success(rows);
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        questionService.delete(id);
        return ApiResponse.success(null, "删除成功");
    }

    @PostMapping("/extract")
    public ApiResponse<List<QuestionRequestDTO>> extract(
            @RequestParam("file") MultipartFile file,
            @RequestParam Long courseId) {
        permissionService.requireTeacherOrAdmin();
        var course = permissionService.getCourse(courseId.intValue());
        var user = permissionService.currentUser();
        Integer teacherId;
        if ("teacher".equals(user.getRoleCode())) {
            permissionService.requireCourseTeacher(course);
            teacherId = user.getUserId();
        } else {
            teacherId = course.getTeacherId();
        }
        return ApiResponse.success(questionService.extractQuestions(file, courseId, teacherId.longValue()));
    }

    @PostMapping("/generate-from-kb")
    public ApiResponse<List<QuestionRequestDTO>> generateFromKnowledgeBase(@RequestBody GenerateQuestionsFromKbRequest request) {
        permissionService.requireTeacherOrAdmin();
        if (request.getCourseId() == null) {
            return ApiResponse.failure("请选择课程");
        }
        var course = permissionService.getCourse(request.getCourseId().intValue());
        var user = permissionService.currentUser();
        Long teacherId;
        if ("teacher".equals(user.getRoleCode())) {
            permissionService.requireCourseTeacher(course);
            teacherId = user.getUserId().longValue();
        } else {
            teacherId = course.getTeacherId().longValue();
        }
        try {
            return ApiResponse.success(questionService.generateFromKnowledgeBase(request, teacherId));
        } catch (BusinessException e) {
            return ApiResponse.failure(e.getMessage());
        } catch (Exception e) {
            log.error("generateFromKnowledgeBase failed", e);
            return ApiResponse.failure("生成题目失败: " + (e.getMessage() != null ? e.getMessage() : "未知错误"));
        }
    }

    @PostMapping("/batch")
    public ApiResponse<Map<String, Object>> batchCreate(@RequestBody List<QuestionRequestDTO> requests) {
        List<Map<String, Object>> items = questionService.batchCreate(requests);
        long successCount = items.stream().filter(m -> Boolean.TRUE.equals(m.get("success"))).count();
        long failCount = items.size() - successCount;
        Map<String, Object> summary = new java.util.HashMap<>();
        summary.put("total", items.size());
        summary.put("success", successCount);
        summary.put("fail", failCount);
        summary.put("items", items);
        return ApiResponse.success(summary);
    }
}
