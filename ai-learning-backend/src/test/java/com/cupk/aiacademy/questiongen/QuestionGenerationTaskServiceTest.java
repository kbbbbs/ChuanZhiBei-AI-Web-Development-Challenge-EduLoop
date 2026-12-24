package com.cupk.aiacademy.questiongen;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.common.Difficulty;
import com.cupk.aiacademy.common.ForbiddenException;
import com.cupk.aiacademy.common.QuestionType;
import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.dto.GenerateQuestionsFromKbRequest;
import com.cupk.aiacademy.dto.QuestionRequestDTO;
import com.cupk.aiacademy.dto.QuestionResponseDTO;
import com.cupk.aiacademy.pojo.Course;
import com.cupk.aiacademy.rag.NativeRagService;
import com.cupk.aiacademy.service.PermissionService;
import com.cupk.aiacademy.service.QuestionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real H2 task storage; question generation and the question bank are controlled. */
class QuestionGenerationTaskServiceTest {
    private static final ValidatorFactory VALIDATORS = Validation.buildDefaultValidatorFactory();

    @AfterAll
    static void close() { VALIDATORS.close(); }
    private final QuestionService questions = mock(QuestionService.class);
    private final PermissionService permissions = mock(PermissionService.class);
    private final NativeRagService rag = mock(NativeRagService.class);
    private final List<Runnable> queued = new ArrayList<>();
    private final List<Integer> requestedCounts = new ArrayList<>();
    private final AtomicInteger made = new AtomicInteger();
    private final Set<Integer> failingCalls = new HashSet<>();
    private QuestionGenerationTaskService service;
    private JdbcTemplate db;
    private final String kb = UUID.randomUUID().toString();

    @BeforeEach
    void setup() {
        db = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", ""));
        db.execute("CREATE TABLE course_knowledge_base(course_id INTEGER PRIMARY KEY, kb_id VARCHAR(36), archived BOOLEAN)");
        db.execute("CREATE TABLE native_rag_base(id VARCHAR(36) PRIMARY KEY, owner_id INTEGER NOT NULL)");
        db.update("INSERT INTO native_rag_base VALUES(?,7)",kb);
        db.update("INSERT INTO course_knowledge_base VALUES(3,?,FALSE)",kb);
        db.execute("CREATE TABLE test_bank(id INTEGER AUTO_INCREMENT PRIMARY KEY, title VARCHAR(500))");
        service = new QuestionGenerationTaskService(db, questions, permissions, rag, new ObjectMapper(), queued::add,
                new DataSourceTransactionManager(db.getDataSource()),VALIDATORS.getValidator());
        service.initialize();
        login(7);
        Course course = new Course();
        course.setId(3);
        course.setTeacherId(7);
        when(permissions.getCourse(3)).thenReturn(course);
        when(permissions.resolveActiveUser(anyInt())).thenAnswer(call -> user(call.getArgument(0)));
        when(questions.generateFromKnowledgeBase(any(), eq(7L))).thenAnswer(call -> {
            GenerateQuestionsFromKbRequest request = call.getArgument(0);
            requestedCounts.add(request.getCount());
            if (failingCalls.remove(requestedCounts.size())) throw new BusinessException("模型暂不可用");
            List<QuestionRequestDTO> batch = new ArrayList<>();
            for (int i = 0; i < request.getCount(); i++) batch.add(question("题目 " + made.incrementAndGet()));
            return batch;
        });
    }

    @AfterEach
    void clear() { UserContext.clear(); }

    @Test
    void finishedBatchesSurviveAFailureAndResumingGeneratesOnlyTheRemainder() {
        failingCalls.add(2);
        String id = id(service.start(request(12)));
        runQueued();

        Map<String, Object> interrupted = service.get(id);
        assertEquals("INCOMPLETE", interrupted.get("status"));
        assertEquals(5, interrupted.get("generated"));
        assertTrue(interrupted.get("errorMessage").toString().contains("模型暂不可用"));

        service.resume(id);
        runQueued();
        Map<String, Object> done = service.get(id);
        assertEquals("READY", done.get("status"));
        assertEquals(12, done.get("generated"));
        assertEquals(List.of(5, 5, 5, 2), requestedCounts);
        assertEquals(12, drafts(done).stream().map(item -> item.get("content")).distinct().count());
        assertNull(UserContext.get(), "the worker must not leave an identity behind");
        login(7);
    }

