package com.cupk.aiacademy.service;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.GlobalExceptionHandler;
import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.controller.AssessmentTasksController;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AssessmentGradingTasksTest {
    private static final String PATH = "/api/assessment-tasks/grading";
    private JdbcTemplate db;
    private MockMvc mvc;

    @BeforeEach void setUp() {
        db = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", ""));
        db.execute("CREATE TABLE t_course(id INT PRIMARY KEY,teacher_id INT,title VARCHAR(80))");
        db.execute("CREATE TABLE t_teaching_class(id INT PRIMARY KEY,course_id INT,teacher_id INT,class_name VARCHAR(80))");
        db.update("INSERT INTO t_course VALUES(5,2,'人工智能基础'),(6,3,'其他课程')");
        db.update("INSERT INTO t_teaching_class VALUES(7,5,2,'一班'),(8,5,2,'二班'),(9,5,3,'他人班级'),(10,6,2,'已转交课程')");
        for (String kind : new String[]{"homework","exam"}) {
            db.execute("CREATE TABLE t_" + kind + "_session(id INT PRIMARY KEY,teacher_id INT,class_id INT,title VARCHAR(80))");
            db.update("INSERT INTO t_" + kind + "_session VALUES(11,2,7,'第一场'),(12,2,8,'另一班'),(13,3,7,'其他教师'),(14,2,9,'错班'),(15,2,10,'错课')");
        }
        db.execute("CREATE TABLE t_exam_record(id INT PRIMARY KEY,exam_session_id INT,status INT,cheated INT)");
        db.execute("CREATE TABLE t_homework_record(id INT PRIMARY KEY,homework_session_id INT,status INT)");
        db.update("INSERT INTO t_exam_record VALUES(21,11,0,0),(22,11,1,0),(23,11,3,0),(24,11,2,0),(25,11,3,1),(26,13,3,0),(27,14,3,0),(28,15,3,0)");
        db.update("INSERT INTO t_homework_record VALUES(21,11,1),(22,11,0),(23,11,2),(24,12,3),(25,13,3),(26,14,3),(27,15,3)");
        mvc = MockMvcBuilders.standaloneSetup(new AssessmentTasksController(new AssessmentGradingTasks(db)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        login("teacher");
    }

    void login(String role) {
        var user = new AuthUtils.LoginUser();
        user.setUserId(2);
        user.setRoleCode(role);
        UserContext.set(user);
    }

    @AfterEach void clean() {
        UserContext.clear();
        db.execute("SHUTDOWN");
    }

    @Test void groupsByKindAndSessionAndIgnoresOtherTeachers() throws Exception {
        mvc.perform(get(PATH).param("teacherId","3"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.length()").value(3))
            .andExpect(jsonPath("$.data[0].className").value("一班"))
            .andExpect(jsonPath("$.data[0].kind").value("EXAM"))
            .andExpect(jsonPath("$.data[0].sessionId").value(11))
            .andExpect(jsonPath("$.data[0].pendingCount").value(2));
    }

    @Test void scopedByCourseAndClassAndCompletedItemsAreRemoved() throws Exception {
        db.update("UPDATE t_exam_record SET status=2 WHERE exam_session_id=11 AND cheated=0");
        mvc.perform(get(PATH).param("courseId","5").param("classId","7"))
            .andExpect(jsonPath("$.data.length()").value(1))
            .andExpect(jsonPath("$.data[0].kind").value("HOMEWORK"))
            .andExpect(jsonPath("$.data[0].sessionId").value(11))
            .andExpect(jsonPath("$.data[0].pendingCount").value(1));
        mvc.perform(get(PATH).param("courseId","6").param("classId","7"))
            .andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get(PATH).param("classId","8"))
            .andExpect(jsonPath("$.data.length()").value(1))
            .andExpect(jsonPath("$.data[0].sessionId").value(12));
    }

    @Test void noAnonymousStudentOrAdminAccess() throws Exception {
        for (String role : new String[]{"student","admin"}) {
            login(role);
            mvc.perform(get(PATH)).andExpect(status().isForbidden());
        }
        UserContext.clear();
        mvc.perform(get(PATH)).andExpect(status().isForbidden());
    }
}
