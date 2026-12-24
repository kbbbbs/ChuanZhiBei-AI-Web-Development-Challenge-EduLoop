package com.cupk.aiacademy.learning.r19;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.controller.ClassStudentController;
import com.cupk.aiacademy.learning.LearningExperienceService;
import com.cupk.aiacademy.preparation.PreparationModels;
import com.cupk.aiacademy.preparation.R19DraftStore;
import com.cupk.aiacademy.rag.RagAccessException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:r19-publish-flow;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.sql.init.schema-locations=classpath:contest-demo-schema.sql",
        "learning-analysis.worker-enabled=false"
})
class R19PublicationFlowTest {
    private static final int COURSE = 1004911;
    private static final int OWNER = 1003901;
    private static final int A = 8101;
    private static final int B = 8102;
    private static final int C = 8103;
    private static final int STUDENT_A = 1003902;
    private static final int STUDENT_B = 1004921;
    private static final int VIDEO_LESSON = 8120;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired R19Contract contract;
    @Autowired R19DraftEditor editor;
    @Autowired R19DraftStore drafts;
    @Autowired R19ReleaseStore store;
    @Autowired R19ReleaseWorkflow workflow;
    @Autowired R19ClassPreview preview;
    @Autowired R19StudentLearning studentLearning;
    @Autowired R19ReferenceAccess references;
    @Autowired R19LearningService learning;
    @Autowired ClassStudentController classStudents;
    @Autowired PlatformTransactionManager transactions;
    @Autowired LearningExperienceService experiences;

    @BeforeEach void seed() throws Exception {
        try (var connection = db.getDataSource().getConnection()) {
            for (String script : List.of("contest-demo-seed.sql", "contest-recording-seed.sql", "learning-analysis-demo-seed.sql"))
                ScriptUtils.executeSqlScript(connection, new ClassPathResource(script));
        }
        actor(OWNER, "teacher");
    }

    @AfterEach void clearActor() { UserContext.clear(); }

    @Test
    void classPreviewShowsTheFullStudentBookAndGradesWithoutPersisting() throws Exception {
        int course=8900, group=8901;
        db.update("INSERT INTO t_course(id,category_id,teacher_id,title,teacher,status,setup_stage) VALUES(?,5,?,'只读预览','教师',1,'COMPLETED')",course,OWNER);
        db.update("INSERT INTO t_teaching_class(id,course_id,teacher_id,class_name,status,course_open) VALUES(?,?,?,'试读',1,TRUE)",group,course,OWNER);
        db.update("INSERT INTO t_chapter(id,course_id,title,status,sort_order) VALUES(8910,?,'第一章',1,1)",course);
        db.update("""
                INSERT INTO t_lesson(id,chapter_id,title,resource_type,content,video_url,status,sort_order)
                VALUES(8920,8910,'原导读','markdown','# 原始内容',NULL,1,1),
                      (8921,8910,'视频','video_url','讲解','https://example.test/old.mp4',1,2)
                """);
        var original=preview.read(course,group,0,null,null);
        assertNull(original.projectId());
        var first=original.textbook().getFirst().getLessons();
        assertEquals(2,first.size());
        assertTrue(first.getFirst().getContent().contains("原始内容"));
        assertTrue(first.getLast().isUnlocked());
        assertEquals("https://example.test/old.mp4",first.getLast().getVideoUrl());
        seedProject(8930L,course,"预览实验");
        workflow.saveDraft(8930L,new R19ReleaseWorkflow.SaveDraft("独立草稿",0,Map.of("lesson-one",1),true));
        var option=workflow.classVersions(course,group).versions().getFirst();
        var command=new R19ClassPreview.Answer(-1,"activity-one",json.createObjectNode().put("optionId","positive-two"));
        var initial=previewCounts();
        var before=preview.read(course,group,0,8930L,option.versionKey());
        var sample=before.textbook().getFirst().getLessons().getFirst();
        assertEquals(-1,sample.getId());
        assertEquals("预览实验",sample.getTitle());
        assertNotNull(sample.getR19().limits());
        assertFalse(json.writeValueAsString(before).contains("grading"));
        assertFalse(json.writeValueAsString(before).contains("correctOptionId"));
        var outcome=preview.answer(course,group,0,8930L,option.versionKey(),command);
        assertTrue(outcome.correct());
        assertNotNull(outcome.feedback());
        assertThrows(RagAccessException.class,()->preview.read(course,group,0,8930L,"old"));
        assertThrows(RagAccessException.class,()->preview.read(course,group,0,8930L,null));
        assertThrows(RagAccessException.class,()->preview.read(course,group,0,null,option.versionKey()));
        assertThrows(RagAccessException.class,()->preview.read(course,group+1,0,null,null));
        assertThrows(RagAccessException.class,()->preview.answer(course,group,0,null,null,command));
        assertEquals(initial,previewCounts());
        assertNull(store.pointer(course,group));
        assertTrue(store.lessonLinks(8930L).isEmpty());
        assertNull(store.linkedChapter(8930L,"chapter-one"));
        actor(STUDENT_A,"student");
        assertThrows(RuntimeException.class,()->preview.read(course,group,0,null,null));
        assertThrows(RuntimeException.class,()->preview.answer(course,group,0,8930L,option.versionKey(),command));
        actor(OWNER,"teacher");
        workflow.switchVersion(course,group,new R19ReleaseWorkflow.SwitchVersion(8930L,option.versionKey(),0,"preview-switch"));
        int pointer=store.pointer(course,group).version();
        assertThrows(RagAccessException.class,()->preview.read(course,group,0,null,null));
        var live=preview.read(course,group,pointer,null,null);
        assertEquals(8930L,live.projectId());
        assertEquals(option.versionKey(),live.versionKey());
        var lesson=live.textbook().getFirst().getLessons().getFirst();
        assertTrue(lesson.getId()>0);
        assertEquals(sample.getContent(),lesson.getContent());
        var published=previewCounts();
        assertTrue(preview.answer(course,group,pointer,null,null,
                new R19ClassPreview.Answer(lesson.getId(),"activity-one",command.answer())).correct());
        assertEquals(published,previewCounts());
    }

