package com.cupk.aiacademy.learning.r19;

import com.cupk.aiacademy.learning.LearningExperienceDTO;
import com.cupk.aiacademy.learning.LearningExperienceService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.cupk.aiacademy.learning.r19.R19ReleaseStore.problem;

/** Teacher-only reads. A trial answer never enters the learner event or analytics pipeline. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class R19ClassPreview {
    private final R19ReleaseWorkflow workflow;
    private final LearningExperienceService experiences;
    private final R19StudentLearning students;
    private final R19ActivityRules rules;

    public R19ClassPreview(R19ReleaseWorkflow workflow, LearningExperienceService experiences,
                           R19StudentLearning students, R19ActivityRules rules) {
        this.workflow = workflow;
        this.experiences = experiences;
        this.students = students;
        this.rules = rules;
    }

    public record Book(int courseId, int classId, int pointerVersion, Long projectId, String versionKey,
                       List<LearningExperienceDTO.TextbookChapter> textbook) {}
    public record Answer(int lessonId, String activityId, JsonNode answer) {}

    public Book read(int courseId, int classId, int pointerVersion, Long projectId, String versionKey) {
        var source = workflow.previewSource(courseId, classId, pointerVersion, projectId, versionKey);
        return new Book(courseId, classId, pointerVersion, source.projectId(), source.versionKey(),
                experiences.previewTextbook(courseId, classId, source.releaseId(), source.lessons()));
    }

    public R19ActivityRules.Outcome answer(int courseId, int classId, int pointerVersion, Long projectId,
                                            String versionKey, Answer request) {
        var source = workflow.previewSource(courseId, classId, pointerVersion, projectId, versionKey);
        if (request == null || request.activityId() == null || request.answer() == null)
            throw problem("422", "请提供试答活动和答案");
        var lesson = source.lessons().stream().filter(v -> v.snapshot().lessonId() == request.lessonId())
                .findFirst().orElseThrow(() -> problem("404", "该版本没有此课时"));
        var block = R19LearningService.activity(lesson, request.activityId());
        if (block == null) throw problem("404", "该课时没有此活动");
        // Even a previously visible activity may have lost its data permissions since the last GET.
        boolean visible = students.sanitize(courseId, lesson).lesson().path("blocks").valueStream()
                .anyMatch(b -> "activity".equals(b.path("type").asText()) && request.activityId().equals(b.path("id").asText()));
        if (!visible) throw problem("403", "此活动暂不可用");
        try {
            return rules.grade(block, request.answer());
        } catch (R19ActivityRules.Rejected invalid) {
            throw problem("422", invalid.getMessage());
        }
    }
}
