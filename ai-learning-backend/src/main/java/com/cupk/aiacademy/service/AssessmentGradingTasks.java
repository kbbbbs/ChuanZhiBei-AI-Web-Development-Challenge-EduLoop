package com.cupk.aiacademy.service;

import com.cupk.aiacademy.common.ForbiddenException;
import com.cupk.aiacademy.common.SubmissionStatus;
import com.cupk.aiacademy.common.UserContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Return workload by session without retrieving answers, scores or student identities. */
@Service
public class AssessmentGradingTasks {
    public record Task(String kind, int sessionId, String title, int courseId, String courseTitle,
                       int classId, String className, long pendingCount) {}

    private final NamedParameterJdbcTemplate db;

    public AssessmentGradingTasks(JdbcTemplate db) {
        this.db = new NamedParameterJdbcTemplate(db);
    }

    @Transactional(readOnly = true)
    public List<Task> list(Integer courseId, Integer classId) {
        Integer owner = UserContext.getCurrentUserId();
        if (owner == null || !"teacher".equals(UserContext.getCurrentRoleCode())) {
            throw new ForbiddenException("仅任课教师可查看批改待办");
        }
        var params = new MapSqlParameterSource()
                .addValue("owner", owner)
                .addValue("pending", List.of(SubmissionStatus.SUBMITTED.getCode(), SubmissionStatus.PENDING_MANUAL_REVIEW.getCode()));
        String scope = """
                JOIN t_teaching_class tc ON tc.id=s.class_id AND tc.teacher_id=:owner
                JOIN t_course c ON c.id=tc.course_id AND c.teacher_id=:owner
                WHERE s.teacher_id=:owner AND r.status IN (:pending)
                """;
        if (courseId != null) {
            scope += " AND c.id=:course ";
            params.addValue("course", courseId);
        }
        if (classId != null) {
            scope += " AND tc.id=:classId ";
            params.addValue("classId", classId);
        }
        String columns = """
                s.id AS session_id, s.title, c.id AS course_id, c.title AS course_title,
                tc.id AS class_id, tc.class_name, COUNT(*) AS pending_count
                """;
        String group = " GROUP BY s.id,s.title,c.id,c.title,tc.id,tc.class_name ";
        String query = "SELECT 'EXAM' AS kind, " + columns
                + "FROM t_exam_session s JOIN t_exam_record r ON r.exam_session_id=s.id "
                + scope + " AND COALESCE(r.cheated,0)=0 " + group
                + "UNION ALL SELECT 'HOMEWORK' AS kind, " + columns
                + "FROM t_homework_session s JOIN t_homework_record r ON r.homework_session_id=s.id "
                + scope + group + "ORDER BY pending_count DESC, session_id DESC, kind";
        return db.query(query, params, (rs, i) -> new Task(rs.getString("kind"), rs.getInt("session_id"),
                rs.getString("title"), rs.getInt("course_id"), rs.getString("course_title"),
                rs.getInt("class_id"), rs.getString("class_name"), rs.getLong("pending_count")));
    }
}
