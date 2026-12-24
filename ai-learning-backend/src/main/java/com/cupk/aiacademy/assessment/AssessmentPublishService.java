package com.cupk.aiacademy.assessment;

import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.common.ForbiddenException;
import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.service.ExamService;
import com.cupk.aiacademy.service.HomeworkAssessmentService;
import com.cupk.aiacademy.service.HomeworkPaperService;
import com.cupk.aiacademy.service.PaperService;
import com.cupk.aiacademy.service.PermissionService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AssessmentPublishService {
    private final JdbcTemplate db;
    private final PermissionService permissions;
    private final ObjectMapper json;
    private final AssessmentPreflight checker;
    private final PaperService examPapers;
    private final HomeworkPaperService homeworkPapers;
    private final ExamService exams;
    private final HomeworkAssessmentService homework;

    public record Publication(Long expectedRevision, String previewId, String requestId, List<String> confirmedWarnings) {}
    public record Receipt(long paperId, long sessionId, boolean noticePublished) {}

    record Draft(long id, int owner, boolean exam, long revision, String status, String payload,
                 String requestId, Long paperId, Long sessionId, int schemaVersion) {
        Rejected conflict(String reason) {
            return new Rejected("409",reason,Map.of("revision",revision,"status",status));
        }

        void checkRevision(Long revision) {
            if (revision == null) throw new BusinessException("请提供草稿版本");
            if (!"EDITING".equals(status) || revision != this.revision)
                throw conflict("草稿已更新或结束，请核对最新版本");
        }
    }

    static final class Rejected extends RuntimeException {
        final String code;
        final Object data;
        Rejected(String code, String message, Object data) {
            super(message);
            this.code = code;
            this.data = data;
        }
    }

    public AssessmentPreflight.Preview preview(long id, Long revision) {
        var draft = read(id,false);
        draft.checkRevision(revision);
        try {
            return checker.prepare(draft,false).view();
        } catch (BusinessException invalid) {
            return AssessmentPreflight.Preview.blocked(invalid.getMessage());
        }
    }

    // Serialize confirmations for this draft. Recheck dependent rows with current reads
    // after acquiring the lock, even when another window published while we waited.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt publish(long id, Publication request) {
        var draft = read(id,true);
        String key = request.requestId();
        if (key == null || !key.matches("[A-Za-z0-9_.:-]{1,80}"))
            throw new BusinessException("请提供有效的发布请求编号");
        if ("PUBLISHED".equals(draft.status()) && key.equals(draft.requestId())) {
            return new Receipt(draft.paperId(),draft.sessionId(),draft.exam() && noticeRequested(draft));
        }
        draft.checkRevision(request.expectedRevision());
        AssessmentPreflight.Plan plan;
        try {
            plan = checker.prepare(draft,true);
        } catch (BusinessException changed) {
            throw draft.conflict(changed.getMessage() + "，请重新预览");
        }
        if (!plan.view().previewId().equals(request.previewId()))
            throw draft.conflict("题卷、班级或时间已变更，请重新预览");
        var warnings = request.confirmedWarnings() == null ? List.of() : request.confirmedWarnings();
        if (!warnings.containsAll(plan.view().warnings())) throw new BusinessException("请先确认题卷预警");
        var session = plan.session();
        if (session.getPaperId() == null) {
            var paper = draft.exam() ? examPapers.create(plan.paper()) : homeworkPapers.create(plan.paper());
            checker.checkResolvedQuestions(draft, paper);
            session.setPaperId(paper.getId());
        }
        var scheduled = draft.exam() ? exams.create(session) : homework.create(session);
        try {
            int changed = db.update("""
                    UPDATE assessment_wizard_draft
                       SET revision=revision+1,status='PUBLISHED',updated_at=CURRENT_TIMESTAMP(3),
                           publish_request_id=?,paper_id=?,session_id=?,published_at=CURRENT_TIMESTAMP(3)
                     WHERE id=? AND owner_id=? AND revision=? AND status='EDITING'
                    """, key,session.getPaperId(),scheduled.getId(),id,draft.owner(),draft.revision());
            if (changed != 1) throw draft.conflict("草稿已变更，请重新预览");
        } catch (DuplicateKeyException duplicate) {
            throw draft.conflict("该发布编号已用于其他草稿，请重新预览");
        }
        return new Receipt(session.getPaperId(), scheduled.getId(), session.getPublishNotice());
    }

    private boolean noticeRequested(Draft draft) {
        try {
            return json.readTree(draft.payload()).path("publishNotice").asBoolean(false);
        } catch (JsonProcessingException invalid) {
            throw new BusinessException("发布记录读取失败");
        }
    }

    private Draft read(long id, boolean lock) {
        var user = UserContext.get();
        if (user == null || user.getUserId() == null) throw new Rejected("401","请先登录",null);
        if (!permissions.isTeacher(user)) throw new ForbiddenException("仅教师本人可以发布考核草稿");
        var rows = db.query("""
                SELECT id,owner_id,kind,revision,status,payload_json,publish_request_id,paper_id,session_id,schema_version
                  FROM assessment_wizard_draft WHERE id=? AND owner_id=?
                """ + (lock ? " FOR UPDATE" : ""), (rs,i) -> new Draft(
                    rs.getLong("id"),rs.getInt("owner_id"),"EXAM".equals(rs.getString("kind")),
                    rs.getLong("revision"),rs.getString("status"),rs.getString("payload_json"),
                    rs.getString("publish_request_id"),rs.getObject("paper_id",Long.class),
                    rs.getObject("session_id",Long.class),rs.getInt("schema_version")),id,user.getUserId());
        if (rows.isEmpty()) throw new Rejected("404","未找到该考核草稿",null);
        return rows.getFirst();
    }
}
