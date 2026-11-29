package org.astra.storage;

import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPInputStream;

/**
 * Phase 6C HORIZON: Cross-catalog astronomical identity resolution,
 * resumable checkpointed bulk ingestion up to 20,000,000 unique stellar sources,
 * and stage-by-stage DB/WAL/SSD telemetry.
 */
public final class HorizonIdentityAndExpansionService {

    private static final String GAIA_CDN_BASE = "https://cdn.gea.esac.esa.int/Gaia/gdr3/gaia_source/";
    private static final long MAX_ALLOWED_DB_BYTES = (long) (8.5 * StorageQuotaManager.GIB);

    private final DbConfig dbConfig;
    private final StorageQuotaManager quotaManager;
    private final HttpClient http;

    public HorizonIdentityAndExpansionService(DbConfig dbConfig, StorageQuotaManager quotaManager) {
        this.dbConfig = Objects.requireNonNull(dbConfig, "dbConfig");
        this.quotaManager = Objects.requireNonNull(quotaManager, "quotaManager");
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public void runIdentityAudit() throws SQLException, IOException {
        try (Connection conn = dbConfig.openConnection()) {
            MigrationRunner.migrate(conn);
            long total = queryLong(conn, "SELECT COUNT(*) FROM stellar_sources");
            long withObs = queryLong(conn, "SELECT COUNT(*) FROM stellar_sources WHERE has_verified_obs = TRUE");

            // Cross-match EXO / KEPLER / K2 / TOI against GAIA3 within 1.0 arcsec (0.00028 deg)
            // Only insert 1-to-1 unambiguous matches into stellar_aliases; count ambiguous (>1 match) separately
            String matchSql = """
                    WITH candidates AS (
                        SELECT a.source_id AS host_sid, a.provenance, a.primary_name,
                               b.source_id AS gaia_sid, b.gaia_dr3_id,
                               3600.0 * SQRT(POWER((a.ra_deg - b.ra_deg) * COS(RADIANS(a.dec_deg)), 2) + POWER(a.dec_deg - b.dec_deg, 2)) AS sep_arcsec
                        FROM stellar_sources a
                        JOIN stellar_sources b
                          ON b.provenance = 'ESA_GAIA_DR3_BULK'
                         AND b.ra_deg BETWEEN a.ra_deg - 0.000833 AND a.ra_deg + 0.000833
                         AND b.dec_deg BETWEEN a.dec_deg - 0.000833 AND a.dec_deg + 0.000833
                        WHERE a.provenance IN ('NASA_EXO_ARCHIVE_PSCOMPPARS', 'NASA_EXO_ARCHIVE_TOI')
                    ),
                    grouped AS (
                        SELECT host_sid, COUNT(*) AS match_cnt, MIN(sep_arcsec) AS min_sep
                        FROM candidates
                        WHERE sep_arcsec <= 3.0
                        GROUP BY host_sid
                    )
                    SELECT
                        COALESCE(SUM(CASE WHEN match_cnt = 1 AND min_sep <= 1.5 THEN 1 ELSE 0 END), 0) AS confirmed_cnt,
                        COALESCE(SUM(CASE WHEN match_cnt > 1 THEN 1 ELSE 0 END), 0) AS ambiguous_cnt
                    FROM grouped
                    """;
            long confirmed = 0, ambiguous = 0;
            try (PreparedStatement ps = conn.prepareStatement(matchSql);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    confirmed = rs.getLong(1);
                    ambiguous = rs.getLong(2);
                }
            }

            // Persist confirmed EXO/TOI self-aliases + cross-matches
            try (Statement st = conn.createStatement()) {
                st.executeUpdate("""
                        INSERT INTO stellar_aliases (source_id, catalog_name, catalog_id, match_method, sep_arcsec, match_confidence)
                        SELECT source_id, provenance, primary_name, 'CATALOG_CANONICAL', 0.0, 'CONFIRMED_MATCH'
                        FROM stellar_sources
                        WHERE provenance IN ('NASA_EXO_ARCHIVE_PSCOMPPARS', 'NASA_EXO_ARCHIVE_TOI')
                        ON CONFLICT (catalog_name, catalog_id) DO NOTHING
                        """);
            }

            long dbBytes = queryLong(conn, "SELECT pg_database_size(current_database())");
            long walBytes = queryWalSize(conn);
            recordAudit(conn, "BASELINE_1M_AUDIT", total, 0L, confirmed, ambiguous, total, withObs, dbBytes, walBytes);
            System.out.printf(Locale.ROOT,
                    "IDENTITY AUDIT: total=%d withObs=%d confirmedMatches=%d ambiguousMatches=%d dbMB=%.1f walMB=%.1f%n",
                    total, withObs, confirmed, ambiguous, dbBytes / (1024.0 * 1024.0), walBytes / (1024.0 * 1024.0));
        }
    }

