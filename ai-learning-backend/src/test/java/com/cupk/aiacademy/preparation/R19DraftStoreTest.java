package com.cupk.aiacademy.preparation;

import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.learning.r19.R19Generation;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class R19DraftStoreTest {
    @Test
    void savesIndependentRevisionsAndRejectsStaleRunOrRevision() throws Exception {
        var dataSource = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE", "sa", "");
        var jdbc = new JdbcTemplate(dataSource);
        var transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        jdbc.execute("""
                CREATE TABLE t_ai_preparation (id BIGINT PRIMARY KEY, version INT, project_status VARCHAR,
                  generation_status VARCHAR, current_stage VARCHAR, progress INT, updated_at TIMESTAMP)
                """);
        jdbc.update("INSERT INTO t_ai_preparation VALUES (1,4,'DRAFT','RUNNING','OUTLINE_REVIEW',0,CURRENT_TIMESTAMP)");
        var store = new R19DraftStore(jdbc, new ObjectMapper());
        store.installSchema();
        var draft = new R19Generation.Draft("lesson-1", "第一课", List.of(
                new R19Generation.Section("section-1", "讲解", "# 正文", List.of(), List.of())));

        var first = transactions.execute(status -> store.checkpoint(1L, 4, "lesson-1", 0, draft, null, "LESSON_REVIEW", 20));
        assertEquals(1, first.revision());
        assertEquals(draft, store.current(1L).get("lesson-1").draft());
        assertThrows(BusinessException.class, () -> transactions.execute(status ->
                store.checkpoint(1L, 4, "lesson-1", 0, draft, null, "LESSON_REVIEW", 60)));
        jdbc.update("UPDATE t_ai_preparation SET version=5 WHERE id=1");
        assertThrows(BusinessException.class, () -> transactions.execute(status ->
                store.checkpoint(1L, 4, "lesson-1", 1, draft, null, "LESSON_REVIEW", 60)));
        var next = transactions.execute(status -> store.checkpoint(1L, 5, "lesson-1", 1, draft, "待修复", "LESSON_REVIEW", 60));
        assertEquals(2, next.revision());
        assertEquals("待修复", store.current(1L, "lesson-1").error());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM r19_draft_revision", Integer.class));
    }

    @Test
    void teacherEditSupersedesOnlyItsLessonAndChapterCommitCannotPartiallySave() throws Exception {
        var source = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE", "sa", "");
        var jdbc = new JdbcTemplate(source);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        jdbc.execute("""
                CREATE TABLE t_ai_preparation (id BIGINT PRIMARY KEY, version INT, project_status VARCHAR,
                  generation_status VARCHAR, current_stage VARCHAR, progress INT, updated_at TIMESTAMP)
                """);
        jdbc.update("INSERT INTO t_ai_preparation VALUES (3,4,'DRAFT','RUNNING','OUTLINE_REVIEW',0,CURRENT_TIMESTAMP)");
        var store = new R19DraftStore(jdbc, new ObjectMapper());
        store.installSchema();
        var lesson1 = lesson("first", "第一课");
        var lesson2 = lesson("second", "第二课");
        tx.execute(status -> store.checkpoint(3L, 4, "first", 0, lesson1, null, "LESSON_REVIEW", 20));
        tx.execute(status -> store.checkpoint(3L, 4, "second", 0, lesson2, null, "LESSON_REVIEW", 20));
        var teacher = lesson("first", "教师修改的独特结论");
        tx.execute(status -> store.commit(3L, 4, Map.of("first", new R19DraftStore.Change(1, teacher))));

        assertThrows(R19DraftStore.RevisionConflict.class, () -> tx.execute(status ->
                store.checkpoint(3L, 4, "first", 1, lesson1, null, "LESSON_REVIEW", 40)));
        tx.execute(status -> store.checkpoint(3L, 4, "second", 1, lesson("second", "同批次另一课时继续完成"), null, "LESSON_REVIEW", 80));
        assertThrows(R19DraftStore.RevisionConflict.class, () -> tx.execute(status -> store.commit(3L, 4, Map.of(
                "first", new R19DraftStore.Change(2, lesson1), "second", new R19DraftStore.Change(1, lesson2)))));
        assertEquals(teacher, store.current(3L, "first").draft());
        assertEquals("同批次另一课时继续完成", store.current(3L, "second").draft().title());
        assertEquals(2, store.current(3L, "first").revision());
    }

    private static R19Generation.Draft lesson(String id, String title) {
        return new R19Generation.Draft(id, title, List.of(
                new R19Generation.Section("section-1", "讲解", "正文", List.of(), List.of())));
    }
}
