package com.cupk.aiacademy.workbench;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.learning.r19.R19DraftEditor;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.HashSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class TeacherWorkItemsTest {
    private static final String PATH = "/api/teacher/work-items";
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private JdbcTemplate db;
    private TeacherWorkItems items;
    private MockMvc mvc;

    @BeforeEach void setup() {
        var source = new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","sa","");
        db = new JdbcTemplate(source);
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V010__r19_draft_revision.sql"),
                new ClassPathResource("db/migration/V012__r19_publications.sql"),
                new ClassPathResource("db/migration/V014__assessment_drafts.sql"),
                new ClassPathResource("db/migration/V016__preparation_draft_names.sql")).execute(source);
        db.execute("CREATE TABLE t_course(id INT PRIMARY KEY,teacher_id INT,title VARCHAR(80))");
        db.execute("CREATE TABLE t_teaching_class(id INT PRIMARY KEY,course_id INT,teacher_id INT,class_name VARCHAR(80),status INT,course_open BOOLEAN)");
        db.update("INSERT INTO t_course VALUES (5,2,'人工智能基础'),(6,3,'他人课程'),(7,2,'另一门课')");
        db.update("INSERT INTO t_teaching_class VALUES (7,5,2,'一班',1,true),(8,5,2,'二班',1,true),(9,6,3,'三班',1,true),(10,7,2,'四班',1,true)");
        db.execute("CREATE TABLE course_knowledge_base(course_id INT PRIMARY KEY,kb_id VARCHAR(36),archived BOOLEAN)");
        db.execute("CREATE TABLE native_rag_base(id VARCHAR(36) PRIMARY KEY,owner_id INT)");
        db.update("INSERT INTO course_knowledge_base VALUES(5,'kb',false),(6,'other',false)");
        db.update("INSERT INTO native_rag_base VALUES('kb',2),('other',3)");
        db.execute("CREATE TABLE native_rag_document(id VARCHAR(36) PRIMARY KEY,kb_id VARCHAR(36),title VARCHAR(90),processing_state VARCHAR(32),document_version INT,parse_revision INT,processing_job_id VARCHAR(36),created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        db.execute("CREATE TABLE native_rag_ingestion_job(id VARCHAR(36),document_id VARCHAR(36),document_version INT,progress INT,updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        db.execute("CREATE TABLE native_rag_page(document_id VARCHAR(36),document_version INT,parse_revision INT,page_no INT,page_status VARCHAR(20),chosen_text TEXT)");
        db.execute("CREATE TABLE native_rag_page_edit(id BIGINT,document_id VARCHAR(36),document_version INT,page_no INT,edited_text TEXT,created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        db.execute("CREATE TABLE t_question_generation_task(id VARCHAR(36) PRIMARY KEY,actor_id INT,teacher_id BIGINT,kb_id VARCHAR(36),course_id BIGINT,status VARCHAR(20),requested INT,questions_json TEXT,updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        db.execute("CREATE TABLE t_ai_preparation(id BIGINT PRIMARY KEY,teacher_id INT,title VARCHAR(200),config_json TEXT,outline_json TEXT,lessons_json TEXT,project_status VARCHAR(20),current_stage VARCHAR(30),generation_status VARCHAR(20),progress INT,updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,version INT DEFAULT 0)");
        for (String type : new String[]{"homework","exam"}) {
            db.execute("CREATE TABLE t_"+type+"_session(id INT PRIMARY KEY,teacher_id INT,class_id INT,title VARCHAR(80),start_time TIMESTAMP,end_time TIMESTAMP,status INT,update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
            db.execute("CREATE TABLE t_"+type+"_record(id INT PRIMARY KEY,"+type+"_session_id INT,status INT,submit_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP"+("exam".equals(type)?",cheated INT":"")+")");
        }
        items = new TeacherWorkItems(db,json,new R19DraftEditor(null,json));
        mvc = MockMvcBuilders.standaloneSetup(new TeacherWorkItemsController(items)).build();
        login("teacher");
    }

    private void login(String role) {
        var user = new AuthUtils.LoginUser();
        user.setUserId(2);
        user.setRoleCode(role);
        UserContext.set(user);
    }

    @AfterEach void clean() { UserContext.clear(); db.execute("SHUTDOWN"); }

    private TeacherWorkItems.Page page(String bucket) { return items.list(5,null,bucket,null,10); }

    @Test void scopesAndPagingAreValidatedBeforeReads() throws Exception {
        db.update("INSERT INTO t_teaching_class VALUES(11,null,2,'待分配班',1,false)");
        mvc.perform(get(PATH).param("classId","11")).andExpect(jsonPath("$.code").value("403"));
        mvc.perform(get(PATH).param("courseId","6")).andExpect(jsonPath("$.code").value("403"));
        mvc.perform(get(PATH).param("classId","10").param("courseId","5")).andExpect(jsonPath("$.code").value("403"));
        mvc.perform(get(PATH).param("cursor","bad")).andExpect(jsonPath("$.code").value("400"));
        mvc.perform(get(PATH).param("bucket","unknown")).andExpect(jsonPath("$.code").value("400"));
        mvc.perform(get(PATH).param("size","0")).andExpect(jsonPath("$.code").value("400"));
        mvc.perform(get(PATH).param("teacherId","3")).andExpect(jsonPath("$.data.counts.TODO").value(0))
                .andExpect(jsonPath("$.data.asOf").isString()).andExpect(jsonPath("$.data.partialSources").isEmpty());
        login("admin");
        mvc.perform(get(PATH)).andExpect(jsonPath("$.code").value("403"));
        login("student");
        mvc.perform(get(PATH)).andExpect(jsonPath("$.code").value("403"));
        UserContext.clear();
        mvc.perform(get(PATH)).andExpect(jsonPath("$.code").value("401"));
    }

    @Test void allUnsavedQuestionTasksRemainReachableAndRecentInsertsDoNotDuplicatePages() throws Exception {
        for (int i=1;i<=27;i++) {
            db.update("INSERT INTO t_question_generation_task VALUES(?,2,2,'kb',5,'READY',1,'[{}]','2026-08-01')", "a"+i);
        }
        db.update("INSERT INTO t_question_generation_task VALUES('older',2,2,'kb',5,'INCOMPLETE',2,'[{\"saved\":true}]','2026-01-01'),"+
                "('saved',2,2,'kb',5,'READY',1,'[{\"saved\":true}]','2026-01-01'),('hidden',2,2,'other',5,'READY',1,'[{}]','2026-01-01'),"+
                "('other',3,2,'kb',5,'READY',1,'[{}]','2026-01-01'),('abandoned',2,2,'kb',5,'DISCARDED',1,'[]','2026-01-01'),"+
                "('active',2,2,'kb',5,'RUNNING',4,'[{},{}]','2026-01-01')");
        var first = items.list(5,null,"TODO",null,4);
        assertEquals(28L,first.counts().get("TODO"));
        assertEquals(4,first.items().size());
        assertEquals(50,page("PROCESSING").items().getFirst().progress());
        var ids = new HashSet<String>();
        db.update("INSERT INTO t_question_generation_task VALUES('recent',2,2,'kb',5,'READY',1,'[{}]','2026-10-01')");
        var window = first;
        do {
            for(var row : window.items()) assertTrue(ids.add(row.target().get("taskId").toString()));
            window = window.nextCursor()==null ? null : items.list(5,null,"TODO",window.nextCursor(),4);
        } while(window!=null);
        assertEquals(28,ids.size());
        assertTrue(ids.contains("older"));
        mvc.perform(get(PATH).param("courseId","7").param("cursor",first.nextCursor())).andExpect(jsonPath("$.code").value("400"));
        db.update("UPDATE course_knowledge_base SET archived=TRUE");
        assertTrue(page("TODO").items().isEmpty());
    }

    @Test void documentVersionPageAndLatestRevisionAreRespectedWithoutCreatingLibraries() {
        db.update("INSERT INTO native_rag_document(id,kb_id,title,processing_state,document_version,parse_revision,processing_job_id) VALUES"+
                "('doc','kb','教材','READY',3,4,null),('upload','kb','资料','OCR',2,1,'job')");
        db.update("INSERT INTO native_rag_ingestion_job(id,document_id,document_version,progress) VALUES('job','upload',2,44)");
        db.update("INSERT INTO native_rag_page VALUES('doc',2,4,1,'FAILED',null),('doc',3,3,1,'FAILED',null),('doc',3,4,2,'FAILED',null),('doc',3,4,3,'READY','原文')");
        var first = page("TODO");
        assertEquals(1,first.items().size());
        assertEquals(2,first.items().getFirst().target().get("sourcePage"));
        assertEquals(3,first.items().getFirst().target().get("documentVersion"));
        assertEquals(44,page("PROCESSING").items().getFirst().progress());
        db.update("UPDATE native_rag_page SET page_status='READY' WHERE page_no=2");
        assertTrue(page("TODO").items().isEmpty());
        db.update("INSERT INTO native_rag_page_edit(id,document_id,document_version,page_no,edited_text) VALUES(1,'doc',3,3,'修订')");
        assertEquals(3,page("TODO").items().getFirst().target().get("sourcePage"));
        db.update("INSERT INTO native_rag_page_edit(id,document_id,document_version,page_no,edited_text) VALUES(2,'doc',3,3,'原文')");
        assertTrue(items.list(7,null,"TODO",null,5).items().isEmpty());
        assertTrue(page("TODO").items().isEmpty());
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM course_knowledge_base", Integer.class));
    }

    @Test void classScopeIncludesUnassignedDraftsAndCountsOnlySubmittedUnlockedWork() throws Exception {
        db.update("INSERT INTO assessment_wizard_draft(owner_id,kind,client_draft_id,course_id,class_id,step,payload_json) VALUES"+
                "(2,'EXAM','c1',5,null,2,'{\"name\":\"组卷中\"}'),(2,'HOMEWORK','c2',5,8,3,'{}'),(3,'HOMEWORK','c3',5,null,2,'{}')");
        for(String type : new String[]{"exam","homework"}) {
            db.update("INSERT INTO t_"+type+"_session(id,teacher_id,class_id,title,start_time,end_time,status) VALUES"+
               "(1,2,7,'测验','2099-02-01','2099-03-01',1),(2,2,8,'测验二','2099-01-01','2099-03-01',1),"+
               "(3,2,7,'已截止','2020-02-01','2020-03-01',1),(4,2,7,'未发布','2099-02-01','2099-03-01',0)");
        }
        db.update("INSERT INTO t_exam_record(id,exam_session_id,status,cheated) VALUES(1,1,0,0),(2,1,1,0),(3,1,2,0),(4,1,3,0),(5,1,3,1),(6,2,1,0)");
        db.update("INSERT INTO t_homework_record(id,homework_session_id,status) VALUES(1,1,3)");
        var scoped=items.list(5,7,"TODO",null,10);
        assertEquals(4L,scoped.counts().get("TODO"));
        assertEquals(3,scoped.items().size());
        assertEquals(2L,scoped.counts().get("UPCOMING"));
        assertEquals(3L,scoped.totals().get("TODO"));
        assertEquals(2,scoped.items().stream().filter(i->i.kind().equals("EXAM_GRADING")).findFirst().orElseThrow().count());
        assertEquals("2",page("UPCOMING").items().getFirst().objectId());
        db.update("UPDATE assessment_wizard_draft SET status='PUBLISHED'");
        db.update("UPDATE t_exam_record SET status=2");
        db.update("UPDATE t_homework_record SET status=2");
        assertTrue(page("TODO").items().isEmpty());
        mvc.perform(get(PATH).param("bucket","UPCOMING")).andExpect(jsonPath("$.data.items[0].startTime").isString());
    }

    @Test void missingOneSourceKeepsHealthyRowsAndMarksOnlyAffectedTotalsUnknown() throws Exception {
        db.update("INSERT INTO assessment_wizard_draft(owner_id,kind,client_draft_id,course_id,step,payload_json) VALUES (2,'EXAM','test',5,2,'{}')");
        db.execute("DROP TABLE native_rag_page");
        var result=page("TODO");
        assertEquals("EXAM_DRAFT",result.items().getFirst().kind());
        assertTrue(result.partialSources().contains("DOCUMENT"));
        assertNull(result.counts().get("TODO"));
        assertNull(result.counts().get("PROCESSING"));
        assertEquals(0L,result.counts().get("UPCOMING"));
        mvc.perform(get(PATH)).andExpect(jsonPath("$.code").value("200")).andExpect(jsonPath("$.data.items[0].target.step").value(2));
    }

    @Test void closingBeforeScheduledEndRemovesScheduleButNotOutstandingGrading() {
        db.update("INSERT INTO t_exam_session(id,teacher_id,class_id,title,start_time,end_time,status) " +
                "VALUES(8,2,7,'已提前结束','2020-01-01','2099-02-01',2)");
        db.update("INSERT INTO t_exam_record(id,exam_session_id,status,cheated) VALUES(7,8,1,0)");
        assertTrue(page("UPCOMING").items().isEmpty());
        assertEquals(1L,page("TODO").counts().get("TODO"));
    }

    @Test void unboundProjectsAreDistinctFromInaccessibleBindingsAndWaitingProjects() {
        db.update("""
                INSERT INTO t_ai_preparation(id,teacher_id,title,config_json,project_status,current_stage,generation_status,progress) VALUES
                (1,2,'新建','{}','DRAFT','CONFIG','IDLE',0),
                (2,2,'课程转交','{"targetCourseId":6}','DRAFT','CONFIG','IDLE',0),
                (3,2,'课程移除','{"targetCourseId":99}','DRAFT','CONFIG','IDLE',0),
                (4,2,'进行中','{"targetCourseId":5}','DRAFT','WAITING_SOURCES_ALL','WAITING',12),
                (5,3,'他人的备课','{}','DRAFT','CONFIG','IDLE',0),
                (6,2,'已发布','{}','PUBLISHED','READY_TO_PUBLISH','SUCCEEDED',100),
                (7,2,'绑定已失效','{}','DRAFT','CONFIG','IDLE',0)
                """);
        db.update("INSERT INTO r19_preparation_course(project_id,course_id) VALUES(7,6)");
        var all=items.list(null,null,"TODO",null,10);
        assertTrue(all.partialSources().isEmpty());
        assertEquals(1L,all.counts().get("TODO"));
        var project=all.items().getFirst();
        assertNull(project.courseId());
        assertEquals(java.util.Map.of("projectId",1L,"unbound",true),project.target());
        assertTrue(page("TODO").items().isEmpty());
        var active=items.list(5,8,"PROCESSING",null,10).items().getFirst();
        assertEquals("4",active.objectId());
        assertEquals(12,active.progress());
        assertNull(active.classId());
    }

    @Test void failedGenerationWithNoDraftCanStillLocateTheRightLesson() {
        db.update("""
            INSERT INTO t_ai_preparation(id,teacher_id,title,config_json,outline_json,project_status,current_stage,generation_status,progress)
            VALUES(1,2,'失败后恢复','{"targetCourseId":5}','{"chapters":[{"lessons":[{"lessonKey":"L"}]}]}',
            'DRAFT','LESSON_REVIEW','FAILED',50)
            """);
        db.update("INSERT INTO r19_draft_revision(project_id,lesson_key,revision_no,draft_json,error_message) VALUES(1,'L',1,'null','失败原因')");
        var row=page("TODO").items().getFirst();
        assertEquals("L",row.target().get("lessonKey"));
        assertEquals(2,row.target().get("prepStep"));
        assertFalse(row.reason().contains("失败原因"));
    }

    @Test void savedMarkdownWithoutQuestionsLeavesReviewOnlyWhenTheWholeOutlineIsReadable() {
        db.update("""
            INSERT INTO t_ai_preparation(id,teacher_id,title,config_json,outline_json,lessons_json,
              project_status,current_stage,generation_status,progress,version)
            VALUES(2,2,'讲授版','{"targetCourseId":5,"lessonContentSchemaVersion":1}',
              '{"chapters":[{"lessons":[{"lessonKey":"A"},{"lessonKey":"B"}]}]}',
              '[{"lessonKey":"A","contentMd":"导读"},{"lessonKey":"B","contentMd":"例题"}]',
              'DRAFT','LESSON_REVIEW','SUCCEEDED',100,3)
            """);
        assertEquals(2,page("TODO").items().getFirst().target().get("prepStep"));
        db.update("INSERT INTO r19_preparation_save(project_id,draft_name,project_version,lesson_revisions) VALUES(2,'讲授版',3,'{}')");
        assertTrue(page("TODO").partialSources().isEmpty());
        assertTrue(page("TODO").items().isEmpty(), "A saved Markdown draft needs no further lesson review");
        db.update("UPDATE t_ai_preparation SET current_stage='QUESTION_REVIEW'");
        assertEquals(3,page("TODO").items().getFirst().target().get("prepStep"));
        db.update("UPDATE t_ai_preparation SET current_stage='LESSON_REVIEW',version=4");
        assertEquals(2,page("TODO").items().getFirst().target().get("prepStep"));
        db.update("UPDATE t_ai_preparation SET version=3,lessons_json=?", "[{\"lessonKey\":\"A\",\"contentMd\":\"导读\"}]");
        assertEquals(2,page("TODO").items().getFirst().target().get("prepStep"));
    }

    @Test void namedDraftNeedsNoRepeatSaveUntilTheProjectOrLessonChanges() {
        db.update("""
            INSERT INTO t_ai_preparation(id,teacher_id,title,config_json,outline_json,project_status,current_stage,generation_status,progress,version)
            VALUES(1,2,'课程','{"targetCourseId":5}','{"chapters":[{"lessons":[{"lessonKey":"L"}]}]}',
            'DRAFT','READY_TO_PUBLISH','SUCCEEDED',100,5)
            """);
        String reviewed="""
            {"lessonId":"L","title":"实验","sections":[{"id":"s","title":"学习率","markdown":"讲解","origins":[],"activities":[]}],
            "editorial":{"confirmed":["L","s"]}}
            """;
        db.update("INSERT INTO r19_draft_revision(project_id,lesson_key,revision_no,draft_json) VALUES(1,'L',1,?)",reviewed);
        assertEquals(4,page("TODO").items().getFirst().target().get("prepStep"));
        db.update("""
            INSERT INTO r19_preparation_save(project_id,draft_name,project_version,lesson_revisions)
            VALUES(1,'讲授版',5,'{"L":1}')
            """);
        assertTrue(page("TODO").partialSources().isEmpty());
        assertTrue(page("TODO").items().isEmpty(), "A saved draft does not have to be published to every class");
        assertTrue(items.list(5,8,"TODO",null,10).items().isEmpty());
        db.update("UPDATE t_ai_preparation SET version=6");
        assertEquals(4,page("TODO").items().getFirst().target().get("prepStep"));
        db.update("UPDATE r19_preparation_save SET project_version=6");
        db.update("INSERT INTO r19_draft_revision(project_id,lesson_key,revision_no,draft_json) VALUES(1,'L',2,?)",reviewed);
        assertEquals(4,page("TODO").items().getFirst().target().get("prepStep"));
        db.update("UPDATE r19_preparation_save SET lesson_revisions=?", "{\"L\":2}");
        assertTrue(page("TODO").items().isEmpty());
    }

    @Test void onlyCurrentLessonRevisionAndCurrentClassReleaseDetermineReview() throws Exception {
        String outline="{\"chapters\":[{\"lessons\":[{\"lessonKey\":\"L\"}]}]}";
        db.update("INSERT INTO t_ai_preparation(id,teacher_id,title,config_json,outline_json,project_status,current_stage,generation_status,progress) VALUES(1,2,'第四章','{\"targetCourseId\":5}',?,'DRAFT','LESSON_REVIEW','SUCCEEDED',100)",outline);
        String incomplete="""
            {"lessonId":"L","title":"实验","sections":[{"id":"s","title":"学习率","markdown":"讲解","origins":[],
            "activities":[{"id":"act","status":"FAILED","origins":[],"errors":[]}]}]}
            """;
        db.update("INSERT INTO r19_draft_revision(project_id,lesson_key,revision_no,draft_json) VALUES(1,'L',1,?)",incomplete);
        db.update("UPDATE t_ai_preparation SET generation_status='FAILED'");
        var failed=page("TODO").items().getFirst();
        assertEquals("act",failed.target().get("activityId"));
        assertEquals(2,failed.target().get("prepStep"));
        db.update("UPDATE t_ai_preparation SET generation_status='SUCCEEDED'");
        String reviewed="""
            {"lessonId":"L","title":"实验","sections":[{"id":"s","title":"学习率","markdown":"讲解","origins":[],"activities":[]}],
            "editorial":{"confirmed":["L","s"]}}
            """;
        db.update("INSERT INTO r19_draft_revision(project_id,lesson_key,revision_no,draft_json) VALUES(1,'L',2,?)",reviewed);
        assertEquals(4,page("TODO").items().getFirst().target().get("prepStep"));
        db.update("INSERT INTO r19_preparation_lesson_link VALUES(1,'L',10,false)");
        db.update("INSERT INTO r19_course_release(id,course_id,project_id,state) VALUES('release',5,1,'CANDIDATE')");
        db.update("INSERT INTO r19_lesson_release VALUES('v1',10,'fingerprint',?)","""
            {"canonical":{"schemaVersion":2,"lessonId":"L","title":"实验","blocks":[{"type":"markdown","id":"s","title":"学习率","content":"讲解","origins":[]}]}}
            """);
        db.update("INSERT INTO r19_release_lesson VALUES('release',10,'v1',1)");
        db.update("INSERT INTO r19_class_release VALUES(5,7,'release',2,'period')");
        assertTrue(items.list(5,7,"TODO",null,10).items().isEmpty());
        assertEquals(4,items.list(5,8,"TODO",null,10).items().getFirst().target().get("prepStep"));
        assertTrue(page("TODO").items().isEmpty());
        db.update("INSERT INTO r19_draft_revision(project_id,lesson_key,revision_no,draft_json) VALUES(1,'L',3,?)",reviewed.replace("讲解","修订"));
        assertEquals(1,items.list(5,7,"TODO",null,10).items().size());
    }
}