    @Test
    void savingTwiceNeverWritesTheSameQuestionTwice() {
        String id = id(service.start(request(3)));
        runQueued();
        AtomicInteger creates = new AtomicInteger();
        when(questions.create(any())).thenAnswer(call -> {
            if (creates.incrementAndGet() == 2) throw new BusinessException("答案缺失");
            QuestionResponseDTO created = new QuestionResponseDTO();
            created.setId((long) creates.get());
            return created;
        });

        Map<String, Object> first = service.save(id);
        assertEquals(2, first.get("savedNow"));
        assertEquals(1, first.get("failedNow"));
        assertEquals("READY", service.get(id).get("status"));

        Map<String, Object> second = service.save(id);
        assertEquals(1, second.get("savedNow"));
        assertEquals(4, creates.get());
        assertEquals("SAVED", service.get(id).get("status"));
        assertEquals(0, service.save(id).get("savedNow"));
        assertEquals(4, creates.get());
    }

    @Test
    void editsReplaceUnsavedDraftsButNeverChangeSavedOnes() {
        String id = id(service.start(request(3)));
        runQueued();
        when(questions.create(any())).thenAnswer(call -> {
            if (((QuestionRequestDTO) call.getArgument(0)).getContent().equals("题目 1")) {
                QuestionResponseDTO created = new QuestionResponseDTO();
                created.setId(1L);
                return created;
            }
            throw new BusinessException("稍后再存");
        });
        service.save(id);

        List<Map<String, Object>> edited = new ArrayList<>();
        for (Map<String, Object> draft : drafts(service.get(id))) edited.add(new LinkedHashMap<>(draft));
        edited.getFirst().put("content", "试图修改已入库的题");
        edited.get(1).put("content", "改写后的第二题");
        edited.remove(2);
        List<Map<String, Object>> stored = drafts(service.updateDrafts(id, edited));

        assertEquals(List.of("题目 1", "改写后的第二题"), stored.stream().map(item -> item.get("content")).toList());
        assertEquals(true, stored.getFirst().get("saved"));
    }

    @Test
    void tasksBelongToTheTeacherWhoStartedThem() {
        String id = id(service.start(request(2)));
        login(8);
        assertThrows(ForbiddenException.class, () -> service.get(id));
        assertTrue(service.list(kb).isEmpty());
        login(7);
        assertEquals(1, service.list(kb).size());
    }

