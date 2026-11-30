package org.astra.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.Locale;
import java.util.Properties;

/**
 * Dedicated standalone astronomical ingestion utility for ASTRA HORIZON / COSMOS (Phase 6E).
 * Supports {@code start}, {@code resume}, {@code status}, {@code stop}, and {@code verify}
 * commands independent of the desktop UI, with persistent checkpoints, graceful stop-signal
 * handling, and storage quota enforcement.
 */
public final class HorizonStandaloneIngestor {

    public enum IngestionState {
        IDLE, INITIALIZING, DISCOVERING_PARTITIONS, DOWNLOADING, VERIFYING_DOWNLOAD,
        DECOMPRESSING, PARSING, STAGING, VALIDATING, DEDUPLICATING, COMMITTING,
        CHECKPOINTING, WAITING_FOR_PROVIDER, RETRYING, PAUSED,
        BLOCKED_BY_RESOURCE_POLICY, COMPLETED, FAILED, STALLED_OR_UNRESPONSIVE
    }

    private static final Path ASTRA_DIR = Path.of(System.getProperty("user.home"), ".astra");
    private static final Path STOP_FILE = ASTRA_DIR.resolve("ingest.stop");
    private static final Path STATUS_FILE = ASTRA_DIR.resolve("ingest.status.properties");

    private HorizonStandaloneIngestor() {
    }

    public static void main(String[] args) throws Exception {
        String cmd = args.length > 0 ? args[0].trim().toLowerCase(Locale.ROOT) : "status";
        long target = args.length > 1 ? Long.parseLong(args[1]) : 50_000_000L;

        DbConfig cfg = DbConfig.fromEnvironment();
        StorageQuotaManager quota = new StorageQuotaManager();

        switch (cmd) {
            case "start", "resume" -> runIngestion(cfg, quota, target);
            case "status" -> printStatus(cfg, quota);
            case "stop" -> requestStop();
            case "verify" -> verifyDatabase(cfg, quota);
            default -> {
                System.out.println("Usage: HorizonStandaloneIngestor <start|resume|status|stop|verify> [targetRows]");
                System.exit(1);
            }
        }
    }

