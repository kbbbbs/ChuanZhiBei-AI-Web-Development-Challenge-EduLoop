package com.cupk.aiacademy.preparation;

import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.learning.r19.R19Generation;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.PostConstruct;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

@Component
public class R19DraftStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public R19DraftStore(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @PostConstruct
    public void installSchema() throws SQLException {
        try (var connection = Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V010__r19_draft_revision.sql"));
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V016__preparation_draft_names.sql"));
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V017__course_draft_scope.sql"));
        }
    }

    public static Map<String, Integer> revisions(PreparationModels.View view) {
        var versions = new java.util.TreeMap<String, Integer>();
        for (var lesson : view.getLessons()) {
            if (lesson.getR19Revision() != null) versions.put(lesson.getLessonKey(), lesson.getR19Revision());
        }
        return versions;
    }

    // An activity edit changes the lesson revision without incrementing the project version.
    // Only offer the named draft for class use while both still match the teacher's last save.
    public void describeSave(PreparationModels.View view) {
        // New anchors are publication identities, not additions to the original curriculum.
        if (!view.getLessons().isEmpty()) {
            int original = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM t_lesson l JOIN t_chapter c ON c.id=l.chapter_id
                    WHERE c.course_id=? AND c.status=1 AND COALESCE(l.status,1)=1
                      AND NOT EXISTS (SELECT 1 FROM r19_preparation_lesson_link k WHERE k.lesson_id=l.id AND k.new_anchor=TRUE)
                    """, Integer.class, view.getConfig().getTargetCourseId());
            view.setSourceLessonCount(original);
            view.setCourseDraft(view.getLessons().size() >= original);
        }
        jdbc.query("""
                SELECT s.draft_name,s.project_version,s.lesson_revisions,d.whole_course
                FROM r19_preparation_save s LEFT JOIN r19_course_draft_scope d
                  ON d.project_id=s.project_id AND d.project_version=s.project_version
                WHERE s.project_id=?
                """, row -> {
            view.setDraftName(row.getString("draft_name"));
            view.setDraftSaved(Objects.equals(view.getVersion(), row.getInt("project_version"))
                    && revisionJson(view).equals(row.getString("lesson_revisions")));
            if (view.isDraftSaved() && row.getObject("whole_course") != null)
                view.setCourseDraft(row.getBoolean("whole_course"));
        }, view.getId());
    }

    public void saveName(PreparationModels.View view, String name) {
        // The caller holds the project's write lock, as do draft edits and publication.
        jdbc.update("DELETE FROM r19_preparation_save WHERE project_id=?", view.getId());
        jdbc.update("INSERT INTO r19_preparation_save(project_id,draft_name,project_version,lesson_revisions) VALUES(?,?,?,?)",
                view.getId(), name, view.getVersion(), revisionJson(view));
        jdbc.update("DELETE FROM r19_course_draft_scope WHERE project_id=?", view.getId());
        jdbc.update("INSERT INTO r19_course_draft_scope(project_id,project_version,whole_course) VALUES(?,?,?)",
                view.getId(), view.getVersion(), view.isCourseDraft());
        view.setDraftName(name);
        view.setDraftSaved(true);
    }

    private String revisionJson(PreparationModels.View view) {
        try { return json.writeValueAsString(revisions(view)); }
        catch (JsonProcessingException error) { throw new IllegalStateException("课时版本无法保存", error); }
    }

    public Snapshot current(Long projectId, String lessonKey) {
        return latest(projectId, lessonKey, false);
    }

    private Snapshot latest(Long projectId, String lessonKey, boolean locked) {
        return jdbc.query("""
                SELECT revision_no,draft_json,error_message FROM r19_draft_revision
                WHERE project_id=? AND lesson_key=? ORDER BY revision_no DESC LIMIT 1
                """ + (locked ? " FOR UPDATE" : ""), (rows, ignored) -> snapshot(rows), projectId, lessonKey).stream().findFirst().orElse(null);
    }

    public List<Snapshot> history(Long projectId, String lessonKey) {
        return jdbc.query("""
                SELECT revision_no,draft_json,error_message FROM r19_draft_revision
                WHERE project_id=? AND lesson_key=? ORDER BY revision_no DESC LIMIT 25
                """, (rows, ignored) -> snapshot(rows), projectId, lessonKey);
    }

    public Snapshot revision(Long projectId, String lessonKey, int revision) {
        return jdbc.query("""
                SELECT revision_no,draft_json,error_message FROM r19_draft_revision
                WHERE project_id=? AND lesson_key=? AND revision_no=?
                """, (rows, ignored) -> snapshot(rows), projectId, lessonKey, revision).stream().findFirst().orElse(null);
    }

    public Map<String, Snapshot> current(Long projectId) {
        return jdbc.query("""
                SELECT d.lesson_key,d.revision_no,d.draft_json,d.error_message FROM r19_draft_revision d
                JOIN (SELECT lesson_key,MAX(revision_no) AS revision_no FROM r19_draft_revision
                      WHERE project_id=? GROUP BY lesson_key) current_draft
                  ON current_draft.lesson_key=d.lesson_key AND current_draft.revision_no=d.revision_no
                WHERE d.project_id=?
                """, rows -> {
            var result = new LinkedHashMap<String, Snapshot>();
            while (rows.next()) result.put(rows.getString("lesson_key"), snapshot(rows));
            return result;
        }, projectId, projectId);
    }

    @Transactional
    public Snapshot checkpoint(Long projectId, Integer runVersion, String lessonKey, int expectedRevision,
                               R19Generation.Draft draft, String error, String stage, int progress) {
        var versions = jdbc.query("""
                SELECT version FROM t_ai_preparation
                WHERE id=? AND project_status='DRAFT' AND generation_status='RUNNING' FOR UPDATE
                """, (rows, ignored) -> rows.getInt("version"), projectId);
        if (versions.isEmpty() || !Objects.equals(versions.getFirst(), runVersion)) {
            throw new BusinessException("本次生成任务已结束，请刷新备课草稿");
        }
        var previous = latest(projectId, lessonKey, true);
        int revision = previous == null ? 0 : previous.revision();
        if (revision != expectedRevision) throw new RevisionConflict(lessonKey, revision);
        var saved = append(projectId, lessonKey, revision, draft, error);
        jdbc.update("""
                UPDATE t_ai_preparation SET current_stage=?,progress=?,updated_at=CURRENT_TIMESTAMP WHERE id=?
                """, stage, Math.max(0, Math.min(99, progress)), projectId);
        return saved;
    }

    @Transactional
    public Map<String, Snapshot> commit(Long projectId, Integer projectVersion, Map<String, Change> changes) {
        var versions = jdbc.query("""
                SELECT version FROM t_ai_preparation WHERE id=? AND project_status='DRAFT' FOR UPDATE
                """, (rows, ignored) -> rows.getInt("version"), projectId);
        if (versions.isEmpty() || !Objects.equals(projectVersion, versions.getFirst())) {
            throw new RevisionConflict(null, null);
        }
        var result = new LinkedHashMap<String, Snapshot>();
        for (String key : changes.keySet().stream().sorted().toList()) {
            var change = changes.get(key);
            var current = latest(projectId, key, true);
            int revision = current == null ? 0 : current.revision();
            if (revision != change.expectedRevision()) throw new RevisionConflict(key, revision);
            result.put(key, append(projectId, key, revision, change.draft(), null));
        }
        jdbc.update("UPDATE t_ai_preparation SET updated_at=CURRENT_TIMESTAMP WHERE id=?", projectId);
        return result;
    }

    private Snapshot append(Long projectId, String lessonKey, int revision, R19Generation.Draft draft, String error) {
        try {
            int next = revision + 1;
            jdbc.update("""
                    INSERT INTO r19_draft_revision(project_id,lesson_key,revision_no,draft_json,error_message)
                    VALUES(?,?,?,?,?)
                    """, projectId, lessonKey, next, json.writeValueAsString(draft), error);
            return new Snapshot(next, draft, error);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("互动课时草稿无法保存", ex);
        }
    }

    private Snapshot snapshot(ResultSet rows) throws SQLException {
        try {
            return new Snapshot(rows.getInt("revision_no"), json.readValue(rows.getString("draft_json"),
                    R19Generation.Draft.class), rows.getString("error_message"));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("互动课时草稿无法读取", ex);
        }
    }

    public record Snapshot(int revision, R19Generation.Draft draft, String error) {}
    public record Change(int expectedRevision, R19Generation.Draft draft) {}

    public static class RevisionConflict extends BusinessException {
        private final String lessonKey;
        private final Integer currentRevision;

        public RevisionConflict(String lessonKey, Integer currentRevision) {
            super("课时草稿已更新，请查看当前内容后重新确认");
            this.lessonKey = lessonKey;
            this.currentRevision = currentRevision;
        }

        public String lessonKey() { return lessonKey; }
        public Integer currentRevision() { return currentRevision; }
    }
}
