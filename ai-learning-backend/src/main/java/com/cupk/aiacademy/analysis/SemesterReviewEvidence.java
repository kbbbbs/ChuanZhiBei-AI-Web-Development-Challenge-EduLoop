package com.cupk.aiacademy.analysis;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.function.Predicate;

import static com.cupk.aiacademy.analysis.LearningAnalysisSnapshot.*;

/** A task-specific, de-identified projection of the frozen report snapshot. */
final class SemesterReviewEvidence {
    private static final List<String> ALIASES = List.of("张三", "李四", "王五");

    static Map<String,Object> from(LearningAnalysisSnapshot snapshot) {
        var closed = snapshot.assessments().stream()
                .filter(a -> time(a.endTime()) != null && !time(a.endTime()).isAfter(snapshot.capturedAt()))
                .sorted(Comparator.comparing((Assessment a) -> time(a.endTime())).thenComparingInt(Assessment::id))
                .toList();
        var evidence = fields("课程", snapshot.courseTitle(), "学期", snapshot.semester(),
                "统计截至", snapshot.capturedAt().toLocalDate(), "学生人数", snapshot.studentCount(),
                "教学班数", snapshot.classes().size(), "章节数", snapshot.chapterCount(), "课时数", snapshot.lessonCount(),
                "未纳入场次（尚未截止或缺截止时间）", snapshot.assessments().size() - closed.size(),
                "作业汇总", metrics(homework(closed), false), "考试汇总", metrics(exams(closed), true));
        List<Map<String,Object>> classes = new ArrayList<>();
        List<Profile> all = new ArrayList<>();
        for (ClassSummary c : snapshot.classes()) {
            var classRows = closed.stream().filter(a -> a.classId() == c.id()).toList();
            var work = homework(classRows);
            var tests = exams(classRows);
            var workRows = byStudent(work);
            var testRows = byStudent(tests);
            List<Pair> pairs = pairs(tests);
            String label = c.name() + (c.semester().isBlank() ? "" : "（" + c.semester() + "）");
            var members = new TreeSet<>(workRows.keySet());
            members.addAll(testRows.keySet());
            var paired = new HashMap<Integer, Pair>();
            pairs.forEach(p -> paired.put(p.student(), p));
            for (int id : members) all.add(new Profile(id, label, workRows.getOrDefault(id,List.of()),
                    testRows.getOrDefault(id,List.of()), paired.get(id), tests));
            classes.add(fields("教学班", label, "学生人数", c.studentCount(), "作业汇总", metrics(work,false),
                    "考试汇总", metrics(tests,true), "作业顺序", stages(work,false), "考试顺序", stages(tests,true),
                    "同一批学生首末考试对照", pairs.isEmpty() ? null : fields(
                            "首场", tests.getFirst().title(), "末场", tests.getLast().title(),
                            "首末均有成绩人数", pairs.size(), "班级人数", c.studentCount(),
                            "首场均分", avg(pairs.stream().map(Pair::first).toList()),
                            "末场均分", avg(pairs.stream().map(Pair::last).toList()),
                            "平均分差（末场减首场）", round(pairs.stream().mapToDouble(Pair::delta).average().orElseThrow()),
                            "末场较高人数", pairs.stream().filter(p -> p.delta() > 0).count())));
        }
        evidence.put("各班对照", classes);
        evidence.put("跟进案例（仅化名）", cases(all));
        return evidence;
    }

    private static List<Map<String,Object>> cases(List<Profile> profiles) {
        List<Map<String,Object>> results = new ArrayList<>();
        Set<Integer> used = new HashSet<>();
        addCase(results, used, profiles, "反复未交或未交卷",
                p -> p.workMissed() >= 2 || p.examMissed() >= 2,
                Comparator.comparingInt(p -> p.workMissed() + p.examMissed()));
        addCase(results, used, profiles, "作业较稳定但考试仍困难",
                p -> p.work().size() >= 2 && p.workSubmitted() >= 0.8 * p.work().size()
                        && scores(p.work()).size() >= 2 && scores(p.exams()).size() >= 2
                        && avg(scores(p.work())) >= 70 && avg(scores(p.exams())) < 60,
                Comparator.comparingDouble(p -> avg(scores(p.work())) - avg(scores(p.exams()))));
        addCase(results, used, profiles, "首末成绩差值较明显",
                p -> p.pair() != null && Math.abs(p.pair().delta()) >= 10,
                Comparator.comparingDouble(p -> Math.abs(p.pair().delta())));
        return results;
    }

