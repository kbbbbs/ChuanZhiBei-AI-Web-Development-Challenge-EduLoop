package com.cupk.aiacademy.workbench;

import com.cupk.aiacademy.learning.r19.R19DraftEditor;
import com.cupk.aiacademy.learning.r19.R19Generation.Draft;
import com.cupk.aiacademy.workbench.TeacherWorkItems.Feed;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.time.LocalDateTime;
import java.util.*;

import static com.cupk.aiacademy.workbench.TeacherWorkItems.tree;

/** Read current projects, their latest drafts and actual class releases in batches. */
final class PreparationItems {
    private final NamedParameterJdbcTemplate db;
    private final ObjectMapper json;
    private final R19DraftEditor editor;
    private final Feed feed;
    private final Map<Long,Project> projects = new LinkedHashMap<>();

    PreparationItems(NamedParameterJdbcTemplate db, ObjectMapper json, R19DraftEditor editor, Feed feed) {
        this.db=db;
        this.json=json;
        this.editor=editor;
        this.feed=feed;
    }

    private record Revision(Draft draft, boolean failed, LocalDateTime updated, int number) {}
    private record Project(long id, Integer course, String title, String stage, String status,
                           Integer progress, LocalDateTime updated, Set<String> lessons,
                           Map<String,Revision> latest, Map<String,Set<String>> published, String savedRevisions) {}

    void read() {
        db.query("""
            SELECT p.id,p.title,p.config_json,p.outline_json,p.current_stage,p.generation_status,
                   p.progress,p.updated_at,link.course_id,saved.lesson_revisions,
                   CASE WHEN saved.project_id IS NOT NULL THEN p.lessons_json END AS saved_lessons
            FROM t_ai_preparation p LEFT JOIN r19_preparation_course link ON link.project_id=p.id
            LEFT JOIN r19_preparation_save saved ON saved.project_id=p.id AND saved.project_version=p.version
            WHERE p.teacher_id=:owner AND p.project_status='DRAFT'
            """,feed.params,rs->{
            Integer course=rs.getObject("course_id",Integer.class);
            var config=tree(json,rs.getString("config_json"));
            var configured=config.path("targetCourseId");
            if (!configured.isMissingNode() && !configured.isNull()) {
                if (course!=null && course!=configured.asInt()) return;
                course=configured.asInt();
            }
            if (course==null ? !feed.all : !feed.courses.containsKey(course)) return;
            var keys=new LinkedHashSet<String>();
            for (var chapter : tree(json,rs.getString("outline_json")).path("chapters")) {
                for (var lesson : chapter.path("lessons")) {
                    String key=lesson.path("lessonKey").asText("");
                    if (!key.isBlank()) keys.add(key);
                }
            }
            String stage=rs.getString("current_stage"), status=rs.getString("generation_status");
            String savedRevisions=rs.getString("lesson_revisions");
            // Markdown saves keep the lesson review stage. Their content lives on the project,
            // so an empty R19 revision map alone is not proof that all lessons are ready.
            if (course!=null && config.path("lessonContentSchemaVersion").asInt()!=2
                    && "{}".equals(savedRevisions) && ("LESSON_REVIEW".equals(stage) || "READY_TO_PUBLISH".equals(stage))
                    && ("IDLE".equals(status) || "SUCCEEDED".equals(status))
                    && completeMarkdown(keys,rs.getString("saved_lessons"))) return;
            long id=rs.getLong("id");
            projects.put(id,new Project(id,course,rs.getString("title"),stage,status,rs.getObject("progress",Integer.class),
                    rs.getObject("updated_at",LocalDateTime.class),keys,new HashMap<>(),new HashMap<>(),savedRevisions));
        });
        if (projects.isEmpty()) return;
        var params=new HashMap<>(feed.params);
        params.put("projects",projects.keySet());
        db.query("""
            SELECT r.project_id,r.lesson_key,r.draft_json,r.error_message IS NOT NULL AS failed,r.created_at,r.revision_no
            FROM r19_draft_revision r WHERE r.project_id IN (:projects)
            AND NOT EXISTS (SELECT 1 FROM r19_draft_revision newer
               WHERE newer.project_id=r.project_id AND newer.lesson_key=r.lesson_key AND newer.revision_no>r.revision_no)
            """,params,rs->{
            var p=projects.get(rs.getLong("project_id"));
            String key=rs.getString("lesson_key");
            if (!p.lessons.contains(key)) return;
            try {
                var draft=json.readValue(rs.getString("draft_json"),Draft.class);
                p.latest.put(key,new Revision(draft,rs.getBoolean("failed"),rs.getObject("created_at",LocalDateTime.class),
                        rs.getInt("revision_no")));
            } catch (JsonProcessingException | IllegalArgumentException invalid) {
                throw new TeacherWorkItems.Unreadable();
            }
        });
        if (projects.values().stream().anyMatch(p->!p.latest.isEmpty() && p.course!=null)) releases(params);
        projects.values().forEach(this::add);
    }

    private boolean completeMarkdown(Set<String> expected,String content) {
        var rows=tree(json,content);
        if (expected.isEmpty() || !rows.isArray() || rows.size()!=expected.size()) return false;
        var remaining=new HashSet<>(expected);
        for (var lesson:rows) {
            if (!remaining.remove(lesson.path("lessonKey").asText("")) || "FAILED".equals(lesson.path("status").asText())
                    || lesson.path("contentMd").asText("").isBlank()) return false;
        }
        return remaining.isEmpty();
    }

