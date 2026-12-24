package com.cupk.aiacademy.teacherapply;

import com.cupk.aiacademy.agent.action.AgentActionExecutionContext;
import com.cupk.aiacademy.agent.action.teacher.TeacherApplicationReviewActionExecutor;
import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.common.GlobalExceptionHandler;
import com.cupk.aiacademy.common.UserContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:m5-reviews;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.sql.init.schema-locations=classpath:contest-demo-schema.sql,classpath:db/migration/V014__assessment_drafts.sql",
        "learning-analysis.worker-enabled=false"
})
class TeacherApplicationReviewTest {
    @Autowired TeacherApplicationController controller;
    @Autowired TeacherApplicationReviewActionExecutor agent;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    private MockMvc http;
    private int id;
    private final String username = "apply" + UUID.randomUUID();
    private static final String PATH = "/teacher-applications";

    @BeforeEach void fixture() throws Exception {
        try (var conn = db.getDataSource().getConnection()) {
            assertEquals("jdbc:h2:mem:m5-reviews", conn.getMetaData().getURL());
        }
        http = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
        db.update("MERGE INTO t_role(id,role_name,role_code) KEY(id) VALUES(2,'教师','teacher')");
        db.update("""
                INSERT INTO t_teacher_application(username,password,nickname,reason,status)
                VALUES(?,RANDOM_UUID(),'测试申请人','课程建设',0)
                """,username);
        id = db.queryForObject("SELECT id FROM t_teacher_application WHERE username=?",Integer.class,username);
        actor(71, "admin");
    }

    private void actor(int uid, String role) {
        AuthUtils.LoginUser user = new AuthUtils.LoginUser();
        user.setUserId(uid);
        user.setRoleCode(role);
        UserContext.set(user);
    }
    @AfterEach void clear() { UserContext.clear(); }

    private int value(String sql) {
        return db.queryForObject(sql,Integer.class,username);
    }
    private int status() {
        return value("SELECT status FROM t_teacher_application WHERE username=?");
    }
    private int accounts() {
        return value("SELECT COUNT(*) FROM t_user WHERE username=?");
    }
    private JsonNode read(String path) throws Exception {
        return mapper.readTree(http.perform(get(path)).andReturn().getResponse().getContentAsByteArray());
    }
    private JsonNode submit(int decision) throws Exception {
        return mapper.readTree(http.perform(post(PATH + "/" + id + "/review").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(Map.of("status",decision, "reviewComment","已核对"))))
                .andReturn().getResponse().getContentAsByteArray());
    }

    @Test void detailsAreReadOnlyOutsideTheFirstPageAndMatchTheFilter() throws Exception {
        db.update("INSERT INTO t_teacher_application(username,password,reason,status) VALUES(?,RANDOM_UUID(),'课程建设',0)",username+"x");
        var page = read(PATH + "?status=0&keyword="+username+"&pageSize=1");
        assertEquals(2,page.path("data").path("total").asInt());
        assertEquals(1,page.path("data").path("records").size());
        var detail = read(PATH + "/" + id);
        assertEquals("200", detail.path("code").asText());
        assertEquals(id,detail.path("data").path("id").asInt());
        assertEquals("课程建设",detail.path("data").path("reason").asText());
        assertFalse(detail.path("data").has("password"));
        assertFalse(page.path("data").path("records").get(0).has("password"));
        assertEquals(0,status());
        assertEquals(0,accounts());
    }

    @Test void nonAdminCannotReadOrReview() throws Exception {
        for (var role : new String[]{"teacher", "student"}) {
            actor(72,role);
            assertEquals("403",read(PATH + "/" + id).path("code").asText());
            assertEquals("403",read(PATH).path("code").asText());
            assertEquals("403",submit(1).path("code").asText());
        }
        assertEquals(0,status());
        assertEquals(0,accounts());
    }

    @Test void repeatCannotUndoAFirstDecision() throws Exception {
        assertEquals("200",submit(1).path("code").asText());
        actor(73,"admin");
        assertEquals("409",submit(2).path("code").asText());
        assertEquals("409",submit(1).path("code").asText());
        assertEquals(1,status());
        assertEquals(1,accounts());
        assertEquals(1,value("SELECT COUNT(*) FROM t_user_role ur JOIN t_user u ON u.id=ur.user_id WHERE u.username=? AND ur.role_id=2"));
        assertEquals(71,value("SELECT reviewer_id FROM t_teacher_application WHERE username=?"));
        assertEquals(0,read(PATH+"?status=0&keyword="+username).path("data").path("total").asInt());
    }

    @Test void teacherCreationFailureRollsBackTheReview() throws Exception {
        db.update("INSERT INTO t_user(username,password,status) VALUES(?,RANDOM_UUID(),1)",username);
        assertNotEquals("200",submit(1).path("code").asText());
        assertEquals(0,status());
        assertEquals("200",submit(2).path("code").asText());
        assertEquals("409",submit(1).path("code").asText());
        assertEquals(2,status());
    }

    @Test void anAgentRejectionAndUiApprovalCannotBothWin() throws Exception {
        var start = new CyclicBarrier(2);
        try (var pool=Executors.newFixedThreadPool(2)) {
            var ui=pool.submit(()->{
                actor(81,"admin");
                try {
                    var request=new TeacherApplicationReviewRequest();
                    request.setStatus(1);
                    start.await(10,TimeUnit.SECONDS);
                    return controller.review(id,request).getCode();
                } finally { UserContext.clear(); }
            });
            var assistant=pool.submit(()->{
                actor(82,"admin");
                try {
                    var command=new AgentActionExecutionContext(UserContext.get(),Map.of("applicationId",id,"status",2),"");
                    start.await(10,TimeUnit.SECONDS);
                    agent.execute(command);
                    return true;
                } catch (BusinessException already) {
                    assertTrue(already.getMessage().contains("已处理"));
                    return false;
                } finally { UserContext.clear(); }
            });
            boolean rejected=assistant.get(15,TimeUnit.SECONDS);
            assertEquals(rejected?"409":"200",ui.get(15,TimeUnit.SECONDS));
            assertEquals(rejected?2:1,status());
            assertEquals(rejected?0:1,accounts());
        }
    }
}
