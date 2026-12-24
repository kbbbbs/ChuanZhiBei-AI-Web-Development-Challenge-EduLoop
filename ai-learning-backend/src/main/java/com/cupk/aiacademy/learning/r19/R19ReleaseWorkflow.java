package com.cupk.aiacademy.learning.r19;

import com.cupk.aiacademy.learning.r19.R19ReleaseStore.LessonSnapshot;
import com.cupk.aiacademy.preparation.PreparationModels;
import com.cupk.aiacademy.preparation.PreparationService;
import com.cupk.aiacademy.preparation.R19DraftStore;
import com.cupk.aiacademy.pojo.Chapter;
import com.cupk.aiacademy.pojo.Course;
import com.cupk.aiacademy.pojo.Lesson;
import com.cupk.aiacademy.mapper.ChapterMapper;
import com.cupk.aiacademy.mapper.CourseMapper;
import com.cupk.aiacademy.mapper.LessonMapper;
import com.cupk.aiacademy.service.PermissionService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static com.cupk.aiacademy.learning.r19.R19ReleaseStore.problem;

@Service
public class R19ReleaseWorkflow {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final PreparationService preparations;
    private final R19DraftStore drafts;
    private final R19DraftEditor editor;
    private final R19StudentProjection projection;
    private final R19ReferenceAccess references;
    private final R19ReleaseStore store;
    private final CourseMapper courses;
    private final ChapterMapper chapters;
    private final LessonMapper lessons;
    private final PermissionService permissions;

    public R19ReleaseWorkflow(JdbcTemplate db, ObjectMapper json, PreparationService preparations, R19DraftStore drafts,
                              R19DraftEditor editor, R19StudentProjection projection, R19ReferenceAccess references,
                              R19ReleaseStore store, CourseMapper courses, ChapterMapper chapters, LessonMapper lessons,
                              PermissionService permissions) {
        this.db = db;
        this.json = json;
        this.preparations = preparations;
        this.drafts = drafts;
        this.editor = editor;
        this.projection = projection;
        this.references = references;
        this.store = store;
        this.courses = courses;
        this.chapters = chapters;
        this.lessons = lessons;
        this.permissions = permissions;
    }

    public record Options(Map<String, Integer> replacements, List<Integer> classIds, Integer baseClassId) {
        public Options(Map<String, Integer> replacements, List<Integer> classIds) {
            this(replacements, classIds, null);
        }
    }
    public record PublishOptions(String releaseId, List<Integer> classIds, boolean rollback) {}
    public record Confirm(String previewToken, String requestId) {}
    public record SaveDraft(String draftName, Integer expectedVersion, Map<String, Integer> lessonRevisions,
                            Boolean wholeCourse) {
        public SaveDraft(String name, Integer version, Map<String, Integer> revisions) {
            this(name, version, revisions, null);
        }
    }
    private record Draft(PreparationModels.View view, Integer courseId, Map<String, R19DraftStore.Snapshot> snapshots) {
        boolean interactive() { return Integer.valueOf(2).equals(view.getConfig().getLessonContentSchemaVersion()); }
        PreparationModels.LessonDraft markdown(String key) {
            return view.getLessons().stream().filter(l -> key.equals(l.getLessonKey())).findFirst().orElse(null);
        }
    }
    private record ClassChoice(int id, String name, Integer courseId, int owner, boolean open, int pointerVersion) {}

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PreparationModels.View saveDraft(long projectId, SaveDraft request) {
        String name = request == null || request.draftName() == null ? "" : request.draftName().strip();
        if (name.isEmpty() || name.length() > 100 || name.chars().anyMatch(Character::isISOControl))
            throw problem("422", "请填写 1 到 100 字的草稿名称");
        permissions.requireTeacherOrAdmin();
        var owner = permissions.currentUser().getUserId();
        if (db.queryForList("SELECT id FROM t_ai_preparation WHERE id=? AND teacher_id=? FOR UPDATE",
                Long.class, projectId, owner).isEmpty()) throw problem("404", "找不到备课草稿");
        var draft = draft(projectId);
        var view = draft.view();
        if (draft.courseId() == null || !"DRAFT".equals(view.getProjectStatus()) || view.getLessons().isEmpty()
                || Set.of("RUNNING", "WAITING", "RECOVERING_R19").contains(view.getGenerationStatus())) {
            throw problem("422", "请等待课时生成完成后保存草稿");
        }
        if (!Objects.equals(view.getVersion(), request.expectedVersion())
                || !R19DraftStore.revisions(view).equals(request.lessonRevisions())) {
            throw problem("409", "课时或草稿已发生变化，请重新核对后保存");
        }
        boolean courseDraft = request.wholeCourse() == null ? view.isCourseDraft() : request.wholeCourse();
        if (view.isDraftSaved() && name.equals(view.getDraftName()) && courseDraft == view.isCourseDraft()) return view;
        view.setCourseDraft(courseDraft);
        db.update("UPDATE t_ai_preparation SET version=version+1,updated_at=CURRENT_TIMESTAMP WHERE id=?", projectId);
        view.setVersion(view.getVersion()+1);
        drafts.saveName(view, name);
        return view;
    }

