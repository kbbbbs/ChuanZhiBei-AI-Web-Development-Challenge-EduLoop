package com.cupk.aiacademy.assessment;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.mapper.ExamSessionMapper;
import com.cupk.aiacademy.mapper.HomeworkSessionMapper;
import com.cupk.aiacademy.service.ExamLifecycleScheduler;
import com.cupk.aiacademy.service.ExamService;
import com.cupk.aiacademy.service.HomeworkAssessmentService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AssessmentDraftTest {
    private final ObjectMapper json = new ObjectMapper();
    private final DriverManagerDataSource source = new DriverManagerDataSource(
            "jdbc:h2:mem:drafts_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    private final JdbcTemplate db = new JdbcTemplate(source);
    private final AssessmentDraftService service = new AssessmentDraftService(db, json);
    private MockMvc mvc;
    private static final String ROOT = "/api/assessment-drafts";
    private static final String PARTIAL = """
            {"courseId":5,"classId":7,"mode":"NEW","name":"第四章",
             "startTime":"2021-12-01T10:00:00","endTime":"2021-12-01T11:00:00",
             "durationMinutes":60,"publishNotice":false,"questions":[
               {"questionId":4,"questionType":"SINGLE_CHOICE","questionContent":"已有题","score":6,"sortOrder":1},
               {"inlineQuestion":{"type":"SINGLE_CHOICE","content":"半道题","options":[{"optionKey":"A","optionContent":""}]},
                "sortOrder":2,"score":null,"requiredAnswer":true}]}
            """;
    private static void login(int id, String role) {
        var user = new AuthUtils.LoginUser();
        user.setUserId(id);
        user.setRoleCode(role);
        UserContext.set(user);
    }

    @BeforeEach
    void setup() throws Exception {
        login(2, "teacher");
        try (var conn = source.getConnection()) {
            ScriptUtils.executeSqlScript(conn, new ClassPathResource("contest-demo-schema.sql"));
        }
        db.update("INSERT INTO t_course(id,title,category_id,teacher_id) VALUES(5,'AI',1,2),(6,'ML',1,3),(9,'NLP',1,2)");
        db.update("INSERT INTO t_teaching_class(id,class_name,course_id,teacher_id) VALUES(7,'一班',5,2),(8,'二班',6,3),(9,'三班',9,2)");
        db.update("INSERT INTO t_question(id,course_id,teacher_id,title,question_type) VALUES(4,5,2,'已有题','single'),(6,5,3,'其他人','single'),(7,9,2,'异课','single')");
        db.update("INSERT INTO t_exam_paper(id,course_id,teacher_id,title) VALUES(1,5,2,'已建考试卷'),(2,5,3,'异人卷')");
        service.migrate();
        mvc = MockMvcBuilders.standaloneSetup(new AssessmentDraftController(service)).build();
    }

    @AfterEach
    void after() {
        UserContext.clear();
        db.execute("SHUTDOWN");
    }

    private ObjectNode createBody(String key, String kind, String payload) throws Exception {
        return json.createObjectNode().put("clientDraftId", key).put("kind", kind).put("step", 2)
                .set("payload", json.readTree(payload));
    }

    private long createOne() throws Exception {
        return service.create(createBody("unique-1", "HOMEWORK", PARTIAL)).id();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"HOMEWORK", "EXAM"})
    void sharedDraftRequiresExplicitScopeAndDoesNotBindOnRead(String kind) throws Exception {
        db.update("INSERT INTO t_teaching_class(id,class_name,course_id,teacher_id) VALUES(10,'二班',5,2)");
        var shared = service.create(createBody("shared",kind,"{\"courseId\":5}"));
        service.create(createBody("other-class",kind,"{\"courseId\":5,\"classId\":10}"));
        service.create(createBody("other-course",kind,"{\"courseId\":9}"));
        service.create(createBody("no-course",kind,"{\"name\":\"未选课程\"}"));
        service.create(createBody("other-kind",kind.equals("HOMEWORK") ? "EXAM" : "HOMEWORK","{\"courseId\":5}"));
        var removed = service.create(createBody("discarded",kind,"{\"courseId\":5}"));
        service.discard(removed.id(),json.createObjectNode().put("expectedRevision",1));
        String path = ROOT+"?kind="+kind+"&courseId=5&classId=";
        mvc.perform(get(path+7)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get(path+"7&includeUnassigned=true"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(shared.id()));
        mvc.perform(get(path+"10&includeUnassigned=true")).andExpect(jsonPath("$.data.length()").value(2));
        assertNull(service.get(shared.id()).classId());
        var change = json.createObjectNode().put("expectedRevision",1).put("step",3);
        change.putObject("payload").put("courseId",5).put("classId",10);
        service.update(shared.id(),change);
        mvc.perform(get(path+"7&includeUnassigned=true")).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(put(ROOT+"/"+shared.id()).contentType("application/json").content(change.toString()))
                .andExpect(jsonPath("$.code").value("409"));
        db.update("DELETE FROM t_teaching_class WHERE id=10");
        mvc.perform(get(path+"7&includeUnassigned=true")).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get(path+"10&includeUnassigned=true")).andExpect(jsonPath("$.code").value("403"));
    }

    @Test
    void sharedListRejectsMissingScopeAndForeignOrMismatchedClass() throws Exception {
        String path = ROOT+"?includeUnassigned=true";
        for (String filter : new String[]{"&kind=EXAM&classId=7","&kind=EXAM&courseId=5","&courseId=5&classId=7"})
            mvc.perform(get(path+filter)).andExpect(jsonPath("$.code").value("400"));
        for (String filter : new String[]{"&courseId=5&classId=9","&courseId=6&classId=8","&courseId=5&classId=8"})
            mvc.perform(get(path+"&kind=EXAM"+filter)).andExpect(jsonPath("$.code").value("403"));
        login(2,"student");
        mvc.perform(get(path+"&kind=EXAM&courseId=5&classId=7")).andExpect(jsonPath("$.code").value("403"));
    }

    @Test
    void incompleteQuestionReturnsWithOrderAndFieldsAfterManagedDatabaseUpgradeAndRestart() throws Exception {
        var id = createOne();
        assertEquals(id, createOne());
        service.migrate();
        var restarted = new AssessmentDraftService(db, json);
        restarted.migrate();
        var draft = restarted.get(id);
        assertEquals(json.readTree(PARTIAL), draft.payload());
        assertEquals(1, draft.revision());
        assertEquals(2, draft.step());
        assertEquals("一班", draft.className());
        assertEquals("AI", draft.courseTitle());
        assertNotNull(draft.savedAt());
        assertEquals(1, service.list("HOMEWORK", 5, 7).size());
        assertTrue(service.list("EXAM", null, null).isEmpty());
        assertTrue(service.list(null, 9, null).isEmpty());
        assertTrue(service.list(null, null, 9).isEmpty());
        assertEquals(3, count("t_question"));
        assertEquals(0, count("t_homework_paper"));
        assertEquals(0, count("t_homework_session"));
        assertEquals(0, count("t_exam_session"));
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    @Test
    void lostCreateResponseCanRecoverItsIdentityWithoutReplacingStoredWork() throws Exception {
        long first = createOne();
        var retry = createBody("unique-1", "HOMEWORK", "{\"name\":\"客户端在等待保存时的修改\"}");
        mvc.perform(post(ROOT).contentType("application/json").content(retry.toString()))
                .andExpect(jsonPath("$.code").value("200"))
                .andExpect(jsonPath("$.data.id").value(first))
                .andExpect(jsonPath("$.data.payload.name").value("第四章"));
        var next = json.createObjectNode().put("step",3).put("expectedRevision",1).set("payload",retry.get("payload"));
        service.update(first,next);
        mvc.perform(post(ROOT).contentType("application/json").content(createBody("unique-1","HOMEWORK",PARTIAL).toString()))
                .andExpect(jsonPath("$.data.revision").value(2))
                .andExpect(jsonPath("$.data.payload.name").value("客户端在等待保存时的修改"));
        assertEquals(1, count("assessment_wizard_draft"));
    }

    @Test
    void reuseKeepsTheExactPaperAndNeverLoadsItAsThePublishedReceipt() throws Exception {
        var body = createBody("reuse","EXAM","{\"courseId\":5,\"mode\":\"REUSE\",\"paperId\":1,\"questions\":[]}");
        mvc.perform(post(ROOT).contentType("application/json").content(body.toString()))
                .andExpect(jsonPath("$.code").value("200"))
                .andExpect(jsonPath("$.data.payload.paperId").value(1))
                .andExpect(jsonPath("$.data.paperId").doesNotExist());
        mvc.perform(get(ROOT).param("kind","EXAM").param("courseId","5"))
                .andExpect(jsonPath("$.data[0].payload.mode").value("REUSE"));
        assertEquals(2, count("t_exam_paper"));
    }

    @Test
    void sameClientKeyByTeacherAndKindIsDistinctAndDoesNotLeakToOtherRoles() throws Exception {
        long mine = createOne();
        long exam = service.create(createBody("unique-1", "EXAM", PARTIAL)).id();
        assertNotEquals(mine, exam);
        login(3, "teacher");
        assertTrue(service.list(null, null, null).isEmpty());
        assertNotEquals(mine, service.create(createBody("unique-1", "HOMEWORK", "{\"name\":\"课程草稿\"}")).id());
        mvc.perform(get(ROOT + "/" + mine)).andExpect(jsonPath("$.code").value("404"));
        mvc.perform(put(ROOT + "/" + mine).contentType("application/json")
                .content("{\"expectedRevision\":1,\"step\":1,\"payload\":{\"name\":\"变更\"}}"))
                .andExpect(jsonPath("$.code").value("404"));
        mvc.perform(post(ROOT + "/" + mine + "/discard").contentType("application/json").content("{\"expectedRevision\":1}"))
                .andExpect(jsonPath("$.code").value("404"));
        for (String role : Set.of("admin","student")) {
            login(2, role);
            mvc.perform(get(ROOT)).andExpect(jsonPath("$.code").value("403"));
            mvc.perform(post(ROOT).contentType("application/json")
                    .content(createBody("unique-1", "EXAM", PARTIAL).toString())).andExpect(jsonPath("$.code").value("403"));
        }
        UserContext.clear();
        mvc.perform(get(ROOT)).andExpect(jsonPath("$.code").value("401"));
    }

    @Test
    void staleSaveAndDiscardReturnCurrentRevisionAndCannotRecreateTerminalDrafts() throws Exception {
        long id = createOne();
        String path = ROOT + "/" + id;
        String update = "{\"step\":3,\"expectedRevision\":1,\"payload\":" + PARTIAL + "}";
        mvc.perform(put(path).contentType("application/json").content(update))
                .andExpect(jsonPath("$.data.revision").value(2)).andExpect(jsonPath("$.data.step").value(3));
        mvc.perform(put(path).contentType("application/json").content(update))
                .andExpect(jsonPath("$.code").value("409")).andExpect(jsonPath("$.data.revision").value(2));
        mvc.perform(post(path+"/discard").contentType("application/json").content("{\"expectedRevision\":1}"))
                .andExpect(jsonPath("$.code").value("409"));
        mvc.perform(post(path+"/discard").contentType("application/json").content("{\"expectedRevision\":2}"))
                .andExpect(jsonPath("$.data.status").value("DISCARDED"));
        mvc.perform(post(ROOT).contentType("application/json").content(createBody("unique-1","HOMEWORK",PARTIAL).toString()))
                .andExpect(jsonPath("$.code").value("409")).andExpect(jsonPath("$.data.status").value("DISCARDED"));
        assertTrue(service.list(null,null,null).isEmpty());
        long exam = service.create(createBody("unique-1", "EXAM", PARTIAL)).id();
        db.update("UPDATE assessment_wizard_draft SET status='PUBLISHED',paper_id=8,session_id=3 WHERE id=?", exam);
        mvc.perform(put(ROOT + "/" + exam).contentType("application/json").content(update))
                .andExpect(jsonPath("$.code").value("409")).andExpect(jsonPath("$.data.status").value("PUBLISHED"));
        mvc.perform(get(ROOT + "/" + exam)).andExpect(jsonPath("$.data.paperId").value(8))
                .andExpect(jsonPath("$.data.sessionId").value(3));
        assertTrue(service.list(null,null,null).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "{'courseId':'5'}", "{'courseId':1.1}", "{'courseId':2147483649}", "{'courseId':-1}",
            "{'unexpected':true}", "{'mode':'INVALID'}", "{'disableClipboard':'false'}", "{'name':[]}",
            "{'status':'PUBLISHED'}", "{'ownerId':19}", "{'startTime':'invalid'}", "{'questions':'unknown'}",
            "{'questions':[{'score':'ten'}]}", "{'questions':[{'inlineQuestion':{'type':'NEW'}}]}",
            "{'questions':[{'inlineQuestion':{'answers':[{'answerContent':15}]}}]}",
            "{'questions':[{'inlineQuestion':{'options':[{'bad':1}]}}]}",
            "{'questions':[{'inlineQuestion':{'teacherId':6}}]}",
            "{'questions':[{'questionId':4,'inlineQuestion':{'content':'混合'}}]}",
            "{'courseId':5,'mode':'REUSE','paperId':1,'questions':[{'questionId':4}]}"
    })
    void malformedPayloadIsNeverStored(String raw) throws Exception {
        mvc.perform(post(ROOT).contentType("application/json")
                .content(createBody("invalid","EXAM",raw.replace((char)39,(char)34)).toString()))
                .andExpect(jsonPath("$.code").value("400"));
        assertEquals(0, count("assessment_wizard_draft"));
    }

    @Test
    void rejectUnexpectedEnvelopeAndOversizedPayload() throws Exception {
        var base = createBody("key","EXAM",PARTIAL);
        for (var body : new JsonNode[]{base.deepCopy().put("ownerId", 4), base.deepCopy().put("step", 5),
                base.deepCopy().put("step", "2"), base.deepCopy().put("kind", "DRAFT"),
                base.deepCopy().put("clientDraftId", ""), base.deepCopy().set("payload",
                json.createObjectNode().put("name","A".repeat(1_100_000)))}) {
            mvc.perform(post(ROOT).contentType("application/json").content(body.toString())).andExpect(jsonPath("$.code").value("400"));
        }
        assertEquals(0, count("assessment_wizard_draft"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{'courseId':6}", "{'courseId':5,'classId':8}", "{'courseId':5,'classId':9}",
            "{'courseId':5,'mode':'REUSE','paperId':1}", "{'courseId':5,'questions':[{'questionId':6}]}",
            "{'courseId':5,'questions':[{'questionId':7}]}", "{'courseId':5,'questions':[{'questionId':998}]}"
    })
    void rejectCrossOwnerCrossCourseOrWrongPaperKindOnEverySave(String raw) throws Exception {
        long id = createOne();
        String payload = raw.replace((char)39,(char)34);
        mvc.perform(post(ROOT).contentType("application/json").content(createBody("wrong","HOMEWORK",payload).toString()))
                .andExpect(jsonPath("$.code").value("403"));
        mvc.perform(put(ROOT + "/" + id).contentType("application/json")
                        .content("{\"step\":2,\"expectedRevision\":1,\"payload\":" + payload + "}"))
                .andExpect(jsonPath("$.code").value("403"));
        assertEquals(1, service.get(id).revision());
        assertEquals(1, count("assessment_wizard_draft"));
    }

    @Test
    void schedulerPublishesDueSessionsButCannotPublishAnExpiredOrDueWizard() throws Exception {
        long id = createOne();
        long exam = service.create(createBody("exam","EXAM",PARTIAL)).id();
        var config = new MybatisConfiguration();
        config.setEnvironment(new Environment("drafts", new JdbcTransactionFactory(), source));
        config.addMapper(ExamSessionMapper.class);
        config.addMapper(HomeworkSessionMapper.class);
        for (String table : Set.of("t_exam_session","t_homework_session")) {
            db.update("INSERT INTO " + table + "(title,paper_id,status,start_time,end_time) VALUES('对照',1,0,'2020-01-01','2090-01-01')");
        }
        try (var session = new MybatisSqlSessionFactoryBuilder().build(config).openSession(true)) {
            new ExamLifecycleScheduler(new ExamService(session.getMapper(ExamSessionMapper.class),null,null,null),
                    new HomeworkAssessmentService(session.getMapper(HomeworkSessionMapper.class),null,null))
                    .synchronizeScheduledStatuses();
        }
        for (String table : Set.of("t_exam_session","t_homework_session")) {
            assertEquals(1, count(table));
            assertEquals(1, db.queryForObject("SELECT status FROM " + table, Integer.class));
        }
        assertEquals("EDITING", service.get(id).status());
        assertEquals("EDITING", service.get(exam).status());
        assertEquals(3, count("t_question"));
    }

    @Test
    void twoTabsCreateOnceAndOnlyOneUpdateWins() throws Exception {
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        var body = createBody("dupe","EXAM",PARTIAL);
        var barrier = new CyclicBarrier(2);
        var update = json.createObjectNode().put("step",3).put("expectedRevision",1).set("payload", json.readTree(PARTIAL));
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<String> tab = () -> {
                login(2,"teacher");
                try {
                    barrier.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    var id = tx.execute(s -> service.create(body).id());
                    barrier.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    return tx.execute(s -> service.update(id, update).status());
                } catch (AssessmentDraftService.DraftException e) {
                    return e.code;
                } finally {
                    UserContext.clear();
                }
            };
            var a = pool.submit(tab);
            var b = pool.submit(tab);
            assertEquals(Set.of("EDITING","409"), Set.of(a.get(), b.get()));
        }
        assertEquals(1, count("assessment_wizard_draft"));
        assertEquals(2, service.list(null,null,null).getFirst().revision());
    }
}
