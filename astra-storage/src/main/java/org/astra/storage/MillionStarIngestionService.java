package org.astra.storage;

import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Bulk TAP/CSV ingestion service for populating ASTRA's 1,000,000-star deduplicated
 * PostgreSQL index ({@code stellar_sources}) from official astronomical archives:
 * NASA Exoplanet Archive (pscomppars, toi, keplerstellar, k2targets) and ESA/ARI Gaia DR3.
 */
public final class MillionStarIngestionService {

    private static final Logger log = LoggerFactory.getLogger(MillionStarIngestionService.class);

    private static final String EXO_TAP_URL = "https://exoplanetarchive.ipac.caltech.edu/TAP/sync";
    private static final String ARI_GAIA_TAP_URL = "https://gaia.ari.uni-heidelberg.de/tap/sync";
    public static final int TARGET_MILLION_STARS = 1_000_000;

    public record IngestionReport(
            long initialCount,
            long finalCount,
            long exoHostsInserted,
            long tessToiInserted,
            long keplerInserted,
            long k2Inserted,
            long gaiaInserted,
            long dbSizeBytes,
            long durationMillis
    ) {}

    private final DbConfig dbConfig;
    private final StorageQuotaManager quotaManager;
    private final HttpClient http;

    public MillionStarIngestionService(DbConfig dbConfig, StorageQuotaManager quotaManager) {
        this.dbConfig = Objects.requireNonNull(dbConfig, "dbConfig");
        this.quotaManager = Objects.requireNonNull(quotaManager, "quotaManager");
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public IngestionReport ingestToTarget(int targetCount) throws SQLException, IOException, InterruptedException {
        long t0 = System.currentTimeMillis();
        int goal = Math.max(1000, Math.min(1_200_000, targetCount));

        try (Connection conn = dbConfig.openConnection()) {
            MigrationRunner.migrate(conn);
            long initialCount = countStellarSources(conn);
            if (initialCount >= goal) {
                long dbBytes = queryDbSize(conn);
                return new IngestionReport(initialCount, initialCount, 0, 0, 0, 0, 0, dbBytes,
                        System.currentTimeMillis() - t0);
            }

            long exoAdded = ingestExoplanetHosts(conn);
            long toiAdded = ingestTessTois(conn);
            long keplerAdded = 0;
            long k2Added = 0;
            if (countStellarSources(conn) < 250_000) {
                keplerAdded = ingestKeplerStellar(conn, goal);
                if (countStellarSources(conn) < goal) {
                    k2Added = ingestK2Targets(conn, goal);
                }
            }
            long gaiaAdded = 0;
            if (countStellarSources(conn) < goal) {
                gaiaAdded = ingestGaiaDr3(conn, goal);
            }

            long finalCount = countStellarSources(conn);
            long dbBytes = queryDbSize(conn);
            log.info("Million-star ingestion complete: initial={}, final={}, dbBytes={} MB",
                    initialCount, finalCount, dbBytes / (1024 * 1024));
            return new IngestionReport(
                    initialCount, finalCount, exoAdded, toiAdded, keplerAdded, k2Added, gaiaAdded,
                    dbBytes, System.currentTimeMillis() - t0);
        }
    }

    private long ingestExoplanetHosts(Connection conn) throws IOException, InterruptedException, SQLException {
        String adql = "select distinct hostname,ra,dec,st_teff,st_rad,st_mass,st_logg,st_met,sy_dist,sy_tmag,sy_gaiamag,sy_pnum "
                + "from pscomppars where ra is not null and dec is not null";
        return streamTapAndCopy(conn, EXO_TAP_URL + "?query=" + enc(adql) + "&format=csv",
                cols -> {
                    String name = clean(cols, 0);
                    Double ra = parseDouble(cols, 1);
                    Double dec = parseDouble(cols, 2);
                    if (name == null || ra == null || dec == null) return null;
                    String sid = "EXO:" + name.replaceAll("\\s+", "_");
                    return new StarRow(
                            sid, name, null, null, null, null,
                            ra, dec,
                            parseDouble(cols, 3), parseDouble(cols, 4), parseDouble(cols, 5),
                            parseDouble(cols, 6), parseDouble(cols, 7),
                            parseDouble(cols, 9), parseDouble(cols, 10), parseDouble(cols, 8),
                            "EXO", parseIntOrZero(cols, 11),
                            "NASA_EXO_ARCHIVE_PSCOMPPARS", "DR-2026"
                    );
                });
    }

    private long ingestTessTois(Connection conn) throws IOException, InterruptedException, SQLException {
        String adql = "select distinct tid,ra,dec,st_teff,st_rad,st_logg,st_tmag,st_dist "
                + "from toi where tid is not null and ra is not null and dec is not null";
        return streamTapAndCopy(conn, EXO_TAP_URL + "?query=" + enc(adql) + "&format=csv",
                cols -> {
                    Long tic = parseLong(cols, 0);
                    Double ra = parseDouble(cols, 1);
                    Double dec = parseDouble(cols, 2);
                    if (tic == null || ra == null || dec == null) return null;
                    return new StarRow(
                            "TIC:" + tic, "TIC " + tic, tic, null, null, null,
                            ra, dec,
                            parseDouble(cols, 3), parseDouble(cols, 4), null,
                            parseDouble(cols, 5), null,
                            parseDouble(cols, 6), null, parseDouble(cols, 7),
                            "TESS,TOI", 0,
                            "NASA_EXO_ARCHIVE_TOI", "DR-2026"
                    );
                });
    }

    private long ingestKeplerStellar(Connection conn, int goal) throws IOException, InterruptedException, SQLException {
        long totalAdded = 0;
        long minKepid = 0;
        int batchLimit = 100_000;
        while (countStellarSources(conn) < goal) {
            checkDbBudget(conn);
            String adql = String.format(Locale.ROOT,
                    "select top %d kepid,ra,dec,teff,radius,mass,logg,feh,kepmag,dist "
                            + "from keplerstellar where kepid > %d and ra is not null and dec is not null "
                            + "order by kepid asc",
                    batchLimit, minKepid);
            BatchStats stats = streamTapAndCopyWithMaxId(conn,
                    EXO_TAP_URL + "?query=" + enc(adql) + "&format=csv",
                    cols -> {
                        Long kepid = parseLong(cols, 0);
                        Double ra = parseDouble(cols, 1);
                        Double dec = parseDouble(cols, 2);
                        if (kepid == null || ra == null || dec == null) return null;
                        return new StarRow(
                                "KIC:" + kepid, "KIC " + kepid, null, null, kepid, null,
                                ra, dec,
                                parseDouble(cols, 3), parseDouble(cols, 4), parseDouble(cols, 5),
                                parseDouble(cols, 6), parseDouble(cols, 7),
                                null, parseDouble(cols, 8), parseDouble(cols, 9),
                                "KEPLER", 0,
                                "NASA_EXO_ARCHIVE_KEPLERSTELLAR", "DR25"
                        );
                    });
            totalAdded += stats.inserted();
            if (stats.rowsSeen() == 0 || stats.maxNumericId() <= minKepid) break;
            minKepid = stats.maxNumericId();
            log.info("Keplerstellar batch up to kepid={}: +{} inserted (total={})",
                    minKepid, stats.inserted(), countStellarSources(conn));
        }
        return totalAdded;
    }

    private long ingestK2Targets(Connection conn, int goal) throws IOException, InterruptedException, SQLException {
        long totalAdded = 0;
        long minEpic = 0;
        int batchLimit = 100_000;
        while (countStellarSources(conn) < goal) {
            checkDbBudget(conn);
            String adql = String.format(Locale.ROOT,
                    "select top %d epic_number,ra,dec,k2_kepmag,k2_dist "
                            + "from k2targets where epic_number > %d and ra is not null and dec is not null "
                            + "order by epic_number asc",
                    batchLimit, minEpic);
            BatchStats stats = streamTapAndCopyWithMaxId(conn,
                    EXO_TAP_URL + "?query=" + enc(adql) + "&format=csv",
                    cols -> {
                        Long epic = parseLong(cols, 0);
                        Double ra = parseDouble(cols, 1);
                        Double dec = parseDouble(cols, 2);
                        if (epic == null || ra == null || dec == null) return null;
                        return new StarRow(
                                "EPIC:" + epic, "EPIC " + epic, null, null, null, epic,
                                ra, dec,
                                null, null, null, null, null,
                                null, parseDouble(cols, 3), parseDouble(cols, 4),
                                "K2", 0,
                                "NASA_EXO_ARCHIVE_K2TARGETS", "K2-FINAL"
                        );
                    });
            totalAdded += stats.inserted();
            if (stats.rowsSeen() == 0 || stats.maxNumericId() <= minEpic) break;
            minEpic = stats.maxNumericId();
            log.info("K2targets batch up to epic={}: +{} inserted (total={})",
                    minEpic, stats.inserted(), countStellarSources(conn));
        }
        return totalAdded;
    }

    private long ingestGaiaDr3(Connection conn, int goal) throws IOException, InterruptedException, SQLException {
        long totalAdded = 0;
        // Fetch official Gaia DR3 file manifest from ESA CDN
        HttpRequest listReq = HttpRequest.newBuilder(
                        URI.create("https://cdn.gea.esac.esa.int/Gaia/gdr3/gaia_source/_MD5SUM.txt"))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "ASTRA-Scientific-Workstation/6B")
                .GET()
                .build();
        HttpResponse<String> listResp = http.send(listReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (listResp.statusCode() != 200) {
            throw new IOException("Gaia DR3 _MD5SUM.txt returned HTTP " + listResp.statusCode());
        }
        List<String> files = new ArrayList<>();
        for (String line : listResp.body().split("\\R")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length >= 2 && parts[1].startsWith("GaiaSource_") && parts[1].endsWith(".csv.gz")) {
                files.add(parts[1]);
            }
        }

        for (String fname : files) {
            if (countStellarSources(conn) >= goal) break;
            checkDbBudget(conn);
            String url = "https://cdn.gea.esac.esa.int/Gaia/gdr3/gaia_source/" + fname;
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(180))
                    .header("User-Agent", "ASTRA-Scientific-Workstation/6B")
                    .GET()
                    .build();
            HttpResponse<java.io.InputStream> resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() != 200) {
                log.warn("Skipping Gaia file {} (HTTP {})", fname, resp.statusCode());
                continue;
            }
            long currentTotal = countStellarSources(conn);
            long remainingNeeded = Math.max(0L, goal - currentTotal);
            try (java.util.zip.GZIPInputStream gz = new java.util.zip.GZIPInputStream(resp.body(), 65536);
                 BufferedReader reader = new BufferedReader(new InputStreamReader(gz, StandardCharsets.UTF_8), 65536)) {
                String line;
                String headerLine = null;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("#") || line.isBlank()) continue;
                    headerLine = line;
                    break;
                }
                if (headerLine == null) continue;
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
                if (iSrc < 0 || iRa < 0 || iDec < 0) continue;

                Map<String, StarRow> batch = new HashMap<>(32768);
                while ((line = reader.readLine()) != null) {
                    if (line.isBlank()) continue;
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
                    batch.putIfAbsent(sid, new StarRow(
                            sid, "Gaia DR3 " + gaiaId, null, gaiaId, null, null,
                            ra, dec, teff, null, null, logg, feh,
                            null, gMag, distPc, "GAIA", 0, "ESA_GAIA_DR3_BULK", "DR3"
                    ));
                    if (batch.size() >= 25_000 || batch.size() >= remainingNeeded) {
                        long ins = flushCopyBatch(conn, batch);
                        totalAdded += ins;
                        remainingNeeded = Math.max(0L, remainingNeeded - ins);
                        batch.clear();
                        System.out.println("Gaia DR3 " + fname + ": +=" + ins + " (remaining=" + remainingNeeded + ")");
                        if (remainingNeeded <= 0) break;
                    }
                }
                if (!batch.isEmpty() && remainingNeeded > 0) {
                    long ins = flushCopyBatch(conn, batch);
                    totalAdded += ins;
                    batch.clear();
                }
            }
            log.info("Gaia DR3 bulk {} ingested: cumulative added={}, total_stars={}",
                    fname, totalAdded, countStellarSources(conn));
        }
        return totalAdded;
    }

    private void checkDbBudget(Connection conn) throws SQLException {
        long dbBytes = queryDbSize(conn);
        if (dbBytes > StorageQuotaManager.DEFAULT_DB_BUDGET_BYTES) {
            throw new IllegalStateException("PostgreSQL DB budget (3 GiB) reached: " + dbBytes + " bytes");
        }
        StorageQuotaManager.StorageSnapshot snap = quotaManager.inspect(dbBytes);
        if (!snap.withinLimits()) {
            throw new IllegalStateException("StorageQuotaManager limit reached during ingestion");
        }
    }

    private long streamTapAndCopy(Connection conn, String url, RowMapper mapper)
            throws IOException, InterruptedException, SQLException {
        return streamTapAndCopyWithMaxId(conn, url, mapper).inserted();
    }

    private BatchStats streamTapAndCopyWithMaxId(Connection conn, String url, RowMapper mapper)
            throws IOException, InterruptedException, SQLException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(120))
                .header("User-Agent", "ASTRA-Scientific-Workstation/6B")
                .GET()
                .build();
        HttpResponse<java.io.InputStream> resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() != 200) {
            throw new IOException("TAP query returned HTTP " + resp.statusCode() + " for " + url);
        }

        Map<String, StarRow> dedupBatch = new HashMap<>(16384);
        long rowsSeen = 0;
        long maxId = 0;
        long totalInserted = 0;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(resp.body(), StandardCharsets.UTF_8), 65536)) {
            String header = reader.readLine();
            if (header == null) return new BatchStats(0, 0, 0);

            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                rowsSeen++;
                List<String> cols = parseCsvLine(line);
                if (cols.isEmpty()) continue;
                Long maybeId = parseLong(cols, 0);
                if (maybeId != null && maybeId > maxId) maxId = maybeId;

                StarRow row = mapper.map(cols);
                if (row != null) {
                    dedupBatch.putIfAbsent(row.sourceId(), row);
                }
                if (dedupBatch.size() >= 25_000) {
                    totalInserted += flushCopyBatch(conn, dedupBatch);
                    dedupBatch.clear();
                }
            }
        }
        if (!dedupBatch.isEmpty()) {
            totalInserted += flushCopyBatch(conn, dedupBatch);
            dedupBatch.clear();
        }
        return new BatchStats(rowsSeen, totalInserted, maxId);
    }

    private long flushCopyBatch(Connection conn, Map<String, StarRow> batch) throws SQLException, IOException {
        boolean prevAuto = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            try (Statement st = conn.createStatement()) {
                st.execute("""
                        CREATE TEMP TABLE IF NOT EXISTS tmp_stellar_ingest (
                            source_id VARCHAR(64),
                            primary_name VARCHAR(128),
                            tic_id BIGINT,
                            gaia_dr3_id BIGINT,
                            kic_id BIGINT,
                            epic_id BIGINT,
                            ra_deg DOUBLE PRECISION,
                            dec_deg DOUBLE PRECISION,
                            teff_k DOUBLE PRECISION,
                            radius_solar DOUBLE PRECISION,
                            mass_solar DOUBLE PRECISION,
                            logg DOUBLE PRECISION,
                            metallicity_feh DOUBLE PRECISION,
                            mag_t DOUBLE PRECISION,
                            mag_g DOUBLE PRECISION,
                            distance_pc DOUBLE PRECISION,
                            mission_flags VARCHAR(32),
                            confirmed_planet_count INTEGER,
                            provenance VARCHAR(64),
                            dataset_version VARCHAR(32)
                        ) ON COMMIT DELETE ROWS
                        """);
            }

            StringBuilder sb = new StringBuilder(batch.size() * 140);
            for (StarRow r : batch.values()) {
                appendTsv(sb, r);
            }

            CopyManager copyManager = conn.unwrap(PGConnection.class).getCopyAPI();
            copyManager.copyIn("COPY tmp_stellar_ingest FROM STDIN WITH (FORMAT text, NULL '\\N')",
                    new StringReader(sb.toString()));

            int inserted;
            try (Statement st = conn.createStatement()) {
                inserted = st.executeUpdate("""
                        INSERT INTO stellar_sources (
                            source_id, primary_name, tic_id, gaia_dr3_id, kic_id, epic_id,
                            ra_deg, dec_deg, teff_k, radius_solar, mass_solar, logg, metallicity_feh,
                            mag_t, mag_g, distance_pc, mission_flags, confirmed_planet_count,
                            provenance, dataset_version
                        )
                        SELECT
                            source_id, primary_name, tic_id, gaia_dr3_id, kic_id, epic_id,
                            ra_deg, dec_deg, teff_k, radius_solar, mass_solar, logg, metallicity_feh,
                            mag_t, mag_g, distance_pc, mission_flags, confirmed_planet_count,
                            provenance, dataset_version
                        FROM tmp_stellar_ingest
                        ON CONFLICT (source_id) DO NOTHING
                        """);
            }
            conn.commit();
            return inserted;
        } catch (SQLException | IOException ex) {
            conn.rollback();
            throw ex;
        } finally {
            conn.setAutoCommit(prevAuto);
        }
    }

    public static long countStellarSources(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM stellar_sources");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    public static long queryDbSize(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT pg_database_size(current_database())");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private static void appendTsv(StringBuilder sb, StarRow r) {
        sb.append(tsv(r.sourceId())).append('\t')
                .append(tsv(r.primaryName())).append('\t')
                .append(tsvNum(r.ticId())).append('\t')
                .append(tsvNum(r.gaiaDr3Id())).append('\t')
                .append(tsvNum(r.kicId())).append('\t')
                .append(tsvNum(r.epicId())).append('\t')
                .append(r.raDeg()).append('\t')
                .append(r.decDeg()).append('\t')
                .append(tsvNum(r.teffK())).append('\t')
                .append(tsvNum(r.radiusSolar())).append('\t')
                .append(tsvNum(r.massSolar())).append('\t')
                .append(tsvNum(r.logg())).append('\t')
                .append(tsvNum(r.metallicityFeh())).append('\t')
                .append(tsvNum(r.magT())).append('\t')
                .append(tsvNum(r.magG())).append('\t')
                .append(tsvNum(r.distancePc())).append('\t')
                .append(tsv(r.missionFlags())).append('\t')
                .append(r.confirmedPlanetCount()).append('\t')
                .append(tsv(r.provenance())).append('\t')
                .append(tsv(r.datasetVersion())).append('\n');
    }

    private static String tsv(String s) {
        if (s == null || s.isEmpty()) return "\\N";
        return s.replace("\\", "\\\\").replace("\t", " ").replace("\n", " ").replace("\r", "");
    }

    private static String tsvNum(Number n) {
        return n == null ? "\\N" : n.toString();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static List<String> parseCsvLine(String line) {
        List<String> out = new ArrayList<>(16);
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (c == ',' && !inQuotes) {
                out.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString().trim());
        return out;
    }

    private static String clean(List<String> cols, int idx) {
        if (idx >= cols.size()) return null;
        String v = cols.get(idx);
        return (v == null || v.isEmpty()) ? null : v;
    }

    private static Double parseDouble(List<String> cols, int idx) {
        String v = clean(cols, idx);
        if (v == null) return null;
        try {
            double d = Double.parseDouble(v);
            return Double.isFinite(d) ? d : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long parseLong(List<String> cols, int idx) {
        String v = clean(cols, idx);
        if (v == null) return null;
        try {
            return Long.parseLong(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int parseIntOrZero(List<String> cols, int idx) {
        Long l = parseLong(cols, idx);
        return l == null ? 0 : (int) Math.max(0, Math.min(100, l));
    }

    @FunctionalInterface
    private interface RowMapper {
        StarRow map(List<String> cols);
    }

    private record BatchStats(long rowsSeen, long inserted, long maxNumericId) {}

    private record StarRow(
            String sourceId,
            String primaryName,
            Long ticId,
            Long gaiaDr3Id,
            Long kicId,
            Long epicId,
            double raDeg,
            double decDeg,
            Double teffK,
            Double radiusSolar,
            Double massSolar,
            Double logg,
            Double metallicityFeh,
            Double magT,
            Double magG,
            Double distancePc,
            String missionFlags,
            int confirmedPlanetCount,
            String provenance,
            String datasetVersion
    ) {}

    public static void main(String[] args) throws Exception {
        int target = args.length > 0 ? Integer.parseInt(args[0]) : TARGET_MILLION_STARS;
        MillionStarIngestionService svc = new MillionStarIngestionService(
                DbConfig.fromEnvironment(), new StorageQuotaManager());
        IngestionReport r = svc.ingestToTarget(target);
        System.out.printf(Locale.ROOT,
                "INGESTION REPORT: initial=%d final=%d exo=%d toi=%d kepler=%d k2=%d gaia=%d dbSizeMB=%.2f durationMs=%d%n",
                r.initialCount(), r.finalCount(), r.exoHostsInserted(), r.tessToiInserted(),
                r.keplerInserted(), r.k2Inserted(), r.gaiaInserted(),
                r.dbSizeBytes() / (1024.0 * 1024.0), r.durationMillis());
    }
}
