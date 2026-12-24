package com.cupk.aiacademy.workbench;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.UserContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercise the actual contest tables and migrations alongside the focused source fixtures. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:m4-work-items;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.sql.init.schema-locations=classpath:contest-demo-schema.sql",
        "learning-analysis.worker-enabled=false"
})
class TeacherWorkItemsSchemaTest {
    @Autowired JdbcTemplate db;
    @Autowired TeacherWorkItems items;

    @Test void contestTeacherCanReadAllSourcesWithoutProvisioningOrCreatingTasks() throws Exception {
        try (var connection = db.getDataSource().getConnection()) {
            for (var script:List.of("contest-demo-seed.sql","contest-recording-seed.sql","learning-analysis-demo-seed.sql")) {
                ScriptUtils.executeSqlScript(connection,new ClassPathResource(script));
            }
        }
        var teacher = new AuthUtils.LoginUser();
        teacher.setUserId(1003901);
        teacher.setRoleCode("teacher");
        var before=sourceCounts();
        UserContext.set(teacher);
        try {
            var all=items.list(null,null,"TODO",null,10);
            assertEquals(List.of(),all.partialSources());
            var scoped=items.list(1004911,1004931,"TODO",null,10);
            assertEquals(List.of(),scoped.partialSources());
            assertTrue(scoped.items().stream().allMatch(row->row.courseId()==1004911 &&
                    (row.classId()==null || row.classId()==1004931)));
            assertEquals(before,sourceCounts());
        } finally {
            UserContext.clear();
        }
    }

    private List<Long> sourceCounts() {
        return List.of("course_knowledge_base","native_rag_document","t_ai_preparation","t_question_generation_task",
                        "assessment_wizard_draft","t_homework_record","t_exam_record").stream()
                .map(table->db.queryForObject("SELECT COUNT(*) FROM "+table,Long.class)).toList();
    }
}