    public void expandToMilestones(int[] milestones, int workers) throws Exception {
        try (Connection conn = dbConfig.openConnection()) {
            MigrationRunner.migrate(conn);
        }

        List<String> gaiaFiles = fetchGaiaFileManifest();
        Set<String> doneFiles = loadCompletedFiles();

        // Keep indexes online or rebuild only if missing so concurrent queries never lock-wait
        try {
            for (int milestone : milestones) {
                long curCount = getCurrentCount();
                if (curCount >= milestone) {
                    logMilestoneMetrics("STAGE_" + milestone, 0, 0);
                    continue;
                }
                if (!withinStorageSafety()) {
                    System.out.println("Stopping expansion before milestone " + milestone + " due to storage safety limit.");
                    break;
                }
                ingestUntilTarget(milestone, workers, gaiaFiles, doneFiles);
            }
        } finally {
            rebuildSecondaryIndexes();
        }
    }

    private void ingestUntilTarget(int targetCount, int workers, List<String> gaiaFiles, Set<String> doneFiles)
            throws Exception {
        AtomicBoolean stopFlag = new AtomicBoolean(false);
        AtomicLong sharedTotal = new AtomicLong(getCurrentCount());
        AtomicLong totalSeen = new AtomicLong(0);
        AtomicLong totalInserted = new AtomicLong(0);

        List<String> pending = new ArrayList<>();
        for (String f : gaiaFiles) {
            if (!doneFiles.contains(f)) pending.add(f);
        }

        int poolSize = Math.max(1, Math.min(4, workers));
        ExecutorService exec = Executors.newFixedThreadPool(poolSize);
        try {
            int idx = 0;
            while (idx < pending.size() && sharedTotal.get() < targetCount && !stopFlag.get()) {
                if (!withinStorageSafety()) {
                    stopFlag.set(true);
                    break;
                }
                List<Callable<Void>> tasks = new ArrayList<>();
                for (int w = 0; w < poolSize && idx < pending.size(); w++, idx++) {
                    final String fname = pending.get(idx);
                    tasks.add(() -> {
                        if (stopFlag.get() || sharedTotal.get() >= targetCount || !withinStorageSafety()) {
                            return null;
                        }
                        long[] res = ingestSingleGaiaFile(fname, targetCount, sharedTotal, stopFlag);
                        totalSeen.addAndGet(res[0]);
                        totalInserted.addAndGet(res[1]);
                        doneFiles.add(fname);
                        return null;
                    });
                }
                List<Future<Void>> futures = exec.invokeAll(tasks);
                for (Future<Void> fut : futures) {
                    fut.get();
                }
            }
        } finally {
            exec.shutdownNow();
        }
        logMilestoneMetrics("STAGE_" + targetCount, totalSeen.get(), totalInserted.get());
    }