    private void releases(Map<String,Object> params) {
        String selected=params.get("classId")==null?"":" AND c.class_id=:classId ";
        db.query("""
            SELECT link.project_id,link.lesson_key,active.course_id,active.release_id,lr.lesson_json
            FROM r19_preparation_lesson_link link
            JOIN r19_release_lesson l ON l.lesson_id=link.lesson_id
            JOIN r19_lesson_release lr ON lr.id=l.lesson_release_id AND lr.lesson_id=l.lesson_id
            JOIN r19_course_release rel ON rel.id=l.course_release_id
            JOIN (SELECT DISTINCT c.course_id,c.release_id FROM r19_class_release c
                  JOIN t_teaching_class g ON g.id=c.class_id AND g.course_id=c.course_id
                  WHERE g.teacher_id=:owner AND g.status=1 AND g.course_open=TRUE
                    AND c.course_id IN (:courses)
            """ + selected + """
                 ) active ON active.release_id=rel.id AND active.course_id=rel.course_id
            WHERE link.project_id IN (:projects)
            """,params,rs->{
            var p=projects.get(rs.getLong("project_id"));
            if (!Objects.equals(p.course,rs.getInt("course_id"))) return;
            String key=rs.getString("lesson_key");
            var current=p.latest.get(key);
            if (current!=null && current.draft!=null && editor.canonical(current.draft).equals(tree(json,rs.getString("lesson_json")).path("canonical"))) {
                p.published.computeIfAbsent(rs.getString("release_id"),id->new HashSet<>()).add(key);
            }
        });
    }

    // Match R19DraftStore.describeSave. Editing an activity may advance only its lesson revision.
    private boolean saved(Project p) {
        if (p.course==null || p.savedRevisions==null) return false;
        var revisions = new TreeMap<String,Integer>();
        p.latest.forEach((key,revision)->revisions.put(key,revision.number));
        try {
            return json.writeValueAsString(revisions).equals(p.savedRevisions);
        } catch (JsonProcessingException invalid) {
            throw new TeacherWorkItems.Unreadable();
        }
    }

    private void add(Project p) {
        var target=new HashMap<String,Object>();
        target.put("projectId",p.id);
        boolean running=switch(p.status) {
            case "RUNNING","WAITING","RECOVERING_R19" -> true;
            case null, default -> false;
        };
        int step=switch(p.stage) {
            case "OUTLINE_REVIEW" -> 1;
            case "LESSON_REVIEW" -> 2;
            case "QUESTION_REVIEW" -> 3;
            case "READY_TO_PUBLISH" -> 4;
            case null, default -> 0;
        };
        String reason=List.of("继续配置备课","审核章节骨架","审核课时","审核章节题目",p.course==null ? "检查并发布课时" : "检查并保存草稿").get(step);
        var updated=p.updated;
        for (var revision:p.latest.values()) {
            if (revision.updated!=null && (updated==null || revision.updated.isAfter(updated))) updated=revision.updated;
        }
        if (running) reason="WAITING".equals(p.status)?"等待资料处理":"正在生成备课内容";
        else if (!p.latest.isEmpty() && step>=2) {
            // Failed slots take precedence over a successful but not yet reviewed lesson.
            var pending=p.lessons.stream().filter(k->{
                Revision revision=p.latest.get(k);
                return revision!=null && (revision.failed || revision.draft==null || revision.draft.hasPendingWork());
            }).findFirst().or(()->p.lessons.stream()
                    .filter(k->!p.latest.containsKey(k) || !editor.isReviewed(p.latest.get(k).draft)).findFirst());
            if (pending.isPresent()) {
                String key=pending.get();
                step=2;
                target.put("lessonKey",key);
                reason=locate(p.latest.get(key),target);
            } else if (step!=3 && saved(p)) return;
            else if ("FAILED".equals(p.status)) reason="生成未完成，检查并重试";
            else if (step!=3) {
                // A single active release must include every current lesson. Do not merge different classes.
                if (p.published.values().stream().anyMatch(keys->keys.containsAll(p.lessons))) return;
                step=4;
                reason=p.course==null ? "课时已审核，检查并发布" : "课时已审核，检查并保存";
            }
        } else if ("FAILED".equals(p.status)) reason="生成未完成，检查并重试";
        if (p.course==null) target.put("unbound",true);
        else target.put("prepStep",step);
        feed.add("PREPARATION",p.id,p.course,null,null,running?"PROCESSING":"TODO",p.title,
                reason,updated,target,running?p.progress:null,1,null,null);
    }

    private String locate(Revision revision,Map<String,Object> target) {
        if (revision==null) return "继续生成课时";
        var draft=revision.draft;
        if (draft==null || revision.failed && !draft.hasPendingWork()) return "课时生成未完成，检查并重试";
        boolean broken=draft.hasPendingWork();
        for (var section:draft.sections()) {
            for (var activity:section.activities()) {
                if (broken ? !"GENERATED".equals(activity.status()) : !draft.editorial().confirmed().contains(activity.id())) {
                    target.put("sectionId",section.id());
                    target.put("activityId",activity.id());
                    return broken ? "互动活动待修复" : "审核互动活动";
                }
            }
        }
        return "审核课时";
    }
}