    public Map<String, Object> application(long projectId) {
        var draft = draft(projectId);
        var info = new LinkedHashMap<String, Object>();
        info.put("courseId", draft.courseId());
        info.put("draftName", draft.view().getDraftName());
        info.put("links", store.lessonLinks(projectId));
        info.put("chapters", draft.view().getOutline() == null ? List.of() : draft.view().getOutline().getChapters());
        info.put("existingLessons", draft.courseId() == null ? List.of() : legacy(draft.courseId()).stream()
                .map(item -> Map.of("id", item.lessonId(), "title", item.title(), "chapterTitle", item.chapterTitle())).toList());
        info.put("classes", choices(draft.courseId(), draft.view().getTeacherId()));
        info.put("releases", draft.courseId() == null ? List.of() : store.releases(draft.courseId()));
        info.put("blockers", blockers(draft));
        return info;
    }

    public Map<String, Object> previewApply(long projectId, Options request) {
        var draft = draft(projectId);
        var options = options(request);
        rejectBlockers(blockers(draft));
        validateReplacements(draft, options.replacements());
        var chosen = chosenClasses(draft.courseId(), draft.view().getTeacherId(), options.classIds());
        var state = applyState(draft, options, chosen);
        String token = store.preview(draft.view().getTeacherId(), projectScope(projectId), state);
        return Map.of("previewToken", token, "classIds", options.classIds(), "lessons", summaries(draft),
                "replacements", options.replacements(), "pointerVersions", versions(chosen));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public JsonNode apply(long projectId, Confirm request) {
        requireCommand(request);
        var owner = draft(projectId).view().getTeacherId();
        if (db.queryForList("SELECT id FROM t_ai_preparation WHERE id=? AND teacher_id=? FOR UPDATE", Long.class, projectId, owner).isEmpty()) {
            throw problem("404", "互动备课草稿不存在");
        }
        var scope = projectScope(projectId);
        var fingerprint = store.fingerprint(request);
        var receipt = store.receipt(owner, scope, request.requestId(), fingerprint);
        if (receipt != null) return receipt;
        var draft = draft(projectId);
        if (draft.courseId() != null) lockCourse(draft.courseId(), owner);
        var preview = store.requirePreview(owner, scope, request.previewToken());
        Options options = options(json.convertValue(preview.path("options"), Options.class));
        rejectBlockers(blockers(draft));
        validateReplacements(draft, options.replacements());
        var locked = lockClasses(draft.courseId(), options.classIds());
        var chosen = chosenClasses(draft.courseId(), owner, options.classIds());
        if (!preview.equals(applyState(draft, options, chosen))) throw problem("409", "草稿、课程或教学班已变化，请重新预览");
        int courseId = draft.courseId() == null ? createCourse(draft) : draft.courseId();
        String head = preview.path("baseRelease").asText();
        if (head.isBlank()) head = initializeBaseline(courseId, locked);
        var replacementIdentity = new TreeMap<String, Integer>();
        var selectedKeys = summaries(draft).stream().map(row -> row.get("lessonKey")).collect(Collectors.toSet());
        for (var link : store.lessonLinks(projectId)) {
            if (!link.newAnchor() && selectedKeys.contains(link.lessonKey())) replacementIdentity.put(link.lessonKey(), link.lessonId());
        }
        replacementIdentity.putAll(options.replacements());
        String draftKey = store.fingerprint(List.of(preview.path("draftKey"), replacementIdentity));
        var parent = store.release(courseId, head);
        String candidate = Objects.equals(parent.projectId(), projectId) && draftKey.equals(parent.draftKey())
                ? parent.id() : buildCandidate(draft, courseId, head, options.replacements(), draftKey);
        if (!options.classIds().isEmpty()) activate(courseId, owner, candidate, options.classIds());
        var result = json.createObjectNode().put("courseId", courseId).put("courseReleaseId", candidate);
        result.set("classIds", json.valueToTree(options.classIds()));
        store.saveReceipt(owner, scope, request.requestId(), fingerprint, result, request.previewToken());
        return result;
    }

    public record CourseVersion(Long projectId, String versionKey, String title, LocalDateTime createdAt,
                                int chapterCount, int lessonCount) {}
    public record ClassVersions(int courseId, int classId, int pointerVersion, CourseVersion current,
                                List<CourseVersion> versions) {}
    public record SwitchVersion(long projectId, String versionKey, Integer pointerVersion, String requestId) {}

    private ClassChoice courseGroup(int courseId, int classId, int owner) {
        var group = chosenClasses(courseId, owner, List.of(classId)).getFirst();
        if (!Objects.equals(group.courseId(), courseId)) throw problem("403", "本班不属于该课程");
        return group;
    }

    private static boolean savedVersion(PreparationModels.View view) {
        if (!view.isDraftSaved() || !view.isCourseDraft() || !"DRAFT".equals(view.getProjectStatus())
                || view.getDraftName() == null || view.getOutline() == null || view.getLessons().isEmpty()
                || Set.of("RUNNING", "WAITING", "RECOVERING_R19").contains(view.getGenerationStatus())) return false;
        var chapters = view.getOutline().getChapters();
        if (chapters.isEmpty() || chapters.stream().anyMatch(chapter -> chapter.getLessons().isEmpty())) return false;
        var keys = chapters.stream().flatMap(c -> c.getLessons().stream()).map(l -> l.getLessonKey()).toList();
        var actual = view.getLessons().stream().map(l -> l.getLessonKey()).collect(Collectors.toSet());
        if (keys.size() != actual.size() || actual.size() != view.getLessons().size()
                || !actual.equals(new java.util.HashSet<>(keys))) return false;
        boolean interactive = Integer.valueOf(2).equals(view.getConfig().getLessonContentSchemaVersion());
        return view.getLessons().stream().allMatch(l -> !"FAILED".equals(l.getStatus()) && (interactive
                ? Boolean.TRUE.equals(l.getReviewed()) && l.getR19Revision() != null
                : l.getContentMd() != null && !l.getContentMd().isBlank()));
    }

    private CourseVersion versionOf(PreparationModels.View view) {
        // The same project might previously have been merged into an older, longer course.
        String key = store.fingerprint(List.of("whole-course", view.getId(), view.getVersion(),
                view.getDraftName(), R19DraftStore.revisions(view)));
        var chapters = view.getOutline().getChapters();
        return new CourseVersion(view.getId(), key, view.getDraftName(), view.getCreatedAt(),
                (int) chapters.stream().filter(c -> !c.getLessons().isEmpty()).count(),
                chapters.stream().mapToInt(c -> c.getLessons().size()).sum());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ClassVersions classVersions(int courseId, int classId) {
        permissions.requireCourseContentTeacher(courseId);
        var group = courseGroup(courseId, classId, permissions.currentUser().getUserId());
        var pointer = store.pointer(courseId, classId);
        var live = pointer == null ? null : store.release(courseId, pointer.releaseId());
        CourseVersion current = null;
        if (group.open()) {
            var items = live == null ? legacy(courseId) : store.lessons(live.id()).stream()
                    .map(R19ReleaseStore.VersionedLesson::snapshot).toList();
            String title = live == null || "BASELINE".equals(live.state()) ? "原始课程" :
                    Objects.toString(live.draftName(), "已发布课程");
            current = new CourseVersion(live == null ? null : live.projectId(), live == null ? null : live.draftKey(),
                    title, live == null ? null : live.createdAt(),
                    (int) items.stream().map(LessonSnapshot::chapterId).distinct().count(), items.size());
        }
        var available = preparations.list(courseId).stream().filter(R19ReleaseWorkflow::savedVersion)
                .map(this::versionOf).filter(v -> !group.open() || live == null || !v.versionKey().equals(live.draftKey()))
                .toList();
        return new ClassVersions(courseId, classId, group.pointerVersion(), current, available);
    }

    record PreviewSource(Long projectId, String versionKey, String releaseId,
                         List<R19ReleaseStore.VersionedLesson> lessons) {}

    // Called inside the preview service's read-only transaction, including on every trial answer.
    PreviewSource previewSource(int courseId, int classId, int pointerVersion, Long projectId, String versionKey) {
        permissions.requireCourseContentTeacher(courseId);
        var group = courseGroup(courseId, classId, permissions.currentUser().getUserId());
        if (group.pointerVersion() != pointerVersion) throw problem("409", "本班当前版本已变化，请重新选择");
        if ((projectId == null) != (versionKey == null)) throw problem("422", "请选择完整的备课版本");
        if (projectId == null) {
            if (!group.open()) throw problem("404", "本班尚未开放课程");
            var pointer = store.pointer(courseId, classId);
            if (pointer == null) {
                var lessons = legacy(courseId).stream()
                        .map(item -> new R19ReleaseStore.VersionedLesson("original-" + item.lessonId(), item)).toList();
                return new PreviewSource(null, null, "original", lessons);
            }
            var live = store.release(courseId, pointer.releaseId());
            return new PreviewSource(live.projectId(), live.draftKey(), live.id(), store.lessons(live.id()));
        }

        var draft = selectedDraft(courseId, projectId, versionKey);
        var items = new ArrayList<R19ReleaseStore.VersionedLesson>();
        int chapterId = 0;
        for (var chapter : draft.view().getOutline().getChapters()) {
            --chapterId;
            for (var outline : chapter.getLessons()) {
                // Negative ordinals are stable within this exact saved version and cannot address a live lesson.
                int lessonId = -(items.size() + 1);
                var item = draftSnapshot(draft, chapter, outline, chapterId, lessonId);
                items.add(new R19ReleaseStore.VersionedLesson("preview-" + versionKey + lessonId, item));
            }
        }
        if (items.isEmpty()) throw problem("422", "该版本没有可预览课时");
        return new PreviewSource(projectId, versionKey, "preview-" + versionKey, items);
    }

    private Draft selectedDraft(int courseId, long projectId, String versionKey) {
        var draft = draft(projectId);
        if (!Objects.equals(draft.view().getConfig().getTargetCourseId(), courseId))
            throw problem("403", "该版本不属于本课程");
        if (!savedVersion(draft.view()) || !versionKey.equals(versionOf(draft.view()).versionKey()))
            throw problem("409", "备课版本已变化，请重新选择");
        return draft;
    }

    private LessonSnapshot draftSnapshot(Draft draft, PreparationModels.ChapterDraft chapter,
                                         PreparationModels.LessonDraft outline, int chapterId, int lessonId) {
        var key = outline.getLessonKey();
        var stored = draft.interactive() ? draft.snapshots().get(key) : null;
        var markdown = draft.interactive() ? null : draft.markdown(key);
        if (draft.interactive() ? stored == null || stored.draft() == null || stored.error() != null
                : markdown == null || markdown.getContentMd() == null || markdown.getContentMd().isBlank())
            throw problem("422", "请先补齐课时「" + outline.getTitle() + "」");
        return new LessonSnapshot(lessonId, chapterId, chapter.getTitle(), chapter.getDescription(),
                stored == null ? markdown.getTitle() : stored.draft().title(), duration(outline),
                "markdown", null, null, null, markdown == null ? null : markdown.getContentMd(),
                stored == null ? null : editor.canonical(stored.draft()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public JsonNode switchVersion(int courseId, int classId, SwitchVersion request) {
        permissions.requireCourseContentTeacher(courseId);
        if (request == null || request.projectId() <= 0 || request.versionKey() == null || request.pointerVersion() == null
                || request.requestId() == null || !request.requestId().matches("[a-zA-Z0-9_-]{8,80}"))
            throw problem("422", "请先选择要发布的版本");
        int owner = permissions.currentUser().getUserId();
        long projectId = request.projectId();
        // Keep the same lock order as editing and legacy publication.
        if (db.queryForList("SELECT id FROM t_ai_preparation WHERE id=? AND teacher_id=? FOR UPDATE",
                Long.class, projectId, owner).isEmpty()) throw problem("404", "找不到备课版本");
        lockCourse(courseId, owner);
        var locked = lockClasses(courseId, List.of());
        var group = courseGroup(courseId, classId, owner);
        String scope = "class-version-" + courseId + "-" + classId;
        String fingerprint = store.fingerprint(request);
        var receipt = store.receipt(owner, scope, request.requestId(), fingerprint);
        if (receipt != null) return receipt;
        if (group.pointerVersion() != request.pointerVersion())
            throw problem("409", "本班当前版本已变化，请重新选择");
        var draft = selectedDraft(courseId, projectId, request.versionKey());
        rejectBlockers(blockers(draft));
        var releaseId = store.releases(courseId).stream()
                .filter(r -> !r.state().equals("WITHDRAWN") && Objects.equals(r.projectId(), projectId)
                        && request.versionKey().equals(r.draftKey()))
                .map(R19ReleaseStore.Release::id).findFirst().orElse(null);
        if (releaseId == null) {
            var head = store.head(courseId);
            if (head == null) head = initializeBaseline(courseId, locked);
            var pointer = store.pointer(courseId, classId);
            releaseId = store.createRelease(courseId, projectId, pointer == null ? head : pointer.releaseId(),
                    "CANDIDATE", request.versionKey(), wholeCourse(courseId, draft));
            store.setHead(courseId, releaseId);
        }
        activate(courseId, owner, releaseId, List.of(classId));
        var result = json.createObjectNode().put("courseId", courseId).put("classId", classId)
                .put("courseReleaseId", releaseId);
        store.saveReceipt(owner, scope, request.requestId(), fingerprint, result, null);
        return result;
    }

    // Only the selected outline determines membership and order. A prior release is never copied here.
    private List<LessonSnapshot> wholeCourse(int courseId, Draft draft) {
        long projectId = draft.view().getId();
        var links = store.lessonLinks(projectId).stream().collect(Collectors.toMap(
                R19ReleaseStore.LessonLink::lessonKey, R19ReleaseStore.LessonLink::lessonId));
        var items = new ArrayList<LessonSnapshot>();
        for (var chapter : draft.view().getOutline().getChapters()) {
            if (chapter.getLessons().isEmpty()) continue;
            int chapterId = anchorChapter(projectId, courseId, chapter);
            for (var outline : chapter.getLessons()) {
                String key = outline.getLessonKey();
                Integer lessonId = links.get(key);
                if (lessonId == null) {
                    lessonId = anchorLesson(chapterId, outline);
                    store.linkLesson(projectId, key, lessonId, true);
                }
                items.add(draftSnapshot(draft, chapter, outline, chapterId, lessonId));
            }
        }
        if (items.isEmpty()) throw problem("422", "该版本没有可发布课时");
        return items;
    }

    private String initializeBaseline(int courseId, List<Map<String, Object>> locked) {
        String head = store.createRelease(courseId, null, null, "BASELINE", null, legacy(courseId));
        store.setHead(courseId, head);
        if (Integer.valueOf(1).equals(courses.selectById(courseId).getStatus())) {
            for (var row : locked) if (Objects.equals(number(row.get("course_id")), courseId) && flag(row.get("course_open"))
                    && Objects.equals(number(row.get("status")), 1)) store.switchPointer(courseId, number(row.get("id")), head);
        }
        return head;
    }

    public Map<String, Object> publication(int courseId) {
        permissions.requireCourseContentTeacher(courseId);
        var teacherId = permissions.currentUser().getUserId();
        var choices = choices(courseId, teacherId);
        var history = new LinkedHashMap<Integer, List<String>>();
        for (var choice : choices) history.put(choice.id(), db.queryForList("""
                SELECT DISTINCT release_id FROM r19_publication_period WHERE course_id=? AND class_id=?
                """, String.class, courseId, choice.id()));
        return Map.of("classes", choices, "releases", store.releases(courseId), "history", history,
                "active", choices.stream().map(choice -> store.pointer(courseId, choice.id())).filter(Objects::nonNull).toList());
    }

    public Map<String, Object> previewPublish(int courseId, PublishOptions request) {
        permissions.requireCourseContentTeacher(courseId);
        var owner = permissions.currentUser().getUserId();
        var options = publishOptions(request);
        var classes = chosenClasses(courseId, owner, options.classIds());
        validatePublication(courseId, options);
        String token = store.preview(owner, courseScope(courseId), publishState(courseId, options, classes));
        return Map.of("previewToken", token, "classIds", options.classIds(), "courseReleaseId", options.releaseId(),
                "rollback", options.rollback(), "pointerVersions", versions(classes));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public JsonNode publish(int courseId, Confirm request, boolean rollback) {
        requireCommand(request);
        permissions.requireCourseContentTeacher(courseId);
        var owner = permissions.currentUser().getUserId();
        lockCourse(courseId, owner);
        String scope = courseScope(courseId);
        String fingerprint = store.fingerprint(List.of(request, rollback));
        var receipt = store.receipt(owner, scope, request.requestId(), fingerprint);
        if (receipt != null) return receipt;
        var preview = store.requirePreview(owner, scope, request.previewToken());
        var options = publishOptions(json.convertValue(preview.path("options"), PublishOptions.class));
        if (options.rollback() != rollback) throw problem("409", "确认操作与预览类型不一致");
        lockClasses(courseId, options.classIds());
        var chosen = chosenClasses(courseId, owner, options.classIds());
        if (!preview.equals(publishState(courseId, options, chosen))) throw problem("409", "课程或教学班已变化，请重新预览");
        validatePublication(courseId, options);
        activate(courseId, owner, options.releaseId(), options.classIds());
        var result = json.createObjectNode().put("courseId", courseId).put("courseReleaseId", options.releaseId()).put("rollback", rollback);
        result.set("classIds", json.valueToTree(options.classIds()));
        store.saveReceipt(owner, scope, request.requestId(), fingerprint, result, request.previewToken());
        return result;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> withdraw(long projectId, String releaseId) {
        var draft = draft(projectId);
        if (draft.courseId() == null) throw problem("404", "草稿尚无候选");
        lockCourse(draft.courseId(), draft.view().getTeacherId());
        if (releaseId == null) releaseId = store.head(draft.courseId());
        if (releaseId == null || !Objects.equals(store.release(draft.courseId(), releaseId).projectId(), projectId)) {
            throw problem("404", "此候选不属于当前草稿");
        }
        store.withdraw(draft.courseId(), releaseId);
        return Map.of("courseId", draft.courseId(), "courseReleaseId", releaseId, "withdrawn", true);
    }

    private Draft draft(long id) {
        var view = preparations.get(id);
        boolean interactive = Integer.valueOf(2).equals(view.getConfig().getLessonContentSchemaVersion());
        if (!interactive && view.getConfig().getTargetCourseId() == null) throw problem("404", "课程备课草稿不存在");
        permissions.requireTeacherOrAdmin();
        if (!permissions.isTeacher(permissions.currentUser())) throw problem("403", "仅课程教师可以应用互动课件");
        Integer linked = store.linkedCourse(id);
        Integer configured = view.getConfig().getTargetCourseId();
        if (linked != null && configured != null && !linked.equals(configured)) throw problem("409", "备课课程关联已变化");
        Integer courseId = configured == null ? linked : configured;
        if (courseId != null) permissions.requireCourseContentTeacher(courseId);
        return new Draft(view, courseId, interactive ? drafts.current(id) : Map.of());
    }

    private List<String> blockers(Draft draft) {
        var result = new ArrayList<String>();
        if (draft.view().getOutline() == null || draft.view().getOutline().getChapters().isEmpty()) return List.of("请先生成章节和课时");
        if (Set.of("RUNNING", "WAITING", "RECOVERING_R19").contains(draft.view().getGenerationStatus())) result.add("备课任务尚未结束");
        if ((draft.view().getDraftName() != null || !draft.interactive()) && !draft.view().isDraftSaved())
            result.add("请在智能备课保存最新草稿");
        for (var chapter : draft.view().getOutline().getChapters()) for (var lesson : chapter.getLessons()) {
            if (!draft.interactive()) {
                var md = draft.markdown(lesson.getLessonKey());
                if (md == null || md.getContentMd() == null || md.getContentMd().isBlank() || "FAILED".equals(md.getStatus()))
                    result.add("请补齐课时「" + lesson.getTitle() + "」的正文");
                continue;
            }
            var stored = draft.snapshots().get(lesson.getLessonKey());
            if (stored == null || !editor.isReviewed(stored.draft()) || stored.error() != null) {
                result.add("请处理并审核课时「" + lesson.getTitle() + "」");
                continue;
            }
            var required = projection.requiredSources(editor.canonical(stored.draft()));
            if (required.stream().anyMatch(ref -> draft.courseId() == null || references.readableLabel(draft.courseId(), ref) == null)) {
                result.add("课时「" + lesson.getTitle() + "」有未授权的必需资料");
            }
        }
        return result;
    }

    private List<Map<String, Object>> summaries(Draft draft) {
        return draft.view().getOutline().getChapters().stream().flatMap(chapter -> chapter.getLessons().stream())
                .map(lesson -> {
                    if (!draft.interactive()) return Map.<String, Object>of("lessonKey", lesson.getLessonKey(),
                            "title", draft.markdown(lesson.getLessonKey()).getTitle(), "revision", draft.view().getVersion());
                    var snapshot = draft.snapshots().get(lesson.getLessonKey());
                    return Map.<String, Object>of("lessonKey", lesson.getLessonKey(), "title", snapshot.draft().title(),
                            "revision", snapshot.revision());
                }).toList();
    }

    // A class may still be using an earlier release, particularly after a rollback.
    private String baseRelease(Draft draft, Options options, List<ClassChoice> chosen) {
        Integer courseId = draft.courseId();
        Integer base = options.baseClassId();
        if (base != null) {
            if (courseId == null || base <= 0 || !chosen.isEmpty()) throw problem("422", "仅应用到已有课程时可指定参考教学班");
            var source = chosenClasses(courseId, draft.view().getTeacherId(), List.of(base)).getFirst();
            if (!courseId.equals(source.courseId())) throw problem("403", "参考教学班不属于本课程");
        } else if (chosen.size() == 1) {
            base = chosen.getFirst().id();
        }
        if (courseId == null) return null;
        var pointer = base == null ? null : store.pointer(courseId, base);
        return pointer == null ? store.head(courseId) : pointer.releaseId();
    }

    private JsonNode applyState(Draft draft, Options options, List<ClassChoice> chosen) {
        var result = json.createObjectNode();
        result.put("baseRelease", Objects.toString(baseRelease(draft, options, chosen), ""));
        result.set("options", json.valueToTree(options));
        result.put("draftKey", store.fingerprint(List.of(draft.view().getVersion(), summaries(draft), draft.view().getOutline())));
        result.put("courseStamp", draft.courseId() == null ? "" : courseStamp(draft.courseId()));
        result.set("pointers", json.valueToTree(versions(chosen)));
        return result;
    }

    private JsonNode publishState(int courseId, PublishOptions options, List<ClassChoice> chosen) {
        var result = json.createObjectNode().put("courseStamp", courseStamp(courseId));
        result.set("options", json.valueToTree(options));
        result.set("pointers", json.valueToTree(versions(chosen)));
        return result;
    }

    private String courseStamp(int id) {
        return store.fingerprint(List.of(db.queryForList("SELECT status,setup_stage,workflow_version FROM t_course WHERE id=?", id),
                Objects.toString(store.head(id), ""), store.managed(id) ? List.of() : legacy(id)));
    }

    private static Map<Integer, Integer> versions(List<ClassChoice> classes) {
        return classes.stream().collect(Collectors.toMap(ClassChoice::id, ClassChoice::pointerVersion, (a,b) -> a, TreeMap::new));
    }

    private List<ClassChoice> choices(Integer courseId, int teacher) {
        return db.query("""
                SELECT id,class_name,course_id,teacher_id,course_open FROM t_teaching_class
                WHERE status=1 AND teacher_id=? AND (course_id IS NULL OR course_id=?) ORDER BY id
                """, (row, index) -> {
            int id = row.getInt("id");
            return new ClassChoice(id, row.getString("class_name"), row.getObject("course_id", Integer.class),
                    row.getInt("teacher_id"), row.getBoolean("course_open"), courseId == null ? 0 : store.pointerVersion(courseId, id));
        }, teacher, courseId);
    }

    private List<ClassChoice> chosenClasses(Integer courseId, int teacher, List<Integer> ids) {
        if (ids.isEmpty()) return List.of();
        var chosen = choices(courseId, teacher).stream().filter(item -> ids.contains(item.id())).toList();
        if (chosen.size() != ids.size()) throw problem("403", "有教学班不可操作或已关联另一门课程");
        return chosen;
    }

    private void lockCourse(int courseId, int teacherId) {
        var rows = db.queryForList("SELECT status,teacher_id,setup_stage FROM t_course WHERE id=? FOR UPDATE", courseId);
        if (rows.isEmpty() || !Objects.equals(number(rows.getFirst().get("teacher_id")), teacherId)) throw problem("403", "无权管理该课程");
        if (Integer.valueOf(0).equals(number(rows.getFirst().get("status")))) throw problem("409", "归档课程不能更新发布");
    }

    private List<Map<String, Object>> lockClasses(Integer courseId, List<Integer> ids) {
        var args = new ArrayList<Object>();
        args.add(courseId);
        args.addAll(ids);
        String selected = ids.isEmpty() ? "" : " OR id IN (" + String.join(",", java.util.Collections.nCopies(ids.size(), "?")) + ")";
        return db.queryForList("SELECT id,course_id,course_open,status FROM t_teaching_class WHERE course_id=?" + selected
                + " ORDER BY id FOR UPDATE", args.toArray());
    }

    private void validatePublication(int courseId, PublishOptions options) {
        var release = store.release(courseId, options.releaseId());
        if ("WITHDRAWN".equals(release.state())) throw problem("409", "候选已撤回");
        if (options.rollback()) for (int classId : options.classIds()) {
            if (!store.hasHistory(courseId, classId, options.releaseId()) || store.pointer(courseId, classId) == null)
                throw problem("409", "目标班从未使用此版本，或已取消开放");
        }
        var items = store.lessons(options.releaseId());
        if (items.isEmpty()) throw problem("422", "该版本没有可发布课时");
        for (var item : items) {
            var canonical = item.snapshot().canonical();
            if (canonical != null && projection.requiredSources(canonical).stream()
                    .anyMatch(ref -> references.readableLabel(courseId, ref) == null)) {
                throw problem("422", "版本含失效的必需资料，请修复来源后发布");
            }
        }
    }

    private void activate(int courseId, int owner, String releaseId, List<Integer> ids) {
        var course = courses.selectById(courseId);
        if (!Set.of("CONTENT", "COMPLETED").contains(Objects.toString(course.getSetupStage(), ""))) {
            throw problem("422", "请先完成课程基本信息设置");
        }
        validatePublication(courseId, new PublishOptions(releaseId, ids, false));
        boolean changed = false;
        for (var item : chosenClasses(courseId, owner, ids)) {
            var current = store.pointer(courseId, item.id());
            changed |= current == null || !current.releaseId().equals(releaseId) || !item.open();
            store.switchPointer(courseId, item.id(), releaseId);
            db.update("UPDATE t_teaching_class SET course_id=?,course_open=TRUE WHERE id=?", courseId, item.id());
        }
        if (changed || !Integer.valueOf(1).equals(course.getStatus())) db.update("""
                UPDATE t_course SET status=1,setup_stage='COMPLETED',student_count=(SELECT COUNT(DISTINCT s.student_id) FROM t_class_student s
                JOIN t_teaching_class c ON c.id=s.class_id WHERE c.course_id=? AND c.course_open=TRUE AND c.status=1 AND s.status=1),
                workflow_version=workflow_version+1,updated_at=CURRENT_TIMESTAMP WHERE id=?
                """, courseId, courseId);
    }

    private int createCourse(Draft draft) {
        var config = draft.view().getConfig();
        var course = new Course();
        course.setTitle(config.getTitle());
        course.setDescription(Objects.requireNonNullElse(config.getDescription(), ""));
        course.setTeacherId(draft.view().getTeacherId());
        course.setTeacher(permissions.currentUser().getUsername());
        course.setCategoryId(config.getCategoryId());
        course.setDifficulty(config.getDifficulty());
        course.setStatus(2);
        course.setSetupStage("COMPLETED");
        course.setStudentCount(0);
        course.setViewCount(0);
        course.setRating(BigDecimal.ZERO);
        course.setCreatedAt(LocalDateTime.now());
        course.setUpdatedAt(course.getCreatedAt());
        courses.insert(course);
        store.linkCourse(draft.view().getId(), course.getId());
        return course.getId();
    }

    private List<LessonSnapshot> legacy(int courseId) {
        return db.query("""
                SELECT l.id AS lesson_id,l.chapter_id,c.title AS chapter_title,c.description AS chapter_description,
                  l.title,l.duration,l.resource_type,l.resource_url,l.video_url,l.video_resource_id,l.content
                FROM t_lesson l JOIN t_chapter c ON l.chapter_id=c.id
                WHERE c.course_id=? AND c.status=1 AND COALESCE(l.status,1)=1
                  AND NOT EXISTS (SELECT 1 FROM r19_preparation_lesson_link k WHERE k.lesson_id=l.id AND k.new_anchor=TRUE)
                ORDER BY c.sort_order,c.id,l.sort_order,l.id
                """, (row, index) -> new LessonSnapshot(row.getInt("lesson_id"), row.getInt("chapter_id"), row.getString("chapter_title"),
                row.getString("chapter_description"), row.getString("title"), row.getObject("duration", Integer.class),
                row.getString("resource_type"), row.getString("resource_url"), row.getString("video_url"),
                row.getObject("video_resource_id", Long.class), row.getString("content"), null), courseId);
    }

    private void validateReplacements(Draft draft, Map<String, Integer> replacements) {
        var ids = new HashSet<Integer>();
        var mapping = store.lessonLinks(draft.view().getId()).stream()
                .collect(Collectors.toMap(R19ReleaseStore.LessonLink::lessonKey, R19ReleaseStore.LessonLink::lessonId));
        var lessonKeys = summaries(draft).stream().map(row -> row.get("lessonKey")).collect(Collectors.toSet());
        var existing = draft.courseId() == null ? Set.<Integer>of() : legacy(draft.courseId()).stream()
                .map(LessonSnapshot::lessonId).collect(Collectors.toSet());
        replacements.forEach((key, value) -> {
            if (!lessonKeys.contains(key) || !existing.contains(value) || !ids.add(value)
                    || mapping.containsKey(key) && !mapping.get(key).equals(value)
                    || mapping.entrySet().stream().anyMatch(link -> !key.equals(link.getKey()) && Objects.equals(link.getValue(), value))) {
                throw problem("422", "请选择此课程内未被占用的原课时");
            }
        });
    }

    private String buildCandidate(Draft draft, int courseId, String parent, Map<String, Integer> replacements, String draftKey) {
        var byLesson = new LinkedHashMap<Integer, LessonSnapshot>();
        store.lessons(parent).forEach(item -> byLesson.put(item.snapshot().lessonId(), item.snapshot()));
        var parentLessons = new LinkedHashMap<>(byLesson);
        long projectId = draft.view().getId();
        var links = store.lessonLinks(projectId).stream().collect(Collectors.toMap(R19ReleaseStore.LessonLink::lessonKey, link -> link));
        var currentKeys = summaries(draft).stream().map(row -> row.get("lessonKey")).collect(Collectors.toSet());
        var legacyById = legacy(courseId).stream().collect(Collectors.toMap(LessonSnapshot::lessonId, item -> item));
        for (var link : links.values()) {
            if (link.newAnchor()) byLesson.remove(link.lessonId());
            else if (!currentKeys.contains(link.lessonKey()) && legacyById.containsKey(link.lessonId())) {
                byLesson.put(link.lessonId(), legacyById.get(link.lessonId()));
            }
        }
        for (var chapter : draft.view().getOutline().getChapters()) for (var outline : chapter.getLessons()) {
            var key = outline.getLessonKey();
            var content = draft.interactive() ? draft.snapshots().get(key).draft() : null;
            var markdown = draft.interactive() ? null : draft.markdown(key);
            var link = links.get(key);
            Integer lessonId = link == null ? replacements.get(key) : Integer.valueOf(link.lessonId());
            if (lessonId == null) {
                int chapterId = anchorChapter(projectId, courseId, chapter);
                lessonId = anchorLesson(chapterId, outline);
                store.linkLesson(projectId, key, lessonId, true);
            } else if (link == null) {
                store.linkLesson(projectId, key, lessonId, false);
            }
            var prior = parentLessons.get(lessonId);
            boolean anchored = link == null ? !replacements.containsKey(key) : link.newAnchor();
            int chapterId = prior != null ? prior.chapterId() : lessons.selectById(lessonId).getChapterId();
            var source = prior == null ? legacyById.get(lessonId) : prior;
            byLesson.put(lessonId, new LessonSnapshot(lessonId, chapterId,
                    anchored || source == null ? chapter.getTitle() : source.chapterTitle(),
                    anchored || source == null ? chapter.getDescription() : source.chapterDescription(),
                    content == null ? markdown.getTitle() : content.title(), anchored || source == null ? duration(outline) : source.duration(),
                    source == null ? "markdown" : source.resourceType(), source == null ? null : source.resourceUrl(),
                    source == null ? null : source.videoUrl(), source == null ? null : source.videoResourceId(),
                    markdown == null ? null : markdown.getContentMd(), content == null ? null : editor.canonical(content)));
        }
        String id = store.createRelease(courseId, projectId, parent, "CANDIDATE", draftKey, List.copyOf(byLesson.values()));
        store.setHead(courseId, id);
        return id;
    }

    private int anchorChapter(long projectId, int courseId, PreparationModels.ChapterDraft chapter) {
        Integer id = store.linkedChapter(projectId, chapter.getChapterKey());
        if (id != null) return id;
        var row = new Chapter();
        row.setCourseId(courseId);
        row.setTitle("互动课件");
        row.setSortOrder(chapter.getSortOrder());
        row.setStatus(1);
        row.setCreatedAt(LocalDateTime.now());
        row.setUpdatedAt(row.getCreatedAt());
        chapters.insert(row);
        store.linkChapter(projectId, chapter.getChapterKey(), row.getId());
        return row.getId();
    }

    private int anchorLesson(int chapterId, PreparationModels.LessonDraft outline) {
        var row = new Lesson();
        row.setChapterId(chapterId);
        row.setTitle("互动课时");
        row.setContent("");
        row.setResourceType("markdown");
        row.setDuration(duration(outline));
        row.setSortOrder(outline.getSortOrder());
        row.setStatus(1);
        row.setViewCount(0);
        row.setCreatedAt(LocalDateTime.now());
        row.setUpdatedAt(row.getCreatedAt());
        lessons.insert(row);
        return row.getId();
    }

    private static Options options(Options form) {
        if (form == null) return new Options(Map.of(), List.of());
        var replacements = form.replacements() == null ? Map.<String,Integer>of() : new TreeMap<>(form.replacements());
        if (replacements.values().stream().anyMatch(Objects::isNull)) throw problem("422", "替换课时编号无效");
        return new Options(replacements, classIds(form.classIds()), form.baseClassId());
    }

    private static PublishOptions publishOptions(PublishOptions form) {
        if (form == null || form.releaseId() == null || classIds(form.classIds()).isEmpty()) {
            throw problem("422", "请选择要发布的版本与教学班");
        }
        return new PublishOptions(form.releaseId(), classIds(form.classIds()), form.rollback());
    }

    private static List<Integer> classIds(List<Integer> value) {
        if (value == null) return List.of();
        if (value.size() > 200 || value.stream().anyMatch(id -> id == null || id <= 0)) throw problem("422", "教学班编号无效");
        return value.stream().distinct().sorted().toList();
    }

    private static void rejectBlockers(List<String> items) {
        if (!items.isEmpty()) throw problem("422", items.getFirst());
    }

    private static void requireCommand(Confirm request) {
        if (request == null || request.previewToken() == null || request.requestId() == null
                || !request.requestId().matches("[a-zA-Z0-9_-]{8,80}")) throw problem("422", "请提供最新预览与请求标识");
    }

    private static Integer number(Object value) { return value instanceof Number number ? number.intValue() : null; }
    private static int duration(PreparationModels.LessonDraft lesson) {
        return Objects.requireNonNullElse(lesson.getDurationMinutes(), 45) * 60;
    }
    private static boolean flag(Object value) { return Boolean.TRUE.equals(value) || Objects.equals(number(value), 1); }
    private static String projectScope(long id) { return "project-" + id; }
    private static String courseScope(int id) { return "course-" + id; }
}
