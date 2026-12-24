package com.cupk.aiacademy.service;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.controller.ApiQuestionController;
import com.cupk.aiacademy.controller.ExamController;
import com.cupk.aiacademy.controller.HomeworkAssessmentController;
import com.cupk.aiacademy.controller.HomeworkPaperController;
import com.cupk.aiacademy.controller.PaperController;
import com.cupk.aiacademy.dto.ExamResponseDTO;
import com.cupk.aiacademy.dto.PaperResponseDTO;
import com.cupk.aiacademy.dto.QuestionResponseDTO;
import com.cupk.aiacademy.pojo.Course;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AdminTeacherNamesTest {
    JdbcTemplate db;
    AdminTeacherNames names;

    @BeforeEach void create() {
        db = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", ""));
        db.execute("CREATE TABLE t_user (id INT PRIMARY KEY, nickname VARCHAR(80))");
        db.update("INSERT INTO t_user VALUES (7, ' 林老师 '), (11,'陈老师'), (22,' ')");
        names = new AdminTeacherNames(db);
    }

    void login(String role) {
        var user = new AuthUtils.LoginUser();
        user.setUserId(2);
        user.setRoleCode(role);
        UserContext.set(user);
    }

    @AfterEach void cleanup() {
        UserContext.clear();
        db.execute("SHUTDOWN");
    }

    @Test void identifiesActualOwnerNotTheCurrentAdminOrCourseLabel() {
        login("admin");
        var course = new Course();
        course.setTeacherId(7);
        course.setTeacher("显示别名");
        var question = new QuestionResponseDTO();
        question.setTeacherId(11L);
        question.setCourseId(5L);
        var paper = new PaperResponseDTO();
        paper.setTeacherId(7L);
        var exam = new ExamResponseDTO();
        exam.setTeacherId(11L);
        names.attach(List.of(course), Course::getTeacherId, Course::setTeacherName);
        names.attach(List.of(question), QuestionResponseDTO::getTeacherId, QuestionResponseDTO::setTeacherName);
        names.attach(List.of(paper), PaperResponseDTO::getTeacherId, PaperResponseDTO::setTeacherName);
        names.attach(List.of(exam), ExamResponseDTO::getTeacherId, ExamResponseDTO::setTeacherName);
        assertEquals("林老师", course.getTeacherName());
        assertEquals("显示别名", course.getTeacher());
        assertEquals("陈老师", question.getTeacherName());
        assertEquals("林老师", paper.getTeacherName());
        assertEquals("陈老师", exam.getTeacherName());
    }

    @Test void missingAndUnassignedOwnersKeepTheirExactIdsWithoutInventedNames() {
        login("admin");
        var rows = java.util.stream.Stream.of(7L,7L,22L,99L,null).map(id -> {
            var row = new ExamResponseDTO();
            row.setTeacherId(id);
            return row;
        }).toList();
        names.attach(rows, ExamResponseDTO::getTeacherId, ExamResponseDTO::setTeacherName);
        assertEquals("林老师", rows.get(0).getTeacherName());
        assertEquals("林老师", rows.get(1).getTeacherName());
        assertNull(rows.get(2).getTeacherName());
        assertNull(rows.get(3).getTeacherName());
        assertEquals(99L, rows.get(3).getTeacherId());
        assertNull(rows.get(4).getTeacherName());
        assertNull(rows.get(4).getTeacherId());
    }

    @Test void otherRolesDoNotQueryUsersOrChangeExistingResponseShape() {
        db.execute("DROP TABLE t_user");
        var mapper = new ObjectMapper();
        for (var role : List.of("teacher", "student", "anonymous")) {
            if (role.equals("anonymous")) UserContext.clear();
            else login(role);
            var q = new QuestionResponseDTO();
            q.setTeacherId(7L);
            names.attach(List.of(q), QuestionResponseDTO::getTeacherId, QuestionResponseDTO::setTeacherName);
            assertFalse(mapper.valueToTree(q).has("teacherName"));
        }
    }

    @Test void eachAuthorizedListEnrichesItsOwnRowsEvenWhenIdsOverlap() throws Exception {
        login("admin");
        var questions = mock(QuestionService.class);
        var papers = mock(PaperService.class);
        var sheets = mock(HomeworkPaperService.class);
        var exams = mock(ExamService.class);
        var homework = mock(HomeworkAssessmentService.class);
        var q = new QuestionResponseDTO();
        q.setTeacherId(11L);
        var p = new PaperResponseDTO();
        p.setId(3L);
        p.setTeacherId(7L);
        var s = new PaperResponseDTO();
        s.setId(3L);
        s.setTeacherId(11L);
        var e = new ExamResponseDTO();
        e.setId(3L);
        e.setTeacherId(11L);
        var h = new ExamResponseDTO();
        h.setId(3L);
        h.setTeacherId(7L);
        when(questions.list(null,null,null,null,null,null,0,10))
                .thenReturn(new PageImpl<>(List.of(q), PageRequest.of(0,10), 1));
        when(papers.list(null,null,null)).thenReturn(List.of(p));
        when(sheets.list(null,null,null)).thenReturn(List.of(s));
        when(exams.list(null,null,null)).thenReturn(List.of(e));
        when(homework.list(null,null,null)).thenReturn(List.of(h));
        var mvc = MockMvcBuilders.standaloneSetup(
                new ApiQuestionController(questions, mock(PermissionService.class), names),
                new PaperController(papers, names), new HomeworkPaperController(sheets, names),
                new ExamController(exams, mock(ExamResultService.class), names),
                new HomeworkAssessmentController(homework, mock(HomeworkSubmissionService.class), names)).build();
        mvc.perform(get("/api/questions")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].teacherName").value("陈老师"));
        for (var path : List.of("papers","homework-papers","exams","homeworks")) {
            boolean firstOwner = path.equals("papers") || path.equals("homeworks");
            mvc.perform(get("/api/" + path)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0].id").value(3))
                    .andExpect(jsonPath("$.data[0].teacherId").value(firstOwner ? 7 : 11))
                    .andExpect(jsonPath("$.data[0].teacherName").value(firstOwner ? "林老师" : "陈老师"));
        }
    }
}