    private List<Integer> previewCounts() {
        return List.of("r19_learning_progress","r19_learning_attempt","r19_learning_receipt",
                       "r19_course_release","r19_publication_period","t_lesson","t_chapter").stream()
                .map(table->db.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class)).toList();
    }

    @Test
    void partialDraftIsPrivateUntilTeacherConfirmsShorterCourse() throws Exception {
        int course=8940, a=8941, b=8942;
        db.update("INSERT INTO t_course(id,category_id,teacher_id,title,teacher,status,setup_stage) VALUES(?,5,?,'整版发布','合成教师',1,'COMPLETED')",course,OWNER);
        for (int group : List.of(a,b)) db.update("INSERT INTO t_teaching_class(id,course_id,teacher_id,class_name,status,course_open) VALUES(?,?,?,'测试班',1,TRUE)",group,course,OWNER);
        db.update("INSERT INTO t_chapter(id,course_id,title,status,sort_order) VALUES(8950,?,'旧章',1,10)",course);
        db.update("INSERT INTO t_lesson(id,chapter_id,title,resource_type,content,status,sort_order) VALUES(8951,8950,'导读','markdown','讲解',1,10),(8952,8950,'实验','markdown','观察',1,20)");
        seedProject(8945L,course,"短版");
        var revisions=Map.of("lesson-one",1);
        var saved=workflow.saveDraft(8945L,new R19ReleaseWorkflow.SaveDraft("短版",0,revisions));
        assertTrue(saved.isDraftSaved());
        assertTrue(workflow.classVersions(course,a).versions().isEmpty());
        assertTrue(workflow.classVersions(course,b).versions().isEmpty());
        String key=store.fingerprint(List.of("whole-course",saved.getId(),saved.getVersion(),saved.getDraftName(),revisions));
        assertThrows(RagAccessException.class,()->workflow.previewSource(course,a,0,8945L,key));
        assertThrows(RagAccessException.class,()->workflow.switchVersion(course,a,
                new R19ReleaseWorkflow.SwitchVersion(8945L,key,0,"fragment-1")));
        assertEquals(2,workflow.classVersions(course,a).current().lessonCount());
        var promoted=workflow.saveDraft(8945L,new R19ReleaseWorkflow.SaveDraft("短版",saved.getVersion(),revisions,true));
        assertTrue(promoted.isCourseDraft());
        var option=workflow.classVersions(course,b).versions().getFirst();
        assertEquals(1,option.lessonCount());
        assertEquals(option,workflow.classVersions(course,a).versions().getFirst());
        assertNotEquals(key,option.versionKey());
        workflow.switchVersion(course,b,new R19ReleaseWorkflow.SwitchVersion(8945L,option.versionKey(),0,"short-whole"));
        assertEquals("短版",workflow.classVersions(course,b).current().title());
        assertEquals(2,workflow.classVersions(course,a).current().lessonCount());
    }

    @Test
    void classVersionReplacesWholeSyllabusWithoutMixingThePreviousRelease() throws Exception {
        int course=8800, a=8801, b=8802;
        db.update("INSERT INTO t_course(id,category_id,teacher_id,title,teacher,status,setup_stage) VALUES(?,5,?,'整版发布','合成教师',1,'COMPLETED')",course,OWNER);
        for (int group : List.of(a,b)) db.update("INSERT INTO t_teaching_class(id,course_id,teacher_id,class_name,status,course_open) VALUES(?,?,?,'测试班',1,TRUE)",group,course,OWNER);
        db.update("INSERT INTO t_class_student(class_id,student_id,status) VALUES(?,?,1),(?,?,1)",a,STUDENT_A,b,STUDENT_B);
        db.update("INSERT INTO t_chapter(id,course_id,title,status,sort_order) VALUES(8810,?,'旧章',1,10)",course);
        db.update("INSERT INTO t_lesson(id,chapter_id,title,resource_type,content,status,sort_order) VALUES(8820,8810,'原导读','markdown','旧讲解',1,10)");
        seedProject(8830L,course,"原追加内容");
        String old=workflow.apply(8830L,command(workflow.previewApply(8830L,
                new R19ReleaseWorkflow.Options(Map.of(),List.of(a,b))))).path("courseReleaseId").asText();
        assertEquals(2,store.lessons(old).size());
        seedProject(8831L,course,"新课");
        assertTrue(workflow.classVersions(course,a).versions().isEmpty());
        workflow.saveDraft(8831L,new R19ReleaseWorkflow.SaveDraft("人工智能概述",0,Map.of("lesson-one",1)));
        var screen=workflow.classVersions(course,a);
        assertEquals(2,screen.current().lessonCount());
        var v=screen.versions().getFirst();
        assertEquals(1,v.lessonCount());
        assertEquals("人工智能概述",v.title());
        var cmd=new R19ReleaseWorkflow.SwitchVersion(v.projectId(),v.versionKey(),screen.pointerVersion(),"switch-1");
        assertThrows(RagAccessException.class,()->workflow.switchVersion(course,a,
                new R19ReleaseWorkflow.SwitchVersion(v.projectId(),"stale",screen.pointerVersion(),"stale")));
        assertThrows(RagAccessException.class,()->workflow.switchVersion(course,b+300,cmd));
        assertEquals(old,store.pointer(course,a).releaseId());
        var receipt=workflow.switchVersion(course,a,cmd);
        String live=receipt.path("courseReleaseId").asText();
        assertEquals(receipt,workflow.switchVersion(course,a,cmd));
        assertThrows(RagAccessException.class,()->workflow.switchVersion(course,a,
                new R19ReleaseWorkflow.SwitchVersion(v.projectId(),v.versionKey(),screen.pointerVersion(),"old-pointer")));
        assertTrue(workflow.classVersions(course,a).versions().isEmpty());
        assertEquals("人工智能概述",workflow.classVersions(course,a).current().title());
        assertEquals(live,store.pointer(course,a).releaseId());
        assertEquals(old,store.pointer(course,b).releaseId());
        assertEquals(2,store.lessons(old).size());
        assertEquals(List.of("新课"),store.lessons(live).stream().map(l->l.snapshot().title()).toList());
        actor(STUDENT_A,"student");
        var exp=experiences.courseExperience(course,a);
        assertEquals(1,exp.getPath().size());
        assertEquals(1,exp.getTextbook().size());
        assertEquals("示范",exp.getTextbook().getFirst().getTitle());
        assertThrows(RuntimeException.class,()->studentLearning.detail(course,8820,a));
        actor(STUDENT_B,"student");
        assertEquals(2,experiences.courseExperience(course,b).getPath().size());
        actor(OWNER,"teacher");
        var same=workflow.switchVersion(course,b,new R19ReleaseWorkflow.SwitchVersion(v.projectId(),v.versionKey(),
                workflow.classVersions(course,b).pointerVersion(),"switch-2"));
        assertEquals(live,same.path("courseReleaseId").asText());
        assertEquals(3,store.releases(course).size());
    }

    @Test
    void applyingAfterClassRollbackMustNotBringBackAnAppendedLesson() throws Exception {
        int course = 8700, group = 8701;
        db.update("INSERT INTO t_course(id,category_id,teacher_id,title,teacher,status,setup_stage) VALUES(?,5,?,'回滚后替换','合成教师',1,'COMPLETED')", course, OWNER);
        db.update("INSERT INTO t_teaching_class(id,course_id,teacher_id,class_name,status,course_open) VALUES(?,?,?,'一班',1,TRUE)",group,course,OWNER);
        db.update("INSERT INTO t_chapter(id,course_id,title,status,sort_order) VALUES(8710,?,'第四章',1,10)",course);
        db.update("INSERT INTO t_lesson(id,chapter_id,title,resource_type,content,status,sort_order) VALUES(8720,8710,'导读','markdown','导读',1,10)");
        seedProject(8702L,course,"误追加的内容");
        var first = workflow.apply(8702L,command(workflow.previewApply(8702L,
                new R19ReleaseWorkflow.Options(Map.of(),List.of(group))))).path("courseReleaseId").asText();
        assertEquals(2,store.lessons(first).size());
        var baseline = store.release(course, first).parentId();
        workflow.publish(course,command(workflow.previewPublish(course,
                new R19ReleaseWorkflow.PublishOptions(baseline,List.of(group),true))),true);
        seedProject(8703L,course,"替换导读");
        assertThrows(RagAccessException.class, () -> workflow.previewApply(8703L,
                new R19ReleaseWorkflow.Options(Map.of("lesson-one",8720), List.of(), group+10000)));
        var replacement = new R19ReleaseWorkflow.Options(Map.of("lesson-one",8720),List.of(),group);
        String staged=workflow.apply(8703L,command(workflow.previewApply(8703L,replacement))).path("courseReleaseId").asText();
        assertEquals(List.of(8720),store.lessons(staged).stream().map(l -> l.snapshot().lessonId()).toList());
        assertEquals(baseline,store.pointer(course,group).releaseId());
        assertEquals(1,((List<?>)workflow.application(8703L).get("links")).size());
        // Create a different course head without opening it to the class.
        workflow.apply(8702L,command(workflow.previewApply(8702L,new R19ReleaseWorkflow.Options(Map.of(),List.of()))));
        assertEquals(2,store.lessons(store.head(course)).size());
        String corrected=workflow.apply(8703L,command(workflow.previewApply(8703L,
                new R19ReleaseWorkflow.Options(Map.of(),List.of(group))))).path("courseReleaseId").asText();
        assertEquals(List.of(8720),store.lessons(corrected).stream().map(l -> l.snapshot().lessonId()).toList());
        assertEquals(2,store.lessons(first).size());
    }

    @Test
    void namingDraftIsIndependentOfCourseAndClassAndDetectsChangedLessons() throws Exception {
        seedProject(8050L, COURSE, "教材");
        var beforeSave=store.releases(COURSE);
        var save = new R19ReleaseWorkflow.SaveDraft("  第一周导学  ", 0, Map.of("lesson-one",1));
        assertThrows(RagAccessException.class, () -> workflow.saveDraft(8050L,
                new R19ReleaseWorkflow.SaveDraft(" ", 0, save.lessonRevisions())));
        var saved = workflow.saveDraft(8050L, save);
        assertEquals("第一周导学", saved.getDraftName());
        assertNotNull(saved.getCreatedAt());
        assertEquals("教材", saved.getConfig().getTitle());
        assertEquals(beforeSave, store.releases(COURSE));
        assertEquals("第一周导学", workflow.application(8050L).get("draftName"));
        var options = new R19ReleaseWorkflow.Options(Map.of(), List.of());
        String id = workflow.apply(8050L, command(workflow.previewApply(8050L, options))).path("courseReleaseId").asText();
        drafts.commit(8050L, saved.getVersion(), Map.of("lesson-one", new R19DraftStore.Change(1, reviewed("新版"))));
        assertThrows(RagAccessException.class, () -> workflow.saveDraft(8050L,save));
        assertThrows(RagAccessException.class, () -> workflow.previewApply(8050L,options));
        workflow.saveDraft(8050L, new R19ReleaseWorkflow.SaveDraft("新版",saved.getVersion(),Map.of("lesson-one",2)));
        assertEquals("第一周导学",store.release(COURSE,id).draftName());
        assertNotNull(store.release(COURSE,id).createdAt());
    }

    @Test
    void namedMarkdownWithoutActivitiesIsAlsoACourseVersion() throws Exception {
        seedProject(8051L, COURSE, "导读");
        var config=json.readTree(db.queryForObject("SELECT config_json FROM t_ai_preparation WHERE id=8051",String.class));
        ((ObjectNode)config).put("lessonContentSchemaVersion",1);
        db.update("UPDATE t_ai_preparation SET config_json=?,lessons_json=?,current_stage='READY_TO_PUBLISH' WHERE id=8051",
                config.toString(), """
                [{"lessonKey":"lesson-one","title":"普通讲解","contentMd":"# 只读正文","status":"GENERATED"}]
                """);
        workflow.saveDraft(8051L,new R19ReleaseWorkflow.SaveDraft("纯图文",0,Map.of()));
        var preview=workflow.previewApply(8051L,new R19ReleaseWorkflow.Options(Map.of(),List.of()));
        var id=workflow.apply(8051L,command(preview)).path("courseReleaseId").asText();
        assertTrue(store.lessons(id).stream().anyMatch(l -> "# 只读正文".equals(l.snapshot().legacyContent())
                && "普通讲解".equals(l.snapshot().title()) && l.snapshot().canonical()==null));
    }

    @Test
    void candidatesAndRollbackChangeOnlySelectedClassAndKeepPhysicalVideoIdentity() throws Exception {
        db.update("UPDATE t_teaching_class SET course_open=FALSE WHERE course_id=?", COURSE);
        db.update("INSERT INTO t_teaching_class(id,course_id,teacher_id,class_name,status,course_open) VALUES(?,?,?,'A',1,TRUE)", A, COURSE, OWNER);
        db.update("INSERT INTO t_teaching_class(id,course_id,teacher_id,class_name,status,course_open) VALUES(?,?,?,'B',1,TRUE)", B, COURSE, OWNER);
        db.update("INSERT INTO t_teaching_class(id,course_id,teacher_id,class_name,status,course_open) VALUES(?,?,?,'Z',1,FALSE)", C, COURSE, 2);
        db.update("INSERT INTO t_class_student(class_id,student_id,status) VALUES(?,?,1),(?,?,1)", A, STUDENT_A, B, STUDENT_B);
        db.update("INSERT INTO t_chapter(id,course_id,title,status,sort_order) VALUES(8110,?,'视频章',1,10)", COURSE);
        db.update("""
                INSERT INTO t_lesson(id,chapter_id,title,resource_type,video_url,content,status,sort_order)
                VALUES(?,8110,'原视频课','video_url','https://example.test/teaching.mp4','原视频讲解',1,10)
                """, VIDEO_LESSON);
        seedProject(8001L, COURSE, "第一版");
        String token = token(workflow.previewApply(8001L, new R19ReleaseWorkflow.Options(Map.of("lesson-one", VIDEO_LESSON), List.of(A, B))));
        var confirm = new R19ReleaseWorkflow.Confirm(token, "apply-01");
        String first = workflow.apply(8001L, confirm).path("courseReleaseId").asText();
        assertEquals(first, workflow.apply(8001L, confirm).path("courseReleaseId").asText());
        assertEquals(first, store.pointer(COURSE, A).releaseId());
        assertEquals(first, store.pointer(COURSE, B).releaseId());
        assertEquals("https://example.test/teaching.mp4", db.queryForObject("SELECT video_url FROM t_lesson WHERE id=?", String.class, VIDEO_LESSON));

        var before = drafts.current(8001L, "lesson-one");
        drafts.commit(8001L, 0, Map.of("lesson-one", new R19DraftStore.Change(before.revision(), reviewed("第二版"))));
        String second = workflow.apply(8001L, command(workflow.previewApply(8001L,
                new R19ReleaseWorkflow.Options(Map.of(), List.of())))).path("courseReleaseId").asText();
        assertNotEquals(first, second);
        assertEquals(first, store.pointer(COURSE, A).releaseId());
        assertEquals(first, store.pointer(COURSE, B).releaseId());
        assertThrows(RagAccessException.class, () -> workflow.previewPublish(COURSE,
                new R19ReleaseWorkflow.PublishOptions(second, List.of(A, B, C), false)));
        var stale = command(workflow.previewPublish(COURSE, new R19ReleaseWorkflow.PublishOptions(first, List.of(A), false)));
        workflow.publish(COURSE, command(workflow.previewPublish(COURSE,
                new R19ReleaseWorkflow.PublishOptions(second, List.of(A), false))), false);
        assertThrows(RagAccessException.class, () -> workflow.publish(COURSE, stale, false));

        actor(STUDENT_A, "student");
        var answerA = studentLearning.detail(COURSE, VIDEO_LESSON, A);
        assertEquals(second, answerA.courseReleaseId());
        assertTrue(json.writeValueAsString(answerA).contains("第二版"));
        assertFalse(json.writeValueAsString(answerA).contains("grading"));
        assertEquals("video_url", studentLearning.legacyView(COURSE, VIDEO_LESSON, A).getResourceType());
        assertThrows(RuntimeException.class, () -> studentLearning.detail(COURSE, VIDEO_LESSON, B));
        assertEquals(second, experiences.courseExperience(COURSE, A).getCourseReleaseId());

        actor(STUDENT_B, "student");
        assertEquals(first, studentLearning.detail(COURSE, VIDEO_LESSON, B).courseReleaseId());
        db.update("INSERT INTO t_class_student(class_id,student_id,status) VALUES(?,?,1)", B, STUDENT_A);
        actor(STUDENT_A, "student");
        assertThrows(RagAccessException.class, () -> studentLearning.detail(COURSE, VIDEO_LESSON, null));
        assertEquals(second, studentLearning.detail(COURSE, VIDEO_LESSON, A).courseReleaseId());
        assertEquals(first, studentLearning.detail(COURSE, VIDEO_LESSON, B).courseReleaseId());
        actor(OWNER, "teacher");
        var rollback = command(workflow.previewPublish(COURSE, new R19ReleaseWorkflow.PublishOptions(first, List.of(A), true)));
        workflow.publish(COURSE, rollback, true);
        workflow.publish(COURSE, rollback, true);
        assertEquals(first, store.pointer(COURSE, A).releaseId());
        assertEquals(first, store.pointer(COURSE, B).releaseId());
        assertTrue(db.queryForObject("SELECT COUNT(*) FROM r19_period_student WHERE student_id=?", Integer.class, STUDENT_A) >= 1);
    }

    @Test
    void anUnboundDraftIsCreatedOnceAndOpensOnlySelectedClass() throws Exception {
        int waiting = 8201;
        db.update("INSERT INTO t_teaching_class(id,teacher_id,class_name,status,course_open) VALUES(?,?,'待分配班',1,FALSE)", waiting, OWNER);
        db.update("INSERT INTO t_class_student(class_id,student_id,status) VALUES(?,?,1)", waiting, STUDENT_B);
        seedProject(8002L, null, "新的课程");
        var preview = command(workflow.previewApply(8002L, new R19ReleaseWorkflow.Options(Map.of(), List.of())));
        var result = workflow.apply(8002L, preview);
        int id = result.path("courseId").asInt();
        String candidate = result.path("courseReleaseId").asText();
        assertEquals(id, workflow.apply(8002L, preview).path("courseId").asInt());
        assertNull(store.pointer(id, waiting));
        actor(STUDENT_B, "student");
        assertThrows(RuntimeException.class, () -> studentLearning.studentPointer(id, waiting));
        actor(OWNER, "teacher");
        workflow.publish(id, command(workflow.previewPublish(id, new R19ReleaseWorkflow.PublishOptions(candidate, List.of(waiting), false))), false);
        int lesson = store.lessons(candidate).getFirst().snapshot().lessonId();
        actor(STUDENT_B, "student");
        assertEquals(candidate, studentLearning.detail(id, lesson, waiting).courseReleaseId());
        assertEquals(lesson, experiences.courseExperience(id, waiting).getTextbook().getFirst().getLessons().getFirst().getId());
    }

    @Test
    void revokingGrantsHidesOnlyTheAffectedContentAndPreventsUnsafeRollback() throws Exception {
        int course = 8300;
        int group = 8301;
        db.update("INSERT INTO t_course(id,category_id,teacher_id,title,teacher,status,setup_stage) VALUES(?,5,?,'授权示例','合成教师',1,'COMPLETED')", course, OWNER);
        db.update("INSERT INTO t_teaching_class(id,course_id,teacher_id,class_name,status,course_open) VALUES(?,?,?,'授权测试班',1,TRUE)", group, course, OWNER);
        db.update("INSERT INTO t_class_student(class_id,student_id,status) VALUES(?,?,1)", group, STUDENT_A);
        seedProject(8003L, course, "资料授权示范");
        var draft = drafts.current(8003L, "lesson-one");
        var example = (ObjectNode) contract.read("examples/parameter-experiment.json").path("blocks").get(1);
        ObjectNode citation = sourceReference(course, "citation-only", "授权片段");
        ObjectNode data = sourceReference(course, "runtime-data", "受限实验数据");
        String sourceBase = db.queryForObject("SELECT kb_id FROM native_rag_document WHERE id=?", String.class, data.path("documentId").asText());
        var dataReference = R19StudentProjection.Reference.from(data);
        assertTrue(references.availableForPreparation(course, List.of(sourceBase), dataReference));
        assertFalse(references.availableForPreparation(course, List.of("unselected"), dataReference));
        ObjectNode embedded = sourceReference(course, "embedded-content", "受限摘录");
        example.put("id", "grant-experiment").put("title", "受限实验标题");
        example.putArray("origins").add(data);
        var activity = new R19Generation.Activity("grant-experiment", example.path("title").asText(),
                "parameter-experiment", example.path("objective").asText(), "调参", List.of(data),
                "GENERATED", example, List.of(), 1, 0);
        var withReferences = new R19Generation.Draft("lesson-one", "资料授权示范", List.of(
                new R19Generation.Section("citation", "引用", "独立讲解", List.of(citation), List.of(activity)),
                new R19Generation.Section("excerpt", "摘录", "受限摘录正文", List.of(embedded), List.of()),
                new R19Generation.Section("summary", "小结", "独立小结", List.of(), List.of())));
        drafts.commit(8003L, 0, Map.of("lesson-one", new R19DraftStore.Change(draft.revision(), editor.review(withReferences))));
        var old = workflow.apply(8003L, command(workflow.previewApply(8003L,
                new R19ReleaseWorkflow.Options(Map.of(), List.of(group))))).path("courseReleaseId").asText();
        int lesson = store.lessons(old).getFirst().snapshot().lessonId();

        actor(STUDENT_A, "student");
        var visible = studentLearning.detail(course, lesson, group).content();
        var blocks = visible.lesson().path("blocks");
        String refId = blocks.get(0).path("origins").get(0).path("refId").asText();
        assertEquals("授权片段", studentLearning.source(course, lesson, group, refId).get("content"));
        assertThrows(RagAccessException.class, () -> studentLearning.download(course, lesson, group, refId));
        assertTrue(visible.initialOutputs().containsKey("grant-experiment"));
        assertTrue(blocks.toString().contains("受限摘录正文"));

        for (JsonNode reference : List.of(citation, data, embedded)) {
            db.update("UPDATE native_rag_course_grant SET revoked_at=CURRENT_TIMESTAMP WHERE course_id=? AND document_id=?",
                    course, reference.path("documentId").asText());
        }
        assertFalse(references.availableForPreparation(course, List.of(sourceBase), dataReference));
        var revoked = studentLearning.detail(course, lesson, group).content();
        var safe = revoked.lesson().path("blocks");
        assertEquals("独立讲解", safe.get(0).path("content").asText());
        assertEquals("unavailable", safe.get(1).path("type").asText());
        assertEquals("unavailable", safe.get(2).path("type").asText());
        assertEquals("独立小结", safe.get(3).path("content").asText());
        assertFalse(json.writeValueAsString(revoked).contains("受限"));
        assertFalse(studentLearning.legacyView(course, lesson, group).getContent().contains("受限"));
        assertTrue(revoked.initialOutputs().isEmpty());
        assertThrows(RagAccessException.class, () -> studentLearning.source(course, lesson, group, refId));

        actor(OWNER, "teacher");
        int pointer=store.pointer(course,group).version();
        var teacherBook=preview.read(course,group,pointer,null,null);
        var previewLesson=teacherBook.textbook().getFirst().getLessons().getFirst();
        assertEquals(safe,previewLesson.getR19().content().lesson().path("blocks"));
        assertFalse(json.writeValueAsString(teacherBook).contains("受限摘录正文"));
        assertThrows(RagAccessException.class,()->preview.answer(course,group,pointer,null,null,
                new R19ClassPreview.Answer(lesson,"grant-experiment",json.createObjectNode())));
        draft = drafts.current(8003L, "lesson-one");
        drafts.commit(8003L, 0, Map.of("lesson-one", new R19DraftStore.Change(draft.revision(), reviewed("已替换资料"))));
        String updated = workflow.apply(8003L, command(workflow.previewApply(8003L,
                new R19ReleaseWorkflow.Options(Map.of(), List.of(group))))).path("courseReleaseId").asText();
        assertThrows(RagAccessException.class, () -> workflow.previewPublish(course,
                new R19ReleaseWorkflow.PublishOptions(old, List.of(group), true)));
        assertEquals(updated, store.pointer(course, group).releaseId());
    }

    @Test
    void activityResultsUseServerGradingOwnHistoryAndFrozenClassRosters() throws Exception {
        int course = 8400;
        int group = 8401;
        int otherTeacherGroup = 8402;
        db.update("INSERT INTO t_course(id,category_id,teacher_id,title,teacher,status,setup_stage) VALUES(?,5,?,'作答测试','合成教师',1,'COMPLETED')", course, OWNER);
        db.update("""
                INSERT INTO t_teaching_class(id,course_id,teacher_id,class_name,status,course_open)
                VALUES(?,?,?,'作答测试 A 班',1,TRUE),(?,?,2,'其他教师',1,TRUE)
                """, group, course, OWNER, otherTeacherGroup, course);
        db.update("INSERT INTO t_class_student(class_id,student_id,status) VALUES(?,?,1),(?,?,1),(?,?,1)",
                group, STUDENT_A, group, STUDENT_B, group, 1004922);
        seedProject(8004L, course, "第一期");
        // This prediction depends on the data. Its past outcome can survive without its instructional content.
        var initial = drafts.current(8004L, "lesson-one");
        var restricted = sourceReference(course, "runtime-data", "受限预测数据");
        var template = reviewed("第一期");
        var activity = template.sections().getFirst().activities().getFirst();
        var block = (ObjectNode) activity.block();
        block.putArray("origins").add(restricted);
        var privateActivity = new R19Generation.Activity(activity.id(), activity.title(), activity.componentId(),
                activity.objective(), activity.reason(), List.of(restricted), "GENERATED", block, List.of(), 1, 0);
        var firstDraft = editor.review(new R19Generation.Draft("lesson-one", "第一期", List.of(
                new R19Generation.Section("section-one", "讲解", "独立正文", List.of(), List.of(privateActivity)))));
        drafts.commit(8004L, 0, Map.of("lesson-one", new R19DraftStore.Change(initial.revision(), firstDraft)));
        String first = workflow.apply(8004L, command(workflow.previewApply(8004L,
                new R19ReleaseWorkflow.Options(Map.of(), List.of(group))))).path("courseReleaseId").asText();
        var version = store.lessons(first).getFirst();
        String historicPeriod = store.pointer(course, group).periodId();
        var examResults = db.queryForList("SELECT id,student_id,total_score,status FROM t_exam_record ORDER BY id");
        var homeworkResults = db.queryForList("SELECT id,student_id,total_score,status FROM t_homework_record ORDER BY id");
        var formalGrades = db.queryForList("SELECT id,student_id,score,full_score FROM t_grade_record ORDER BY id");
        var wrong = event(course, group, version, "activity-one", "event-wrong", "negative-two");
        var correct = event(course, group, version, "activity-one", "event-correct", "positive-two");
        actor(STUDENT_A, "student");
        assertFalse(learning.record(course, wrong).outcome().correct());
        assertTrue(learning.record(course, correct).outcome().correct());
        assertEquals("duplicate", learning.record(course, correct).status());
        var changed = correct.deepCopy();
        changed.withObject("/answer").put("optionId", "negative-ten");
        assertEquals("EVENT_CONFLICT", assertThrows(R19LearningService.Failure.class, () -> learning.record(course, changed)).code);
        var fabricated = correct.deepCopy().put("studentId", STUDENT_B).put("correct", true);
        assertEquals("INVALID_STRUCTURE", assertThrows(R19LearningService.Failure.class, () -> learning.record(course, fabricated)).code);
        var own = learning.myAttempts(course, group, null, null, null, null, 1);
        assertEquals(STUDENT_A, own.attempts().getFirst().studentId());
        assertEquals("2", own.attempts().getFirst().answer());
        assertEquals("−2", learning.myAttempts(course, group, null, null, null, own.nextBefore(), 1).attempts().getFirst().answer());
        actor(STUDENT_B, "student");
        assertTrue(learning.myAttempts(course, group, null, null, null, null, 20).attempts().isEmpty());

        actor(OWNER, "teacher");
        var firstStats = learning.analytics(course, group, null).activities().getFirst();
        assertEquals(1.0 / 3, firstStats.participationRate());
        assertEquals(1.0 / 3, firstStats.completionRate());
        assertEquals(0.0, firstStats.firstCorrectRate());
        assertEquals(1.0, firstStats.latestCorrectRate());
        assertEquals(2L, firstStats.attempts());
        JsonNode aggregate = json.valueToTree(firstStats);
        assertEquals(1, aggregate.path("answered").asInt());
        var mistakes = aggregate.path("firstMistakes");
        assertEquals(1, mistakes.size());
        assertEquals(1, mistakes.get(0).path("count").asInt());
        assertEquals(1, mistakes.get(0).path("corrected").asInt());
        assertFalse(mistakes.get(0).path("label").asText().isBlank());
        assertThrows(R19LearningService.Failure.class, () -> learning.analytics(course, otherTeacherGroup, null));
        int revision = drafts.current(8004L, "lesson-one").revision();
        drafts.commit(8004L, 0, Map.of("lesson-one", new R19DraftStore.Change(revision, reviewed("第二期"))));
        workflow.apply(8004L, command(workflow.previewApply(8004L, new R19ReleaseWorkflow.Options(Map.of(), List.of(group)))));
        db.update("UPDATE t_class_student SET status=0 WHERE class_id=? AND student_id=?", group, 1004922);
        assertEquals(2, learning.analytics(course, group, null).rosterSize());
        assertEquals(3, learning.analytics(course, group, historicPeriod).rosterSize());
        assertEquals(mistakes, json.valueToTree(learning.analytics(course, group, historicPeriod).activities().getFirst()).path("firstMistakes"));
        assertTrue(json.valueToTree(learning.analytics(course, group, null).activities().getFirst()).path("firstMistakes").isEmpty());
        assertEquals(0, learning.analytics(course, group, null).activities().getFirst().participants());
        actor(STUDENT_A, "student");
        assertEquals("RELEASE_EXPIRED", assertThrows(R19LearningService.Failure.class, () -> learning.record(course, correct)).code);

        actor(OWNER, "teacher");
        workflow.publish(course, command(workflow.previewPublish(course,
                new R19ReleaseWorkflow.PublishOptions(first, List.of(group), true))), true);
        assertEquals(2L, learning.analytics(course, group, null).activities().getFirst().attempts());
        // A closed period remains selectable, but must not silently become the current class.
        String latest = store.pointer(course, group).periodId();
        db.update("UPDATE r19_publication_period SET closed_at=CURRENT_TIMESTAMP WHERE id=?", latest);
        var closed = learning.analytics(course, group, null);
        assertNull(closed.periodId());
        assertFalse(closed.periods().isEmpty());
        assertTrue(closed.activities().isEmpty());
        assertTrue(learning.classAttempts(course, group, null, null, null, null, null, null, 20).attempts().isEmpty());
        assertEquals(2, learning.classAttempts(course, group, historicPeriod, null, null, null, null, null, 20).attempts().size());
        db.update("UPDATE r19_publication_period SET closed_at=NULL WHERE id=?", latest);
        db.update("UPDATE native_rag_course_grant SET revoked_at=CURRENT_TIMESTAMP WHERE course_id=? AND document_id=?",
                course, restricted.path("documentId").asText());
        var details = learning.classAttempts(course, group, null, version.releaseId(), activity.id(), 1, STUDENT_A, null, 20);
        assertEquals(2, details.attempts().size());
        assertNull(details.attempts().getFirst().answer());
        assertNull(details.attempts().getFirst().feedback());
        assertTrue(json.valueToTree(learning.analytics(course, group, null).activities().getFirst()).path("firstMistakes").isEmpty());
        assertEquals("活动内容暂不可用", details.attempts().getFirst().title());
        actor(STUDENT_A, "student");
        assertEquals("SOURCE_UNAVAILABLE", assertThrows(R19LearningService.Failure.class, () -> learning.record(course, correct)).code);
        assertEquals(2, learning.myAttempts(course, group, null, null, null, null, 20).attempts().size());
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM r19_learning_attempt WHERE course_id=?", Integer.class, course));
        assertEquals(examResults, db.queryForList("SELECT id,student_id,total_score,status FROM t_exam_record ORDER BY id"));
        assertEquals(homeworkResults, db.queryForList("SELECT id,student_id,total_score,status FROM t_homework_record ORDER BY id"));
        assertEquals(formalGrades, db.queryForList("SELECT id,student_id,score,full_score FROM t_grade_record ORDER BY id"));
    }

    private ObjectNode event(int course, int group, R19ReleaseStore.VersionedLesson lesson, String activity, String key, String answer) {
        var request = json.createObjectNode().put("courseId", String.valueOf(course)).put("classId", String.valueOf(group))
                .put("lessonId", String.valueOf(lesson.snapshot().lessonId())).put("lessonReleaseId", lesson.releaseId())
                .put("activityId", activity).put("activityVersion", 1).put("eventId", key).put("type", "submit");
        request.putObject("answer").put("optionId", answer);
        return request;
    }

    @Test
    void publicationAndWithdrawalSerializeWithAnswersOnTheSameClass() throws Exception {
        int course = 8500;
        int group = 8501;
        int membership = 8502;
        db.update("INSERT INTO t_course(id,category_id,teacher_id,title,teacher,status,setup_stage) VALUES(?,5,?,'作答并发','合成教师',1,'COMPLETED')", course, OWNER);
        db.update("INSERT INTO t_teaching_class(id,course_id,teacher_id,class_name,status,course_open) VALUES(?,?,?,'并发班',1,TRUE)", group, course, OWNER);
        db.update("INSERT INTO t_class_student(id,class_id,student_id,status) VALUES(?,?,?,1)", membership, group, STUDENT_A);
        seedProject(8005L, course, "并发第一版");
        var options = new R19ReleaseWorkflow.Options(Map.of(), List.of(group));
        String first = workflow.apply(8005L, command(workflow.previewApply(8005L, options))).path("courseReleaseId").asText();
        var oldLesson = store.lessons(first).getFirst();
        int revision = drafts.current(8005L, "lesson-one").revision();
        drafts.commit(8005L, 0, Map.of("lesson-one", new R19DraftStore.Change(revision, reviewed("并发第二版"))));
        String second = workflow.apply(8005L, command(workflow.previewApply(8005L,
                new R19ReleaseWorkflow.Options(Map.of(), List.of())))).path("courseReleaseId").asText();
        var newLesson = store.lessons(second).getFirst();

        var publish = command(workflow.previewPublish(course, new R19ReleaseWorkflow.PublishOptions(second, List.of(group), false)));
        race(() -> {
            actor(OWNER, "teacher");
            workflow.publish(course, publish, false);
        }, () -> {
            actor(STUDENT_A, "student");
            var stale = event(course, group, oldLesson, "activity-one", "pub-first", "positive-two");
            assertEquals("RELEASE_EXPIRED", assertThrows(R19LearningService.Failure.class, () -> learning.record(course, stale)).code);
        });
        assertEquals(0, countAttempts(course, oldLesson.releaseId()));

        var rollback = command(workflow.previewPublish(course, new R19ReleaseWorkflow.PublishOptions(first, List.of(group), true)));
        race(() -> {
            actor(STUDENT_A, "student");
            assertTrue(learning.record(course,
                    event(course, group, newLesson, "activity-one", "answer-first", "positive-two")).outcome().correct());
        }, () -> {
            actor(OWNER, "teacher");
            workflow.publish(course, rollback, true);
        });
        assertEquals(1, countAttempts(course, newLesson.releaseId()));
        assertEquals(first, store.pointer(course, group).releaseId());

        race(() -> {
            actor(1, "admin");
            assertEquals("200", classStudents.delete(membership).getCode());
        }, () -> {
            actor(STUDENT_A, "student");
            var noLongerEnrolled = event(course, group, oldLesson, "activity-one", "withdraw-first", "positive-two");
            assertThrows(com.cupk.aiacademy.common.ForbiddenException.class, () -> learning.record(course, noLongerEnrolled));
        });
        assertEquals(0, countAttempts(course, oldLesson.releaseId()));

        db.update("INSERT INTO t_class_student(id,class_id,student_id,status) VALUES(?,?,?,1)", membership, group, STUDENT_A);
        race(() -> {
            actor(STUDENT_A, "student");
            assertEquals("accepted", learning.record(course,
                    event(course, group, oldLesson, "activity-one", "before-withdrawal", "negative-two")).status());
        }, () -> {
            actor(1, "admin");
            assertEquals("200", classStudents.delete(membership).getCode());
        });
        assertEquals(1, countAttempts(course, oldLesson.releaseId()));
        assertEquals(0, learning.analytics(course, group, null).rosterSize());
        actor(STUDENT_A, "student");
        var history = learning.myAttempts(course, group, null, null, null, null, 10).attempts();
        assertEquals(2, history.size());
        assertNull(history.getFirst().answer());

        db.update("INSERT INTO t_class_student(id,class_id,student_id,status) VALUES(?,?,?,1)", membership, group, STUDENT_A);
        var duplicateKey = event(course, group, oldLesson, "activity-one", "concurrent-duplicate", "positive-two");
        race(() -> {
            actor(STUDENT_A, "student");
            assertEquals("accepted", learning.record(course, duplicateKey).status());
        }, () -> {
            actor(STUDENT_A, "student");
            assertEquals("duplicate", learning.record(course, duplicateKey).status());
        });
        var conflictKey = event(course, group, oldLesson, "activity-one", "concurrent-conflict", "positive-two");
        race(() -> {
            actor(STUDENT_A, "student");
            assertEquals("accepted", learning.record(course, conflictKey).status());
        }, () -> {
            actor(STUDENT_A, "student");
            var different = conflictKey.deepCopy();
            different.withObject("/answer").put("optionId", "negative-two");
            assertEquals("EVENT_CONFLICT",
                    assertThrows(R19LearningService.Failure.class, () -> learning.record(course, different)).code);
        });
        assertEquals(3, countAttempts(course, oldLesson.releaseId()));
    }

    private int countAttempts(int course, String version) {
        return db.queryForObject("SELECT COUNT(*) FROM r19_learning_attempt WHERE course_id=? AND lesson_release_id=?",
                Integer.class, course, version);
    }

    private void race(Runnable first, Runnable second) throws Exception {
        var locksHeld = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var waiting = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var winner = pool.submit(() -> {
                try {
                    var tx = new TransactionTemplate(transactions);
                    tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
                    tx.executeWithoutResult(status -> {
                        first.run();
                        locksHeld.countDown();
                        await(release);
                    });
                } finally { UserContext.clear(); }
            });
            try {
                await(locksHeld);
                var follower = pool.submit(() -> {
                    try {
                        waiting.countDown();
                        second.run();
                    } finally { UserContext.clear(); }
                });
                await(waiting);
                assertThrows(TimeoutException.class, () -> follower.get(150, TimeUnit.MILLISECONDS));
                release.countDown();
                winner.get(10, TimeUnit.SECONDS);
                follower.get(10, TimeUnit.SECONDS);
            } finally {
                release.countDown();
                if (winner.isDone()) winner.get(10, TimeUnit.SECONDS);
            }
        }
    }

    private static void await(CountDownLatch signal) {
        try {
            assertTrue(signal.await(10, TimeUnit.SECONDS), "事务屏障未被到达");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private ObjectNode sourceReference(int course, String dependency, String excerpt) {
        String base = UUID.randomUUID().toString();
        String document = UUID.randomUUID().toString();
        String index = UUID.randomUUID().toString();
        String chunk = UUID.randomUUID().toString();
        db.update("INSERT INTO native_rag_base(id,owner_id,name,description) VALUES(?,?,'合成资料','合成资料')", base, OWNER);
        db.update("""
                INSERT INTO native_rag_document
                    (id,kb_id,title,file_name,file_key,sha256,mime_type,file_size,page_count,chunk_count,embedding_status,active_index_version)
                VALUES(?,?,'合成资料','合成资料.pdf',?,?,'application/pdf',1,1,1,'READY',?)
                """, document, base, document, document, index);
        db.update("""
                INSERT INTO native_rag_document_version
                    (document_id,document_version,file_key,sha256,file_name,mime_type,file_size,actor_id,active_index_version)
                VALUES(?,1,?,?,'合成资料.pdf','application/pdf',1,?,?)
                """, document, document, document, OWNER, index);
        db.update("""
                INSERT INTO native_rag_chunk (id,document_id,kb_id,page_number,ordinal_number,content,index_version)
                VALUES(?,?,?,1,1,?,?)
                """, chunk, document, base, excerpt, index);
        db.update("""
                INSERT INTO native_rag_course_grant (id,owner_id,course_id,document_id,document_version,read_excerpt)
                VALUES(?,?,?,?,1,TRUE)
                """, UUID.randomUUID().toString(), OWNER, course, document);
        var reference = json.createObjectNode().put("type", "reference").put("documentId", document)
                .put("documentVersion", "1").put("dependency", dependency);
        reference.putObject("locator").put("kind", "chunk").put("chunkId", chunk);
        return reference;
    }

    private void seedProject(long id, Integer courseId, String title) throws Exception {
        var config = new PreparationModels.Config();
        config.setTitle(title); config.setCategoryId(5); config.setAudience("学生");
        config.setTargetCourseId(courseId); config.setLessonContentSchemaVersion(2); config.setUseCourseInfoOnly(true);
        config.setIncludeQuestions(false);
        var chapter = new PreparationModels.ChapterDraft();
        chapter.setChapterKey("chapter-one"); chapter.setTitle("示范"); chapter.setSortOrder(1);
        var lesson = new PreparationModels.LessonDraft();
        lesson.setLessonKey("lesson-one"); lesson.setTitle("示范课"); lesson.setDurationMinutes(45); lesson.setSortOrder(1);
        chapter.setLessons(List.of(lesson));
        var outline = new PreparationModels.Outline();
        outline.setChapters(List.of(chapter));
        db.update("""
                INSERT INTO t_ai_preparation (id,teacher_id,title,config_json,outline_json,knowledge_base_ids_json,
                  source_files_json,lessons_json,questions_json,current_stage,generation_status)
                VALUES(?,?,?,?,?,'[]','[]','[]','[]','LESSON_REVIEW','RUNNING')
                """, id, OWNER, title, json.writeValueAsString(config), json.writeValueAsString(outline));
        drafts.checkpoint(id, 0, "lesson-one", 0, reviewed(title), null, "LESSON_REVIEW", 99);
        db.update("UPDATE t_ai_preparation SET generation_status='SUCCEEDED' WHERE id=?", id);
    }

    private R19Generation.Draft reviewed(String title) {
        ObjectNode block = (ObjectNode) contract.read("examples/prediction-feedback.json").path("blocks").get(1);
        block.put("id", "activity-one");
        var slot = new R19Generation.Activity("activity-one", block.path("title").asText(), "prediction-feedback",
                block.path("objective").asText(), "预测", block.path("origins").valueStream().toList(),
                "GENERATED", block, List.of(), 1, 0);
        return editor.review(new R19Generation.Draft("lesson-one", title, List.of(
                new R19Generation.Section("section-one", "讲解", title + " 的正文", List.of(), List.of(slot)))));
    }

    private static void actor(int person, String role) {
        var actor = new AuthUtils.LoginUser();
        actor.setUserId(person);
        actor.setUsername("synthetic");
        actor.setRoleCode(role);
        UserContext.set(actor);
    }

    private static String token(Map<String, Object> preview) { return (String) preview.get("previewToken"); }
    private static R19ReleaseWorkflow.Confirm command(Map<String, Object> preview) {
        return new R19ReleaseWorkflow.Confirm(token(preview), UUID.randomUUID().toString());
    }
}
