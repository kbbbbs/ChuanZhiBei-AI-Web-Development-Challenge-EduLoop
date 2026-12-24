package com.cupk.aiacademy.workbench;

import com.cupk.aiacademy.common.SubmissionStatus;
import com.cupk.aiacademy.workbench.TeacherWorkItems.Feed;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;

import static com.cupk.aiacademy.workbench.TeacherWorkItems.tree;

/** One scoped metadata query per source. No provisioning, ingestion, generation or answer reads. */
final class WorkItemSources {
    private final NamedParameterJdbcTemplate db;
    private final ObjectMapper json;
    private final Feed feed;
    private static final Set<String> WORKING = Set.of(
            "QUEUED","PARSING","EXTRACTING","OCR","CHUNKING","EMBEDDING","INDEXING","PROCESSING");

    WorkItemSources(NamedParameterJdbcTemplate db, ObjectMapper json, Feed feed) {
        this.db=db;
        this.json=json;
        this.feed=feed;
    }

    void documents() {
        // Only the newest edit per page can still require indexing.
        db.query("""
            SELECT k.course_id,d.id,d.title,d.document_version,d.processing_state,
                   d.created_at,j.updated_at,j.progress,MAX(e.created_at) AS edited_at,
                   (SELECT MIN(f.page_no) FROM native_rag_page f
                      WHERE f.document_id=d.id AND f.document_version=d.document_version
                        AND f.parse_revision=d.parse_revision AND f.page_status='FAILED') AS failed_page,
                   MIN(CASE WHEN e.id IS NOT NULL AND (p.chosen_text IS NULL OR e.edited_text<>p.chosen_text)
                       THEN e.page_no END) AS changed_page
            FROM course_knowledge_base k
            JOIN native_rag_base b ON b.id=k.kb_id AND b.owner_id=:owner
            JOIN native_rag_document d ON d.kb_id=b.id
            LEFT JOIN native_rag_ingestion_job j ON j.id=d.processing_job_id
                AND j.document_id=d.id AND j.document_version=d.document_version
            LEFT JOIN native_rag_page_edit e ON e.document_id=d.id AND e.document_version=d.document_version
                AND NOT EXISTS (SELECT 1 FROM native_rag_page_edit newer
                    WHERE newer.document_id=e.document_id AND newer.document_version=e.document_version
                      AND newer.page_no=e.page_no AND newer.id>e.id)
            LEFT JOIN native_rag_page p ON p.document_id=e.document_id AND p.document_version=e.document_version
                 AND p.parse_revision=d.parse_revision AND p.page_no=e.page_no
            WHERE k.course_id IN (:courses) AND k.archived=FALSE
            GROUP BY k.course_id,d.id,d.title,d.document_version,d.processing_state,d.parse_revision,
                     d.created_at,j.updated_at,j.progress
            """,feed.params,rs->{
            String state = rs.getString("processing_state");
            boolean busy=state!=null && WORKING.contains(state);
            Integer failed=rs.getObject("failed_page",Integer.class);
            Integer edited=rs.getObject("changed_page",Integer.class);
            if ("READY".equals(state) && failed==null && edited==null) return;
            var id=rs.getString("id");
            var target=new HashMap<String,Object>();
            target.put("documentId",id);
            target.put("documentVersion",rs.getInt("document_version"));
            if (!busy && (failed!=null || edited!=null)) target.put("sourcePage",failed!=null ? failed : edited);
            var changed=rs.getObject("created_at",LocalDateTime.class);
            for (String column : List.of("updated_at","edited_at")) {
                var timestamp=rs.getObject(column,LocalDateTime.class);
                if (timestamp!=null && (changed==null || timestamp.isAfter(changed))) changed=timestamp;
            }
            String reason = busy ? "资料处理中" : failed!=null ? "第 "+failed+" 页解析失败"
                    : edited!=null ? "第 "+edited+" 页修订后待更新索引" : "请核对资料处理结果";
            feed.add("DOCUMENT",id,rs.getInt("course_id"),null,null,busy?"PROCESSING":"TODO",rs.getString("title"),
                    reason,changed,target,busy?rs.getObject("progress",Integer.class):null,1,null,null);
        });
    }

