package com.cupk.aiacademy.analysis;

import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.dto.SubmissionResponseDTO;
import com.cupk.aiacademy.service.HomeworkSubmissionService;
import com.cupk.aiacademy.service.SubmissionService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.Set;

/** Cross-check the captured assessment before using the existing, teacher-authorized marking read. */
@Service
public class LearningReportAnswerService {
    private final LearningAnalysisReportService reports;
    private final JdbcTemplate db;
    private final SubmissionService exams;
    private final HomeworkSubmissionService homework;

    public LearningReportAnswerService(LearningAnalysisReportService reports, JdbcTemplate db,
                                       SubmissionService exams, HomeworkSubmissionService homework) {
        this.reports = reports;
        this.db = db;
        this.exams = exams;
        this.homework = homework;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SubmissionResponseDTO answer(String id, int courseId, String type, int assessmentId, int studentId) {
        var report = reports.detail(id, courseId);
        if (!"SUCCESS".equals(report.status()) || !Set.of("EXAM", "HOMEWORK").contains(type)) throw unavailable();
        var assessment = report.snapshot().assessments().stream()
                .filter(a -> type.equals(a.type()) && a.id() == assessmentId)
                .findFirst().orElseThrow(LearningReportAnswerService::unavailable);
        var student = assessment.students().stream().filter(s -> s.studentId() == studentId)
                .filter(s -> Set.of("GRADED", "SUBMITTED", "PENDING_MANUAL_REVIEW").contains(s.status()))
                .findFirst().orElseThrow(LearningReportAnswerService::unavailable);
        Timestamp submitted;
        try {
            submitted = Timestamp.valueOf(student.submittedAt().replace('T', ' '));
        } catch (IllegalArgumentException | NullPointerException invalidTime) {
            throw unavailable();
        }
        boolean exam = "EXAM".equals(type);
        String table = exam ? "exam" : "homework";
        // Historical snapshots contain student and session, not a stable submission ID.
        // Never guess which submission to use after a retake, class move or withdrawal.
        String lookup = "SELECT r.id FROM t_" + table + "_record r JOIN t_" + table
                + "_session s ON r." + table + "_session_id=s.id"
                + " JOIN t_teaching_class c ON c.id=s.class_id"
                + " WHERE s.id=? AND s.class_id=? AND c.course_id=? AND s.status<>0"
                + " AND r.student_id=? AND r.status IN (1,2,3) AND r.submit_time=?"
                + (exam ? " AND r.cheated=0" : "");
        var matches = db.queryForList(lookup, Long.class, assessmentId, assessment.classId(), courseId, studentId, submitted);
        if (matches.size() != 1) throw unavailable();
        return exam ? exams.getGradingSubmissionById(matches.getFirst())
                : homework.getGradingSubmissionById(matches.getFirst());
    }

    private static BusinessException unavailable() {
        return new BusinessException("该次提交已变更或没有可核对的答卷，请重新选择。");
    }
}
