package com.cupk.aiacademy.learning.r19;

import com.cupk.aiacademy.service.PermissionService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;

@Service
public class R19LearningService {
    private final R19ReleaseStore releases;
    private final R19LearningStore learning;
    private final R19ActivityRules rules;
    private final R19Contract contract;
    private final R19ReferenceAccess sources;
    private final PermissionService permissions;
    private final ObjectMapper json;

    public R19LearningService(R19ReleaseStore releases, R19LearningStore learning, R19ActivityRules rules,
                              R19Contract contract, R19ReferenceAccess sources, PermissionService permissions, ObjectMapper json) {
        this.releases = releases;
        this.learning = learning;
        this.rules = rules;
        this.contract = contract;
        this.sources = sources;
        this.permissions = permissions;
        this.json = json;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt record(int course, JsonNode event) {
        int student = student();
        if (!contract.validLearningEvent(event) || !String.valueOf(course).equals(event.path("courseId").asText())) {
            throw new Failure(422, "INVALID_STRUCTURE", "课件学习事件格式无效");
        }
        int group = id(event.path("classId"));
        int lessonId = id(event.path("lessonId"));
        if (!learning.lockClass(course, group)) throw new Failure(403, "CLASS_FORBIDDEN", "该教学班尚未向你开放课程");
        permissions.requireStudentLearningClass(group, course, student);
        var pointer = releases.pointer(course, group);
        var lesson = pointer == null ? null : releases.lesson(pointer.releaseId(), lessonId);
        var block = lesson == null ? null : activity(lesson, event.path("activityId").asText());
        int version = event.path("activityVersion").asInt();
        if (block == null || !lesson.releaseId().equals(event.path("lessonReleaseId").asText())
                || block.path("activityVersion").asInt() != version) {
            throw new Failure(409, "RELEASE_EXPIRED", "课件已更新，请加载当前版本后继续");
        }
        if (!readable(course, block)) throw new Failure(403, "SOURCE_UNAVAILABLE", "此活动资料已不可用");

        String type = event.path("type").asText();
        String eventId = event.path("eventId").asText();
        String fingerprint = releases.fingerprint(canonical(event));
        var saved = learning.receipt(student, eventId);
        if (saved != null) return duplicate(saved, fingerprint, course, block, event);

        R19ActivityRules.Outcome outcome = switch (type) {
            case "participate" -> {
                rules.validateParticipation(block, event.path("trigger").asText(), event.path("subjectId").asText());
                yield null;
            }
            case "complete" -> {
                rules.validateCompletion(block, event.path("observedIds"));
                yield null;
            }
            case "submit" -> rules.grade(block, event.path("answer"));
            default -> throw new Failure(422, "INVALID_STRUCTURE", "未知的学习事件");
        };
        var scope = new R19LearningStore.Scope(course, group, lesson.releaseId(), event.path("activityId").asText(), version);
        var prior = learning.progress(scope, student);
        boolean completed = !"participate".equals(type) || prior != null && prior.completed();
        var row = new R19LearningStore.Receipt(fingerprint, completed, outcome == null ? null : outcome.correct());
        try {
            learning.recordReceipt(student, eventId, row);
        } catch (DuplicateKeyException concurrent) {
            // A conflicting event from another class may use the same account and event ID.
            var committed = learning.receipt(student, eventId);
            if (committed == null) throw concurrent;
            return duplicate(committed, fingerprint, course, block, event);
        }
        learning.recordProgress(scope, student, prior, completed);
        if (outcome != null) learning.recordAttempt(scope, lessonId, student, event.path("answer"), outcome.correct());
        return new Receipt(eventId, type, "accepted", true, completed, visibleFeedback(course, block, outcome));
    }

    private Receipt duplicate(R19LearningStore.Receipt saved, String fingerprint, int course, JsonNode block, JsonNode event) {
        if (!saved.fingerprint().equals(fingerprint)) throw new Failure(409, "EVENT_CONFLICT", "该事件已用于另一项操作");
        var outcome = saved.correct() == null ? null : new R19ActivityRules.Outcome(saved.correct(),
                rules.grade(block, event.path("answer")).feedback());
        return new Receipt(event.path("eventId").asText(), event.path("type").asText(), "duplicate",
                true, saved.completed(), visibleFeedback(course, block, outcome));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Analytics analytics(int course, int group, String periodId) {
        requireTeacher(course, group);
        var periods = learning.periods(course, group);
        var period = choosePeriod(periods, periodId);
        if (period == null) return new Analytics(periods, null, 0, List.of(), List.of());
        var roster = learning.roster(group, period);
        var progress = learning.progressCounts(course, group, period);
        var attempts = learning.attemptCounts(course, group, period);
        var rows = new ArrayList<ActivityStats>();
        for (var lesson : releases.lessons(period.releaseId())) {
            var canonical = lesson.snapshot().canonical();
            if (canonical == null) continue;
            for (var block : canonical.path("blocks")) {
                if (!"activity".equals(block.path("type").asText())) continue;
                String id = block.path("id").asText();
                int version = block.path("activityVersion").asInt();
                var key = new R19LearningStore.ActivityKey(lesson.releaseId(), id, version);
                var observed = progress.getOrDefault(key, new R19LearningStore.ProgressCount(0, 0));
                boolean graded = "submit".equals(block.path("completion").path("mode").asText());
                var scored = attempts.getOrDefault(key, new R19LearningStore.AttemptCount());
                boolean visible = readable(course, block);
                var mistakes = new ArrayList<ChoiceStats>();
                if (visible && "prediction-feedback".equals(block.path("componentId").asText())) {
                    for (var option : block.path("config").path("options")) {
                        var item = scored.mistakes().get(option.path("id").asText());
                        if (item != null) mistakes.add(new ChoiceStats(option.path("label").asText(), item.count(), item.corrected()));
                    }
                    mistakes.sort(java.util.Comparator.comparingInt(ChoiceStats::count).reversed());
                }
                rows.add(new ActivityStats(lesson.snapshot().lessonId(), lesson.releaseId(), lesson.snapshot().title(), id, version,
                        visible ? block.path("title").asText() : "活动资料已不可用", observed.participants(),
                        observed.completed(), rate(observed.participants(), roster.size()), rate(observed.completed(), roster.size()),
                        graded ? scored.attempts() : null, graded ? rate(scored.firstCorrect(), scored.answered()) : null,
                        graded ? rate(scored.lastCorrect(), scored.answered()) : null, graded ? scored.answered() : null, mistakes));
            }
        }
        return new Analytics(periods, period.id(), roster.size(), roster, rows);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AttemptPage classAttempts(int course, int group, String periodId, String lessonVersion, String activity,
                                     Integer activityVersion, Integer student, Long before, int limit) {
        requireTeacher(course, group);
        var period = choosePeriod(learning.periods(course, group), periodId);
        if (period == null) return new AttemptPage(List.of(), null);
        return attempts(course, group, lessonVersion, activity, activityVersion, student, period, before, limit, true);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AttemptPage myAttempts(int course, Integer group, String lessonVersion, String activity,
                                  Integer version, Long before, int limit) {
        return attempts(course, group, lessonVersion, activity, version, student(), null, before, limit, false);
    }

    private AttemptPage attempts(int course, Integer group, String lessonVersion, String activity, Integer version,
                                 Integer student, R19LearningStore.Period period, Long before, int requested, boolean teacher) {
        int limit = Math.max(1, Math.min(100, requested));
        var rows = learning.attempts(course, group, lessonVersion, activity, version, student, period, before, limit + 1);
        var page = rows.stream().limit(limit).map(row -> view(course, row, teacher)).toList();
        return new AttemptPage(page, rows.size() > limit ? page.getLast().sequence() : null);
    }

    private AttemptView view(int course, R19LearningStore.Attempt row, boolean teacher) {
        var lesson = releases.lessonVersion(row.lessonId(), row.lessonReleaseId());
        var block = lesson == null ? null : activity(lesson, row.activityId());
        boolean hasScope = Objects.equals(row.currentCourse(), course)
                && (teacher || row.readable() && permissions.isStudentInClass(row.classId(), row.studentId()));
        boolean available = hasScope && block != null && readable(course, block);
        var outcome = available ? visibleFeedback(course, block, rules.grade(block, row.answer())) : null;
        return new AttemptView(row.sequence(), row.classId(), row.className(), row.lessonId(), row.lessonReleaseId(),
                row.activityId(), row.activityVersion(), row.studentId(), row.acceptedAt(), row.correct(),
                available ? block.path("title").asText() : "活动内容暂不可用",
                available ? answerLabels(block.path("config"), row.answer()) : null,
                outcome == null ? null : outcome.feedback());
    }

    private static String answerLabels(JsonNode config, JsonNode answer) {
        if (answer.has("optionId")) return label(config.path("options"), answer.path("optionId").asText());
        if (answer.has("order")) return answer.path("order").valueStream().map(id -> label(config.path("items"), id.asText()))
                .collect(java.util.stream.Collectors.joining(" → "));
        return answer.path("pairs").valueStream().map(pair -> label(config.path("items"), pair.path("itemId").asText())
                + " → " + label(config.path("targets"), pair.path("targetId").asText()))
                .collect(java.util.stream.Collectors.joining("、"));
    }

    private static String label(JsonNode values, String id) {
        return values.valueStream().filter(value -> id.equals(value.path("id").asText()))
                .map(value -> value.path("label").asText()).findFirst().orElse("");
    }

    private boolean readable(int course, JsonNode block) {
        return block.path("origins").valueStream().filter(origin -> "reference".equals(origin.path("type").asText()))
                .map(R19StudentProjection.Reference::from).filter(ref -> !"citation-only".equals(ref.dependency()))
                .allMatch(ref -> sources.readableLabel(course, ref) != null);
    }

    private R19ActivityRules.Outcome visibleFeedback(int course, JsonNode block, R19ActivityRules.Outcome outcome) {
        if (outcome == null || readable(course, block)) return outcome;
        return new R19ActivityRules.Outcome(outcome.correct(), null);
    }

    static JsonNode activity(R19ReleaseStore.VersionedLesson lesson, String activity) {
        var canonical = lesson.snapshot().canonical();
        if (canonical == null) return null;
        return canonical.path("blocks").valueStream().filter(block -> "activity".equals(block.path("type").asText())
                && activity.equals(block.path("id").asText())).findFirst().orElse(null);
    }

    private static R19LearningStore.Period choosePeriod(List<R19LearningStore.Period> periods, String period) {
        // Periods are ordered by descending pointer version. History is opt-in only.
        if (period == null) {
            if (periods.isEmpty()) return null;
            var latest = periods.getFirst();
            return latest.closedAt() == null ? latest : null;
        }
        return periods.stream().filter(item -> item.id().equals(period)).findFirst()
                .orElseThrow(() -> new Failure(404, "PERIOD_UNAVAILABLE", "该教学班没有此发布期间"));
    }

    private void requireTeacher(int course, int group) {
        permissions.requireCourseContentTeacher(course);
        var target = permissions.getTeachingClass(group);
        if (!Objects.equals(target.getCourseId(), course) || !Objects.equals(target.getTeacherId(), permissions.currentUser().getUserId())) {
            throw new Failure(403, "CLASS_FORBIDDEN", "你无权查看此教学班的学情");
        }
    }

    private int student() {
        var user = permissions.currentUser();
        if (!permissions.isStudent(user)) throw new Failure(403, "STUDENT_REQUIRED", "请用学生账号进入课时");
        return user.getUserId();
    }

    private static int id(JsonNode value) {
        try {
            int result = Integer.parseInt(value.asText());
            if (result > 0 && String.valueOf(result).equals(value.asText())) return result;
        } catch (NumberFormatException ignored) { }
        throw new Failure(422, "INVALID_STRUCTURE", "课时或教学班编号无效");
    }

    private JsonNode canonical(JsonNode value) {
        if (value.isObject()) {
            var fields = new TreeMap<String, JsonNode>();
            value.fields().forEachRemaining(field -> fields.put(field.getKey(), canonical(field.getValue())));
            return json.createObjectNode().setAll(fields);
        }
        if (!value.isArray()) return value;
        var array = json.createArrayNode();
        value.forEach(item -> array.add(canonical(item)));
        return array;
    }

    private static Double rate(int count, int total) { return total == 0 ? null : (double) count / total; }

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public record Receipt(String eventId, String type, String status, boolean participated, boolean completed,
                          R19ActivityRules.Outcome outcome) {}
    public record ActivityStats(int lessonId, String lessonReleaseId, String lessonTitle, String activityId, int activityVersion,
                                String title, int participants, int completed, Double participationRate, Double completionRate,
                                Long attempts, Double firstCorrectRate, Double latestCorrectRate, Integer answered,
                                List<ChoiceStats> firstMistakes) {}
    public record ChoiceStats(String label, int count, int corrected) {}
    public record Analytics(List<R19LearningStore.Period> periods, String periodId, int rosterSize,
                            List<R19LearningStore.Learner> learners, List<ActivityStats> activities) {}
    public record AttemptPage(List<AttemptView> attempts, Long nextBefore) {}
    public record AttemptView(long sequence, int classId, String className, int lessonId, String lessonReleaseId,
                              String activityId, int activityVersion, int studentId, Instant acceptedAt, boolean correct,
                              String title, String answer, String feedback) {}

    public static class Failure extends RuntimeException {
        public final int status;
        public final String code;
        Failure(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }
}
