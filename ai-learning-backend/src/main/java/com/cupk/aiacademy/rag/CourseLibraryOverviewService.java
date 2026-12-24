package com.cupk.aiacademy.rag;

import com.cupk.aiacademy.common.UserContext;
import com.fasterxml.jackson.annotation.JsonFormat;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/** Course-scoped metadata only. This query never provisions a library or reads student grants. */
@Service
public class CourseLibraryOverviewService {
    private final NamedParameterJdbcTemplate db;

    public CourseLibraryOverviewService(JdbcTemplate db) {
        this.db = new NamedParameterJdbcTemplate(db);
    }

    public record Page(long total, List<Summary> records) {}
    public record Summary(int courseId, String title, String setupStage, int status, String libraryState,
                          Integer documentCount, Integer readyCount, Integer processingCount, Integer attentionCount,
                          @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDateTime updatedAt) {}

    private static final String FILTER = """
            FROM t_course c
            WHERE c.teacher_id=:teacher AND LOCATE(:keyword, c.title)>0
            """;
    private static final String LIST = """
            SELECT c.id,c.title,c.status,c.setup_stage,k.kb_id,k.archived,k.created_at,b.id AS readable_base
            FROM (
                SELECT c.id,c.title,c.status,c.setup_stage
            """ + FILTER + """
                ORDER BY c.id DESC LIMIT :size OFFSET :offset
            ) c
            LEFT JOIN course_knowledge_base k ON k.course_id=c.id
            LEFT JOIN native_rag_base b ON b.id=k.kb_id AND b.owner_id=:teacher AND k.archived=FALSE
            ORDER BY c.id DESC
            """;

    // Include only the newest saved edit per page of the current document version.
    // No page text, grant rows, old versions or embedding vectors leave the database.
    private static final String DOCUMENTS = """
            SELECT d.kb_id,d.id,d.processing_state,d.created_at,j.updated_at,
                   MAX(e.created_at) AS edited_at,
                   EXISTS (SELECT 1 FROM native_rag_page failed
                           WHERE failed.document_id=d.id AND failed.document_version=d.document_version
                             AND failed.parse_revision=d.parse_revision AND failed.page_status='FAILED') AS failed_pages,
                   MAX(CASE WHEN e.id IS NOT NULL AND (p.chosen_text IS NULL OR e.edited_text<>p.chosen_text)
                            THEN 1 ELSE 0 END) AS pending_edits
            FROM native_rag_document d
            LEFT JOIN native_rag_ingestion_job j ON j.id=d.processing_job_id AND j.document_id=d.id
            LEFT JOIN native_rag_page_edit e ON e.document_id=d.id AND e.document_version=d.document_version
                AND NOT EXISTS (SELECT 1 FROM native_rag_page_edit newer
                    WHERE newer.document_id=e.document_id AND newer.document_version=e.document_version
                      AND newer.page_no=e.page_no AND newer.id>e.id)
            LEFT JOIN native_rag_page p ON p.document_id=e.document_id AND p.document_version=e.document_version
                AND p.parse_revision=d.parse_revision AND p.page_no=e.page_no
            WHERE d.kb_id IN (:bases)
            GROUP BY d.kb_id,d.id,d.document_version,d.parse_revision,d.processing_state,d.created_at,j.updated_at
            """;
    private static final Set<String> WORKING = Set.of(
            "QUEUED","PARSING","EXTRACTING","OCR","CHUNKING","EMBEDDING","INDEXING","PROCESSING");

    private record Course(int id, String title, String stage, int status, String base, String state, LocalDateTime created) {
        Summary summary(Counts counts) {
            if (counts == null) {
                Integer zero = "NOT_CREATED".equals(state) ? 0 : null;
                return new Summary(id,title,stage,status,state,zero,zero,zero,zero,null);
            }
            int total = counts.ready + counts.processing + counts.attention;
            return new Summary(id,title,stage,status,total == 0 ? "EMPTY" : "ACTIVE",
                    total,counts.ready,counts.processing,counts.attention,counts.lastChange);
        }
    }

    private static final class Counts {
        int ready, processing, attention;
        LocalDateTime lastChange;
        void changed(LocalDateTime timestamp) {
            if (timestamp != null && (lastChange == null || timestamp.isAfter(lastChange))) lastChange = timestamp;
        }
    }

    @Transactional(readOnly = true)
    public Page list(String keyword, int page, int size) {
        var user = UserContext.get();
        if (user == null || user.getUserId() == null) throw new RagAccessException("401", "请先登录");
        if (!"teacher".equals(user.getRoleCode())) throw new RagAccessException("403", "只有教师可以查看课程知识库总览");
        String search = keyword == null ? "" : keyword.strip();
        if (page < 1 || size < 1 || size > 100 || search.length() > 100)
            throw new RagAccessException("400", "页码、每页数量或搜索词长度无效");
        var params = Map.of("teacher",user.getUserId(), "keyword",search, "size",size, "offset",(long)(page-1)*size);
        long total = db.queryForObject("SELECT COUNT(*) " + FILTER,params,Long.class);
        if (total == 0) return new Page(0,List.of());
        var courses = db.query(LIST,params,(rs, n) -> {
            String base = rs.getString("readable_base");
            String state = rs.getString("kb_id") == null ? "NOT_CREATED"
                    : rs.getBoolean("archived") ? "ARCHIVED" : base == null ? "UNAVAILABLE" : "EMPTY";
            return new Course(rs.getInt("id"),rs.getString("title"),rs.getString("setup_stage"),
                    rs.getInt("status"),base,state,rs.getObject("created_at",LocalDateTime.class));
        });
        var counts = new HashMap<String, Counts>();
        for (var course : courses) {
            if (course.base != null) counts.computeIfAbsent(course.base, key -> new Counts()).changed(course.created);
        }
        if (!counts.isEmpty()) {
            db.query(DOCUMENTS,Map.of("bases",counts.keySet()),rs -> {
                var count = counts.get(rs.getString("kb_id"));
                String state = rs.getString("processing_state");
                if (state != null && WORKING.contains(state)) count.processing++;
                else if ("READY".equals(state) && !rs.getBoolean("pending_edits") && !rs.getBoolean("failed_pages")) count.ready++;
                else count.attention++;
                count.changed(rs.getObject("created_at",LocalDateTime.class));
                count.changed(rs.getObject("updated_at",LocalDateTime.class));
                count.changed(rs.getObject("edited_at",LocalDateTime.class));
            });
        }
        return new Page(total,courses.stream().map(course -> course.summary(counts.get(course.base))).toList());
    }
}
