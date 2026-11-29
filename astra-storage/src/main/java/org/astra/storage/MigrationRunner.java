package org.astra.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HexFormat;
import java.util.List;

/**
 * Version-controlled PostgreSQL schema migration runner with SHA-256 checksum validation
 * and transactional rollback protection.
 */
public final class MigrationRunner {

    private static final Logger log = LoggerFactory.getLogger(MigrationRunner.class);

    public record MigrationDef(int version, String description, String resourcePath) {}

    private static final List<MigrationDef> MIGRATIONS = List.of(
            new MigrationDef(1, "Initial normalized ASTRA scientific schema", "/db/migration/V1__initial_schema.sql"),
            new MigrationDef(2, "Phase 6B million-star index, remote observations, benchmarks, ML vetting, chart snapshots", "/db/migration/V2__million_star_index.sql"),
            new MigrationDef(3, "Phase 6C HORIZON identity resolution, aliases, audit log, and ingestion checkpoints", "/db/migration/V3__horizon_identity_and_scale.sql")
    );

    private MigrationRunner() {}

    public static int migrate(Connection conn) throws SQLException, IOException {
        boolean prevAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            try (Statement st = conn.createStatement()) {
                st.setQueryTimeout(DbConfig.DEFAULT_QUERY_TIMEOUT_SEC);
                st.execute("""
                        CREATE TABLE IF NOT EXISTS schema_migrations (
                            version INTEGER PRIMARY KEY,
                            description VARCHAR(255) NOT NULL,
                            checksum VARCHAR(64) NOT NULL,
                            applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
                        )
                        """);
            }
            conn.commit();

            int latestVersion = 0;
            for (MigrationDef m : MIGRATIONS) {
                String sql = loadResource(m.resourcePath());
                String checksum = sha256(sql);
                String existingChecksum = getAppliedChecksum(conn, m.version());
                if (existingChecksum != null) {
                    if (!existingChecksum.equals(checksum)) {
                        throw new SQLException("Schema migration checksum mismatch for V" + m.version()
                                + " (" + m.description() + ")");
                    }
                    latestVersion = Math.max(latestVersion, m.version());
                    continue;
                }

                try (Statement st = conn.createStatement()) {
                    st.setQueryTimeout(30);
                    for (String stmt : splitStatements(sql)) {
                        if (!stmt.isBlank()) {
                            st.execute(stmt);
                        }
                    }
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO schema_migrations (version, description, checksum) VALUES (?, ?, ?)")) {
                    ps.setQueryTimeout(DbConfig.DEFAULT_QUERY_TIMEOUT_SEC);
                    ps.setInt(1, m.version());
                    ps.setString(2, m.description());
                    ps.setString(3, checksum);
                    ps.executeUpdate();
                }
                conn.commit();
                latestVersion = Math.max(latestVersion, m.version());
                log.info("Applied PostgreSQL migration V{}: {}", m.version(), m.description());
            }
            return latestVersion;
        } catch (SQLException | IOException ex) {
            try {
                conn.rollback();
            } catch (SQLException ignored) {
            }
            throw ex;
        } finally {
            try {
                conn.setAutoCommit(prevAutoCommit);
            } catch (SQLException ignored) {
            }
        }
    }

    private static String getAppliedChecksum(Connection conn, int version) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT checksum FROM schema_migrations WHERE version = ?")) {
            ps.setQueryTimeout(DbConfig.DEFAULT_QUERY_TIMEOUT_SEC);
            ps.setInt(1, version);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static String loadResource(String path) throws IOException {
        try (InputStream in = MigrationRunner.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("Missing migration resource: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<String> splitStatements(String sql) {
        StringBuilder cleaned = new StringBuilder();
        for (String line : sql.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("--")) {
                cleaned.append(line).append('\n');
            }
        }
        return java.util.Arrays.stream(cleaned.toString().split(";"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
