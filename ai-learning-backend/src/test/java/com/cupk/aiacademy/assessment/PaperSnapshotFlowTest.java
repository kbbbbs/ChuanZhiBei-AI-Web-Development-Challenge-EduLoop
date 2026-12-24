package com.cupk.aiacademy.assessment;

import com.cupk.aiacademy.common.*;
import com.cupk.aiacademy.agent.action.AgentActionExecutionContext;
import com.cupk.aiacademy.agent.action.exam.ExamPaperUpdateActionExecutor;
import com.cupk.aiacademy.dto.*;
import com.cupk.aiacademy.service.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import com.cupk.aiacademy.dto.imports.PaperImportConfirmRequest;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:m75-papers;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "learning-analysis.worker-enabled=false"
})
class PaperSnapshotFlowTest {
    @Autowired JdbcTemplate db;
    @Autowired PaperService exams;
    @Autowired HomeworkPaperService homeworks;
    @Autowired ExamService examSessions;
    @Autowired HomeworkAssessmentService homeworkSessions;
    @Autowired SubmissionService examAnswers;
    @Autowired HomeworkSubmissionService homeworkAnswers;
    @Autowired QuestionService bank;
    @Autowired ImportService imports;
    @Autowired ExamPaperUpdateActionExecutor agent;
    private static final String FIRST = "第一次更新后的位置？";
    private static final String SECOND = "第二次更新后的位置？";

    @BeforeEach void setup() throws Exception {
        try (var connection = db.getDataSource().getConnection()) {
            assertEquals("jdbc:h2:mem:m75-papers", connection.getMetaData().getURL());
        }
        actor(2, "teacher");
        db.update("MERGE INTO t_course(id,title,teacher_id,status) KEY(id) VALUES(51,'梯度下降',2,1)");
        db.update("MERGE INTO t_teaching_class(id,course_id,teacher_id,class_name,status,course_open) KEY(id) VALUES(71,51,2,'一班',1,TRUE),(72,51,2,'二班',1,TRUE)");
        db.update("MERGE INTO t_class_student(id,class_id,student_id,status) KEY(id) VALUES(1,71,3,1),(2,71,4,1),(3,72,5,1)");
    }

    @AfterEach void clear() { UserContext.clear(); }

    private void actor(int id, String role) {
        var user = new AuthUtils.LoginUser();
        user.setUserId(id);
        user.setRoleCode(role);
        UserContext.set(user);
    }

    private QuestionRequestDTO item(String title, String correct) {
        var input = new QuestionRequestDTO();
        input.setCourseId(51L);
        input.setContent(title);
        input.setDifficulty(Difficulty.EASY);
        input.setType(QuestionType.FILL_BLANK);
        var key = new QuestionRequestDTO.QuestionAnswerRequest();
        key.setAnswerContent(correct);
        key.setSortOrder(1);
        input.setAnswers(List.of(key));
        return input;
    }

    private PaperRequestDTO paper(long id, PaperStatus status) {
        var input = new PaperRequestDTO();
        input.setCourseId(51L);
        input.setName("梯度下降");
        input.setStatus(status);
        input.setDurationMinutes(60);
        input.setIgnoreWarnings(true);
        var link = new PaperRequestDTO.PaperQuestionRequest();
        link.setQuestionId(id);
        link.setRequiredAnswer(true);
        link.setScore(BigDecimal.valueOf(5));
        link.setSortOrder(3);
        input.setQuestions(List.of(link));
        return input;
    }

    private long arrange(boolean exam, long paper, long group) {
        actor(2, "teacher");
        var input = new ExamRequestDTO();
        input.setClassId(group);
        input.setName("实验测试");
        input.setDurationMinutes(60);
        input.setPaperId(paper);
        input.setStartTime(LocalDateTime.now().minusMinutes(2));
        input.setEndTime(LocalDateTime.now().plusHours(1));
        input.setStatus(ExamStatus.PUBLISHED);
        return (exam ? examSessions.create(input) : homeworkSessions.create(input)).getId();
    }

    private SubmissionResponseDTO open(boolean exam, long session, int student) {
        actor(student, "student");
        return exam ? examAnswers.start(session, null) : homeworkAnswers.start(session, null);
    }

