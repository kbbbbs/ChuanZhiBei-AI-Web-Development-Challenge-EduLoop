package com.cupk.aiacademy.controller;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.ForbiddenException;
import com.cupk.aiacademy.common.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:m75-roster;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.sql.init.schema-locations=classpath:contest-demo-schema.sql",
        "learning-analysis.worker-enabled=false"
})
@Transactional
class TeacherRosterFlowTest {
    @Autowired JdbcTemplate db;
    @Autowired ClassStudentController members;

    @BeforeEach void seed() throws Exception {
        db.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("contest-demo-seed.sql"));
            return null;
        });
        db.update("INSERT INTO t_course(id,category_id,title,teacher_id,status,workflow_version) VALUES(9300,5,'Roster',2,1,0)");
        db.update("INSERT INTO t_teaching_class(id,course_id,teacher_id,class_name,status) VALUES(9301,9300,2,'A',1),(9302,9300,2,'B',1)");
        actor(2,"teacher");
    }

    @AfterEach void clearActor() { UserContext.clear(); }

    private void actor(int id, String role) {
        var user = new AuthUtils.LoginUser();
        user.setUserId(id);
        user.setRoleCode(role);
        UserContext.set(user);
    }

    @Test void onlyOwnerCanChangeMembershipAndOldConfirmationCannotRemoveRejoinedStudent() {
        assertEquals("200",members.enroll(9301,3).getCode());
        assertEquals("409",members.enroll(9301,3).getCode());
        int id = db.queryForObject("SELECT id FROM t_class_student WHERE class_id=9301 AND student_id=3",Integer.class);
        assertEquals("409",members.withdraw(9302,3,id).getCode());
        assertEquals("409",members.withdraw(9301,2,id).getCode());
        assertEquals("200",members.withdraw(9301,3,id).getCode());
        assertEquals("200",members.enroll(9301,3).getCode());
        assertEquals("409",members.withdraw(9301,3,id).getCode());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM t_class_student WHERE class_id=9301 AND student_id=3 AND status=1",Integer.class));
        assertEquals(3,db.queryForObject("SELECT workflow_version FROM t_course WHERE id=9300",Integer.class));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM t_user WHERE id=3",Integer.class));
    }

    @Test void rejectInactiveUsersAndNonStudents() {
        assertNotEquals("200",members.enroll(9301,2).getCode());
        db.update("UPDATE t_user SET status=0 WHERE id=3");
        assertNotEquals("200",members.enroll(9301,3).getCode());
    }

    @Test void rosterDisplaysNamesAndAccountWithoutExposingUserProfile() {
        assertEquals("200", members.enroll(9301,3).getCode());
        var rows = (java.util.List<?>) members.listByClass(9301).getData();
        assertEquals(1, rows.size());
        var item = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().valueToTree(rows.getFirst());
        assertEquals(3, item.path("studentId").intValue());
        assertEquals("student", item.path("username").asText());
        assertFalse(item.path("studentName").asText().isBlank());
        assertFalse(item.has("email") || item.has("password") || item.has("phone"));
    }

    @Test void studentsAndOtherTeachersCannotEdit() {
        actor(77,"teacher");
        assertThrows(ForbiddenException.class,()->members.enroll(9301,3));
        assertThrows(ForbiddenException.class,()->members.withdraw(9301,3,4));
        actor(3,"student");
        assertThrows(ForbiddenException.class,()->members.enroll(9301,3));
        assertThrows(ForbiddenException.class,()->members.withdraw(9301,3,4));
    }
}
