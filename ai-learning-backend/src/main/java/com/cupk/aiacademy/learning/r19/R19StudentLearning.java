package com.cupk.aiacademy.learning.r19;

import com.cupk.aiacademy.learning.r19.R19ReleaseStore.Pointer;
import com.cupk.aiacademy.learning.r19.R19ReleaseStore.VersionedLesson;
import com.cupk.aiacademy.pojo.Lesson;
import com.cupk.aiacademy.pojo.Chapter;
import com.cupk.aiacademy.rag.NativeRagService;
import com.cupk.aiacademy.rag.RagSearchHit;
import com.cupk.aiacademy.service.PermissionService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static com.cupk.aiacademy.learning.r19.R19ReleaseStore.problem;

@Service
public class R19StudentLearning {
    private final R19ReleaseStore store;
    private final R19StudentProjection projection;
    private final R19ReferenceAccess references;
    private final R19Contract contract;
    private final PermissionService permissions;
    private final NativeRagService rag;

    public R19StudentLearning(R19ReleaseStore store, R19StudentProjection projection,
                              R19ReferenceAccess references, R19Contract contract, PermissionService permissions,
                              NativeRagService rag) {
        this.store = store;
        this.projection = projection;
        this.references = references;
        this.contract = contract;
        this.permissions = permissions;
        this.rag = rag;
    }

    /** A null pointer is reserved for courses that have never activated the versioned workflow. */
    public Pointer studentPointer(int courseId, Integer classId) {
        if (!permissions.isStudent(permissions.currentUser()) || !store.managed(courseId)) return null;
        permissions.requireCourseContentRead(courseId);
        var studentId = permissions.currentUser().getUserId();
        if (classId == null) {
            var classes = permissions.studentLearningClassIds(studentId).stream()
                    .filter(id -> Objects.equals(courseId, permissions.getTeachingClass(id).getCourseId())).toList();
            if (classes.size() > 1) throw problem("409", "请先选择要进入的教学班");
            if (classes.isEmpty()) throw problem("403", "该课程尚未向你开放");
            classId = classes.getFirst();
        }
        permissions.requireStudentLearningClass(classId, courseId, studentId);
        var pointer = store.pointer(courseId, classId);
        if (pointer == null) throw problem("403", "该教学班尚无已发布的课程版本");
        return pointer;
    }

    public boolean managed(int courseId) { return store.managed(courseId); }

    public List<VersionedLesson> index(Pointer pointer) { return store.lessons(pointer.releaseId()); }

    public PublishedLesson detail(int courseId, int lessonId, Integer classId) {
        var pointer = requiredPointer(courseId, classId);
        var item = visible(pointer, lessonId);
        return published(pointer, item);
    }

    public PublishedLesson published(Pointer pointer, VersionedLesson item) {
        return packet(pointer.courseId(), pointer.classId(), pointer.releaseId(), item);
    }

    public PublishedLesson packet(int courseId, int classId, String courseReleaseId, VersionedLesson item) {
        return new PublishedLesson(item.snapshot().lessonId(), courseId, classId, courseReleaseId,
                item.releaseId(), sanitize(courseId, item), contract.limits());
    }

    public record PublishedLesson(int lessonId, int courseId, int classId, String courseReleaseId, String lessonReleaseId,
                                  R19StudentProjection.Projection content, JsonNode limits) {}

    public R19StudentProjection.Projection sanitize(int courseId, VersionedLesson item) {
        var canonical = item.snapshot().canonical();
        if (canonical == null) return null;
        return projection.project(item.releaseId(), canonical, ref -> references.readableLabel(courseId, ref));
    }

    public Lesson legacyView(int courseId, VersionedLesson version) {
        return legacyView(version, sanitize(courseId, version));
    }

    public Lesson legacyView(VersionedLesson version, R19StudentProjection.Projection safe) {
        var item = version.snapshot();
        var row = new Lesson();
        row.setId(item.lessonId());
        row.setChapterId(item.chapterId());
        row.setTitle(item.title());
        row.setDuration(item.duration());
        row.setResourceType(item.resourceType());
        row.setResourceUrl(item.resourceUrl());
        row.setVideoUrl(item.videoUrl());
        row.setVideoResourceId(item.videoResourceId());
        row.setStatus(1);
        if (item.canonical() == null) row.setContent(item.legacyContent());
        else {
            row.setContent(safe == null ? "" : safe.lesson().path("blocks").valueStream().filter(block -> "markdown".equals(block.path("type").asText()))
                    .map(block -> block.path("content").asText()).collect(Collectors.joining("\n\n")));
        }
        return row;
    }

