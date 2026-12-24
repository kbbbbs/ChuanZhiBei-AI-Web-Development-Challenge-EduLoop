package com.cupk.aiacademy.assessment;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.UserContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:m3-assessment-publish;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.sql.init.schema-locations=classpath:contest-demo-schema.sql,classpath:db/migration/V014__assessment_drafts.sql",
        "learning-analysis.worker-enabled=false"
})
class AssessmentPublishFlowTest {
    @Autowired AssessmentPublishController controller;
    @Autowired AssessmentDraftService drafts;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    private MockMvc http;
    private int draft;
    private static final int TEACHER = 33;
    private final LocalDateTime start = LocalDateTime.now().plusDays(1).withNano(0);

    @BeforeEach void setup() throws Exception {
        try (var conn = db.getDataSource().getConnection()) {
            assertEquals("jdbc:h2:mem:m3-assessment-publish", conn.getMetaData().getURL());
        }
        http = MockMvcBuilders.standaloneSetup(controller).build();
        actor(TEACHER, "teacher");
        db.update("MERGE INTO t_course(id, title, teacher_id, status, category_id) KEY(id) VALUES (5,'人工智能基础',33,1,1)");
        db.update("MERGE INTO t_teaching_class(id,course_id,teacher_id,class_name,status,course_open) KEY(id) VALUES (7,5,33,'一班',1,TRUE)");
        draft = db.queryForObject("SELECT COALESCE(MAX(id),0)+1 FROM assessment_wizard_draft", Integer.class);
    }

    @AfterEach void clear() { UserContext.clear(); }

    private void actor(int id, String role) {
        var user = new AuthUtils.LoginUser();
        user.setUserId(id);
        user.setRoleCode(role);
        UserContext.set(user);
    }

    private ObjectNode payload(boolean exam) {
        var data = json.createObjectNode();
        data.put("name", "收敛判断 " + draft).put("courseId",5).put("classId",7).put("mode","NEW")
                .put("startTime",start.toString()).put("endTime", start.plusDays(2).toString())
                .put("durationMinutes",60).put("publishNotice",exam);
        var row = data.putArray("questions").addObject().put("score",10).put("requiredAnswer",true).put("sortOrder",1);
        row.putObject("inlineQuestion").put("content","参数变号能否说明发散？第 " + draft + " 题").put("difficulty","EASY")
                .put("type","SHORT_ANSWER").putArray("answers").addObject().put("sortOrder",1).put("answerContent","不能");
        return data;
    }

    private void save(boolean exam, ObjectNode data) {
        var create = json.createObjectNode().put("clientDraftId",UUID.randomUUID().toString())
                .put("kind",exam ? "EXAM" : "HOMEWORK").put("step",4);
        create.set("payload",data);
        draft = Math.toIntExact(drafts.create(create).id());
    }

