package com.cupk.aiacademy.service;

import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.service.PaperVersions.Kind;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PaperVersionUpgradeTest {
    @Test
    void reconstructsOnlyVerifiableEvidenceAcrossBothKindsAndRestarts() throws Exception {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        try (var c = ds.getConnection()) {
            ScriptUtils.executeSqlScript(c, new ClassPathResource("contest-demo-schema.sql"));
        }
        var db = new JdbcTemplate(ds);
        var json = new ObjectMapper();
        var versions = new PaperVersions(db,json,null,null,new PaperHistory(db,json));
        for (String type : List.of("exam","homework")) {
            var prefix = "t_" + type;
            for (int id=1; id<=4; id++) {
                db.update("INSERT INTO " + prefix + "_paper(id,course_id,teacher_id,title,total_score,status) VALUES(?,5,2,'旧卷',5,1)",id);
                db.update("INSERT INTO " + prefix + "_paper_question(id,paper_id,question_id,score,sort_order) VALUES(?,?,6,5,1)",id,id);
                db.update("INSERT INTO " + prefix + "_session(id,paper_id,title,status) VALUES(?,?,'历史场次',1)",id,id);
                for (int student=1;student<=2;student++) {
                    int record=id*10+student;
                    db.update("INSERT INTO " + prefix + "_record(id," + type + "_session_id,student_id,total_score) VALUES(?,?,?,5)",record,id,student);
                    String evidence = """
                        {"questionType":"FILL_BLANK","stem":"%s","maxScore":5,"options":[],"correctAnswers":["2"],
                         "sortOrder":1,"requiredAnswer":true}
                        """.formatted(id==2 && student==2 ? "另一题" : type);
                    db.update("INSERT INTO " + prefix + "_answer(id," + type
                            + "_record_id,question_id,paper_question_id,question_snapshot,student_answer) VALUES(?,?,6,?,?,'2')",
                            record,record,id,id==3 ? null : id==4 ? "broken" : evidence);
                }
            }
        }
        versions.migrate();
        var original = db.queryForList("SELECT * FROM assessment_paper_version ORDER BY kind,paper_id");
        assertEquals(8,original.size());
        versions.migrate();
        assertEquals(original,db.queryForList("SELECT * FROM assessment_paper_version ORDER BY kind,paper_id"));
        for (Kind kind : Kind.values()) {
            assertEquals(kind.name().toLowerCase(),versions.frozen(kind,1).getFirst().content().stem());
            for (int id : List.of(2,3,4)) {
                assertThrows(BusinessException.class,()->versions.requirePublished(kind,id));
                assertEquals("REVIEW_REQUIRED", db.queryForObject(
                        "SELECT state FROM assessment_paper_version WHERE kind=? AND paper_id=?",String.class,kind.name(),id));
            }
            assertEquals(8,db.queryForObject("SELECT COUNT(*) FROM "+kind.prefix+"_answer WHERE student_answer='2'",Integer.class));
            assertEquals(8,db.queryForObject("SELECT COUNT(*) FROM "+kind.prefix+"_record WHERE total_score=5",Integer.class));
        }
    }
}
