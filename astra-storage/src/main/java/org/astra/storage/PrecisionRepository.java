package org.astra.storage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Phase 6B paginated, parameterized PostgreSQL repository for the 1,000,000-star
 * stellar_sources index, remote observations, checkpointed benchmark runs,
 * ML vetting models, and FITS-free chart snapshots.
 */
public final class PrecisionRepository {

    public record StellarSourceSummary(
            String sourceId,
            String primaryName,
            double raDeg,
            double decDeg,
            Double teffK,
            Double radiusSolar,
            Double magG,
            Double magT,
            String missionFlags,
            int confirmedPlanetCount,
            String provenance
    ) {}

    public record BenchmarkRunRecord(
            String runId,
            String mode,
            String cohortType,
            int targetCount,
            int completedCount,
            Double recall,
            Double precisionVal,
            Double prAuc,
            Double brierScore,
            Double medianPeriodErrPct,
            Double medianDepthErrPpm,
            long runtimeMs,
            double peakRamMb,
            String status
    ) {}

    public record MlModelRecord(
            String modelId,
            String algorithm,
            String featureNames,
            int trainSize,
            int heldoutSize,
            double heldoutPrAuc,
            double heldoutF1,
            double heldoutBrier,
            boolean enabledByDefault,
            String modelJson
    ) {}

    public record DatasetOverview(
            long totalStellarSources,
            long confirmedHostCount,
            long verifiedObservationCount,
            long analyzedObservations,
            long retainedObservations,
            long dbSizeBytes,
            Map<String, Long> countsByProvenance
    ) {}

    private final DbConfig dbConfig;

    public PrecisionRepository(DbConfig dbConfig) {
        this.dbConfig = Objects.requireNonNull(dbConfig, "dbConfig");
    }