    @Test
    void simultaneousRequestsCommitOneInsertAndOneMatchingReceipt() throws Exception {
        String id = ready(1);
        CountDownLatch entered = new CountDownLatch(1), second = new CountDownLatch(1);
        AtomicInteger inserts = new AtomicInteger();
        when(questions.create(any())).thenAnswer(call -> {
            if (inserts.incrementAndGet() == 1) {
                entered.countDown();
                second.await(600, TimeUnit.MILLISECONDS);
            } else second.countDown();
            db.update("INSERT INTO test_bank(title) VALUES(?)", ((QuestionRequestDTO) call.getArgument(0)).getContent());
            return receipt(12);
        });
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var one = threads.submit(() -> service.save(id));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            var two = threads.submit(() -> service.save(id));
            int writes = (int) one.get(7, TimeUnit.SECONDS).get("savedNow") + (int) two.get(7, TimeUnit.SECONDS).get("savedNow");
            assertEquals(1,writes);
        }
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM test_bank",Integer.class));
        assertEquals(12,drafts(service.get(id)).getFirst().get("savedId"));
    }

    @Test
    void insertionWithoutAReceiptRollsBackAndIsRetryable() {
        String id=ready(1);
        when(questions.create(any())).thenAnswer(call -> {
            db.update("INSERT INTO test_bank(title) VALUES('孤立题目')");
            throw new IllegalStateException("unexpected test detail");
        }).thenReturn(receipt(42));
        Map<String,Object> result=service.save(id);
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM test_bank",Integer.class));
        assertEquals(1,result.get("failedNow"));
        assertFalse(result.toString().contains("unexpected test detail"));
        assertEquals(1,service.save(id).get("savedNow"));
        assertEquals(42,drafts(service.get(id)).getFirst().get("savedId"));
    }

    @Test
    void persistedDraftNeverCarriesTeacherExcerptsOrChangesTheBoundCourseOnSave() {
        String id=ready(1);
        var original=drafts(service.get(id)).getFirst();
        assertEquals("讲解",original.get("analysis"));
        assertTrue(original.get("generationReference").toString().contains("仅教师可见的资料"));
        original.put("courseId", 99);
        original.put("teacherId",88);
        original.put("generationReference","伪造出处");
        original.put("saved",true);
        original.put("savedId",123);
        var changed=service.updateDrafts(id,List.of(original));
        assertFalse(changed.toString().contains("伪造出处"));
        assertEquals(0,changed.get("saved"));
        when(questions.create(any())).thenReturn(receipt(55));
        assertEquals("SAVED",service.save(id).get("status"));
        verify(questions).create(argThat(q->q.getTeacherId()==7L && q.getCourseId()==3L && "讲解".equals(q.getAnalysis())));
    }

    @Test
    void malformedAnswerAndMissingQuestionIdentifierStayUnpublished() {
        String id=ready(2);
        var edits=drafts(service.get(id));
        edits.getFirst().put("answers",List.of());
        service.updateDrafts(id,edits);
        var result=service.save(id);
        assertEquals(0,result.get("savedNow"));
        assertEquals(2,result.get("failedNow"));
        assertEquals("READY",result.get("status"));
        verify(questions,times(1)).create(any());
    }

    @Test
    void incompleteGenerationKeepsItsResumeActionEvenIfAllExistingRowsAreSaved() {
        failingCalls.add(2);
        String id=ready(6);
        when(questions.create(any())).thenReturn(receipt(33));
        assertEquals("INCOMPLETE",service.save(id).get("status"));
        service.resume(id);
        runQueued();
        assertEquals(6,service.get(id).get("generated"));
        assertEquals(5,service.get(id).get("saved"));
        assertEquals(List.of(5,1,1),requestedCounts);
    }

    @Test
    void discardedTaskCannotBeSavedRestoredOrEditedByAnOldWindow() {
        String id=ready(1);
        var old=drafts(service.get(id));
        service.discard(id);
        assertThrows(BusinessException.class,()->service.save(id));
        assertThrows(BusinessException.class,()->service.updateDrafts(id,old));
        assertThrows(BusinessException.class,()->service.resume(id));
        verify(questions,never()).create(any());
    }

    @Test
    void taskRevalidatesCourseAndBoundLibraryBeforeEveryReadAndWrite() {
        db.update("UPDATE course_knowledge_base SET course_id=4");
        assertThrows(ForbiddenException.class,()->service.start(request(1)));
        db.update("UPDATE course_knowledge_base SET course_id=3");
        String id=ready(1);
        db.update("UPDATE course_knowledge_base SET archived=TRUE");
        assertThrows(ForbiddenException.class,()->service.get(id));
        assertThrows(ForbiddenException.class,()->service.save(id));
        // MySQL drivers may return a numeric flag for a BOOLEAN alias.
        db.execute("ALTER TABLE course_knowledge_base MODIFY COLUMN archived TINYINT");
        assertThrows(ForbiddenException.class,()->service.get(id));
        db.update("UPDATE course_knowledge_base SET archived=FALSE");
        assertEquals(id,service.get(id).get("id"));
        permissions.getCourse(3).setTeacherId(8);
        assertThrows(ForbiddenException.class,()->service.get(id));
        verify(questions,never()).create(any());
    }

    @Test
    void invalidOrDuplicateIdentitiesAreNeverTurnedIntoNewDraftRows() {
        String id=ready(1);
        var draft=drafts(service.get(id)).getFirst();
        assertThrows(BusinessException.class,()->service.updateDrafts(id,List.of(draft,draft)));
        draft.put("draftId","other-task");
        assertThrows(BusinessException.class,()->service.updateDrafts(id,List.of(draft)));
        assertEquals(1,service.get(id).get("generated"));
    }

    private String ready(int count) {
        String id=id(service.start(request(count)));
        runQueued();
        return id;
    }

    private QuestionResponseDTO receipt(long questionId) {
        QuestionResponseDTO response=new QuestionResponseDTO();
        response.setId(questionId);
        return response;
    }

    private void runQueued() {
        while (!queued.isEmpty()) queued.removeFirst().run();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> drafts(Map<String, Object> view) {
        return (List<Map<String, Object>>) view.get("questions");
    }

    private String id(Map<String, Object> view) { return view.get("id").toString(); }

    private GenerateQuestionsFromKbRequest request(int count) {
        GenerateQuestionsFromKbRequest request = new GenerateQuestionsFromKbRequest();
        request.setKnowledgeBaseId(kb);
        request.setCourseId(3L);
        request.setCount(count);
        return request;
    }

    private QuestionRequestDTO question(String content) {
        QuestionRequestDTO question = new QuestionRequestDTO();
        question.setContent(content);
        question.setType(QuestionType.SHORT_ANSWER);
        question.setDifficulty(Difficulty.MEDIUM);
        question.setAnalysis("讲解\n\n### 生成参考资料（供教师核验）\n\n仅教师可见的资料");
        var answer=new QuestionRequestDTO.QuestionAnswerRequest();
        answer.setAnswerContent("标准答案");
        answer.setSortOrder(1);
        question.setAnswers(List.of(answer));
        question.setCourseId(3L);
        question.setTeacherId(7L);
        return question;
    }

    private AuthUtils.LoginUser user(int id) {
        AuthUtils.LoginUser user = new AuthUtils.LoginUser();
        user.setUserId(id);
        user.setRoleCode("teacher");
        return user;
    }

    private void login(int id) {
        UserContext.set(user(id));
        when(permissions.currentUser()).thenReturn(user(id));
    }
}
