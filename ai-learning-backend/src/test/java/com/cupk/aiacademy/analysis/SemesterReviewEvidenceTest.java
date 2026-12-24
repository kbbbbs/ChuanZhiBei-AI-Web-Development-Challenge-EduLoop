package com.cupk.aiacademy.analysis;

import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.*;
import static com.cupk.aiacademy.analysis.LearningAnalysisSnapshot.*;
import static org.junit.jupiter.api.Assertions.*;

class SemesterReviewEvidenceTest {
    @Test void trendUsesMatchedScoresAndSkipsUnclosedAssessments() {
        var first = exam(1, "2026-09-15 10:00:00", graded(81, 60), graded(82, 90), missing(83));
        var last = exam(2, "2026-11-15 10:00:00", graded(81, 70), missing(82), graded(83, 40));
        var future = exam(3, "2026-12-01 10:00:00", missing(81), missing(82), missing(83));
        var rows = List.of(last, future, first);
        var stats = Stats.of(rows);
        var snapshot = new LearningAnalysisSnapshot(1,"测试课程","","","","","2026秋",0,0,3,
                LocalDateTime.of(2026,11,18,2,0), List.of(new ClassSummary(1,"一班","2026秋",1,3,Stats.of(List.of()),stats)),
                rows,Stats.of(List.of()),stats);
        var evidence = SemesterReviewEvidence.from(snapshot);
        var c = (Map<?,?>) ((List<?>) evidence.get("各班对照")).getFirst();
        var pair = (Map<?,?>) c.get("同一批学生首末考试对照");
        var results = (Map<?,?>) evidence.get("考试汇总");
        assertEquals(1, evidence.get("未纳入场次（尚未截止或缺截止时间）"));
        assertEquals(1, pair.get("首末均有成绩人数"));
        assertEquals(60.0, pair.get("首场均分"));
        assertEquals(70.0, pair.get("末场均分"));
        assertEquals(10.0, pair.get("平均分差（末场减首场）"));
        assertEquals(6, results.get("应考人次"));
        assertEquals(4, results.get("有效成绩人次"));
        assertEquals(65.0, results.get("均分"));
    }

    private Assessment exam(int id, String end, StudentResult... students) {
        return new Assessment(id, 1, "一班", "EXAM", "阶段" + id, 100.0, end, end, List.of(students), null);
    }
    private StudentResult graded(int id, double score) { return new StudentResult(id,"不可出现在提示中的姓名","GRADED",score,score,""); }
    private StudentResult missing(int id) { return new StudentResult(id,"不可出现在提示中的姓名","NOT_STARTED",null,null,""); }
}
