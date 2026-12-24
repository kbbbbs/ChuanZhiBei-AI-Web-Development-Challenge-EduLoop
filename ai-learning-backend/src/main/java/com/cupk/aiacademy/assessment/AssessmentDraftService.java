package com.cupk.aiacademy.assessment;

import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.installation.AssessmentDraftMigration;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Only the publishing transaction creates or touches official papers, questions and sessions. */
@Service
public class AssessmentDraftService {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public AssessmentDraftService(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    // Already-managed installations skip first-run provisioning. This DDL is additive and repeatable.
    @PostConstruct
    void migrate() throws SQLException {
        try (var connection = Objects.requireNonNull(db.getDataSource()).getConnection()) {
            AssessmentDraftMigration.apply(connection);
        }
    }

    public record Draft(long id, String clientDraftId, String kind, int step, JsonNode payload,
                        long revision, String status, @JsonFormat(shape=JsonFormat.Shape.STRING) LocalDateTime savedAt,
                        Long paperId, Long sessionId, Integer courseId, Integer classId, String courseTitle, String className) {}

    static class DraftException extends RuntimeException {
        final String code;
        final Map<String, Object> details;

        DraftException(String code, String message) {
            this(code,message,null);
        }

        DraftException(String code, String message, Map<String,Object> details) {
            super(message);
            this.code = code;
            this.details = details;
        }
    }

    private static final String SELECT = """
            SELECT d.*, c.title AS course_title, g.class_name
            FROM assessment_wizard_draft d
            LEFT JOIN t_course c ON c.id=d.course_id AND c.teacher_id=d.owner_id
            LEFT JOIN t_teaching_class g ON g.id=d.class_id AND g.teacher_id=d.owner_id AND g.course_id=c.id
            WHERE d.owner_id=?
            """;

    private Draft read(ResultSet row, int index) throws SQLException {
        if (row.getInt("schema_version") != 1) throw new DraftException("409","草稿版本暂不支持，请更新应用");
        try {
            return new Draft(row.getLong("id"),row.getString("client_draft_id"),row.getString("kind"),
                    row.getInt("step"),json.readTree(row.getString("payload_json")),row.getLong("revision"),
                    row.getString("status"),row.getTimestamp("updated_at").toLocalDateTime(),
                    row.getObject("paper_id",Long.class),row.getObject("session_id",Long.class),
                    row.getObject("course_id",Integer.class),row.getObject("class_id",Integer.class),
                    row.getString("course_title"),row.getString("class_name"));
        } catch (JsonProcessingException ex) {
            throw new DraftException("409","草稿读取失败，请保留本机内容");
        }
    }

    private static int teacher() {
        var id = UserContext.getCurrentUserId();
        if (id == null) throw new DraftException("401","请先登录");
        if (!"teacher".equals(UserContext.getCurrentRoleCode())) throw new DraftException("403","仅教师可管理私人草稿");
        return id;
    }

    public List<Draft> list(String kind, Integer courseId, Integer classId) {
        return list(kind, courseId, classId, false);
    }

    public List<Draft> list(String kind, Integer courseId, Integer classId, boolean includeUnassigned) {
        int owner = teacher();
        if (includeUnassigned && (kind == null || courseId == null || classId == null)) {
            throw new DraftException("400","查看待选班草稿需要指定考核类型、课程和教学班");
        }
        var sql = new StringBuilder(SELECT).append(" AND d.status='EDITING'");
        var args = new ArrayList<Object>();
        args.add(owner);
        if (kind != null) {
            AssessmentDraftInput.validateKind(kind);
            sql.append(" AND d.kind=?");
            args.add(kind);
        }
        if (courseId != null) {
            sql.append(" AND d.course_id=?");
            args.add(courseId);
        }
        if (classId != null) {
            if (includeUnassigned) {
                if (!exists("""
                        SELECT g.id FROM t_teaching_class g
                        JOIN t_course c ON c.id=g.course_id AND c.teacher_id=g.teacher_id
                        WHERE g.id=? AND g.course_id=? AND g.teacher_id=?
                        """, classId, courseId, owner)) {
                    throw new DraftException("403","教学班不可用或与课程不符");
                }
                // A failed join (revoked/deleted class) is never an unassigned draft.
                sql.append(" AND c.id IS NOT NULL AND (d.class_id IS NULL OR g.id=?)");
            } else {
                sql.append(" AND d.class_id=?");
            }
            args.add(classId);
        }
        sql.append(" ORDER BY d.updated_at DESC,d.id DESC");
        return db.query(sql.toString(),this::read,args.toArray());
    }

    public Draft get(long id) {
        return fetch(teacher(),id);
    }

    private Draft fetch(int owner, long id) {
        return db.query(SELECT + " AND d.id=?",this::read,owner,id).stream().findFirst()
                .orElseThrow(() -> new DraftException("404","草稿不存在或无权查看"));
    }

    private static DraftException conflict(Draft draft) {
        return new DraftException("409","草稿已在其他窗口修改、发布或放弃，请核对最新版本",
                Map.of("revision",draft.revision(),"status",draft.status()));
    }

    private Draft lock(int owner, long id, long expected) {
        if (db.queryForList("SELECT id FROM assessment_wizard_draft WHERE owner_id=? AND id=? FOR UPDATE",
                Long.class,owner,id).isEmpty()) throw new DraftException("404","草稿不存在或无权查看");
        Draft draft = fetch(owner,id);
        if (!"EDITING".equals(draft.status()) || draft.revision() != expected) throw conflict(draft);
        return draft;
    }

    @Transactional
    public Draft create(JsonNode body) {
        int owner = teacher();
        var input = AssessmentDraftInput.parse(body,null);
        validateReferences(owner,input);
        try {
            db.update("""
                    INSERT INTO assessment_wizard_draft
                        (owner_id,kind,client_draft_id,course_id,class_id,step,mode,payload_json)
                    VALUES (?,?,?,?,?,?,?,?)
                    """, owner,input.kind(),input.clientDraftId(),input.courseId(),input.classId(),
                    input.step(),input.mode(),input.payload());
        } catch (DuplicateKeyException replay) {
            // If the POST response was lost, return the accepted snapshot. The caller can
            // reconcile edits made in the meantime and PUT them against its revision.
        }
        // A locking read also sees concurrent create retries under MySQL REPEATABLE READ.
        var draft = db.queryForObject(SELECT + " AND d.kind=? AND d.client_draft_id=? FOR UPDATE",
                this::read,owner,input.kind(),input.clientDraftId());
        if (!"EDITING".equals(draft.status())) throw conflict(draft);
        return draft;
    }

    @Transactional
    public Draft update(long id, JsonNode body) {
        int owner = teacher();
        long expected = AssessmentDraftInput.expectedRevision(body,false);
        var draft = lock(owner,id,expected);
        var input = AssessmentDraftInput.parse(body,draft.kind());
        validateReferences(owner,input);
        int written = db.update("""
                UPDATE assessment_wizard_draft SET course_id=?,class_id=?,step=?,mode=?,payload_json=?,
                     revision=revision+1,updated_at=CURRENT_TIMESTAMP(3)
                 WHERE owner_id=? AND id=? AND revision=? AND status='EDITING'
                """,input.courseId(),input.classId(),input.step(),input.mode(),input.payload(),owner,id,expected);
        if (written != 1) throw conflict(draft);
        return fetch(owner,id);
    }

    @Transactional
    public Draft discard(long id, JsonNode body) {
        int owner = teacher();
        long expected = AssessmentDraftInput.expectedRevision(body,true);
        var draft = lock(owner,id,expected);
        int written = db.update("""
                UPDATE assessment_wizard_draft SET status='DISCARDED',revision=revision+1,updated_at=CURRENT_TIMESTAMP(3)
                WHERE owner_id=? AND id=? AND revision=? AND status='EDITING'
                """,owner,id,expected);
        if (written != 1) throw conflict(draft);
        return fetch(owner,id);
    }

    private void validateReferences(int owner, AssessmentDraftInput input) {
        var course = input.courseId();
        if (course == null) return;
        if (!exists("SELECT id FROM t_course WHERE id=? AND teacher_id=?",course,owner))
            throw new DraftException("403","课程不存在或无权管理");
        if (input.classId() != null && !exists(
                "SELECT id FROM t_teaching_class WHERE id=? AND teacher_id=? AND course_id=?",
                input.classId(),owner,course)) throw new DraftException("403","教学班不可用或与课程不符");
        if (input.paperId() != null) {
            String table = "EXAM".equals(input.kind()) ? "t_exam_paper" : "t_homework_paper";
            if (!exists("SELECT id FROM " + table + " WHERE id=? AND teacher_id=? AND course_id=?",
                    input.paperId(),owner,course)) throw new DraftException("403","题卷不可用或与当前考核不符");
        }
        if (!input.questionIds().isEmpty()) {
            int found = new NamedParameterJdbcTemplate(db).queryForObject("""
                    SELECT COUNT(*) FROM t_question WHERE teacher_id=:owner AND course_id=:course AND id IN (:ids)
                    """,Map.of("owner",owner,"course",course,"ids",input.questionIds()),Integer.class);
            if (found != input.questionIds().size()) throw new DraftException("403","所选题目已失效或与课程不符");
        }
    }

    private boolean exists(String sql, Object... args) {
        return !db.queryForList(sql,Integer.class,args).isEmpty();
    }
}
