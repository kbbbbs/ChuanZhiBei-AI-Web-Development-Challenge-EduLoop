package com.cupk.aiacademy.installation;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/** Shared V014 gate for initial installation, adoption and managed application startup. */
public final class AssessmentDraftMigration {
    static final String RESOURCE = "db/migration/V014__assessment_drafts.sql";
    private static final Set<String> REQUIRED = Set.of(
            "id", "owner_id", "kind", "client_draft_id", "course_id", "class_id", "step", "mode",
            "payload_json", "schema_version", "revision", "status", "created_at", "updated_at",
            "publish_request_id", "paper_id", "session_id", "published_at");

    private AssessmentDraftMigration() {}

    public static void apply(Connection connection) throws SQLException {
        ScriptUtils.executeSqlScript(connection, new ClassPathResource(RESOURCE));
        // IF NOT EXISTS skips a colliding table. Never mark this installation complete or
        // allow publishing without the constraints that enforce request idempotency.
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT * FROM assessment_wizard_draft WHERE 1=0")) {
            var metadata = rows.getMetaData();
            Set<String> columns = new HashSet<>();
            boolean generatedId = false;
            for (int i = 1; i <= metadata.getColumnCount(); i++) {
                String column = metadata.getColumnName(i).toLowerCase(Locale.ROOT);
                columns.add(column);
                if ("id".equals(column)) generatedId = metadata.isAutoIncrement(i);
            }
            if (!generatedId || !columns.containsAll(REQUIRED)
                    || !hasUniqueKeys(connection, metadata.getTableName(1))) {
                throw new InstallationException(409, "ASSESSMENT_DRAFT_SCHEMA_MISMATCH");
            }
        }
    }

    private static boolean hasUniqueKeys(Connection connection, String table) throws SQLException {
        // Check columns, not names. A wider unique key would accept duplicate requests.
        Map<String, Set<String>> keys = new HashMap<>();
        try (var rows = connection.getMetaData().getIndexInfo(connection.getCatalog(), null, table, true, false)) {
            while (rows.next()) {
                String name = rows.getString("INDEX_NAME");
                if (name == null || rows.getBoolean("NON_UNIQUE")) continue;
                String column = rows.getString("COLUMN_NAME");
                keys.computeIfAbsent(name, ignored -> new HashSet<>())
                        .add(column == null ? "" : column.toLowerCase(Locale.ROOT));
            }
        }
        return keys.containsValue(Set.of("id"))
                && keys.containsValue(Set.of("owner_id", "kind", "client_draft_id"))
                && keys.containsValue(Set.of("owner_id", "publish_request_id"));
    }
}