    public Lesson legacyView(int courseId, int lessonId, Integer classId) {
        var pointer = studentPointer(courseId, classId);
        return pointer == null ? null : legacyView(courseId, visible(pointer, lessonId));
    }

    public List<Lesson> legacyChapterLessons(int courseId, int chapterId, Integer classId) {
        var pointer = studentPointer(courseId, classId);
        return pointer == null ? null : index(pointer).stream().filter(item -> item.snapshot().chapterId() == chapterId)
                .map(item -> legacyView(courseId, item)).toList();
    }

    public List<Chapter> legacyChapters(int courseId, Integer classId) {
        var pointer = studentPointer(courseId, classId);
        if (pointer == null) return null;
        var chapters = new LinkedHashMap<Integer, Chapter>();
        for (var version : index(pointer)) {
            var item = version.snapshot();
            if (chapters.containsKey(item.chapterId())) continue;
            var row = new Chapter();
            row.setId(item.chapterId());
            row.setCourseId(courseId);
            row.setTitle(item.chapterTitle());
            row.setDescription(item.chapterDescription());
            row.setStatus(1);
            chapters.put(row.getId(), row);
        }
        return List.copyOf(chapters.values());
    }

    /** Shared by legacy progress, comment, and media entry points that only carry a physical lesson ID. */
    public void requireVisibleStudentLesson(int courseId, int lessonId, Integer classId) {
        var pointer = studentPointer(courseId, classId);
        if (pointer != null) visible(pointer, lessonId);
    }

    public Map<String, Object> source(int courseId, int lessonId, Integer classId, String refId) {
        var ref = resolveReference(courseId, lessonId, classId, refId);
        if (ref.chunkId() != null) {
            var result = rag.courseChunk(courseId, ref.chunkId());
            if (!"200".equals(result.getCode()) || !(result.getData() instanceof RagSearchHit hit)
                    || !Objects.equals(hit.documentId(), ref.documentId()) || !Objects.equals(hit.documentVersion(), ref.version())) {
                throw problem("403", "该出处当前不可查看");
            }
            return Map.of("title", hit.title(), "content", hit.content());
        }
        var result = rag.courseContent(courseId, ref.documentId(), ref.version());
        if (!"200".equals(result.getCode()) || !(result.getData() instanceof Map<?, ?> doc)
                || !(doc.get("chunks") instanceof List<?> chunks)) throw problem("403", "该出处当前不可查看");
        String excerpt = chunks.stream().filter(RagSearchHit.class::isInstance).map(RagSearchHit.class::cast)
                .filter(hit -> Objects.equals(hit.page(), ref.page())).map(RagSearchHit::content).collect(Collectors.joining("\n\n"));
        if (excerpt.isBlank()) throw problem("404", "该出处当前不可查看");
        return Map.of("title", Objects.toString(doc.get("title"), "课程资料"), "content", excerpt);
    }

    public NativeRagService.OriginalFile download(int courseId, int lessonId, Integer classId, String refId) {
        var ref = resolveReference(courseId, lessonId, classId, refId);
        return rag.courseOriginalFile(courseId, ref.documentId(), ref.version());
    }

    private R19StudentProjection.Reference resolveReference(int courseId, int lessonId, Integer classId, String refId) {
        var item = visible(requiredPointer(courseId, classId), lessonId);
        var content = sanitize(courseId, item);
        var ref = content == null ? null : content.resolvedReferences().get(refId);
        if (ref == null) throw problem("404", "该出处当前不可查看");
        return ref;
    }

    private Pointer requiredPointer(int courseId, Integer classId) {
        if (!permissions.isStudent(permissions.currentUser())) throw problem("403", "请从所属教学班打开课时");
        var pointer = studentPointer(courseId, classId);
        if (pointer == null) throw problem("404", "该课程尚未启用互动课件版本");
        return pointer;
    }

    private VersionedLesson visible(Pointer pointer, int lessonId) {
        var item = store.lesson(pointer.releaseId(), lessonId);
        if (item == null) throw problem("404", "当前教学班的版本没有该课时");
        return item;
    }
}
