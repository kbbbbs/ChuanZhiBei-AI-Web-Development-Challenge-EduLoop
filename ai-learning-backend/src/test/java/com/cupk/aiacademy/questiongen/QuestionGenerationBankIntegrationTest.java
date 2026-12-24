package com.cupk.aiacademy.questiongen;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.common.ForbiddenException;
import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.controller.ApiQuestionController;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:m4-generated-bank;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.sql.init.schema-locations=classpath:contest-demo-schema.sql,classpath:db/migration/V014__assessment_drafts.sql",
        "learning-analysis.worker-enabled=false"
})
class QuestionGenerationBankIntegrationTest {
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired QuestionGenerationTaskService tasks;
    @Autowired QuestionGenerationTaskController generation;
    @Autowired ApiQuestionController bank;
    private MockMvc http;
    private final String taskId = UUID.randomUUID().toString();
    private static final String BASE = "/api/questions/generation-tasks";
    private static final String KB = UUID.randomUUID().toString();

    @BeforeEach
    void setup() throws Exception {
        try (var conn = db.getDataSource().getConnection()) {
            assertEquals("jdbc:h2:mem:m4-generated-bank", conn.getMetaData().getURL());
        }
        http = MockMvcBuilders.standaloneSetup(generation, bank).build();
        teacher(33);
        db.update("MERGE INTO t_role(id,role_name,role_code) KEY(id) VALUES(2,'教师','teacher')");
        db.update("MERGE INTO t_user(id,username,password,status) KEY(id) VALUES(33,'bank_teacher',RANDOM_UUID(),1)");
        db.update("MERGE INTO t_user_role(id,user_id,role_id) KEY(id) VALUES(1,33,2)");
        db.update("MERGE INTO t_course(id,title,teacher_id,status,category_id) KEY(id) VALUES(5,'人工智能基础',33,1,1)");
        db.update("MERGE INTO native_rag_base(id,owner_id,name,description) KEY(id) VALUES(?,33,'资料库','第4章')",KB);
        db.update("MERGE INTO course_knowledge_base(course_id,kb_id,archived) KEY(course_id) VALUES(5,?,FALSE)",KB);
        var rows = json.createArrayNode();
        add(rows,"first","梯度变号代表发散吗？","不能");
        add(rows,"bad","如何判断趋势？","");
        add(rows,"third","何时停止更新？","梯度为零");
        db.update("""
                INSERT INTO t_question_generation_task(id,actor_id,teacher_id,kb_id,course_id,request_json,status,requested,questions_json)
                VALUES(?,33,33,?,5,'{}','READY',3,?)
                """,taskId,KB,rows.toString());
    }

    private void add(ArrayNode rows, String key, String content, String answer) {
        var q = rows.addObject().put("draftId",key).put("content",content).put("type","SHORT_ANSWER")
                .put("difficulty","MEDIUM").put("analysis","看损失变化\n\n### 生成参考资料（供教师核验）\n\n教师片段");
        q.putArray("answers").addObject().put("sortOrder",1).put("answerContent",answer);
    }

    @AfterEach void clear() { UserContext.clear(); }

