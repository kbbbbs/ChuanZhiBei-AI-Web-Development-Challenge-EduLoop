package com.cupk.aiacademy.learning;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cupk.aiacademy.mapper.ChapterMapper;
import com.cupk.aiacademy.mapper.CourseMapper;
import com.cupk.aiacademy.mapper.LearningProgressMapper;
import com.cupk.aiacademy.mapper.LessonMapper;
import com.cupk.aiacademy.pojo.Chapter;
import com.cupk.aiacademy.pojo.Course;
import com.cupk.aiacademy.pojo.LearningProgress;
import com.cupk.aiacademy.pojo.Lesson;
import com.cupk.aiacademy.service.PermissionService;
import com.cupk.aiacademy.learning.r19.R19ReleaseStore;
import com.cupk.aiacademy.learning.r19.R19StudentLearning;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class LearningExperienceService {
    private final CourseMapper courseMapper;
    private final ChapterMapper chapterMapper;
    private final LessonMapper lessonMapper;
    private final LearningProgressMapper progressMapper;
    private final PermissionService permissionService;
    private final LearningContentRepository contentRepository;
    @Autowired private R19StudentLearning released;

    public LearningExperienceService(CourseMapper courseMapper,
                                     ChapterMapper chapterMapper,
                                     LessonMapper lessonMapper,
                                     LearningProgressMapper progressMapper,
                                     PermissionService permissionService,
                                     LearningContentRepository contentRepository) {
        this.courseMapper = courseMapper;
        this.chapterMapper = chapterMapper;
        this.lessonMapper = lessonMapper;
        this.progressMapper = progressMapper;
        this.permissionService = permissionService;
        this.contentRepository = contentRepository;
    }

    public LearningExperienceDTO courseExperience(Integer courseId, Integer classId) {
        var user = permissionService.currentUser();
        permissionService.requireCourseContentRead(courseId);
        if (permissionService.isStudent(user) && classId != null) {
            permissionService.requireStudentLearningClass(classId, courseId, user.getUserId());
        }
        Course course = courseMapper.selectById(courseId);
        var pointer = released == null ? null : released.studentPointer(courseId, classId);
        if (pointer != null) classId = pointer.classId();
        LearningContentRepository.LearningProfile profile = contentRepository.profileFor(course);
        Map<Integer, LearningProgress> progress = progressByLesson(classId, user.getUserId());
        Map<Integer, List<R19ReleaseStore.VersionedLesson>> grouped = pointer == null ? Map.of() : released.index(pointer).stream()
                .collect(Collectors.groupingBy(item -> item.snapshot().chapterId(), LinkedHashMap::new, Collectors.toList()));
        List<Chapter> courseChapters = pointer == null ? chapters(courseId) :
                grouped.values().stream().map(items -> chapterFrom(items.getFirst().snapshot())).toList();
        List<LearningExperienceDTO.PathNode> path = new ArrayList<>();
        List<LearningExperienceDTO.TextbookChapter> textbook = new ArrayList<>();
        List<LearningExperienceDTO.Experiment> experiments = new ArrayList<>();
        List<LearningExperienceDTO.Challenge> challenges = new ArrayList<>();
        List<LearningExperienceDTO.CodeLab> codeLabs = new ArrayList<>();
        boolean previousDone = true;
        int totalMinutes = 0;

        for (Chapter chapter : courseChapters) {
            if (pointer != null) {
                var textChapter = textbookChapter(chapter, profile);
                var textLessons = new ArrayList<LearningExperienceDTO.TextbookLesson>();
                for (var version : grouped.get(chapter.getId())) {
                    var saved = version.snapshot();
                    var item = progress.get(saved.lessonId());
                    int percent = item == null || item.getProgress() == null ? 0 : item.getProgress();
                    boolean unlocked = previousDone || percent > 0;
                    var packet = unlocked && saved.canonical() != null ? released.published(pointer, version) : null;
                    var lesson = released.legacyView(version, packet == null ? null : packet.content());
                    totalMinutes += safeDurationMinutes(lesson.getDuration());
                    path.add(pathNode(chapter, lesson, percent, unlocked));
                    var textLesson = versionLesson(chapter, lesson, percent, unlocked, saved, packet);
                    if (saved.canonical() == null && unlocked) {
                        experiments.addAll(contentRepository.experimentsFromPage(textLesson.getPage(), lesson.getId()));
                        challenges.addAll(contentRepository.challengesFromPage(textLesson.getPage(), lesson.getId()));
                        codeLabs.addAll(contentRepository.codeLabsFromPage(textLesson.getPage(), lesson.getId()));
                    }
                    textLessons.add(textLesson);
                    previousDone = percent >= 100;
                }
                textChapter.setLessons(textLessons);
                textbook.add(textChapter);
                continue;
            }
            List<Lesson> chapterLessons = lessons(chapter.getId());
            LearningExperienceDTO.TextbookChapter textChapter = textbookChapter(chapter, profile);
            List<LearningExperienceDTO.TextbookLesson> textLessons = new ArrayList<>();

            for (Lesson lesson : chapterLessons) {
                LearningProgress item = progress.get(lesson.getId());
                int percent = item == null || item.getProgress() == null ? 0 : item.getProgress();
                boolean unlocked = previousDone || percent > 0;
                totalMinutes += safeDurationMinutes(lesson.getDuration());
                path.add(pathNode(chapter, lesson, percent, unlocked));
                LearningExperienceDTO.TextbookLesson textLesson = textbookLesson(chapter, lesson, percent, unlocked);
                textLessons.add(textLesson);
                if (unlocked) {
                    experiments.addAll(contentRepository.experimentsFromPage(textLesson.getPage(), lesson.getId()));
                    challenges.addAll(contentRepository.challengesFromPage(textLesson.getPage(), lesson.getId()));
                    codeLabs.addAll(contentRepository.codeLabsFromPage(textLesson.getPage(), lesson.getId()));
                }
                previousDone = percent >= 100;
            }
            textChapter.setLessons(textLessons);
            textbook.add(textChapter);
        }

        LearningExperienceDTO dto = new LearningExperienceDTO();
        dto.setCourseId(courseId);
        if (permissionService.isStudent(user)) dto.setClassId(classId);
        if (pointer != null) {
            dto.setCourseReleaseId(pointer.releaseId());
            dto.setClassId(pointer.classId());
        }
        dto.setOverview(overview(course, profile, path.size(), totalMinutes));
        dto.setPath(path);
        dto.setTextbook(textbook);
        dto.setExperiments(experiments);
        dto.setChallenges(challenges);
        dto.setCodeLabs(codeLabs);
        dto.setCodeLab(dto.getCodeLabs().isEmpty() ? null : dto.getCodeLabs().getFirst());
        return dto;
    }

    private static Chapter chapterFrom(R19ReleaseStore.LessonSnapshot snapshot) {
        var chapter = new Chapter();
        chapter.setId(snapshot.chapterId());
        chapter.setTitle(snapshot.chapterTitle());
        chapter.setDescription(snapshot.chapterDescription());
        return chapter;
    }

    /** Render already-authorized snapshots without fetching a student's progress or enforcing prerequisites. */
    public List<LearningExperienceDTO.TextbookChapter> previewTextbook(int courseId, int classId, String releaseId,
            List<R19ReleaseStore.VersionedLesson> versions) {
        var profile = contentRepository.profileFor(courseMapper.selectById(courseId));
        var grouped = versions.stream().collect(Collectors.groupingBy(item -> item.snapshot().chapterId(),
                LinkedHashMap::new, Collectors.toList()));
        var book = new ArrayList<LearningExperienceDTO.TextbookChapter>();
        for (var items : grouped.values()) {
            var chapter = chapterFrom(items.getFirst().snapshot());
            var text = textbookChapter(chapter, profile);
            var lessons = new ArrayList<LearningExperienceDTO.TextbookLesson>();
            for (var version : items) {
                var saved = version.snapshot();
                var packet = saved.canonical() == null ? null : released.packet(courseId, classId, releaseId, version);
                var lesson = released.legacyView(version, packet == null ? null : packet.content());
                var item = versionLesson(chapter, lesson, 0, true, saved, packet);
                item.setVideoUrl(saved.videoUrl());
                item.setVideoResourceId(saved.videoResourceId());
                lessons.add(item);
            }
            text.setLessons(lessons);
            book.add(text);
        }
        return book;
    }

    private LearningExperienceDTO.TextbookLesson versionLesson(Chapter chapter, Lesson lesson, int percent, boolean unlocked,
            R19ReleaseStore.LessonSnapshot saved, R19StudentLearning.PublishedLesson packet) {
        var item = textbookLesson(chapter, lesson, percent, unlocked);
        if (saved.canonical() != null) {
            item.setR19(packet);
            item.setPage(null);
            item.setBlocks(List.of());
            item.setContent(unlocked ? lesson.getContent() : "");
            item.setCheckpoints(List.of());
        }
        return item;
    }

    private LearningExperienceDTO.CourseOverview overview(Course course, LearningContentRepository.LearningProfile profile,
                                                          int totalLessons, int totalMinutes) {
        LearningExperienceDTO.CourseOverview overview = new LearningExperienceDTO.CourseOverview();
        overview.setTitle(course == null ? "课程学习" : course.getTitle());
        overview.setDomain(profile.getLabel());
        overview.setTagline(profile.getTagline());
        overview.setAudience(profile.getAudience());
        overview.setFinalProject(profile.getFinalProject());
        overview.setOutcomes(profile.getOutcomes());
        overview.setTotalLessons(totalLessons);
        overview.setEstimatedMinutes(totalMinutes);
        return overview;
    }

    private LearningExperienceDTO.TextbookChapter textbookChapter(Chapter chapter, LearningContentRepository.LearningProfile profile) {
        LearningExperienceDTO.TextbookChapter textChapter = new LearningExperienceDTO.TextbookChapter();
        textChapter.setId(chapter.getId());
        textChapter.setTitle(chapter.getTitle());
        textChapter.setDescription(nonBlank(chapter.getDescription(), contentRepository.chapterDescription(profile, chapter.getTitle())));
        return textChapter;
    }

    private LearningExperienceDTO.PathNode pathNode(Chapter chapter, Lesson lesson, int percent, boolean unlocked) {
        LearningExperienceDTO.PathNode node = new LearningExperienceDTO.PathNode();
        node.setId(lesson.getId());
        node.setTitle(lesson.getTitle());
        node.setChapterTitle(chapter.getTitle());
        node.setType(lesson.getResourceType());
        node.setProgress(percent);
        node.setUnlocked(unlocked);
        node.setDuration(lesson.getDuration());
        node.setSummary(unlocked ? contentRepository.lessonSummary(lesson) : "完成前置节点后解锁本节内容与练习");
        return node;
    }

    private LearningExperienceDTO.TextbookLesson textbookLesson(Chapter chapter, Lesson lesson, int percent, boolean unlocked) {
        LearningExperienceDTO.TextbookLesson item = new LearningExperienceDTO.TextbookLesson();
        item.setId(lesson.getId());
        item.setTitle(lesson.getTitle());
        item.setResourceType(lesson.getResourceType());
        if (unlocked) item.setResourceUrl(lesson.getResourceUrl());
        item.setDuration(lesson.getDuration());
        item.setProgress(percent);
        item.setUnlocked(unlocked);
        Map<String, Object> page = contentRepository.lessonPage(chapter.getTitle(), lesson, unlocked);
        item.setPage(page);
        item.setBlocks(contentRepository.blocksFromPage(page));
        item.setContent(contentRepository.markdownFromPage(page));
        item.setCheckpoints(contentRepository.checkpointsFromPage(page));
        return item;
    }

    private Map<Integer, LearningProgress> progressByLesson(Integer classId, Integer studentId) {
        if (classId == null || classId <= 0 || studentId == null) return Map.of();
        QueryWrapper<LearningProgress> query = new QueryWrapper<>();
        query.eq("class_id", classId).eq("student_id", studentId);
        return progressMapper.selectList(query).stream()
                .filter(p -> p.getLessonId() != null)
                .collect(Collectors.toMap(LearningProgress::getLessonId, p -> p, (a, b) -> a));
    }

    private List<Chapter> chapters(Integer courseId) {
        var query = new QueryWrapper<Chapter>()
                .eq("course_id", courseId)
                .eq("status", 1)
                .orderByAsc("sort_order").orderByAsc("id");
        if (released != null) query.notInSql("id", "SELECT chapter_id FROM r19_preparation_chapter_link");
        return chapterMapper.selectList(query);
    }

    private List<Lesson> lessons(Integer chapterId) {
        var query = new QueryWrapper<Lesson>()
                .eq("chapter_id", chapterId)
                .eq("status", 1)
                .orderByAsc("sort_order").orderByAsc("id");
        if (released != null) query.notInSql("id", "SELECT lesson_id FROM r19_preparation_lesson_link WHERE new_anchor=TRUE");
        return lessonMapper.selectList(query);
    }

    private int safeDurationMinutes(Integer seconds) {
        if (seconds == null || seconds <= 0) return 0;
        return Math.max(1, Math.round(seconds / 60f));
    }

    private String nonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
