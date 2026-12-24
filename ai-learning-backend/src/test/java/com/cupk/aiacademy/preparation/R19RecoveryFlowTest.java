package com.cupk.aiacademy.preparation;

import com.cupk.aiacademy.agent.core.llm.ChatModelClient;
import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.learning.r19.R19Generation;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:r19-recovery-flow;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.sql.init.schema-locations=classpath:contest-demo-schema.sql",
        "learning-analysis.worker-enabled=false"
})
class R19RecoveryFlowTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired R19DraftStore store;
    @Autowired PreparationService service;
    @MockitoBean ChatModelClient model;

    @Test
    void outlineCannotSupplyGeneratedActivityCounts() throws Exception {
        var draft = json.readValue("""
                {"lessonKey":"unplanned","activityCount":3,"completedActivityCount":1,"failedActivityCount":1}
                """, PreparationModels.LessonDraft.class);
        assertNull(draft.getActivityCount());
        assertNull(draft.getCompletedActivityCount());
        assertNull(draft.getFailedActivityCount());
    }

    @Test
    void inFlightAndRecoveringInteractiveViewsDoNotMistakePendingForFailure() throws Exception {
        long id = 9174L;
        seed(id, json.createObjectNode(), System.currentTimeMillis() + 50_000);
        var actor = new AuthUtils.LoginUser();
        actor.setUserId(1);
        actor.setUsername("synthetic-teacher");
        actor.setRoleCode("teacher");
        UserContext.set(actor);
        try {
            // One activity is saved, the next model call is still in flight.
            var lesson = service.get(id).getLessons().getFirst();
            assertEquals("GENERATING", lesson.getStatus());
            assertNull(lesson.getContentMd());
            var publicView = json.valueToTree(lesson);
            assertEquals(2, publicView.path("activityCount").asInt(-1));
            assertEquals(1, publicView.path("completedActivityCount").asInt(-1));
            assertEquals(0, publicView.path("failedActivityCount").asInt(-1));
            jdbc.update("UPDATE t_ai_preparation SET generation_status='RECOVERING_R19' WHERE id=?", id);
            assertEquals("GENERATING", service.get(id).getLessons().getFirst().getStatus());
            jdbc.update("UPDATE t_ai_preparation SET generation_status='FAILED' WHERE id=?", id);
            assertEquals("FAILED", service.get(id).getLessons().getFirst().getStatus());
            jdbc.update("UPDATE t_ai_preparation SET generation_status='RUNNING' WHERE id=?", id);
            var failed = new R19Generation.Activity("invalid","需要修复","parameter-experiment","轨迹","调整参数",
                    List.of(), "FAILED", null, List.of(), 1, 0);
            var activities = new java.util.ArrayList<>(store.current(id).get("lesson-one").draft().sections().getFirst().activities());
            activities.add(failed);
            var draft = new R19Generation.Draft("lesson-one", "梯度下降", List.of(
                    new R19Generation.Section("section-one", "讲解", "保留已写好的讲解", List.of(), activities)));
            store.checkpoint(id, 0, "lesson-one", 1, draft, null, "LESSON_REVIEW", 60);
            var mixed = service.get(id).getLessons().getFirst();
            assertEquals("FAILED", mixed.getStatus());
            assertEquals(1, mixed.getFailedActivityCount());
            assertEquals(1, mixed.getCompletedActivityCount());
            assertEquals(3, mixed.getActivityCount());
        } finally {
            jdbc.update("UPDATE t_ai_preparation SET generation_status='FAILED' WHERE id=?", id);
            UserContext.clear();
        }
    }

    @Test
    void progressWhileModelIsWorkingIsNotTheFinalLessonCheckpoint() throws Exception {
        long id = 9175L;
        seed(id, json.createObjectNode(), System.currentTimeMillis() + 50_000);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(model.call(any(Prompt.class), any(Duration.class))).thenAnswer(call -> {
            entered.countDown();
            release.await(10, TimeUnit.SECONDS);
            throw new IllegalStateException("simulated model failure");
        });
        service.recoverInterruptedJobs();
        service.resumeInterruptedInteractiveActivities();
        try {
            assertTrue(entered.await(8, TimeUnit.SECONDS));
            assertEquals("RUNNING", state(id));
            int progress = jdbc.queryForObject("SELECT progress FROM t_ai_preparation WHERE id=?", Integer.class, id);
            assertTrue(progress > 0 && progress < 99, "Unexpected intermediate progress " + progress);
        } finally {
            release.countDown();
            long stop = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while ("RUNNING".equals(state(id)) && System.nanoTime() < stop) Thread.sleep(25);
        }
        assertEquals("FAILED", state(id));
    }

    @Test
    void repairedDraftClearsOnlyTheCompletedLessonStageWarning() throws Exception {
        long id = 9172L;
        seed(id, json.createObjectNode(), System.currentTimeMillis() + 50_000);
        jdbc.update("UPDATE t_ai_preparation SET generation_status='FAILED',progress=100,error_message='待修复' WHERE id=?", id);
        var actor = new AuthUtils.LoginUser();
        actor.setUserId(1);
        actor.setUsername("synthetic-teacher");
        actor.setRoleCode("teacher");
        UserContext.set(actor);
        try {
            assertEquals("FAILED", service.get(id).getGenerationStatus());
            var corrected = new R19Generation.Draft("lesson-one", "梯度下降", List.of(
                    new R19Generation.Section("section-one", "讲解", "保留讲解，移除失败活动", List.of(), List.of())));
            store.commit(id, 0, java.util.Map.of("lesson-one", new R19DraftStore.Change(1, corrected)));
            var view = service.get(id);
            assertEquals("GENERATED", view.getLessons().getFirst().getStatus());
            assertEquals("SUCCEEDED", view.getGenerationStatus());
            assertEquals(null, view.getErrorMessage());
            jdbc.update("UPDATE t_ai_preparation SET current_stage='QUESTION_REVIEW' WHERE id=?", id);
            assertEquals("FAILED", service.get(id).getGenerationStatus());
            assertEquals("待修复", service.get(id).getErrorMessage());
        } finally { UserContext.clear(); }
    }

    @Test
    void startupClaimsInterruptedLessonsRetainsTheirBudgetAndKeepsUnrelatedValidBlocks() throws Exception {
        var fixture = new ClassPathResource("learning-content/r19/examples/parameter-experiment.json");
        ObjectNode block;
        try (var stream = fixture.getInputStream()) {
            block = (ObjectNode) json.readTree(stream).path("blocks").get(1);
        }
        block.put("id", "first");
        var now = System.currentTimeMillis();
        seed(9101L, block, now + 50_000);
        seed(9102L, block, now - 2000);
        var answer = json.createObjectNode().put("instructions", "调整起点后观察").put("fallback", "阅读原讲解");
        answer.set("config", block.path("config"));
        when(model.call(any(Prompt.class), any(Duration.class))).thenReturn(
                new ChatResponse(List.of(new Generation(new AssistantMessage(answer.toString())))));

        service.recoverInterruptedJobs();
        assertEquals("RECOVERING_R19", state(9101L));
        assertEquals("RECOVERING_R19", state(9102L));
        assertThrows(Exception.class, () -> store.checkpoint(9101L, 0, "lesson-one", 1,
                store.current(9101L, "lesson-one").draft(), null, "LESSON_REVIEW", 40));
        service.resumeInterruptedInteractiveActivities();
        long stop = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while ((state(9101L).equals("RUNNING") || state(9102L).equals("RUNNING")) && System.nanoTime() < stop) {
            Thread.sleep(25);
        }
        assertEquals("SUCCEEDED", state(9101L));
        assertEquals("FAILED", state(9102L));
        var resumed = store.current(9101L, "lesson-one").draft().sections().getFirst().activities();
        var overdue = store.current(9102L, "lesson-one").draft().sections().getFirst().activities();
        assertEquals(block, resumed.getFirst().block());
        assertEquals(block, overdue.getFirst().block());
        assertEquals(2, resumed.getLast().attempts());
        assertEquals("GENERATED", resumed.getLast().status());
        assertEquals(1, overdue.getLast().attempts());
        assertEquals("GENERATION_TIMEOUT", overdue.getLast().errors().getFirst().code());
        verify(model).call(any(Prompt.class), any(Duration.class));
        verify(model, never()).callPlanning(any(Prompt.class), any(Duration.class));
    }

    @Test
    void writeBackRechecksARevokedSourceWhileAnUnrelatedModelCallIsInFlight() throws Exception {
        long id = 9160L;
        int course = 9161;
        String base = UUID.randomUUID().toString();
        String document = UUID.randomUUID().toString();
        String index = UUID.randomUUID().toString();
        String chunk = UUID.randomUUID().toString();
        var fixture = new ClassPathResource("learning-content/r19/examples/parameter-experiment.json");
        ObjectNode block;
        try (var stream = fixture.getInputStream()) {
            block = (ObjectNode) json.readTree(stream).path("blocks").get(1);
        }
        block.put("id", "first");
        seed(id, block, System.currentTimeMillis() + 90_000);
        try (var connection = jdbc.getDataSource().getConnection()) {
            org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection, new ClassPathResource("contest-demo-seed.sql"));
        }
        jdbc.update("INSERT INTO native_rag_base(id,owner_id,name,description) VALUES(?,2,'合成资料','授权测试')", base);
        jdbc.update("""
                INSERT INTO native_rag_document
                  (id,kb_id,title,file_name,file_key,sha256,mime_type,file_size,page_count,chunk_count,embedding_status,active_index_version)
                VALUES(?,?,'合成资料','fixture.txt',?,?,'text/plain',1,1,1,'indexed',?)
                """, document, base, document, document, index);
        jdbc.update("""
                INSERT INTO native_rag_document_version
                  (document_id,document_version,file_key,sha256,file_name,mime_type,file_size,actor_id,active_index_version)
                VALUES(?,1,?,?,'fixture.txt','text/plain',1,1,?)
                """, document, document, document, index);
        jdbc.update("INSERT INTO native_rag_chunk(id,document_id,kb_id,page_number,ordinal_number,content,index_version) VALUES(?,?,?,1,1,'受限摘录哨兵',?)",
                chunk, document, base, index);
        jdbc.update("INSERT INTO native_rag_course_grant(id,owner_id,course_id,document_id,document_version,read_excerpt) VALUES('r19-revocation-grant',1,?,?,1,TRUE)",
                course, document);

        String savedConfig = jdbc.queryForObject("SELECT config_json FROM t_ai_preparation WHERE id=?", String.class, id);
        var config = (ObjectNode) json.readTree(savedConfig);
        config.put("targetCourseId", course);
        jdbc.update("UPDATE t_ai_preparation SET config_json=?,owned_knowledge_base_id=?,teacher_id=2 WHERE id=?", config.toString(), base, id);
        var previous = store.current(id, "lesson-one");
        var origin = json.createObjectNode().put("type", "reference").put("documentId", document)
                .put("documentVersion", "1").put("dependency", "embedded-content");
        origin.putObject("locator").put("kind", "chunk").put("chunkId", chunk);
        var candidate = new R19Generation.Draft("lesson-one", "保留独立正文", List.of(previous.draft().sections().getFirst(),
                new R19Generation.Section("excerpt", "摘录", "受限摘录哨兵", List.of(origin), List.of())));
        store.checkpoint(id, 0, "lesson-one", previous.revision(), candidate, null, "LESSON_REVIEW", 40);

        var entered = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var answer = json.createObjectNode().put("instructions", "比较参数").put("fallback", "阅读解释");
        answer.set("config", block.path("config"));
        when(model.call(any(Prompt.class), any(Duration.class))).thenAnswer(call -> {
            entered.countDown();
            if (!resume.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("测试未释放模型回调");
            return new ChatResponse(List.of(new Generation(new AssistantMessage(answer.toString()))));
        });
        service.recoverInterruptedJobs();
        service.resumeInterruptedInteractiveActivities();
        try {
            assertTrue(entered.await(10, TimeUnit.SECONDS), () ->
                    jdbc.queryForObject("SELECT error_message FROM t_ai_preparation WHERE id=?", String.class, id));
            assertTrue(store.current(id, "lesson-one").draft().markdown().contains("受限摘录哨兵"));
            jdbc.update("UPDATE native_rag_course_grant SET revoked_at=CURRENT_TIMESTAMP WHERE id='r19-revocation-grant'");
        } finally { resume.countDown(); }
        long stop = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while ("RUNNING".equals(state(id)) && System.nanoTime() < stop) Thread.sleep(25);
        assertEquals("FAILED", state(id));
        var latest = store.current(id, "lesson-one").draft();
        assertFalse(latest.markdown().contains("受限摘录哨兵"));
        assertTrue(latest.markdown().contains("保留已写好的讲解"));
        assertEquals(block, latest.sections().getFirst().activities().getFirst().block());
        assertEquals("GENERATED", latest.sections().getFirst().activities().getLast().status());
        assertEquals("SOURCE_UNAVAILABLE", latest.sections().getLast().activities().getFirst().errors().getFirst().code());
    }

    @Test
    void continuousAndStepEntryPointsKeepTheSameOrderedBlocksForFixedResponses() throws Exception {
        try (var connection = jdbc.getDataSource().getConnection()) {
            org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection, new ClassPathResource("contest-demo-seed.sql"));
        }
        var plain = response("""
                {"sections":[{"title":"定义","markdown":"梯度表示局部变化率。"}]}
                """);
        var mixed = response("""
                {"sections":[
                  {"title":"观察","markdown":"看看起点如何改变轨迹。","activities":[
                    {"title":"移动起点","componentId":"parameter-experiment","objective":"比较位置","reason":"实时观察"},
                    {"title":"预测结果","componentId":"prediction-feedback","objective":"核对一步结果","reason":"提交预测"}
                  ]},
                  {"title":"小结","markdown":"位置变化与损失需要分开解释。"}
                ]}
                """);
        when(model.callPlanning(any(Prompt.class), any(Duration.class))).thenReturn(plain, mixed, plain, mixed);
        when(model.call(any(Prompt.class), any(Duration.class))).thenReturn(
                activityAnswer("parameter-experiment"), activityAnswer("prediction-feedback"),
                activityAnswer("parameter-experiment"), activityAnswer("prediction-feedback"));
        var actor = new AuthUtils.LoginUser();
        actor.setUserId(2);
        actor.setUsername("synthetic-teacher");
        actor.setRoleCode("teacher");
        UserContext.set(actor);
        try {
            long continuous = startOrderedProject("CONTINUOUS");
            waitForLessons(continuous);
            long step = startOrderedProject("STEP");
            waitForLessons(step);
            for (String key : List.of("reading-one", "interactive-one")) {
                var first = store.current(continuous, key).draft();
                var second = store.current(step, key).draft();
                assertEquals(first.markdown(), second.markdown());
                assertEquals(activityOrder(first), activityOrder(second));
                if (key.equals("reading-one")) assertTrue(activityOrder(first).isEmpty());
                else assertEquals(2, activityOrder(first).size());
            }
        } finally { UserContext.clear(); }
    }

    private long startOrderedProject(String mode) {
        var config = new PreparationModels.Config();
        config.setTitle("同章入口回归");
        config.setAudience("本科生");
        config.setCategoryId(5);
        config.setLessonContentSchemaVersion(2);
        config.setUseCourseInfoOnly(true);
        config.setIncludeQuestions(false);
        config.setGenerationMode(mode);
        long id = service.create(config).getId();
        var chapter = new PreparationModels.ChapterDraft();
        chapter.setChapterKey("chapter-one");
        chapter.setTitle("定义与实验");
        var reading = new PreparationModels.LessonDraft();
        reading.setLessonKey("reading-one");
        reading.setTitle("定义");
        var interactive = new PreparationModels.LessonDraft();
        interactive.setLessonKey("interactive-one");
        interactive.setTitle("实验");
        chapter.setLessons(List.of(reading, interactive));
        var outline = new PreparationModels.Outline();
        outline.setChapters(List.of(chapter));
        service.saveOutline(id, outline);
        if ("CONTINUOUS".equals(mode)) service.startAll(id, false);
        else service.startLessons(id, "missing");
        return id;
    }

    private void waitForLessons(long id) throws Exception {
        long stop = System.nanoTime() + Duration.ofSeconds(12).toNanos();
        while ("RUNNING".equals(state(id)) && System.nanoTime() < stop) Thread.sleep(25);
        assertEquals("SUCCEEDED", state(id), () ->
                jdbc.queryForObject("SELECT error_message FROM t_ai_preparation WHERE id=?", String.class, id));
    }

    private List<List<Object>> activityOrder(R19Generation.Draft draft) {
        return draft.sections().stream().flatMap(section -> section.activities().stream().map(slot -> List.<Object>of(
                section.title(), slot.componentId(), slot.status(), slot.block().path("config")))).toList();
    }

    private ChatResponse activityAnswer(String component) throws Exception {
        var path = new ClassPathResource("learning-content/r19/examples/" + component + ".json");
        try (var stream = path.getInputStream()) {
            var config = json.readTree(stream).path("blocks").get(1).path("config");
            return response(json.createObjectNode().put("instructions", "观察变化").put("fallback", "阅读小结")
                    .set("config", config).toString());
        }
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private String state(long id) {
        return jdbc.queryForObject("SELECT generation_status FROM t_ai_preparation WHERE id=?", String.class, id);
    }

    private void seed(long id, ObjectNode block, long deadline) throws Exception {
        var config = new PreparationModels.Config();
        config.setTitle("梯度下降");
        config.setAudience("学生");
        config.setLessonContentSchemaVersion(2);
        config.setUseCourseInfoOnly(true);
        config.setIncludeQuestions(false);
        var chapter = new PreparationModels.ChapterDraft();
        chapter.setChapterKey("chapter-one");
        chapter.setTitle("下降过程");
        var lesson = new PreparationModels.LessonDraft();
        lesson.setLessonKey("lesson-one");
        lesson.setTitle("梯度下降");
        chapter.setLessons(List.of(lesson));
        var outline = new PreparationModels.Outline();
        outline.setChapters(List.of(chapter));
        jdbc.update("""
                INSERT INTO t_ai_preparation (id,teacher_id,title,config_json,outline_json,knowledge_base_ids_json,
                  source_files_json,lessons_json,questions_json,current_stage,generation_status)
                VALUES(?,1,'梯度下降',?,?,'[]','[]','[]','[]','LESSON_REVIEW','RUNNING')
                """, id, json.writeValueAsString(config), json.writeValueAsString(outline));
        var completed = new R19Generation.Activity("first", "完成的活动", "parameter-experiment", "观察轨迹", "验证轨迹",
                List.of(), "GENERATED", block, List.of(), 1, 0);
        var pending = new R19Generation.Activity("pending", "待恢复", "parameter-experiment", "比较初值", "重试演算",
                List.of(), "PENDING", null, List.of(), 1, deadline);
        var draft = new R19Generation.Draft("lesson-one", "梯度下降", List.of(
                new R19Generation.Section("section-one", "讲解", "保留已写好的讲解", List.of(), List.of(completed, pending))));
        store.checkpoint(id, 0, "lesson-one", 0, draft, null, "LESSON_REVIEW", 40);
    }
}