    private void teacher(int id) {
        var user = new AuthUtils.LoginUser();
        user.setRoleCode("teacher");
        user.setUserId(id);
        UserContext.set(user);
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private JsonNode save(String... ids) throws Exception {
        var call = post(BASE+"/{id}/save",taskId);
        if (ids.length>0) call.contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("draftIds",ids)));
        return read(call);
    }

    private JsonNode read(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
        var result = http.perform(request).andReturn().getResponse();
        JsonNode body = json.readTree(result.getContentAsByteArray());
        assertTrue("200".equals(body.path("code").asText()) || body.path("success").asBoolean(),body::toString);
        return body.path("data");
    }

    @Test void oneSelectionKeepsAnotherPendingAndRetriesOnlyTheFailedDraft() throws Exception {
        int before = count("t_question"), exams = count("t_exam_session"), homework = count("t_homework_session");
        var result = save("first","bad");
        assertEquals(1,result.path("savedNow").asInt());
        assertEquals(1,result.path("failedNow").asInt());
        var drafts = result.path("questions");
        long first = drafts.get(0).path("savedId").asLong();
        assertTrue(first>0);
        assertTrue(drafts.get(0).path("generationReference").asText().contains("教师片段"));
        assertTrue(drafts.get(1).hasNonNull("saveError"));
        assertFalse(drafts.get(2).path("saved").asBoolean());
        JsonNode question = read(get("/api/questions/{id}",first));
        assertEquals(first,question.path("id").asLong());
        assertEquals(33,question.path("teacherId").asInt());
        assertEquals(5,question.path("courseId").asInt());
        assertEquals("看损失变化", question.path("analysis").asText());
        assertEquals("不能",question.path("answers").get(0).path("answerContent").asText());

        ((ObjectNode) drafts.get(1).path("answers").get(0)).put("answerContent","比较前后损失");
        read(put(BASE+"/{id}/questions",taskId).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(drafts)));
        var retry = save("bad");
        assertEquals(1,retry.path("savedNow").asInt());
        assertEquals("READY",retry.path("status").asText());
        assertEquals(first,retry.path("questions").get(0).path("savedId").asLong());
        assertEquals(0,save("bad").path("savedNow").asInt());
        assertEquals(before+2,count("t_question"));
        assertEquals("SAVED",save().path("status").asText());
        assertEquals(before+3,count("t_question"));
        assertEquals(exams,count("t_exam_session"));
        assertEquals(homework,count("t_homework_session"));
    }

    @Test void tasksAreReadOnlyForTheirInitiatorAndInvalidSelectionsWriteNothing() throws Exception {
        var list = read(get(BASE).param("knowledgeBaseId",KB).param("courseId","5"));
        assertTrue(list.isArray() && !list.isEmpty());
        assertTrue(read(get(BASE).param("knowledgeBaseId",KB).param("courseId","6")).isEmpty());
        assertEquals(taskId, read(get(BASE+"/{id}",taskId)).path("id").asText());
        int before = count("t_question");
        assertThrows(BusinessException.class,()->tasks.save(taskId,List.of()));
        assertThrows(BusinessException.class,()->tasks.save(taskId,List.of("first","not-present")));
        teacher(34);
        assertThrows(ForbiddenException.class,()->tasks.get(taskId));
        assertThrows(ForbiddenException.class,()->tasks.save(taskId,List.of("first")));
        assertEquals(before,count("t_question"));
    }

    @Test void invalidChoiceStaysEditableUntilItsAnswerMatchesAnOptionAndCanBeReadBack() throws Exception {
        int before = count("t_question");
        JsonNode drafts = read(get(BASE+"/{id}",taskId)).path("questions");
        var choice = (ObjectNode) drafts.get(0);
        choice.put("type","SINGLE_CHOICE");
        var options = choice.putArray("options");
        options.addObject().put("optionKey","A").put("sortOrder",1).put("optionContent","一定发散");
        options.addObject().put("optionKey","B").put("sortOrder",2).put("optionContent","无法仅凭变号判断");
        var answer = (ObjectNode) choice.path("answers").get(0);
        answer.put("answerContent","C");
        read(put(BASE+"/{id}/questions",taskId).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(drafts)));
        var rejected = save("first");
        assertEquals(1,rejected.path("failedNow").asInt());
        assertEquals(before,count("t_question"));
        answer.put("answerContent","B");
        var updated = read(put(BASE+"/{id}/questions",taskId).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(drafts)));
        assertFalse(updated.path("questions").get(0).hasNonNull("saveError"));
        long savedId = save("first").path("questions").get(0).path("savedId").asLong();
        assertTrue(savedId>0);
        JsonNode actual = read(get("/api/questions/{id}",savedId));
        assertEquals("无法仅凭变号判断",actual.path("options").get(1).path("optionContent").asText());
        assertEquals("B",actual.path("answers").get(0).path("answerContent").asText());
        assertFalse(actual.toString().contains("教师片段"));
        assertEquals(before+1,count("t_question"));
    }

    @Test void doubleConfirmationStoresExactlyOneRealQuestion() throws Exception {
        int before = count("t_question");
        var gate = new CountDownLatch(1);
        java.util.concurrent.Callable<Integer> save = () -> {
            teacher(33);
            try {
                assertTrue(gate.await(5, TimeUnit.SECONDS));
                return (Integer)tasks.save(taskId,List.of("third")).get("savedNow");
            } finally { UserContext.clear(); }
        };
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var a=workers.submit(save);
            var b=workers.submit(save);
            gate.countDown();
            assertEquals(1,a.get(10,TimeUnit.SECONDS)+b.get(10,TimeUnit.SECONDS));
        }
        assertEquals(before+1,count("t_question"));
    }
}
