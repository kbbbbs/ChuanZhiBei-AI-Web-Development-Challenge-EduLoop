package com.cupk.aiacademy.learning.r19;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

@Component
public class R19ReferenceAccess {
    private final JdbcTemplate db;

    public R19ReferenceAccess(JdbcTemplate db) { this.db = db; }

    /** The caller first checks the course and class. This verifies the precise current document grant and locator. */
    public String readableLabel(int courseId, R19StudentProjection.Reference ref) {
        if (ref.documentId() == null || ref.version() < 1) return null;
        var result = db.query("""
                SELECT v.file_name,v.active_index_version
                FROM native_rag_document_version v
                JOIN native_rag_course_grant g ON g.document_id=v.document_id AND g.document_version=v.document_version
                WHERE g.course_id=? AND g.document_id=? AND g.document_version=? AND g.revoked_at IS NULL AND g.read_excerpt=TRUE
                """, (row, index) -> new Document(row.getString("file_name"), row.getString("active_index_version")),
                courseId, ref.documentId(), ref.version());
        if (result.isEmpty()) return null;
        var doc = result.getFirst();
        var location = locate(ref, doc);
        if (location == null) return null;
        String title = Objects.requireNonNullElse(doc.name(), "课程资料");
        return location.page() == null ? title : title + " · 第 " + location.page() + " 页";
    }

    /** Base ownership/readability has already been checked. An explicitly withdrawn grant must not race a new write. */
    public boolean availableForPreparation(Integer courseId, List<String> authorizedBaseIds, R19StudentProjection.Reference ref) {
        if (authorizedBaseIds.isEmpty() || ref.documentId() == null || ref.version() < 1) return false;
        var args = new ArrayList<Object>();
        args.add(ref.documentId());
        args.add(ref.version());
        args.addAll(authorizedBaseIds);
        args.add(courseId);
        String bases = String.join(",", Collections.nCopies(authorizedBaseIds.size(), "?"));
        var docs = db.query("""
                SELECT v.file_name,v.active_index_version FROM native_rag_document_version v
                JOIN native_rag_document d ON d.id=v.document_id
                WHERE v.document_id=? AND v.document_version=? AND d.kb_id IN (%s)
                  AND NOT EXISTS (
                    SELECT 1 FROM native_rag_course_grant g
                    WHERE g.course_id=? AND g.document_id=v.document_id AND g.document_version=v.document_version
                      AND (g.revoked_at IS NOT NULL OR g.read_excerpt=FALSE)
                  )
                """.formatted(bases), (row, index) -> new Document(row.getString("file_name"), row.getString("active_index_version")),
                args.toArray());
        return !docs.isEmpty() && locate(ref, docs.getFirst()) != null;
    }

    private Locator locate(R19StudentProjection.Reference ref, Document doc) {
        if (doc.activeIndex() == null) return null;
        Integer page = ref.page();
        if (ref.chunkId() != null) {
            var chunks = db.query("""
                    SELECT page_number FROM native_rag_chunk WHERE id=? AND document_id=? AND document_version=? AND index_version=?
                    """, (row, index) -> new Locator(row.getObject("page_number", Integer.class)), ref.chunkId(), ref.documentId(),
                    ref.version(), doc.activeIndex());
            if (chunks.isEmpty()) return null;
            return chunks.getFirst();
        } else if (page == null || !hasIndexedPage(ref, doc, page)) {
            return null;
        }
        return new Locator(page);
    }

    private boolean hasIndexedPage(R19StudentProjection.Reference reference, Document doc, int page) {
        return db.queryForObject("""
                SELECT COUNT(*) FROM native_rag_chunk WHERE document_id=? AND document_version=? AND index_version=? AND page_number=?
                """, Integer.class, reference.documentId(), reference.version(), doc.activeIndex(), page) > 0;
    }

    private record Document(String name, String activeIndex) {}
    private record Locator(Integer page) {}
}
