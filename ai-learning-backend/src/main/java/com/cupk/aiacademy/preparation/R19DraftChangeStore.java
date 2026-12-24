package com.cupk.aiacademy.preparation;

import com.cupk.aiacademy.common.BusinessException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Component
public class R19DraftChangeStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public R19DraftChangeStore(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @PostConstruct
    public void installSchema() throws SQLException {
        try (var connection = Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V011__r19_draft_change.sql"));
        }
    }

    public String start(PreparationProject project) {
        String token = UUID.randomUUID().toString();
        var now = Instant.now();
        jdbc.update("DELETE FROM r19_draft_change WHERE project_id=? AND expires_at<=?", project.getId(), Timestamp.from(now));
        jdbc.update("""
                INSERT INTO r19_draft_change(token,project_id,owner_id,project_version,state,expires_at)
                VALUES(?,?,?,?,'RUNNING',?)
                """, token, project.getId(), project.getTeacherId(), project.getVersion(),
                Timestamp.from(now.plus(Duration.ofMinutes(15))));
        return token;
    }

    public void ready(String token, Map<String, R19DraftStore.Change> changes) {
        try {
            jdbc.update("UPDATE r19_draft_change SET state='READY',changes_json=? WHERE token=? AND state='RUNNING'",
                    json.writeValueAsString(changes), token);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("改写预览无法保存", failure);
        }
    }

    public void fail(String token, String message) {
        jdbc.update("UPDATE r19_draft_change SET state='FAILED',error_message=? WHERE token=? AND state='RUNNING'", message, token);
    }

    public void applied(String token) {
        jdbc.update("UPDATE r19_draft_change SET state='APPLIED' WHERE token=? AND state='READY'", token);
    }

    public Ticket get(PreparationProject project, String token, boolean lock) {
        var tickets = jdbc.query("""
                SELECT state,project_version,changes_json,error_message,expires_at FROM r19_draft_change
                WHERE token=? AND project_id=? AND owner_id=?
                """ + (lock ? " FOR UPDATE" : ""), (row, ignored) -> {
            String value = row.getString("changes_json");
            try {
                Map<String, R19DraftStore.Change> changes = value == null ? Map.of() : json.readValue(value, new TypeReference<>() {});
                return new Ticket(token, row.getString("state"), row.getInt("project_version"), changes,
                        row.getString("error_message"), row.getTimestamp("expires_at").toInstant());
            } catch (JsonProcessingException failure) {
                throw new IllegalStateException("改写预览无法读取", failure);
            }
        }, token, project.getId(), project.getTeacherId());
        if (tickets.isEmpty() || !tickets.getFirst().expiresAt().isAfter(Instant.now())) {
            throw new BusinessException("变更预览已过期或不存在，请重新预览");
        }
        return tickets.getFirst();
    }

    public record Ticket(String token, String state, int projectVersion, Map<String, R19DraftStore.Change> changes,
                         String error, Instant expiresAt) {}
}
