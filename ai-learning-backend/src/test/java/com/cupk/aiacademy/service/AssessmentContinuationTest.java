package com.cupk.aiacademy.service;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.common.ForbiddenException;
import com.cupk.aiacademy.mapper.*;
import com.cupk.aiacademy.pojo.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AssessmentContinuationTest {
    private final PermissionService access = mock(PermissionService.class);
    private final ExamRecord examRecord = new ExamRecord();
    private final HomeworkRecord workRecord = new HomeworkRecord();
    private final HomeworkSession homework = new HomeworkSession();
    private final ExamSession exam = new ExamSession();
    private SubmissionService exams;
    private HomeworkSubmissionService assignments;

    @BeforeEach void prepare() {
        var user = new AuthUtils.LoginUser();
        user.setUserId(5);
        user.setRoleCode("student");
        when(access.currentUser()).thenReturn(user);
        var start = LocalDateTime.now().minusHours(2);
        exam.setId(11);
        exam.setClassId(7);
        exam.setStatus(1);
        exam.setDuration(30);
        exam.setStartTime(start);
        exam.setEndTime(start.plusHours(4));
        examRecord.setId(31);
        examRecord.setExamSessionId(11);
        examRecord.setStudentId(5);
        examRecord.setStatus(0);
        examRecord.setStartTime(LocalDateTime.now().minusMinutes(2));
        var examService = mock(ExamService.class);
        var sessions = mock(ExamSessionMapper.class);
        var records = mock(ExamRecordMapper.class);
        when(examService.getEntityById(11L)).thenReturn(exam);
        when(sessions.selectById(11)).thenReturn(exam);
        when(records.selectOne(any())).thenReturn(examRecord);
        exams = new SubmissionService(examService, null, sessions, records, mock(ExamAnswerMapper.class), access, null);

        homework.setId(11);
        homework.setClassId(7);
        homework.setStatus(1);
        homework.setDuration(30);
        homework.setStartTime(start);
        homework.setEndTime(start.plusHours(4));
        workRecord.setId(32);
        workRecord.setHomeworkSessionId(11);
        workRecord.setStudentId(5);
        workRecord.setStatus(0);
        workRecord.setStartTime(examRecord.getStartTime());
        var service = mock(HomeworkAssessmentService.class);
        var workSessions = mock(HomeworkSessionMapper.class);
        var workRecords = mock(HomeworkRecordMapper.class);
        when(service.getEntityById(11L)).thenReturn(homework);
        when(workSessions.selectById(11)).thenReturn(homework);
        when(workRecords.selectOne(any())).thenReturn(workRecord);
        assignments = new HomeworkSubmissionService(service, null, workSessions, workRecords,
                mock(HomeworkAnswerMapper.class), access, null);
    }

    @Test void resumesSameRecordWithoutResettingTimer() {
        var a = exams.start(11L, "5");
        var b = assignments.start(11L, "5");
        assertEquals(31L, a.getId());
        assertEquals(examRecord.getStartTime(), a.getStartedAt());
        assertEquals(32L, b.getId());
        assertEquals(workRecord.getStartTime(), b.getStartedAt());
    }

    @Test void cannotResumePastPersonalTimeLimitEvenDuringOpenWindow() {
        examRecord.setStartTime(LocalDateTime.now().minusMinutes(31));
        workRecord.setStartTime(examRecord.getStartTime());
        assertAll(
            () -> assertThrows(BusinessException.class, () -> exams.start(11L, "5")),
            () -> assertThrows(BusinessException.class, () -> assignments.start(11L, "5")));
    }

    @Test void revokedStudentCannotKeepSaving() {
        doThrow(new ForbiddenException("已退班")).when(access).requireStudentInClass(7,5);
        assertAll(
            () -> assertThrows(ForbiddenException.class, () -> exams.saveAnswers(31L,null)),
            () -> assertThrows(ForbiddenException.class, () -> assignments.saveAnswers(32L,null)));
    }

    @Test void closedHomeworkStopsAcceptingChanges() {
        homework.setStatus(3);
        var failure = assertThrows(BusinessException.class, () -> assignments.saveAnswers(32L,null));
        assertTrue(failure.getMessage().contains("结束"));
    }

    @Test void neverResumeAnUnrelatedRecord() {
        examRecord.setStudentId(8);
        workRecord.setStudentId(8);
        assertAll(
            () -> assertThrows(ForbiddenException.class, () -> exams.start(11L, "5")),
            () -> assertThrows(ForbiddenException.class, () -> assignments.start(11L, "5")));
    }
}