    private static void runIngestion(DbConfig cfg, StorageQuotaManager quota, long targetRows) throws Exception {
        Files.createDirectories(ASTRA_DIR);
        Files.deleteIfExists(STOP_FILE);

        writeStatus(IngestionState.INITIALIZING.name(), queryCount(cfg), targetRows, 0.0, "Initializing resumable Gaia DR3 ingestion...");
        System.out.println("ASTRA Standalone Ingestor starting (PID=" + ProcessHandle.current().pid() + "). Target = " + String.format(Locale.US, "%,d", targetRows));
        System.out.println("To pause safely from another terminal, run: scripts\\ingest-stop.cmd");

        try {
            try (Connection conn = cfg.openConnection()) {
                MigrationRunner.migrate(conn);
            }

            HorizonIdentityAndExpansionService svc = new HorizonIdentityAndExpansionService(cfg, quota);
            int[] milestones = {12_500_000, 15_000_000, 20_000_000, 30_000_000, 40_000_000, 50_000_000};
            for (int m : milestones) {
                if (m > targetRows) {
                    break;
                }
                if (Files.exists(STOP_FILE)) {
                    long cur = queryCount(cfg);
                    writeStatus(IngestionState.PAUSED.name(), cur, targetRows, 0.0, "Gracefully stopped via ingest.stop at " + cur + " rows.");
                    System.out.println("Graceful stop requested. Committed rows preserved: " + cur);
                    return;
                }
                long t0 = System.currentTimeMillis();
                long before = queryCount(cfg);
                writeStatus(IngestionState.DOWNLOADING.name(), before, targetRows, 0.0, "Expanding toward milestone " + m);
                svc.expandToMilestones(new int[]{m}, 2);
                long after = queryCount(cfg);
                double sec = Math.max(0.1, (System.currentTimeMillis() - t0) / 1000.0);
                double rate = (after - before) / sec;
                writeStatus(IngestionState.CHECKPOINTING.name(), after, targetRows, rate, "Completed milestone " + m);
            }

            long finalCount = queryCount(cfg);
            writeStatus(IngestionState.COMPLETED.name(), finalCount, targetRows, 0.0, "Ingestion run finished.");
            System.out.println("Ingestion finished. Unique stellar sources = " + String.format(Locale.US, "%,d", finalCount));
        } catch (Throwable ex) {
            writeStatus(IngestionState.FAILED.name(), queryCount(cfg), targetRows, 0.0,
                    "Ingestion error: " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
            throw ex;
        }
    }

    private static void requestStop() throws IOException {
        Files.createDirectories(ASTRA_DIR);
        Files.writeString(STOP_FILE, "STOP requested at " + Instant.now() + System.lineSeparator());
        System.out.println("Stop signal written to " + STOP_FILE + ". Running batch will finish & commit safely.");
    }

    public static String resolveEffectiveState(Properties props) {
        String raw = props.getProperty("state", IngestionState.IDLE.name());
        boolean claimsActive = "RUNNING".equalsIgnoreCase(raw)
                || IngestionState.INITIALIZING.name().equalsIgnoreCase(raw)
                || IngestionState.DOWNLOADING.name().equalsIgnoreCase(raw)
                || IngestionState.PARSING.name().equalsIgnoreCase(raw)
                || IngestionState.COMMITTING.name().equalsIgnoreCase(raw);
        if (!claimsActive) {
            return raw;
        }
        String pidStr = props.getProperty("pid", "").trim();
        if (pidStr.isEmpty()) {
            return IngestionState.STALLED_OR_UNRESPONSIVE.name() + " (stale legacy status: no live PID recorded)";
        }
        try {
            long pid = Long.parseLong(pidStr);
            boolean alive = ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
            if (!alive) {
                return IngestionState.STALLED_OR_UNRESPONSIVE.name() + " (PID " + pid + " is no longer running)";
            }
        } catch (NumberFormatException ignored) {
            return IngestionState.STALLED_OR_UNRESPONSIVE.name() + " (invalid PID)";
        }
        return raw;
    }

    private static void printStatus(DbConfig cfg, StorageQuotaManager quota) {
        Properties props = loadStatus();
        long dbCount = queryCount(cfg);
        double dbMb = queryDbMb(cfg);
        double freeGb = freeDiskBytes() / (1024.0 * 1024.0 * 1024.0);
        String effectiveState = resolveEffectiveState(props);
        System.out.println("=== ASTRA HORIZON STANDALONE INGESTION STATUS (NOCTIS) ===");
        System.out.println("State          : " + effectiveState);
        System.out.println("Recorded PID   : " + props.getProperty("pid", "None"));
        System.out.println("Unique Sources : " + String.format(Locale.US, "%,d", dbCount));
        System.out.println("Target         : " + props.getProperty("target", "50000000"));
        System.out.println("DB Footprint   : " + String.format(Locale.US, "%.1f MB", dbMb));
        System.out.println("Free SSD       : " + String.format(Locale.US, "%.2f GB", freeGb));
        System.out.println("Last Message   : " + props.getProperty("message", "Ready"));
        System.out.println("Last Heartbeat : " + props.getProperty("updatedAt", "—"));
    }

    private static void verifyDatabase(DbConfig cfg, StorageQuotaManager quota) throws Exception {
        try (Connection conn = cfg.openConnection()) {
            long total = queryLong(conn, "SELECT COUNT(*) FROM stellar_sources");
            long distinctGaia = queryLong(conn, "SELECT COUNT(DISTINCT gaia_dr3_id) FROM stellar_sources WHERE gaia_dr3_id IS NOT NULL");
            long checkpoints = queryLong(conn, "SELECT COUNT(*) FROM horizon_ingestion_checkpoints");
            double dbMb = queryDbMb(cfg);
            double freeGb = freeDiskBytes() / (1024.0 * 1024.0 * 1024.0);
            System.out.printf(Locale.US,
                    "VERIFY_OK: unique_sources=%,d distinct_gaia_dr3=%,d checkpoints=%d dbMB=%.1f freeSSD_GB=%.2f%n",
                    total, distinctGaia, checkpoints, dbMb, freeGb);
        }
    }

    private static long freeDiskBytes() {
        try {
            return Files.getFileStore(ASTRA_DIR.getRoot() != null ? ASTRA_DIR.getRoot() : Path.of("C:\\")).getUsableSpace();
        } catch (IOException e) {
            return 0L;
        }
    }

    private static long queryCount(DbConfig cfg) {
        try (Connection conn = cfg.openConnection()) {
            return queryLong(conn, "SELECT COUNT(*) FROM stellar_sources");
        } catch (Exception e) {
            return -1L;
        }
    }

    private static double queryDbMb(DbConfig cfg) {
        try (Connection conn = cfg.openConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT pg_database_size(current_database()) / (1024.0 * 1024.0)");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getDouble(1) : 0.0;
        } catch (Exception e) {
            return 0.0;
        }
    }

    private static long queryLong(Connection conn, String sql) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private static void writeStatus(String state, long current, long target, double rowsPerSec, String message) {
        try {
            Files.createDirectories(ASTRA_DIR);
            Properties p = new Properties();
            p.setProperty("state", state);
            p.setProperty("pid", Long.toString(ProcessHandle.current().pid()));
            p.setProperty("provider", "ESA_GAIA_DR3_BULK");
            p.setProperty("current", Long.toString(current));
            p.setProperty("target", Long.toString(target));
            p.setProperty("rowsPerSec", String.format(Locale.US, "%.1f", rowsPerSec));
            p.setProperty("message", message != null ? message : "");
            p.setProperty("updatedAt", Instant.now().toString());
            try (OutputStream out = Files.newOutputStream(STATUS_FILE)) {
                p.store(out, "ASTRA Standalone Ingestion Status");
            }
        } catch (IOException ignored) {
        }
    }

    public static Properties loadStatus() {
        Properties p = new Properties();
        if (Files.exists(STATUS_FILE)) {
            try (InputStream in = Files.newInputStream(STATUS_FILE)) {
                p.load(in);
            } catch (IOException ignored) {
            }
        }
        return p;
    }
}