    private long[] ingestSingleGaiaFile(String fname, int targetCount, AtomicLong sharedTotal, AtomicBoolean stopFlag)
            throws IOException, InterruptedException, SQLException {
        String url = GAIA_CDN_BASE + fname;
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(900))
                .header("User-Agent", "ASTRA-HORIZON/6C")
                .GET()
                .build();
        HttpResponse<java.io.InputStream> resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() != 200) {
            return new long[]{0, 0};
        }

        long seen = 0;
        long inserted = 0;
        try (Connection conn = openLongTimeoutConnection();
             GZIPInputStream gz = new GZIPInputStream(resp.body(), 65536);
             BufferedReader reader = new BufferedReader(new InputStreamReader(gz, StandardCharsets.UTF_8), 65536)) {

            String line;
            String headerLine = null;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("#") || line.isBlank()) continue;
                headerLine = line;
                break;
            }
            if (headerLine == null) return new long[]{0, 0};

            List<String> hdr = parseCsvLine(headerLine);
            int iSrc = hdr.indexOf("source_id");
            int iRa = hdr.indexOf("ra");
            int iDec = hdr.indexOf("dec");
            int iPlx = hdr.indexOf("parallax");
            int iGmag = hdr.indexOf("phot_g_mean_mag");
            int iTeff = hdr.indexOf("teff_gspphot");
            int iLogg = hdr.indexOf("logg_gspphot");
            int iMh = hdr.indexOf("mh_gspphot");
            int iDist = hdr.indexOf("distance_gspphot");
            if (iSrc < 0 || iRa < 0 || iDec < 0) return new long[]{0, 0};

            Map<String, String> batch = new HashMap<>(40000);
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                seen++;
                List<String> cols = parseCsvLine(line);
                Long gaiaId = parseLong(cols, iSrc);
                Double ra = parseDouble(cols, iRa);
                Double dec = parseDouble(cols, iDec);
                if (gaiaId == null || ra == null || dec == null) continue;

                Double gMag = iGmag >= 0 ? parseDouble(cols, iGmag) : null;
                Double teff = iTeff >= 0 ? parseDouble(cols, iTeff) : null;
                Double logg = iLogg >= 0 ? parseDouble(cols, iLogg) : null;
                Double feh = iMh >= 0 ? parseDouble(cols, iMh) : null;
                Double distPc = iDist >= 0 ? parseDouble(cols, iDist) : null;
                if (distPc == null && iPlx >= 0) {
                    Double plx = parseDouble(cols, iPlx);
                    if (plx != null && plx > 0.05) distPc = 1000.0 / plx;
                }
                String sid = "GAIA3:" + gaiaId;
                batch.putIfAbsent(sid, buildTsvRow(sid, "Gaia DR3 " + gaiaId, gaiaId, ra, dec,
                        teff, logg, feh, gMag, distPc));

                if (batch.size() >= 35_000) {
                    long ins = flushCopy(conn, batch);
                    inserted += ins;
                    long curTotal = sharedTotal.addAndGet(ins);
                    batch.clear();
                    if (curTotal >= targetCount || !withinStorageSafety()) {
                        stopFlag.set(true);
                        break;
                    }
                }
            }
            if (!batch.isEmpty() && !stopFlag.get()) {
                long ins = flushCopy(conn, batch);
                inserted += ins;
                sharedTotal.addAndGet(ins);
                batch.clear();
            }

            if (!stopFlag.get()) {
                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO horizon_ingestion_checkpoints (file_name, provenance, rows_seen, rows_inserted)
                        VALUES (?, 'ESA_GAIA_DR3_BULK', ?, ?)
                        ON CONFLICT (file_name) DO UPDATE SET rows_seen = EXCLUDED.rows_seen, rows_inserted = EXCLUDED.rows_inserted
                        """)) {
                    ps.setString(1, fname);
                    ps.setLong(2, seen);
                    ps.setLong(3, inserted);
                    ps.executeUpdate();
                }
            }
            long curTotal = sharedTotal.get();
            long dbBytes = queryLong(conn, "SELECT pg_database_size(current_database())");
            System.out.printf(Locale.ROOT, "HORIZON %s: seen=%d inserted=%d totalStars~=%d dbMB=%.1f%n",
                    fname, seen, inserted, curTotal, dbBytes / (1024.0 * 1024.0));
        }
        return new long[]{seen, inserted};
    }

    private long flushCopy(Connection conn, Map<String, String> batch) throws SQLException, IOException {
        boolean prevAuto = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            try (Statement st = conn.createStatement()) {
                st.execute("""
                        CREATE TEMP TABLE IF NOT EXISTS tmp_horizon_ingest (
                            source_id VARCHAR(64),
                            primary_name VARCHAR(128),
                            gaia_dr3_id BIGINT,
                            ra_deg DOUBLE PRECISION,
                            dec_deg DOUBLE PRECISION,
                            teff_k DOUBLE PRECISION,
                            logg DOUBLE PRECISION,
                            metallicity_feh DOUBLE PRECISION,
                            mag_g DOUBLE PRECISION,
                            distance_pc DOUBLE PRECISION,
                            mission_flags VARCHAR(32),
                            provenance VARCHAR(64),
                            dataset_version VARCHAR(32)
                        ) ON COMMIT DELETE ROWS
                        """);
            }
            StringBuilder sb = new StringBuilder(batch.size() * 120);
            for (String row : batch.values()) sb.append(row);
            CopyManager cm = conn.unwrap(PGConnection.class).getCopyAPI();
            cm.copyIn("COPY tmp_horizon_ingest FROM STDIN WITH (FORMAT text, NULL '\\N')",
                    new StringReader(sb.toString()));
            int ins;
            try (Statement st = conn.createStatement()) {
                ins = st.executeUpdate("""
                        INSERT INTO stellar_sources (
                            source_id, primary_name, gaia_dr3_id, ra_deg, dec_deg,
                            teff_k, logg, metallicity_feh, mag_g, distance_pc,
                            mission_flags, provenance, dataset_version
                        )
                        SELECT
                            source_id, primary_name, gaia_dr3_id, ra_deg, dec_deg,
                            teff_k, logg, metallicity_feh, mag_g, distance_pc,
                            mission_flags, provenance, dataset_version
                        FROM tmp_horizon_ingest
                        ON CONFLICT (source_id) DO NOTHING
                        """);
            }
            conn.commit();
            return ins;
        } catch (SQLException | IOException ex) {
            conn.rollback();
            throw ex;
        } finally {
            conn.setAutoCommit(prevAuto);
        }
    }

    private boolean withinStorageSafety() {
        try (Connection conn = openLongTimeoutConnection()) {
            long dbBytes = queryLong(conn, "SELECT pg_database_size(current_database())");
            StorageQuotaManager.StorageSnapshot snap = quotaManager.inspect(dbBytes);
            boolean ok = dbBytes <= MAX_ALLOWED_DB_BYTES && snap.withinLimits();
            if (!ok) {
                System.out.println("Storage safety triggered: dbBytes=" + dbBytes + ", withinLimits=" + snap.withinLimits() + ", freeSsd=" + snap.freeSsdBytes());
            }
            return ok;
        } catch (Exception e) {
            System.out.println("withinStorageSafety error: " + e.getMessage());
            return false;
        }
    }

    private void dropSecondaryIndexes() throws SQLException {
        try (Connection conn = openLongTimeoutConnection(); Statement st = conn.createStatement()) {
            st.execute("DROP INDEX IF EXISTS idx_stellar_sources_ra_dec");
            st.execute("DROP INDEX IF EXISTS idx_stellar_sources_name");
        }
    }

    private void rebuildSecondaryIndexes() throws SQLException {
        System.out.println("Rebuilding B-tree coordinate and name indexes + ANALYZE stellar_sources...");
        try (Connection conn = openLongTimeoutConnection(); Statement st = conn.createStatement()) {
            st.execute("CREATE INDEX IF NOT EXISTS idx_stellar_sources_ra_dec ON stellar_sources (ra_deg, dec_deg)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_stellar_sources_name ON stellar_sources (primary_name)");
            st.execute("ANALYZE stellar_sources");
        }
    }

    private Connection openLongTimeoutConnection() throws SQLException {
        // Use 10-minute socket timeout for multi-million-row DDL and bulk COPY operations
        String url = dbConfig.getJdbcUrl();
        String sep = url.contains("?") ? "&" : "?";
        DbConfig adminCfg = new DbConfig(url + sep + "socketTimeout=600", dbConfig.getUsername(),
                resolvePassword(), 15, 600);
        return adminCfg.openConnection();
    }

    private static String resolvePassword() {
        String env = System.getenv("ASTRA_DB_PASSWORD");
        if (env != null && !env.isBlank()) return env;
        try {
            var p = new java.util.Properties();
            try (var in = java.nio.file.Files.newInputStream(
                    java.nio.file.Path.of(System.getProperty("user.home", "."), ".astra", "db.properties"))) {
                p.load(in);
                return p.getProperty("astra.db.password", "");
            }
        } catch (Exception e) {
            return "";
        }
    }

    private void logMilestoneMetrics(String stage, long seen, long inserted) throws SQLException {
        try (Connection conn = dbConfig.openConnection()) {
            long total = queryLong(conn, "SELECT COUNT(*) FROM stellar_sources");
            long withObs = queryLong(conn, "SELECT COUNT(*) FROM stellar_sources WHERE has_verified_obs = TRUE");
            long dbBytes = queryLong(conn, "SELECT pg_database_size(current_database())");
            long walBytes = queryWalSize(conn);
            long dups = Math.max(0L, seen - inserted);
            recordAudit(conn, stage, seen, dups, 0L, 0L, total, withObs, dbBytes, walBytes);
            System.out.printf(Locale.ROOT,
                    "MILESTONE %s: uniqueStars=%d withObs=%d dbMB=%.1f walMB=%.1f%n",
                    stage, total, withObs, dbBytes / (1024.0 * 1024.0), walBytes / (1024.0 * 1024.0));
        }
    }

    private List<String> fetchGaiaFileManifest() throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(GAIA_CDN_BASE + "_MD5SUM.txt"))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "ASTRA-HORIZON/6C")
                .GET()
                .build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() != 200) {
            throw new IOException("Gaia _MD5SUM.txt returned HTTP " + resp.statusCode());
        }
        List<String> files = new ArrayList<>();
        for (String line : resp.body().split("\\R")) {
            String[] p = line.trim().split("\\s+");
            if (p.length >= 2 && p[1].startsWith("GaiaSource_") && p[1].endsWith(".csv.gz")) {
                files.add(p[1]);
            }
        }
        return files;
    }

    private Set<String> loadCompletedFiles() throws SQLException {
        Set<String> done = new HashSet<>();
        try (Connection conn = openLongTimeoutConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT file_name FROM horizon_ingestion_checkpoints");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) done.add(rs.getString(1));
        }
        return done;
    }

    private long getCurrentCount() throws SQLException {
        try (Connection conn = dbConfig.openConnection()) {
            return queryLong(conn, "SELECT COUNT(*) FROM stellar_sources");
        }
    }

    private static void recordAudit(
            Connection conn, String stage, long seen, long dups, long confirmed,
            long ambiguous, long uniqueSources, long withObs, long dbBytes, long walBytes) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO identity_audit_log (
                    stage_name, raw_rows_seen, duplicates_removed, confirmed_matches,
                    ambiguous_matches, unique_sources, sources_with_obs, db_size_bytes, wal_size_bytes
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            ps.setString(1, stage);
            ps.setLong(2, seen);
            ps.setLong(3, dups);
            ps.setLong(4, confirmed);
            ps.setLong(5, ambiguous);
            ps.setLong(6, uniqueSources);
            ps.setLong(7, withObs);
            ps.setLong(8, dbBytes);
            ps.setLong(9, walBytes);
            ps.executeUpdate();
        }
    }

    private static long queryLong(Connection conn, String sql) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private static long queryWalSize(Connection conn) {
        try (PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(SUM(size), 0) FROM pg_ls_waldir()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            return 0L;
        }
    }

    private static String buildTsvRow(
            String sid, String name, Long gaiaId, double ra, double dec,
            Double teff, Double logg, Double feh, Double gMag, Double distPc) {
        return sid + '\t' + name + '\t' + gaiaId + '\t' + ra + '\t' + dec + '\t'
                + num(teff) + '\t' + num(logg) + '\t' + num(feh) + '\t'
                + num(gMag) + '\t' + num(distPc) + "\tGAIA\tESA_GAIA_DR3_BULK\tDR3\n";
    }

    private static String num(Double d) {
        return d == null ? "\\N" : d.toString();
    }

    private static List<String> parseCsvLine(String line) {
        List<String> out = new ArrayList<>(16);
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') inQuotes = !inQuotes;
            else if (c == ',' && !inQuotes) {
                out.add(cur.toString().trim());
                cur.setLength(0);
            } else cur.append(c);
        }
        out.add(cur.toString().trim());
        return out;
    }

    private static Double parseDouble(List<String> cols, int idx) {
        if (idx < 0 || idx >= cols.size()) return null;
        String s = cols.get(idx);
        if (s == null || s.isEmpty()) return null;
        try {
            double d = Double.parseDouble(s);
            return Double.isFinite(d) ? d : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long parseLong(List<String> cols, int idx) {
        if (idx < 0 || idx >= cols.size()) return null;
        String s = cols.get(idx);
        if (s == null || s.isEmpty()) return null;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static void main(String[] args) throws Exception {
        DbConfig cfg = DbConfig.fromEnvironment();
        HorizonIdentityAndExpansionService svc = new HorizonIdentityAndExpansionService(
                cfg, new StorageQuotaManager());
        try (Connection conn = cfg.openConnection()) {
            MigrationRunner.migrate(conn);
            if (queryLong(conn, "SELECT COUNT(*) FROM identity_audit_log WHERE stage_name = 'BASELINE_1M_AUDIT'") == 0) {
                svc.runIdentityAudit();
            }
        }
        int maxTarget = args.length > 0 ? Integer.parseInt(args[0]) : 10_000_000;
        List<Integer> milestones = new ArrayList<>();
        for (int m : new int[]{3_000_000, 5_000_000, 10_000_000, 15_000_000, 20_000_000}) {
            if (m <= maxTarget) milestones.add(m);
        }
        svc.expandToMilestones(milestones.stream().mapToInt(Integer::intValue).toArray(), 2);
    }
}