    void questions() {
        db.query("""
            SELECT q.id,q.course_id,q.status,q.requested,q.questions_json,q.updated_at
            FROM t_question_generation_task q
            JOIN course_knowledge_base k ON k.course_id=q.course_id AND k.kb_id=q.kb_id AND k.archived=FALSE
            JOIN native_rag_base b ON b.id=k.kb_id AND b.owner_id=:owner
            WHERE q.actor_id=:owner AND q.teacher_id=:owner AND q.course_id IN (:courses)
              AND q.status IN ('RUNNING','READY','INCOMPLETE')
            """,feed.params,rs->{
            String id=rs.getString("id"), state=rs.getString("status");
            int requested=rs.getInt("requested"), pending=0;
            var questions=tree(json,rs.getString("questions_json"));
            if (!questions.isArray()) throw new TeacherWorkItems.Unreadable();
            for (var q:questions) if (!q.path("saved").asBoolean(false)) pending++;
            boolean busy="RUNNING".equals(state);
            if (!busy && pending==0 && !"INCOMPLETE".equals(state)) return;
            String reason = busy ? "已生成 "+questions.size()+" / "+requested+" 题"
                    : (pending>0 ? pending+" 题待审核" : "") + ("INCOMPLETE".equals(state)
                    ? (pending>0?"，":"")+"可继续补生成" : "");
            feed.add("QUESTION_TASK",id,rs.getInt("course_id"),null,null,busy?"PROCESSING":"TODO",
                    "AI 出题 · "+requested+" 题",reason,rs.getObject("updated_at",LocalDateTime.class),
                    Map.of("taskId",id),busy && requested>0 ? 100*questions.size()/requested : null,1,null,null);
        });
    }

    void drafts(String type) {
        var params=new HashMap<>(feed.params);
        params.put("type",type);
        String courseScope = feed.courses.isEmpty() ? "d.course_id IS NULL"
                : feed.all ? "(d.course_id IS NULL OR d.course_id IN (:courses))" : "d.course_id IN (:courses)";
        db.query("""
            SELECT d.id,d.course_id,d.class_id,g.class_name,d.step,d.payload_json,d.updated_at
            FROM assessment_wizard_draft d
            LEFT JOIN t_teaching_class g ON g.id=d.class_id AND g.course_id=d.course_id AND g.teacher_id=:owner
            WHERE d.owner_id=:owner AND d.kind=:type AND d.status='EDITING'
              AND (d.class_id IS NULL OR g.id IS NOT NULL) AND
            """+courseScope+(feed.params.get("classId")==null?"":" AND (d.class_id IS NULL OR d.class_id=:classId)"),params,rs->{
            long id=rs.getLong("id");
            int step=rs.getInt("step");
            String title=tree(json,rs.getString("payload_json")).path("name").asText("").strip();
            feed.add(type+"_DRAFT",id,rs.getObject("course_id",Integer.class),rs.getObject("class_id",Integer.class),
                    rs.getString("class_name"),"TODO",title.isEmpty()?("EXAM".equals(type)?"未命名考试":"未命名作业"):title,
                    "继续创建 · 第 "+step+" 步",rs.getObject("updated_at",LocalDateTime.class),
                    Map.of("draftId",id,"step",step),null,1,null,null);
        });
    }

    private String scope() {
        return """
             JOIN t_teaching_class g ON g.id=s.class_id AND g.teacher_id=:owner
             WHERE s.teacher_id=:owner AND g.course_id IN (:courses)
             """+(feed.params.get("classId")==null?"":" AND g.id=:classId ");
    }

    void grading(String type) {
        var params=new HashMap<>(feed.params);
        params.put("pending",List.of(SubmissionStatus.SUBMITTED.getCode(), SubmissionStatus.PENDING_MANUAL_REVIEW.getCode()));
        boolean exam="EXAM".equals(type);
        String source=exam?"exam":"homework";
        String sql="""
                SELECT s.id,s.title,g.course_id,g.id AS class_id,g.class_name,COUNT(*) AS pending_count,
                       MAX(r.submit_time) AS latest
                FROM t_%1$s_session s JOIN t_%1$s_record r ON r.%1$s_session_id=s.id
                """.formatted(source)+scope()+" AND r.status IN (:pending) "
                +(exam?" AND COALESCE(r.cheated,0)=0 ":"")
                +" GROUP BY s.id,s.title,g.course_id,g.id,g.class_name";
        db.query(sql,params,rs->{
            int id=rs.getInt("id");
            long count=rs.getLong("pending_count");
            feed.add(type+"_GRADING",id,rs.getInt("course_id"),rs.getInt("class_id"),rs.getString("class_name"),
                    "TODO",rs.getString("title"),count+" 份答卷待批改",rs.getObject("latest",LocalDateTime.class),
                    Map.of("sessionId",id),null,count,null,null);
        });
    }

    void sessions(String type) {
        String sql="""
                SELECT s.id,s.title,g.course_id,g.id AS class_id,g.class_name,s.start_time,s.end_time,s.update_time
                FROM t_%s_session s
                """.formatted("EXAM".equals(type)?"exam":"homework")+scope()
                +" AND s.status=1 AND s.end_time>:now AND s.start_time<s.end_time";
        db.query(sql,feed.params,rs->{
            int id=rs.getInt("id");
            var start=rs.getObject("start_time",LocalDateTime.class);
            feed.add(type+"_SESSION",id,rs.getInt("course_id"),rs.getInt("class_id"),rs.getString("class_name"),
                    "UPCOMING",rs.getString("title"),start.isAfter(feed.now)?"即将开放":"进行中",
                    rs.getObject("update_time",LocalDateTime.class),Map.of("sessionId",id),null,1,start,
                    rs.getObject("end_time",LocalDateTime.class));
        });
    }
}
