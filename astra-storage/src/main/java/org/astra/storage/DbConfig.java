package org.astra.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Properties;

/**
 * Secure environment- and user-config-driven PostgreSQL connection configuration.
 * Never hardcodes passwords; supports graceful degradation when PostgreSQL is unavailable.
 */
public final class DbConfig {

    public static final int DEFAULT_CONNECT_TIMEOUT_SEC = 5;
    public static final int DEFAULT_QUERY_TIMEOUT_SEC = 15;
    public static final int MAX_QUERY_LIMIT = 500;

    private final String jdbcUrl;
    private final String username;
    private final String password;
    private final int connectTimeoutSec;
    private final int queryTimeoutSec;

    public DbConfig(String jdbcUrl, String username, String password) {
        this(jdbcUrl, username, password, DEFAULT_CONNECT_TIMEOUT_SEC, DEFAULT_QUERY_TIMEOUT_SEC);
    }

    public DbConfig(String jdbcUrl, String username, String password, int connectTimeoutSec, int queryTimeoutSec) {
        this.jdbcUrl = jdbcUrl == null ? "" : jdbcUrl.trim();
        this.username = username == null ? "" : username.trim();
        this.password = password == null ? "" : password;
        this.connectTimeoutSec = Math.max(1, Math.min(30, connectTimeoutSec));
        this.queryTimeoutSec = Math.max(1, Math.min(120, queryTimeoutSec));
    }

    /**
     * Resolves DB configuration from environment variables (`ASTRA_DB_URL`, `ASTRA_DB_USER`, `ASTRA_DB_PASSWORD`),
     * falling back to `~/.astra/db.properties` if present. Never uses hardcoded credentials.
     */
    public static DbConfig fromEnvironment() {
        String url = envOrProp("ASTRA_DB_URL", null);
        String user = envOrProp("ASTRA_DB_USER", null);
        String pass = envOrProp("ASTRA_DB_PASSWORD", null);

        if ((url == null || url.isBlank()) || (user == null || user.isBlank()) || pass == null) {
            Path propsFile = Path.of(System.getProperty("user.home", "."), ".astra", "db.properties");
            if (Files.isRegularFile(propsFile)) {
                Properties p = new Properties();
                try (InputStream in = Files.newInputStream(propsFile)) {
                    p.load(in);
                    if (url == null || url.isBlank()) url = p.getProperty("astra.db.url", "");
                    if (user == null || user.isBlank()) user = p.getProperty("astra.db.user", "");
                    if (pass == null) pass = p.getProperty("astra.db.password", "");
                } catch (IOException ignored) {
                }
            }
        }

        if (url == null || url.isBlank()) {
            String host = envOrProp("PGHOST", "127.0.0.1");
            String port = envOrProp("PGPORT", "5432");
            String db = envOrProp("PGDATABASE", "astra");
            url = "jdbc:postgresql://" + host + ":" + port + "/" + db;
        }
        if (user == null || user.isBlank()) {
            user = envOrProp("PGUSER", "astra_app");
        }
        if (pass == null) {
            pass = envOrProp("PGPASSWORD", "");
        }
        return new DbConfig(url, user, pass);
    }

    private static String envOrProp(String key, String fallback) {
        String sys = System.getProperty(key);
        if (sys != null && !sys.isBlank()) return sys;
        String env = System.getenv(key);
        return (env != null && !env.isBlank()) ? env : fallback;
    }

    public boolean isConfigured() {
        return !jdbcUrl.isBlank() && !username.isBlank() && !password.isBlank();
    }

    public String getJdbcUrl() { return jdbcUrl; }
    public String getUsername() { return username; }
    public int getConnectTimeoutSec() { return connectTimeoutSec; }
    public int getQueryTimeoutSec() { return queryTimeoutSec; }

    public Connection openConnection() throws SQLException {
        if (!isConfigured()) {
            throw new SQLException("PostgreSQL credentials not configured (set ASTRA_DB_URL, ASTRA_DB_USER, ASTRA_DB_PASSWORD or ~/.astra/db.properties)");
        }
        Properties props = new Properties();
        props.setProperty("user", Objects.requireNonNull(username));
        props.setProperty("password", Objects.requireNonNull(password));
        props.setProperty("connectTimeout", String.valueOf(connectTimeoutSec));
        props.setProperty("socketTimeout", String.valueOf(queryTimeoutSec));
        props.setProperty("ApplicationName", "ASTRA-Research-Workstation");
        return DriverManager.getConnection(jdbcUrl, props);
    }
}
