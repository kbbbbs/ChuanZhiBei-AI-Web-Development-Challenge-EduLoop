package com.cupk.aiacademy.assessment;

import com.cupk.aiacademy.installation.DatabaseInstaller;
import com.cupk.aiacademy.installation.InstallationException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** These fixtures are private in-memory databases, including the simulated interrupted upgrades. */
class AssessmentDraftUpgradeTest {
    private final DatabaseInstaller installer = new DatabaseInstaller();
    private final DatabaseInstaller.DatabaseSettings settings = new DatabaseInstaller.DatabaseSettings(
            "jdbc:h2:mem:upgrade_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
    private final JdbcTemplate db = new JdbcTemplate(
            new DriverManagerDataSource(settings.url(), settings.username(), settings.password()));
    private final AssessmentDraftService service = new AssessmentDraftService(db, new ObjectMapper());
    private final Map<String, String> admin = Map.of("username", "operator", "password", UUID.randomUUID().toString());

    @Test
    void managedPreWizardInstallationKeepsPublishedExamsAndBothDraftStatesAcrossRestarts() throws Exception {
        installer.install(settings, "NEW", "managed", admin);
        db.execute("DROP TABLE assessment_wizard_draft");
        db.update("INSERT INTO t_exam_paper(id,title,status) VALUES (81,'期末考试',1)");
        db.update("INSERT INTO t_exam_session(id,paper_id,title,status) VALUES (82,81,'考试场次',1)");
        assertEquals(DatabaseInstaller.Classification.MANAGED, installer.check(settings));
        service.migrate();
        db.update("""
                INSERT INTO assessment_wizard_draft(owner_id,kind,client_draft_id,step,payload_json,revision,
                    status,publish_request_id,paper_id,session_id,published_at)
                VALUES(3,'EXAM','first',3,'{"name":"已发布"}',7,'PUBLISHED','req',81,82,CURRENT_TIMESTAMP),
                      (3,'HOMEWORK','second',2,'{"name":"修改中"}',5,'EDITING',NULL,NULL,NULL,NULL)
                """);
        var before = db.queryForList("SELECT * FROM assessment_wizard_draft ORDER BY id");
        service.migrate();
        installer.install(settings, "ADOPT", "managed", admin);
        service.migrate();
        assertEquals(before, db.queryForList("SELECT * FROM assessment_wizard_draft ORDER BY id"));
        assertEquals(1, db.queryForObject("""
                SELECT COUNT(*) FROM assessment_wizard_draft d
                JOIN t_exam_session s ON d.session_id=s.id AND s.paper_id=d.paper_id
                JOIN t_exam_paper p ON d.paper_id=p.id
                WHERE d.publish_request_id='req' AND p.title='期末考试' AND s.status=1 AND p.status=1
                """, Integer.class));
        String duplicate = "INSERT INTO assessment_wizard_draft(owner_id,kind,client_draft_id,step,payload_json,"
                + "publish_request_id) VALUES(3,'EXAM',?,1,'{}',?)";
        assertThrows(DuplicateKeyException.class, () -> db.update(duplicate,"first","another"));
        assertThrows(DuplicateKeyException.class, () -> db.update(duplicate,"other","req"));
    }

    @Test
    void startupCannotSilentlyAcceptAnUnrelatedTableWithTheSameName() {
        db.execute("CREATE TABLE assessment_wizard_draft(id BIGINT PRIMARY KEY)");
        db.update("INSERT INTO assessment_wizard_draft VALUES(43)");
        assertEquals("ASSESSMENT_DRAFT_SCHEMA_MISMATCH",
                assertThrows(InstallationException.class, service::migrate).code());
        assertEquals(43L, db.queryForObject("SELECT id FROM assessment_wizard_draft", Long.class));
    }

    @Test
    void missingPublishUniquenessBlocksBothAdoptionAndRuntimeUntilRepaired() throws Exception {
        installer.install(settings, "NEW", "origin", admin);
        db.execute("DROP TABLE ai_installation_identity");
        db.execute("DROP TABLE ai_installation_migration");
        db.execute("ALTER TABLE assessment_wizard_draft DROP CONSTRAINT uq_wizard_publish");
        db.execute("CREATE UNIQUE INDEX uq_wizard_publish ON assessment_wizard_draft(owner_id,publish_request_id,id)");
        db.update("""
                INSERT INTO assessment_wizard_draft(owner_id,kind,client_draft_id,step,payload_json)
                VALUES(3,'EXAM','survivor',3,'{}')
                """);
        assertEquals("ASSESSMENT_DRAFT_SCHEMA_MISMATCH", assertThrows(InstallationException.class,
                () -> installer.install(settings, "ADOPT", "adopt", admin)).code());
        assertEquals(DatabaseInstaller.Classification.LEGACY, installer.check(settings));
        assertEquals("ASSESSMENT_DRAFT_SCHEMA_MISMATCH",
                assertThrows(InstallationException.class, service::migrate).code());
        db.execute("DROP INDEX uq_wizard_publish");
        db.execute("CREATE UNIQUE INDEX repaired_publish ON assessment_wizard_draft(owner_id,publish_request_id)");
        installer.install(settings, "ADOPT", "adopt", admin);
        service.migrate();
        installer.verifyIdentity(settings, "adopt");
        assertEquals("survivor", db.queryForObject("SELECT client_draft_id FROM assessment_wizard_draft", String.class));
    }
}