    private void answer(boolean exam, SubmissionResponseDTO row, int student, String value) {
        actor(student, "student");
        var request = new SubmissionRequestsDTO.SaveAnswerRequest();
        var item = new SubmissionRequestsDTO.AnswerItem();
        item.setPaperQuestionId(row.getAnswers().getFirst().getPaperQuestionId());
        item.setAnswerContent(value);
        request.setAnswers(List.of(item));
        if (exam) examAnswers.saveAnswers(row.getId(), request);
        else homeworkAnswers.saveAnswers(row.getId(), request);
        var graded = exam ? examAnswers.submit(row.getId()) : homeworkAnswers.submit(row.getId());
        assertEquals(0, BigDecimal.valueOf(5).compareTo(graded.getObjectiveScore()));
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void samePaperAcrossGroupsAndDelayedStarts(boolean exam) {
        long question = bank.create(item(FIRST, "2")).getId();
        var request = paper(question, PaperStatus.PUBLISHED);
        long id = (exam ? exams.create(request) : homeworks.create(request)).getId();
        long groupA = arrange(exam,id,71);
        var first = open(exam,groupA,3);
        actor(2,"teacher");
        bank.update(question,item(SECOND,"-1"));
        var read = exam ? exams.getById(id) : homeworks.getById(id);
        var late = open(exam,groupA,4);
        long groupB = arrange(exam,id,72);
        var second = open(exam,groupB,5);
        assertNotEquals(groupA,groupB);
        assertAll(
            () -> assertEquals(FIRST, read.getPaperQuestions().getFirst().getQuestionContent()),
            () -> assertEquals(FIRST, late.getAnswers().getFirst().getQuestionContent()),
            () -> assertEquals(FIRST, second.getAnswers().getFirst().getQuestionContent()),
            () -> answer(exam,first,3,"2"),
            () -> answer(exam,late,4,"2"),
            () -> answer(exam,second,5,"2")
        );
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void copyingPreservesOriginalUntilExplicitReplacement(boolean exam) {
        long question = bank.create(item(FIRST, "2")).getId();
        var request = paper(question, PaperStatus.DRAFT);
        long id = (exam ? exams.create(request) : homeworks.create(request)).getId();
        var enabled = exam ? exams.publish(id) : homeworks.publish(id);
        assertEquals("FROZEN",enabled.getSnapshotStatus());
        bank.update(question,item(SECOND,"-1"));
        var copy = exam ? exams.copy(id) : homeworks.copy(id);
        assertEquals(id,copy.getSourcePaperId());
        assertNotEquals(id,copy.getId());
        assertEquals(FIRST,copy.getPaperQuestions().getFirst().getQuestionContent());
        var preserve = paper(question,PaperStatus.PUBLISHED);
        preserve.getQuestions().getFirst().setSourcePaperQuestionId(copy.getPaperQuestions().getFirst().getSourcePaperQuestionId());
        var retained = exam ? exams.update(copy.getId(),preserve) : homeworks.update(copy.getId(),preserve);
        assertEquals(FIRST,retained.getPaperQuestions().getFirst().getQuestionContent());
        var replacement = exam ? exams.copy(id) : homeworks.copy(id);
        var updated = paper(question,PaperStatus.PUBLISHED);
        var v2 = exam ? exams.update(replacement.getId(),updated) : homeworks.update(replacement.getId(),updated);
        assertEquals(SECOND,v2.getPaperQuestions().getFirst().getQuestionContent());
        assertEquals(id,v2.getSourcePaperId());
        assertThrows(BusinessException.class,()->bank.delete(question));
        assertThrows(BusinessException.class,()->{if(exam) exams.delete(id); else homeworks.delete(id);});
        var session = arrange(exam,v2.getId(),72);
        answer(exam,open(exam,session,5),5,"-1");
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void answerOnlyChangeAndDisablingDoNotInvalidateExistingVersion(boolean exam) {
        long q=bank.create(item(FIRST,"2")).getId();
        var paper=paper(q,PaperStatus.PUBLISHED);
        var enabled=exam ? exams.create(paper) : homeworks.create(paper);
        bank.update(q,item(FIRST,"-1"));
        db.update("UPDATE t_question SET status=2 WHERE id=?",q);
        var session=arrange(exam,enabled.getId(),71);
        answer(exam,open(exam,session,4),4,"2");
        actor(2,"teacher");
        String table=exam?"t_exam_paper":"t_homework_paper";
        int before=db.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class);
        assertThrows(BusinessException.class,()->{ if(exam) exams.create(paper); else homeworks.create(paper); });
        assertEquals(before,db.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class));
    }

    @ParameterizedTest @ValueSource(strings = {"csv","xlsx"})
    void sameNameRoundTripRetainsCourseKindAndFrozenQuestion(String format) {
        long q1=bank.create(item(FIRST,"2")).getId();
        long q2=bank.create(item(SECOND,"-1")).getId();
        var exam=paper(q1,PaperStatus.PUBLISHED);
        var work=paper(q2,PaperStatus.PUBLISHED);
        exam.setName("同名往返-"+format);
        work.setName(exam.getName());
        exams.create(exam);
        homeworks.create(work);
        bank.update(q1,item("题库新题一","0"));
        bank.update(q2,item("题库新题二","0"));
        for (boolean homework : List.of(true,false)) {
            var file=imports.exportData(homework ? "homework-papers" : "papers",format,
                    Map.of("courseId","51","keyword",exam.getName()));
            var upload=new MockMultipartFile("file","paper."+format,null,file.bytes());
            var preview=imports.previewPapers(upload,51L,homework);
            assertEquals(1,preview.getValidRows());
            assertEquals(0,imports.previewPapers(upload,51L,!homework).getValidRows());
            var input=new PaperImportConfirmRequest();
            input.setName("导入复核");
            input.setCourseId(51L);
            input.setStatus(PaperStatus.PUBLISHED);
            input.setDurationMinutes(60);
            input.setItems(preview.getItems());
            var created=imports.confirmPapers(input,homework);
            assertEquals(1,created.getSuccess(),created.getItems().getFirst().getError());
            var read=(PaperResponseDTO)created.getItems().getFirst().getResult();
            assertEquals(51L,read.getCourseId());
            assertEquals(homework ? SECOND : FIRST,read.getPaperQuestions().getFirst().getQuestionContent());
            var session=arrange(!homework,read.getId(),71);
            answer(!homework,open(!homework,session,4),4,homework ? "-1" : "2");
            actor(2,"teacher");
        }
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void parallelEnableCreatesOneVersionAndArchivedPaperRemainsProtected(boolean exam) throws Exception {
        var input=paper(bank.create(item(FIRST,"2")).getId(),PaperStatus.DRAFT);
        long id=(exam ? exams.create(input) : homeworks.create(input)).getId();
        var gate=new CyclicBarrier(2);
        Callable<Integer> enable = () -> {
            actor(2,"teacher");
            try {
                gate.await(5,TimeUnit.SECONDS);
                if (exam) exams.publish(id); else homeworks.publish(id);
                return 1;
            } catch (BusinessException blocked) {
                assertTrue(blocked.getMessage().contains("另存新版"));
                return 0;
            } finally {
                clear();
            }
        };
        try (var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(enable);
            var second=pool.submit(enable);
            assertEquals(1,first.get(10,TimeUnit.SECONDS)+second.get(10,TimeUnit.SECONDS));
        }
        if (exam) {
            var change=new AgentActionExecutionContext(UserContext.get(),Map.of("paperId",id,"totalScore",7),"");
            var failure=assertThrows(BusinessException.class,()->agent.execute(change));
            assertTrue(failure.getMessage().contains("另存新版"));
        }
        String table=exam?"t_exam_paper":"t_homework_paper";
        db.update("UPDATE "+table+" SET status=2 WHERE id=?",id);
        assertThrows(BusinessException.class,()->{if(exam) exams.delete(id); else homeworks.delete(id);});
        assertEquals(1,db.queryForObject("""
                SELECT COUNT(*) FROM assessment_paper_version WHERE kind=? AND paper_id=? AND state='FROZEN' AND total_score=5
                """,Integer.class,exam?"EXAM":"HOMEWORK",id));
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void interruptedSnapshotWriteRollsBackActivation(boolean exam) {
        var input=paper(bank.create(item(FIRST,"2")).getId(),PaperStatus.DRAFT);
        long id=(exam ? exams.create(input) : homeworks.create(input)).getId();
        String kind=exam?"EXAM":"HOMEWORK";
        db.execute("ALTER TABLE assessment_paper_version ADD CONSTRAINT fail_write CHECK(kind<>'"+kind+"' OR paper_id<>"+id+")");
        try {
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    ()->{if(exam) exams.publish(id); else homeworks.publish(id);});
        } finally {
            db.execute("ALTER TABLE assessment_paper_version DROP CONSTRAINT fail_write");
        }
        var draft=exam ? exams.getById(id) : homeworks.getById(id);
        assertEquals(PaperStatus.DRAFT,draft.getStatus());
        assertEquals(FIRST,draft.getPaperQuestions().getFirst().getQuestionContent());
        var enabled=exam ? exams.publish(id) : homeworks.publish(id);
        assertEquals("FROZEN",enabled.getSnapshotStatus());
    }
}