    private JsonNode call(String operation, Object body, String code) throws Exception {
        var result = http.perform(post("/api/assessment-drafts/{id}/" + operation, draft)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body))).andReturn();
        var response = json.readTree(result.getResponse().getContentAsByteArray());
        assertEquals(code, response.path("code").asText(), response::toString);
        return response.path("data");
    }

    private JsonNode preview() throws Exception {
        return call("preview", Map.of("expectedRevision",1),"200");
    }

    private ObjectNode request(JsonNode view) {
        assertEquals(0,view.path("blockers").size(),view::toString);
        assertFalse(view.path("previewId").asText().isBlank());
        var body = json.createObjectNode().put("expectedRevision",1).put("previewId",view.path("previewId").asText())
                .put("requestId",UUID.randomUUID().toString());
        body.set("confirmedWarnings",view.path("warnings"));
        return body;
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table,Integer.class);
    }

    @Test void nonHundredHomeworkRequiresConfirmationAndRetryReturnsTheSameReceipt() throws Exception {
        save(false,payload(false));
        int questions = count("t_question"), papers = count("t_homework_paper"), sessions = count("t_homework_session");
        var view = preview();
        assertEquals(10,view.path("totalScore").asInt());
        assertEquals(2,view.path("warnings").size());
        assertTrue(view.path("questions").path(0).path("content").asText().contains("变号"));
        var body = request(view);
        var unconfirmed = body.deepCopy();
        unconfirmed.putArray("confirmedWarnings");
        call("publish",unconfirmed,"400");
        assertEquals(questions,count("t_question"));
        var receipt = call("publish",body,"200");
        assertEquals(receipt,call("publish",body,"200"));
        assertFalse(receipt.path("noticePublished").asBoolean());
        assertEquals(questions+1,count("t_question"));
        assertEquals(papers+1,count("t_homework_paper"));
        assertEquals(sessions+1,count("t_homework_session"));
        assertEquals(start.plusDays(2),db.queryForObject("SELECT end_time FROM t_homework_session WHERE id=?",
                LocalDateTime.class,receipt.path("sessionId").asLong()));
    }

    private long seedExamPaper() throws Exception {
        save(true,payload(true).put("publishNotice",false));
        long paperId = call("publish",request(preview()),"200").path("paperId").asLong();
        save(true,payload(true).put("mode","REUSE").put("paperId",paperId).set("questions",json.createArrayNode()));
        return paperId;
    }

    @Test void concurrentReuseMakesOneSessionAndOneNoticeWithoutChangingThePaper() throws Exception {
        long paper = seedExamPaper();
        var old = db.queryForMap("SELECT * FROM t_exam_paper WHERE id=?",paper);
        int sessions = count("t_exam_session"), papers = count("t_exam_paper"), notices = count("t_notice");
        var body = request(preview());
        var barrier = new CountDownLatch(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var results = List.of(1,2).stream().map(i -> workers.submit(() -> {
                actor(TEACHER,"teacher");
                try {
                    barrier.countDown();
                    assertTrue(barrier.await(10,TimeUnit.SECONDS));
                    return call("publish",body,"200");
                } finally { UserContext.clear(); }
            })).toList();
            var receipt = results.get(0).get(20,TimeUnit.SECONDS);
            assertEquals(receipt,results.get(1).get(20,TimeUnit.SECONDS));
            assertTrue(receipt.path("noticePublished").asBoolean());
            assertEquals(paper,receipt.path("paperId").asLong());
            assertEquals(start.plusHours(1),db.queryForObject("SELECT end_time FROM t_exam_session WHERE id=?",
                    LocalDateTime.class,receipt.path("sessionId").asLong()));
        }
        assertEquals(papers,count("t_exam_paper"));
        assertEquals(old,db.queryForMap("SELECT * FROM t_exam_paper WHERE id=?",paper));
        assertEquals(sessions+1,count("t_exam_session"));
        assertEquals(notices+1,count("t_notice"));
        assertEquals(7,db.queryForObject("SELECT class_id FROM t_notice ORDER BY id DESC LIMIT 1",Integer.class));
    }

    @Test void reusedExamPreviewKeepsEnabledAnswersEvenWhenTheBankChanges() throws Exception {
        long paper = seedExamPaper();
        var before = preview();
        long id = db.queryForObject("SELECT question_id FROM t_exam_paper_question WHERE paper_id=?",Long.class,paper);
        db.update("UPDATE t_question SET title='修订题',answer='修订答案',status=2 WHERE id=?",id);
        assertEquals(before,preview());
        assertEquals(paper,call("publish",request(before),"200").get("paperId").asLong());
    }

    @Test void changedAnswerAndDeletedQuestionInvalidateNewCompositionPreview() throws Exception {
        long paper = seedExamPaper();
        int sessions = count("t_exam_session");
        long id = db.queryForObject("SELECT question_id FROM t_exam_paper_question WHERE paper_id=?",Long.class,paper);
        var data = payload(true);
        data.putArray("questions").addObject().put("questionId",id).put("score",10)
                .put("requiredAnswer",true).put("sortOrder",1);
        save(true,data);
        var body = request(preview());
        db.update("UPDATE t_question SET answer='需比较损失' WHERE id=?",id);
        call("publish",body,"409");
        var next = request(preview());
        assertNotEquals(body.get("previewId"),next.get("previewId"));
        db.update("DELETE FROM t_question WHERE id=?",id);
        assertFalse(preview().path("blockers").isEmpty());
        call("publish",next,"409");
        assertEquals(sessions,count("t_exam_session"));
    }

    @Test void previewUsesBrowserReadableTimesAndRejectsAnExpiredLogin() throws Exception {
        save(true,payload(true));
        var view = preview();
        assertTrue(view.path("startTime").isTextual(),view::toString);
        assertEquals(start,LocalDateTime.parse(view.path("startTime").asText()));
        assertEquals(start.plusMinutes(60),LocalDateTime.parse(view.path("endTime").asText()));
        UserContext.clear();
        call("preview",Map.of("expectedRevision",1),"401");
    }

    @Test void inaccessibleClassWrongTeacherAndRevisionAreRejected() throws Exception {
        save(true,payload(true));
        var body = request(preview());
        actor(TEACHER,"admin");
        call("publish",body,"403");
        actor(TEACHER+1,"teacher");
        call("publish",body,"404");
        actor(TEACHER,"teacher");
        db.update("UPDATE t_teaching_class SET course_id=6 WHERE id=7");
        assertFalse(preview().path("blockers").isEmpty());
        call("publish",body,"409");
        db.update("UPDATE assessment_wizard_draft SET revision=2 WHERE id=?",draft);
        assertEquals(2,call("publish",body,"409").path("revision").asInt());
        call("preview",Map.of("expectedRevision",1),"409");
    }

    @Test void failedReceiptRollsBackInlineQuestionPaperSessionAndNotice() throws Exception {
        var payload = payload(true);
        ((ObjectNode)payload.at("/questions/0/inlineQuestion")).put("content","回滚验证 " + draft);
        save(true,payload);
        var body = request(preview());
        var tables = List.of("t_question","t_exam_paper","t_exam_paper_question","t_exam_session","t_notice");
        var before = tables.stream().map(this::count).toList();
        db.execute("ALTER TABLE assessment_wizard_draft ADD CONSTRAINT fail_receipt CHECK(id <> " + draft + " OR session_id IS NULL)");
        try {
            assertThrows(jakarta.servlet.ServletException.class, () -> call("publish",body,"200"));
            assertEquals(before,tables.stream().map(this::count).toList());
            assertEquals("EDITING",db.queryForObject("SELECT status FROM assessment_wizard_draft WHERE id=?",String.class,draft));
        } finally { db.execute("ALTER TABLE assessment_wizard_draft DROP CONSTRAINT fail_receipt"); }
        assertTrue(call("publish",body,"200").path("noticePublished").asBoolean());
    }

    @Test void savedBankSnapshotsNeverOverrideCurrentContentAndReusedHomeworkDoesNotCloneThePaper() throws Exception {
        db.update("""
                INSERT INTO t_question(id,course_id,teacher_id,question_type,title,answer,status)
                  VALUES (505,5,33,'short_answer','当前题干','观察损失',1)
                """);
        var data = payload(false);
        data.putArray("questions").addObject().put("questionId",505).put("questionContent","草稿旧题干")
                .put("questionType","SHORT_ANSWER").put("requiredAnswer",true).put("sortOrder",1).put("score",100);
        save(false,data);
        var view = preview();
        assertEquals("当前题干",view.at("/questions/0/content").asText());
        var receipt = call("publish",request(view),"200");
        assertEquals("PUBLISHED",drafts.get(draft).status());
        int previous = draft;
        assertTrue(drafts.list(null,null,null).stream().noneMatch(d -> d.id()==previous));
        int papers = count("t_homework_paper"), sessions = count("t_homework_session");
        save(false,payload(false).put("mode","REUSE").put("paperId",receipt.get("paperId").asLong())
                .set("questions",json.createArrayNode()));
        var reused = call("publish",request(preview()),"200");
        assertEquals(receipt.get("paperId"),reused.get("paperId"));
        assertEquals(papers,count("t_homework_paper"));
        assertEquals(sessions+1,count("t_homework_session"));
        db.update("UPDATE t_question SET status=2 WHERE id=505");
        save(false,data);
        assertFalse(preview().path("blockers").isEmpty());
    }

    @Test void disabledPaperExpiredSessionAndInvalidScoresCannotBeConfirmed() throws Exception {
        var paper = seedExamPaper();
        var body = request(preview());
        db.update("UPDATE t_exam_paper SET status=2 WHERE id=?",paper);
        assertFalse(preview().path("blockers").isEmpty());
        call("publish",body,"409");
        save(true,payload(true).put("startTime",start.minusDays(2).toString()));
        assertFalse(preview().path("blockers").isEmpty());
        for (double score : List.of(-1d,0.001d,10000d)) {
            var data = payload(false);
            ((ObjectNode)data.at("/questions/0")).put("score",score);
            save(false,data);
            assertFalse(preview().path("blockers").isEmpty());
        }
    }

    @Test void sameRequestOnAnotherDraftRollsBackAllNewWrites() throws Exception {
        save(true,payload(true));
        var first = request(preview());
        call("publish",first,"200");
        call("publish",first.deepCopy().put("requestId",UUID.randomUUID().toString()),"409");
        save(true,payload(true));
        var second = request(preview()).put("requestId",first.get("requestId").asText());
        int before = count("t_exam_session"), notices = count("t_notice");
        call("publish",second,"409");
        assertEquals("EDITING",drafts.get(draft).status());
        assertEquals(before,count("t_exam_session"));
        assertEquals(notices,count("t_notice"));
    }
}
