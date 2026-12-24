package com.cupk.aiacademy.rag;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.GlobalExceptionHandler;
import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.service.PermissionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CourseLibraryOverviewTest {
    private static final String PATH = "/api/teacher/course-libraries";
    private JdbcTemplate db;
    private MockMvc mvc;
    private CourseKnowledgeService libraries;

    private static void login(int id, String role) {
        var user = new AuthUtils.LoginUser();
        user.setRoleCode(role);
        user.setUserId(id);
        UserContext.set(user);
    }

    @BeforeEach void start() {
        db = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", ""));
        db.execute("CREATE TABLE t_course(id INT PRIMARY KEY,title VARCHAR(200),teacher_id INT,status INT,setup_stage VARCHAR(24))");
        db.execute("CREATE TABLE native_rag_base(id VARCHAR(36) PRIMARY KEY,owner_id INT)");
        db.execute("CREATE TABLE native_rag_document(id VARCHAR(36) PRIMARY KEY,kb_id VARCHAR(36),processing_state VARCHAR(32),document_version INT,parse_revision INT,processing_job_id VARCHAR(36),created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        db.execute("CREATE TABLE native_rag_ingestion_job(id VARCHAR(36) PRIMARY KEY,document_id VARCHAR(36),updated_at TIMESTAMP)");
        db.execute("CREATE TABLE native_rag_page_edit(id BIGINT AUTO_INCREMENT PRIMARY KEY,document_id VARCHAR(36),document_version INT,page_no INT,edited_text VARCHAR(100),created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        db.execute("CREATE TABLE native_rag_page(document_id VARCHAR(36),document_version INT,parse_revision INT,page_no INT,chosen_text VARCHAR(100),page_status VARCHAR(32))");
        libraries = new CourseKnowledgeService(db, mock(PermissionService.class));
        libraries.initialize();
        db.update("INSERT INTO t_course VALUES(1,'算法实验',7,1,'COMPLETED'),(2,'算法基础',7,2,'CONTENT'),(3,'算法原理',8,1,'COMPLETED')");
        login(7,"teacher");
        mvc = MockMvcBuilders.standaloneSetup(new CourseLibraryOverviewController(new CourseLibraryOverviewService(db)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @AfterEach void end() {
        UserContext.clear();
        db.execute("SHUTDOWN");
    }

    private void bind(int course, int owner) {
        String key = "kb" + course;
        db.update("INSERT INTO native_rag_base VALUES(?,?)",key,owner);
        db.update("INSERT INTO course_knowledge_base(course_id,kb_id) VALUES(?,?)",course,key);
    }

    @Test void scopeAndPaginationAreReadOnly() throws Exception {
        mvc.perform(get(PATH).param("teacherId","8").param("size","1").param("keyword"," 算法 "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records.length()").value(1))
                .andExpect(jsonPath("$.data.records[0].courseId").value(2))
                .andExpect(jsonPath("$.data.records[0].setupStage").value("CONTENT"))
                .andExpect(jsonPath("$.data.records[0].libraryState").value("NOT_CREATED"));
        mvc.perform(get(PATH).param("size","1").param("page","2"))
                .andExpect(jsonPath("$.data.records[0].courseId").value(1));
        mvc.perform(get(PATH).param("keyword","原理")).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get(PATH).param("keyword","%")).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get(PATH).param("page","0")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).param("size","1001")).andExpect(status().isBadRequest());
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM course_knowledge_base",Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM native_rag_base",Integer.class));
    }

    @Test void noImplicitAdminOrAnonymousAccess() throws Exception {
        UserContext.clear();
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        for (String role : new String[]{"admin", "student"}) {
            login(7, role);
            mvc.perform(get(PATH)).andExpect(status().isForbidden());
        }
        login(8,"teacher");
        mvc.perform(get(PATH)).andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].courseId").value(3));
    }

    @Test void unavailableAndArchivedLibrariesDoNotExposeOtherOwnersCounts() throws Exception {
        bind(1,7);
        bind(2,8);
        db.update("INSERT INTO native_rag_document(id,kb_id,processing_state) VALUES('private','kb2','READY')");
        mvc.perform(get(PATH)).andExpect(jsonPath("$.data.records[0].libraryState").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.data.records[0].documentCount").doesNotExist())
                .andExpect(jsonPath("$.data.records[1].libraryState").value("EMPTY"))
                .andExpect(jsonPath("$.data.records[1].documentCount").value(0));
        db.update("UPDATE course_knowledge_base SET archived=TRUE WHERE course_id=1");
        mvc.perform(get(PATH)).andExpect(jsonPath("$.data.records[1].libraryState").value("ARCHIVED"))
                .andExpect(jsonPath("$.data.records[1].documentCount").doesNotExist());
    }

    @Test void countsEachCurrentDocumentOnceIncludingPendingTextChanges() throws Exception {
        bind(1,7);
        db.update("INSERT INTO native_rag_document(id,kb_id,processing_state,document_version,parse_revision) VALUES" +
                "('a','kb1','READY',2,1),('b','kb1','READY',1,1),('c','kb1','PARTIAL',1,1),('d','kb1','FAILED',1,1),('e','kb1','OCR',1,1)");
        db.update("INSERT INTO native_rag_page VALUES('a',2,1,1,'已生效','TEXT_READY'),('b',1,1,1,'旧文','TEXT_READY')");
        db.update("INSERT INTO native_rag_page_edit(document_id,document_version,page_no,edited_text) VALUES" +
                "('a',1,1,'旧版'),('a',2,1,'已取代'),('a',2,1,'已生效'),('b',1,1,'待更新'),('b',1,2,'另一次修订')");
        mvc.perform(get(PATH).param("keyword","实验"))
                .andExpect(jsonPath("$.data.records[0].libraryState").value("ACTIVE"))
                .andExpect(jsonPath("$.data.records[0].documentCount").value(5))
                .andExpect(jsonPath("$.data.records[0].readyCount").value(1))
                .andExpect(jsonPath("$.data.records[0].processingCount").value(1))
                .andExpect(jsonPath("$.data.records[0].attentionCount").value(3))
                .andExpect(jsonPath("$.data.records[0].updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.records[0].kbId").doesNotExist());
    }

    @Test void failedPagesNeedAttentionOnlyForTheCurrentRevisionAndBlankPagesAreValid() throws Exception {
        bind(1,7);
        db.update("INSERT INTO native_rag_document(id,kb_id,processing_state,document_version,parse_revision) VALUES" +
                "('a','kb1','READY',1,2),('b','kb1','READY',2,1),('c','kb1','READY',1,1)");
        db.update("INSERT INTO native_rag_page VALUES('a',1,1,1,NULL,'FAILED'),('a',1,2,1,NULL,'BLANK')," +
                "('b',1,1,1,NULL,'FAILED'),('b',2,1,1,'新文','TEXT_READY'),('c',1,1,1,NULL,'FAILED')");
        mvc.perform(get(PATH).param("keyword","实验"))
                .andExpect(jsonPath("$.data.records[0].documentCount").value(3))
                .andExpect(jsonPath("$.data.records[0].readyCount").value(2))
                .andExpect(jsonPath("$.data.records[0].attentionCount").value(1))
                .andExpect(jsonPath("$.data.records[0].updatedAt").isString());
    }

    @Test void oldLibraryCannotBeClaimedTwiceOrReassignedSilently() {
        db.update("INSERT INTO native_rag_base VALUES('old',7)");
        db.update("INSERT INTO course_library_assignment(legacy_kb_id,course_id,snapshot_json) VALUES('old',1,'{}')");
        var legacy = new LegacyCourseLibraryService(db, libraries, new ObjectMapper(), mock(RagFileStore.class));
        assertEquals(1, ((Number) legacy.assign("old",1,null).get("courseId")).intValue());
        assertEquals("409",assertThrows(RagAccessException.class,()->legacy.assign("old",2,null)).code());
        assertEquals("409",assertThrows(RagAccessException.class,()->legacy.preview("old",2)).code());
        db.update("UPDATE t_course SET teacher_id=9 WHERE id=1");
        assertEquals("403",assertThrows(RagAccessException.class,()->legacy.assign("old",1,null)).code());
        assertEquals(1,db.queryForObject("SELECT course_id FROM course_library_assignment WHERE legacy_kb_id='old'",Integer.class));
    }
}
