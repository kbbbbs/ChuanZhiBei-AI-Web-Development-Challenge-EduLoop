package com.cupk.aiacademy.installation;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** One additive upgrade for first installation, adoption and existing managed databases. */
public final class PaperVersionMigration {
    static final String RESOURCE = "db/migration/V015__paper_versions.sql";

    private PaperVersionMigration() {}

    public static void apply(Connection connection) throws SQLException {
        ScriptUtils.executeSqlScript(connection, new ClassPathResource(RESOURCE));
        // An existing table with the wrong key could mix up exam 1 and homework 1.
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT kind,paper_id,source_paper_id,course_id,teacher_id,state,"
                     + "total_score,body_json,note,created_at FROM assessment_paper_version WHERE 1=0")) {
            Set<String> keys = new HashSet<>();
            try (var metadata = connection.getMetaData().getPrimaryKeys(connection.getCatalog(), null,
                    rows.getMetaData().getTableName(1))) {
                while (metadata.next()) keys.add(metadata.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
            }
            if (!keys.equals(Set.of("kind","paper_id")))
                throw new InstallationException(409, "PAPER_VERSION_SCHEMA_MISMATCH");
        }
    }
}