    private static void addCase(List<Map<String,Object>> out, Set<Integer> used, List<Profile> profiles, String reason,
                                Predicate<Profile> qualifies, Comparator<Profile> order) {
        profiles.stream().filter(p -> !used.contains(p.id())).filter(qualifies).max(order).ifPresent(p -> {
            used.add(p.id());
            out.add(fields("化名", ALIASES.get(out.size()), "教学班", p.label(), "观察", reason,
                    "应交作业数", p.work().size(), "已交作业数", p.workSubmitted(),
                    "迟交作业数", p.work().stream().filter(SemesterReviewEvidence::late).count(),
                    "已评分作业均分", avg(scores(p.work())), "应参加考试数", p.exams().size(),
                    "已交卷数", p.exams().size() - p.examMissed(), "已评分考试均分", avg(scores(p.exams())),
                    "首场考试", p.pair() == null ? null : fields("名称", p.stages().getFirst().title(), "分数", p.pair().first()),
                    "末场考试", p.pair() == null ? null : fields("名称", p.stages().getLast().title(), "分数", p.pair().last())));
        });
    }

    private static List<Map<String,Object>> stages(List<Assessment> rows, boolean exam) {
        return rows.stream().map(a -> fields("名称", a.title(), "截止日期", time(a.endTime()).toLocalDate(),
                "统计", metrics(List.of(a),exam))).toList();
    }

    private static Map<String,Object> metrics(List<Assessment> rows, boolean exam) {
        var stats = Stats.of(rows);
        var result = fields("场次", stats.assessmentCount(), exam ? "应考人次" : "应交人次", stats.expectedCount(),
                exam ? "交卷人次" : "已交人次", stats.submittedCount(), exam ? "参考率（按交卷计）" : "提交率", stats.submissionRate(),
                exam ? "未交卷人次" : "未交人次", stats.expectedCount() - stats.submittedCount(),
                "待评人次", stats.pendingCount(), "有效成绩人次", stats.gradedCount(),
                "均分", stats.averageScore(), "及格率", stats.passRate(), "低于60分人次", stats.distribution().getFirst(),
                "90分及以上人次", stats.distribution().getLast());
        if (!exam) {
            var work = byStudent(rows).values().stream().flatMap(Collection::stream).toList();
            result.put("有提交时间的已交人次", work.stream().filter(a -> submitted(a.result()) && time(a.result().submittedAt()) != null).count());
            result.put("迟交人次", work.stream().filter(SemesterReviewEvidence::late).count());
        }
        return result;
    }

    private static List<Pair> pairs(List<Assessment> tests) {
        if (tests.size() < 2) return List.of();
        Map<Integer,Double> first = new HashMap<>();
        for (var r : tests.getFirst().students()) if (r.percentage() != null) first.put(r.studentId(), r.percentage());
        return tests.getLast().students().stream().filter(r -> r.percentage() != null && first.containsKey(r.studentId()))
                .map(r -> new Pair(r.studentId(), first.get(r.studentId()), r.percentage())).toList();
    }
    private static Map<Integer,List<Attempt>> byStudent(List<Assessment> rows) {
        Map<Integer,List<Attempt>> grouped = new HashMap<>();
        for (var a : rows) for (var r : a.students()) grouped.computeIfAbsent(r.studentId(), key -> new ArrayList<>())
                .add(new Attempt(r, time(a.endTime())));
        return grouped;
    }
    private static List<Double> scores(List<Attempt> rows) {
        return rows.stream().map(a -> a.result().percentage()).filter(Objects::nonNull).toList();
    }
    private static boolean submitted(StudentResult r) {
        return switch (r.status()) { case "SUBMITTED", "PENDING_MANUAL_REVIEW", "GRADED" -> true; default -> false; };
    }
    private static boolean late(Attempt a) {
        var time = time(a.result().submittedAt());
        return submitted(a.result()) && time != null && time.isAfter(a.deadline());
    }
    private static List<Assessment> homework(List<Assessment> rows) { return rows.stream().filter(a -> a.type().endsWith("HOMEWORK")).toList(); }
    private static List<Assessment> exams(List<Assessment> rows) { return rows.stream().filter(a -> a.type().equals("EXAM")).toList(); }
    private static Double avg(List<Double> values) { return values.isEmpty() ? null : round(values.stream().mapToDouble(Double::doubleValue).average().orElseThrow()); }
    private static double round(double value) { return Math.round(value * 100.0) / 100.0; }
    private static LocalDateTime time(String value) {
        if (value == null || value.isBlank()) return null;
        try { return LocalDateTime.parse(value.replace(' ', 'T')); }
        catch (DateTimeParseException ignored) { return null; }
    }
    private static Map<String,Object> fields(Object... entries) {
        Map<String,Object> map = new LinkedHashMap<>();
        for (int i = 0; i < entries.length; i += 2) map.put((String) entries[i], entries[i + 1]);
        return map;
    }
    private record Attempt(StudentResult result, LocalDateTime deadline) {}
    private record Pair(int student, double first, double last) { double delta() { return round(last - first); } }
    private record Profile(int id, String label, List<Attempt> work, List<Attempt> exams, Pair pair, List<Assessment> stages) {
        int workSubmitted() { return (int) work.stream().filter(a -> submitted(a.result())).count(); }
        int workMissed() { return work.size() - workSubmitted(); }
        int examMissed() { return (int) exams.stream().filter(a -> !submitted(a.result())).count(); }
    }
}