    public DatasetOverview fetchOverview() throws SQLException {
        try (Connection conn = dbConfig.openConnection()) {
            long total = queryLong(conn, "SELECT COUNT(*) FROM stellar_sources");
            long hosts = queryLong(conn, "SELECT COUNT(*) FROM stellar_sources WHERE confirmed_planet_count > 0 OR mission_flags LIKE '%EXO%'");
            long verifiedObs = queryLong(conn, "SELECT COUNT(*) FROM stellar_sources WHERE has_verified_obs = TRUE");
            long analyzed = queryLong(conn, "SELECT COUNT(*) FROM remote_observations WHERE analyzed = TRUE");
            long retained = queryLong(conn, "SELECT COUNT(*) FROM remote_observations WHERE evicted = FALSE AND local_cache_path IS NOT NULL");
            long dbBytes = queryLong(conn, "SELECT pg_database_size(current_database())");

            Map<String, Long> byProv = new LinkedHashMap<>();
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT provenance, COUNT(*) FROM stellar_sources GROUP BY provenance ORDER BY COUNT(*) DESC");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    byProv.put(rs.getString(1), rs.getLong(2));
                }
            }
            return new DatasetOverview(total, hosts, verifiedObs, analyzed, retained, dbBytes, byProv);
        }
    }

    /**
     * Bounded, paginated query on stellar_sources (never loads 1M rows into memory).
     */
    public List<StellarSourceSummary> searchStellarSources(String query, int limit, int offset) throws SQLException {
        int safeLimit = Math.max(1, Math.min(200, limit));
        int safeOffset = Math.max(0, offset);
        String q = (query == null) ? "" : query.trim();

        String sql = q.isEmpty()
                ? """
                  SELECT source_id, primary_name, ra_deg, dec_deg, teff_k, radius_solar,
                         mag_g, mag_t, mission_flags, confirmed_planet_count, provenance
                  FROM stellar_sources
                  ORDER BY confirmed_planet_count DESC, source_id ASC
                  LIMIT ? OFFSET ?
                  """
                : """
                  SELECT source_id, primary_name, ra_deg, dec_deg, teff_k, radius_solar,
                         mag_g, mag_t, mission_flags, confirmed_planet_count, provenance
                  FROM stellar_sources
                  WHERE primary_name ILIKE ? OR source_id ILIKE ?
                  ORDER BY confirmed_planet_count DESC, source_id ASC
                  LIMIT ? OFFSET ?
                  """;

        List<StellarSourceSummary> out = new ArrayList<>();
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(DbConfig.DEFAULT_QUERY_TIMEOUT_SEC);
            if (q.isEmpty()) {
                ps.setInt(1, safeLimit);
                ps.setInt(2, safeOffset);
            } else {
                String pattern = "%" + q + "%";
                ps.setString(1, pattern);
                ps.setString(2, pattern);
                ps.setInt(3, safeLimit);
                ps.setInt(4, safeOffset);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new StellarSourceSummary(
                            rs.getString(1),
                            rs.getString(2),
                            rs.getDouble(3),
                            rs.getDouble(4),
                            (Double) rs.getObject(5),
                            (Double) rs.getObject(6),
                            (Double) rs.getObject(7),
                            (Double) rs.getObject(8),
                            rs.getString(9),
                            rs.getInt(10),
                            rs.getString(11)
                    ));
                }
            }
        }
        return out;
    }

    /**
     * Bounded, paginated cone search on stellar_sources using B-tree (ra_deg, dec_deg) index.
     */
    public List<StellarSourceSummary> searchStellarSourcesByCone(
            double raDeg, double decDeg, double radiusDeg, int limit, int offset) throws SQLException {
        int safeLimit = Math.max(1, Math.min(200, limit));
        int safeOffset = Math.max(0, offset);
        double safeRad = Math.max(0.01, Math.min(5.0, radiusDeg));
        double cosDec = Math.max(0.1, Math.cos(Math.toRadians(decDeg)));
        double dRa = safeRad / cosDec;
        String sql = """
                SELECT source_id, primary_name, ra_deg, dec_deg, teff_k, radius_solar,
                       mag_g, mag_t, mission_flags, confirmed_planet_count, provenance
                FROM stellar_sources
                WHERE ra_deg BETWEEN ? AND ?
                  AND dec_deg BETWEEN ? AND ?
                ORDER BY confirmed_planet_count DESC, source_id ASC
                LIMIT ? OFFSET ?
                """;
        List<StellarSourceSummary> out = new ArrayList<>();
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(DbConfig.DEFAULT_QUERY_TIMEOUT_SEC);
            ps.setDouble(1, raDeg - dRa);
            ps.setDouble(2, raDeg + dRa);
            ps.setDouble(3, decDeg - safeRad);
            ps.setDouble(4, decDeg + safeRad);
            ps.setInt(5, safeLimit);
            ps.setInt(6, safeOffset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new StellarSourceSummary(
                            rs.getString(1), rs.getString(2), rs.getDouble(3), rs.getDouble(4),
                            (Double) rs.getObject(5), (Double) rs.getObject(6),
                            (Double) rs.getObject(7), (Double) rs.getObject(8),
                            rs.getString(9), rs.getInt(10), rs.getString(11)
                    ));
                }
            }
        }
        return out;
    }

    public void saveSessionSnapshot(String sessionId, String snapshotJson) throws SQLException {
        if (sessionId == null || sessionId.isBlank() || snapshotJson == null) return;
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE analysis_sessions SET snapshot_json = ? WHERE session_id = ?")) {
            ps.setQueryTimeout(DbConfig.DEFAULT_QUERY_TIMEOUT_SEC);
            ps.setString(1, snapshotJson);
            ps.setString(2, sessionId);
            ps.executeUpdate();
        }
    }

    public String loadSessionSnapshot(String sessionId) throws SQLException {
        if (sessionId == null || sessionId.isBlank()) return null;
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT snapshot_json FROM analysis_sessions WHERE session_id = ?")) {
            ps.setQueryTimeout(DbConfig.DEFAULT_QUERY_TIMEOUT_SEC);
            ps.setString(1, sessionId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    public void upsertBenchmarkRun(BenchmarkRunRecord r) throws SQLException {
        String sql = """
                INSERT INTO benchmark_runs (
                    run_id, mode, cohort_type, target_count, completed_count,
                    recall, precision_val, pr_auc, brier_score,
                    median_period_err_pct, median_depth_err_ppm,
                    runtime_ms, peak_ram_mb, status, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW())
                ON CONFLICT (run_id) DO UPDATE SET
                    completed_count = EXCLUDED.completed_count,
                    recall = EXCLUDED.recall,
                    precision_val = EXCLUDED.precision_val,
                    pr_auc = EXCLUDED.pr_auc,
                    brier_score = EXCLUDED.brier_score,
                    median_period_err_pct = EXCLUDED.median_period_err_pct,
                    median_depth_err_ppm = EXCLUDED.median_depth_err_ppm,
                    runtime_ms = EXCLUDED.runtime_ms,
                    peak_ram_mb = EXCLUDED.peak_ram_mb,
                    status = EXCLUDED.status,
                    updated_at = NOW()
                """;
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(DbConfig.DEFAULT_QUERY_TIMEOUT_SEC);
            ps.setString(1, r.runId());
            ps.setString(2, r.mode());
            ps.setString(3, r.cohortType());
            ps.setInt(4, r.targetCount());
            ps.setInt(5, r.completedCount());
            ps.setObject(6, r.recall());
            ps.setObject(7, r.precisionVal());
            ps.setObject(8, r.prAuc());
            ps.setObject(9, r.brierScore());
            ps.setObject(10, r.medianPeriodErrPct());
            ps.setObject(11, r.medianDepthErrPpm());
            ps.setLong(12, r.runtimeMs());
            ps.setDouble(13, r.peakRamMb());
            ps.setString(14, r.status());
            ps.executeUpdate();
        }
    }

    public List<BenchmarkRunRecord> listRecentBenchmarkRuns(int limit) throws SQLException {
        int safeLimit = Math.max(1, Math.min(50, limit));
        String sql = """
                SELECT run_id, mode, cohort_type, target_count, completed_count,
                       recall, precision_val, pr_auc, brier_score,
                       median_period_err_pct, median_depth_err_ppm,
                       runtime_ms, peak_ram_mb, status
                FROM benchmark_runs
                ORDER BY updated_at DESC
                LIMIT ?
                """;
        List<BenchmarkRunRecord> out = new ArrayList<>();
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(DbConfig.DEFAULT_QUERY_TIMEOUT_SEC);
            ps.setInt(1, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new BenchmarkRunRecord(
                            rs.getString(1),
                            rs.getString(2),
                            rs.getString(3),
                            rs.getInt(4),
                            rs.getInt(5),
                            (Double) rs.getObject(6),
                            (Double) rs.getObject(7),
                            (Double) rs.getObject(8),
                            (Double) rs.getObject(9),
                            (Double) rs.getObject(10),
                            (Double) rs.getObject(11),
                            rs.getLong(12),
                            rs.getDouble(13),
                            rs.getString(14)
                    ));
                }
            }
        }
        return out;
    }

    public void saveMlModel(MlModelRecord m) throws SQLException {
        String sql = """
                INSERT INTO ml_vetting_models (
                    model_id, algorithm, feature_names, train_size, heldout_size,
                    heldout_pr_auc, heldout_f1, heldout_brier, enabled_by_default, model_json
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (model_id) DO UPDATE SET
                    heldout_pr_auc = EXCLUDED.heldout_pr_auc,
                    heldout_f1 = EXCLUDED.heldout_f1,
                    heldout_brier = EXCLUDED.heldout_brier,
                    enabled_by_default = EXCLUDED.enabled_by_default,
                    model_json = EXCLUDED.model_json
                """;
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(DbConfig.DEFAULT_QUERY_TIMEOUT_SEC);
            ps.setString(1, m.modelId());
            ps.setString(2, m.algorithm());
            ps.setString(3, m.featureNames());
            ps.setInt(4, m.trainSize());
            ps.setInt(5, m.heldoutSize());
            ps.setDouble(6, m.heldoutPrAuc());
            ps.setDouble(7, m.heldoutF1());
            ps.setDouble(8, m.heldoutBrier());
            ps.setBoolean(9, m.enabledByDefault());
            ps.setString(10, m.modelJson());
            ps.executeUpdate();
        }
    }

    public MlModelRecord loadLatestMlModel() throws SQLException {
        String sql = """
                SELECT model_id, algorithm, feature_names, train_size, heldout_size,
                       heldout_pr_auc, heldout_f1, heldout_brier, enabled_by_default, model_json
                FROM ml_vetting_models
                ORDER BY created_at DESC
                LIMIT 1
                """;
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) return null;
            return new MlModelRecord(
                    rs.getString(1),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getInt(4),
                    rs.getInt(5),
                    rs.getDouble(6),
                    rs.getDouble(7),
                    rs.getDouble(8),
                    rs.getBoolean(9),
                    rs.getString(10)
            );
        }
    }

    private static long queryLong(Connection conn, String sql) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }
}
