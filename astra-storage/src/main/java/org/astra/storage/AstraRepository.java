package org.astra.storage;

import org.astra.core.skyvision.CatalogExoplanet;
import org.astra.core.survey.SurveyCandidateResult;
import org.astra.core.survey.SurveyConfig;
import org.astra.core.survey.SurveyExecutionSummary;
import org.astra.core.survey.SurveyTargetOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.util.*;

/**
 * Transactional, SQL-injection-safe PostgreSQL repository for ASTRA scientific persistence.
 * Uses PreparedStatement parameterized queries, bounded result limits, query timeouts,
 * NULL representation for missing scientific values, and managed file cache references.
 */
public class AstraRepository {

    private static final Logger log = LoggerFactory.getLogger(AstraRepository.class);

    private final DbConfig dbConfig;
    private final ManagedFileCacheService fileCache;

    public AstraRepository() {
        this(DbConfig.fromEnvironment(), new ManagedFileCacheService());
    }

    public AstraRepository(DbConfig dbConfig, ManagedFileCacheService fileCache) {
        this.dbConfig = Objects.requireNonNull(dbConfig, "dbConfig");
        this.fileCache = Objects.requireNonNull(fileCache, "fileCache");
    }

    public DbConfig getDbConfig() {
        return dbConfig;
    }

    public ManagedFileCacheService getFileCache() {
        return fileCache;
    }

    public PersistenceModels.DatabaseStatus checkHealthAndMigrate() {
        if (!dbConfig.isConfigured()) {
            return new PersistenceModels.DatabaseStatus(
                    false, false, 0,
                    "PostgreSQL not configured (set ASTRA_DB_URL / ASTRA_DB_USER / ASTRA_DB_PASSWORD or ~/.astra/db.properties)",
                    Instant.now());
        }
        try (Connection conn = dbConfig.openConnection()) {
            int version = MigrationRunner.migrate(conn);
            return new PersistenceModels.DatabaseStatus(
                    true, true, version,
                    "Connected to PostgreSQL (schema v" + version + ")",
                    Instant.now());
        } catch (Exception ex) {
            log.warn("PostgreSQL unavailable: {}", ex.getMessage());
            return new PersistenceModels.DatabaseStatus(
                    true, false, 0,
                    "PostgreSQL unavailable: " + ex.getMessage(),
                    Instant.now());
        }
    }

    public String saveAnalysisSession(PersistenceModels.SavedAnalysisSession session, Path sourceFileOptional)
            throws SQLException, IOException {
        Objects.requireNonNull(session, "session");
        String sessionId = (session.sessionId() == null || session.sessionId().isBlank())
                ? UUID.randomUUID().toString() : session.sessionId();

        ManagedFileCacheService.CachedFileEntry cached = null;
        if (sourceFileOptional != null && Files.isRegularFile(sourceFileOptional)) {
            cached = fileCache.registerOrStageFile(sourceFileOptional, "application/fits");
        }

        try (Connection conn = dbConfig.openConnection()) {
            conn.setAutoCommit(false);
            try {
                String fileId = cached != null ? upsertManagedFile(conn, cached) : null;

                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO analysis_sessions (
                            session_id, session_name, target_name, mission, file_id, source_file_name,
                            epoch_count, baseline_days, preprocessing_config_json, bls_config_json,
                            workflow_stage, status, provenance_notes, scientific_limitations, snapshot_json,
                            created_at, updated_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())
                        ON CONFLICT (session_id) DO UPDATE SET
                            session_name = EXCLUDED.session_name,
                            workflow_stage = EXCLUDED.workflow_stage,
                            status = EXCLUDED.status,
                            snapshot_json = EXCLUDED.snapshot_json,
                            updated_at = NOW()
                        """)) {
                    ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
                    ps.setString(1, sessionId);
                    ps.setString(2, session.sessionName());
                    ps.setString(3, session.targetName());
                    ps.setString(4, session.mission());
                    ps.setString(5, fileId);
                    ps.setString(6, session.sourceFileName());
                    ps.setObject(7, session.epochCount() > 0 ? session.epochCount() : null, Types.INTEGER);
                    setNullableDouble(ps, 8, session.baselineDays());
                    ps.setString(9, session.preprocessingConfigJson() != null ? session.preprocessingConfigJson() : "{}");
                    ps.setString(10, session.blsConfigJson() != null ? session.blsConfigJson() : "{}");
                    ps.setString(11, session.workflowStage() != null ? session.workflowStage() : "COMPLETED");
                    ps.setString(12, session.status() != null ? session.status() : "COMPLETED");
                    ps.setString(13, session.provenanceNotes());
                    ps.setString(14, session.scientificLimitations());
                    ps.setString(15, session.snapshotJson() != null ? session.snapshotJson() : "{}");
                    ps.executeUpdate();
                }

                try (PreparedStatement del = conn.prepareStatement("DELETE FROM transit_candidates WHERE session_id = ?")) {
                    del.setQueryTimeout(dbConfig.getQueryTimeoutSec());
                    del.setString(1, sessionId);
                    del.executeUpdate();
                }

                if (session.candidates() != null && !session.candidates().isEmpty()) {
                    try (PreparedStatement cps = conn.prepareStatement("""
                            INSERT INTO transit_candidates (
                                candidate_id, session_id, rank_index, period_days, t0_bjd, duration_hours,
                                depth_ppm, depth_err_ppm, sde, snr, physical_rp_over_rs, physical_b,
                                physical_a_over_rs, physical_chi2_red, planet_radius_earth,
                                semi_major_axis_au, equilibrium_temp_k, vetting_category,
                                odd_even_sigma, secondary_snr, vetting_summary
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            """)) {
                        cps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
                        for (PersistenceModels.SavedCandidateRecord c : session.candidates()) {
                            String cid = (c.candidateId() == null || c.candidateId().isBlank())
                                    ? UUID.randomUUID().toString() : c.candidateId();
                            cps.setString(1, cid);
                            cps.setString(2, sessionId);
                            cps.setInt(3, c.rankIndex());
                            cps.setDouble(4, c.periodDays());
                            setNullableDouble(cps, 5, c.t0Bjd());
                            setNullableDouble(cps, 6, c.durationHours());
                            setNullableDouble(cps, 7, c.depthPpm());
                            setNullableDouble(cps, 8, c.depthErrPpm());
                            setNullableDouble(cps, 9, c.sde());
                            setNullableDouble(cps, 10, c.snr());
                            setNullableDouble(cps, 11, c.physicalRpOverRs());
                            setNullableDouble(cps, 12, c.physicalB());
                            setNullableDouble(cps, 13, c.physicalAOverRs());
                            setNullableDouble(cps, 14, c.physicalChi2Red());
                            setNullableDouble(cps, 15, c.planetRadiusEarth());
                            setNullableDouble(cps, 16, c.semiMajorAxisAu());
                            setNullableDouble(cps, 17, c.equilibriumTempK());
                            cps.setString(18, c.vettingCategory());
                            setNullableDouble(cps, 19, c.oddEvenSigma());
                            setNullableDouble(cps, 20, c.secondarySnr());
                            cps.setString(21, c.vettingSummary());
                            cps.addBatch();
                        }
                        cps.executeBatch();
                    }
                }

                conn.commit();
                return sessionId;
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            }
        }
    }

    public List<PersistenceModels.SavedAnalysisSession> listAnalysisSessions(
            String searchQuery, String missionFilter, int limit) throws SQLException {
        int safeLimit = clampLimit(limit);
        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        String mission = missionFilter == null ? "ALL" : missionFilter.trim().toUpperCase(Locale.ROOT);

        String sql = """
                SELECT s.session_id, s.session_name, s.target_name, s.mission, s.source_file_name,
                       m.cache_path, m.sha256_hex, COALESCE(m.size_bytes, 0) AS size_bytes,
                       COALESCE(s.epoch_count, 0) AS epoch_count, s.baseline_days,
                       s.preprocessing_config_json, s.bls_config_json, s.workflow_stage, s.status,
                       s.provenance_notes, s.scientific_limitations, s.snapshot_json,
                       s.created_at, s.updated_at
                FROM analysis_sessions s
                LEFT JOIN managed_file_cache m ON s.file_id = m.file_id
                WHERE (? = '' OR LOWER(s.session_name) LIKE ? OR LOWER(s.target_name) LIKE ?)
                  AND (? = 'ALL' OR UPPER(COALESCE(s.mission, '')) = ?)
                ORDER BY s.updated_at DESC
                LIMIT ?
                """;
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            String like = "%" + q + "%";
            ps.setString(1, q);
            ps.setString(2, like);
            ps.setString(3, like);
            ps.setString(4, mission);
            ps.setString(5, mission);
            ps.setInt(6, safeLimit);

            List<PersistenceModels.SavedAnalysisSession> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String sid = rs.getString("session_id");
                    List<PersistenceModels.SavedCandidateRecord> cands = loadCandidatesForSession(conn, sid);
                    out.add(mapSessionRow(rs, cands));
                }
            }
            return out;
        }
    }

    public Optional<PersistenceModels.SavedAnalysisSession> loadAnalysisSession(String sessionId) throws SQLException {
        String sql = """
                SELECT s.session_id, s.session_name, s.target_name, s.mission, s.source_file_name,
                       m.cache_path, m.sha256_hex, COALESCE(m.size_bytes, 0) AS size_bytes,
                       COALESCE(s.epoch_count, 0) AS epoch_count, s.baseline_days,
                       s.preprocessing_config_json, s.bls_config_json, s.workflow_stage, s.status,
                       s.provenance_notes, s.scientific_limitations, s.snapshot_json,
                       s.created_at, s.updated_at
                FROM analysis_sessions s
                LEFT JOIN managed_file_cache m ON s.file_id = m.file_id
                WHERE s.session_id = ?
                """;
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            ps.setString(1, sessionId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                List<PersistenceModels.SavedCandidateRecord> cands = loadCandidatesForSession(conn, sessionId);
                return Optional.of(mapSessionRow(rs, cands));
            }
        }
    }

    public void renameAnalysisSession(String sessionId, String newName) throws SQLException {
        if (newName == null || newName.isBlank()) {
            throw new IllegalArgumentException("Session name must not be blank");
        }
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE analysis_sessions SET session_name = ?, updated_at = NOW() WHERE session_id = ?")) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            ps.setString(1, newName.trim());
            ps.setString(2, sessionId);
            ps.executeUpdate();
        }
    }

    public void deleteAnalysisSession(String sessionId) throws SQLException {
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM analysis_sessions WHERE session_id = ?")) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            ps.setString(1, sessionId);
            ps.executeUpdate();
        }
    }

    public List<PersistenceModels.CandidateLibraryEntry> listCandidateLibrary(
            String searchQuery, String vettingFilter, int limit) throws SQLException {
        int safeLimit = clampLimit(limit);
        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        String vet = vettingFilter == null ? "ALL" : vettingFilter.trim().toUpperCase(Locale.ROOT);

        String sql = """
                SELECT c.candidate_id, c.session_id, s.session_name, s.target_name, s.mission,
                       c.period_days, c.depth_ppm, c.sde, c.planet_radius_earth, c.vetting_category, s.created_at
                FROM transit_candidates c
                JOIN analysis_sessions s ON c.session_id = s.session_id
                WHERE (? = '' OR LOWER(s.target_name) LIKE ? OR LOWER(s.session_name) LIKE ?)
                  AND (? = 'ALL' OR UPPER(COALESCE(c.vetting_category, '')) LIKE ?)
                ORDER BY COALESCE(c.sde, 0) DESC, s.created_at DESC
                LIMIT ?
                """;
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            String like = "%" + q + "%";
            ps.setString(1, q);
            ps.setString(2, like);
            ps.setString(3, like);
            ps.setString(4, vet);
            ps.setString(5, "%" + vet + "%");
            ps.setInt(6, safeLimit);

            List<PersistenceModels.CandidateLibraryEntry> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new PersistenceModels.CandidateLibraryEntry(
                            rs.getString("candidate_id"),
                            rs.getString("session_id"),
                            rs.getString("session_name"),
                            rs.getString("target_name"),
                            rs.getString("mission"),
                            rs.getDouble("period_days"),
                            getNullableDouble(rs, "depth_ppm"),
                            getNullableDouble(rs, "sde"),
                            getNullableDouble(rs, "planet_radius_earth"),
                            rs.getString("vetting_category"),
                            toInstant(rs.getTimestamp("created_at"))));
                }
            }
            return out;
        }
    }

    public String saveSkyVisionField(PersistenceModels.SavedSkyField field, Path imageFileOptional)
            throws SQLException, IOException {
        Objects.requireNonNull(field, "field");
        String imageId = (field.imageId() == null || field.imageId().isBlank())
                ? UUID.randomUUID().toString() : field.imageId();

        ManagedFileCacheService.CachedFileEntry cached = null;
        if (imageFileOptional != null && Files.isRegularFile(imageFileOptional)) {
            cached = fileCache.registerOrStageFile(imageFileOptional, "image/fits");
        }

        try (Connection conn = dbConfig.openConnection()) {
            conn.setAutoCommit(false);
            try {
                String fileId = cached != null ? upsertManagedFile(conn, cached) : null;
                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO sky_vision_images (
                            image_id, image_name, file_id, width_px, height_px,
                            center_ra_deg, center_dec_deg, radius_deg, pixel_scale_arcsec,
                            wcs_source, wcs_json, catalog_retrieved_at, notes, created_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW())
                        ON CONFLICT (image_id) DO UPDATE SET
                            center_ra_deg = EXCLUDED.center_ra_deg,
                            center_dec_deg = EXCLUDED.center_dec_deg,
                            wcs_source = EXCLUDED.wcs_source,
                            wcs_json = EXCLUDED.wcs_json,
                            catalog_retrieved_at = EXCLUDED.catalog_retrieved_at,
                            notes = EXCLUDED.notes
                        """)) {
                    ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
                    ps.setString(1, imageId);
                    ps.setString(2, field.imageName());
                    ps.setString(3, fileId);
                    ps.setInt(4, Math.max(1, field.widthPx()));
                    ps.setInt(5, Math.max(1, field.heightPx()));
                    setNullableDouble(ps, 6, field.centerRaDeg());
                    setNullableDouble(ps, 7, field.centerDecDeg());
                    setNullableDouble(ps, 8, field.radiusDeg());
                    setNullableDouble(ps, 9, field.pixelScaleArcsec());
                    ps.setString(10, field.wcsSource() != null ? field.wcsSource() : "FITS_HEADER");
                    ps.setString(11, field.wcsJson());
                    ps.setTimestamp(12, field.catalogRetrievedAt() != null ? Timestamp.from(field.catalogRetrievedAt()) : null);
                    ps.setString(13, field.notes());
                    ps.executeUpdate();
                }

                try (PreparedStatement del = conn.prepareStatement("DELETE FROM sky_vision_matches WHERE image_id = ?")) {
                    del.setQueryTimeout(dbConfig.getQueryTimeoutSec());
                    del.setString(1, imageId);
                    del.executeUpdate();
                }

                if (field.matches() != null && !field.matches().isEmpty()) {
                    try (PreparedStatement mps = conn.prepareStatement("""
                            INSERT INTO sky_vision_matches (
                                match_id, image_id, host_name, ra_deg, dec_deg,
                                pixel_x, pixel_y, planet_count, planets_summary, reference_label
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            """)) {
                        mps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
                        for (PersistenceModels.SavedSkyMatch m : field.matches()) {
                            String mid = (m.matchId() == null || m.matchId().isBlank())
                                    ? UUID.randomUUID().toString() : m.matchId();
                            mps.setString(1, mid);
                            mps.setString(2, imageId);
                            mps.setString(3, m.hostName());
                            mps.setDouble(4, m.raDeg());
                            mps.setDouble(5, m.decDeg());
                            setNullableDouble(mps, 6, m.pixelX());
                            setNullableDouble(mps, 7, m.pixelY());
                            mps.setInt(8, m.planetCount());
                            mps.setString(9, m.planetsSummary());
                            mps.setString(10, m.referenceLabel());
                            mps.addBatch();
                        }
                        mps.executeBatch();
                    }
                }
                conn.commit();
                return imageId;
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            }
        }
    }

    public List<PersistenceModels.SavedSkyField> listSkyVisionFields(String searchQuery, int limit) throws SQLException {
        int safeLimit = clampLimit(limit);
        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        String sql = """
                SELECT i.image_id, i.image_name, m.cache_path, m.sha256_hex, COALESCE(m.size_bytes, 0) AS size_bytes,
                       i.width_px, i.height_px, i.center_ra_deg, i.center_dec_deg, i.radius_deg,
                       i.pixel_scale_arcsec, i.wcs_source, i.wcs_json, i.catalog_retrieved_at, i.notes, i.created_at
                FROM sky_vision_images i
                LEFT JOIN managed_file_cache m ON i.file_id = m.file_id
                WHERE (? = '' OR LOWER(i.image_name) LIKE ? OR LOWER(COALESCE(i.notes, '')) LIKE ?)
                ORDER BY i.created_at DESC
                LIMIT ?
                """;
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            String like = "%" + q + "%";
            ps.setString(1, q);
            ps.setString(2, like);
            ps.setString(3, like);
            ps.setInt(4, safeLimit);

            List<PersistenceModels.SavedSkyField> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String imgId = rs.getString("image_id");
                    out.add(mapSkyFieldRow(rs, loadMatchesForImage(conn, imgId)));
                }
            }
            return out;
        }
    }

    public Optional<PersistenceModels.SavedSkyField> loadSkyVisionField(String imageId) throws SQLException {
        String sql = """
                SELECT i.image_id, i.image_name, m.cache_path, m.sha256_hex, COALESCE(m.size_bytes, 0) AS size_bytes,
                       i.width_px, i.height_px, i.center_ra_deg, i.center_dec_deg, i.radius_deg,
                       i.pixel_scale_arcsec, i.wcs_source, i.wcs_json, i.catalog_retrieved_at, i.notes, i.created_at
                FROM sky_vision_images i
                LEFT JOIN managed_file_cache m ON i.file_id = m.file_id
                WHERE i.image_id = ?
                """;
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            ps.setString(1, imageId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                return Optional.of(mapSkyFieldRow(rs, loadMatchesForImage(conn, imageId)));
            }
        }
    }

    public void deleteSkyVisionField(String imageId) throws SQLException {
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM sky_vision_images WHERE image_id = ?")) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            ps.setString(1, imageId);
            ps.executeUpdate();
        }
    }

    public String saveSurveyExecution(SurveyExecutionSummary summary, String summaryJson) throws SQLException {
        Objects.requireNonNull(summary, "summary");
        SurveyConfig cfg = summary.getConfig();
        try (Connection conn = dbConfig.openConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO survey_executions (
                            survey_id, region_name, center_ra_deg, center_dec_deg, radius_deg,
                            mission_filter, max_targets, max_obs_per_target, min_sde_threshold,
                            experimental_tesscut, discovered_stars_count, eligible_targets_count,
                            analyzed_targets_count, transit_like_count, needs_verification_count,
                            fp_warning_count, no_detection_count, failed_targets_count,
                            elapsed_ms, cancelled, summary_json, started_at, completed_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT (survey_id) DO UPDATE SET
                            analyzed_targets_count = EXCLUDED.analyzed_targets_count,
                            transit_like_count = EXCLUDED.transit_like_count,
                            needs_verification_count = EXCLUDED.needs_verification_count,
                            fp_warning_count = EXCLUDED.fp_warning_count,
                            no_detection_count = EXCLUDED.no_detection_count,
                            failed_targets_count = EXCLUDED.failed_targets_count,
                            elapsed_ms = EXCLUDED.elapsed_ms,
                            summary_json = EXCLUDED.summary_json,
                            completed_at = EXCLUDED.completed_at
                        """)) {
                    ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
                    ps.setString(1, cfg.getSurveyId());
                    ps.setString(2, cfg.getRegionName());
                    ps.setDouble(3, cfg.getCenterRaDeg());
                    ps.setDouble(4, cfg.getCenterDecDeg());
                    ps.setDouble(5, cfg.getRadiusDeg());
                    ps.setString(6, cfg.getMissionFilter());
                    ps.setInt(7, cfg.getMaxTargets());
                    ps.setInt(8, cfg.getMaxObservationsPerTarget());
                    ps.setDouble(9, cfg.getMinSdeThreshold());
                    ps.setBoolean(10, cfg.isEnableTessCutExperimental());
                    ps.setInt(11, summary.getDiscoveredStarsCount());
                    ps.setInt(12, summary.getEligibleTargetsCount());
                    ps.setInt(13, summary.getAnalyzedTargetsCount());
                    ps.setInt(14, summary.getTransitLikeCount());
                    ps.setInt(15, summary.getNeedsVerificationCount());
                    ps.setInt(16, summary.getFalsePositiveWarningCount());
                    ps.setInt(17, summary.getNoDetectionCount());
                    ps.setInt(18, summary.getFailedTargetsCount());
                    ps.setLong(19, summary.getElapsedMs());
                    ps.setBoolean(20, summary.isCancelled());
                    ps.setString(21, summaryJson != null ? summaryJson : "{}");
                    ps.setTimestamp(22, Timestamp.from(summary.getStartedAt()));
                    ps.setTimestamp(23, Timestamp.from(summary.getCompletedAt()));
                    ps.executeUpdate();
                }

                try (PreparedStatement del = conn.prepareStatement("DELETE FROM survey_target_outcomes WHERE survey_id = ?")) {
                    del.setQueryTimeout(dbConfig.getQueryTimeoutSec());
                    del.setString(1, cfg.getSurveyId());
                    del.executeUpdate();
                }

                if (!summary.getTargetOutcomes().isEmpty()) {
                    try (PreparedStatement ops = conn.prepareStatement("""
                            INSERT INTO survey_target_outcomes (
                                outcome_id, survey_id, target_name, primary_mission, ra_deg, dec_deg,
                                outcome_status, data_source_mode, observations_used, baseline_days,
                                best_sde, known_catalog_host, known_catalog_planet_count,
                                diagnostic_message, failure_category, duration_ms
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            """)) {
                        ops.setQueryTimeout(dbConfig.getQueryTimeoutSec());
                        for (SurveyTargetOutcome o : summary.getTargetOutcomes()) {
                            ops.setString(1, UUID.randomUUID().toString());
                            ops.setString(2, cfg.getSurveyId());
                            ops.setString(3, o.getTargetName());
                            ops.setString(4, o.getPrimaryMission());
                            setNullableDouble(ops, 5, o.getRaDeg());
                            setNullableDouble(ops, 6, o.getDecDeg());
                            ops.setString(7, o.getOutcomeStatus().name());
                            ops.setString(8, o.getDataSourceMode().name());
                            ops.setInt(9, o.getObservationsUsed());
                            setNullableDouble(ops, 10, o.getBaselineDays());
                            setNullableDouble(ops, 11, o.getBestSde());
                            ops.setBoolean(12, o.isKnownCatalogHost());
                            ops.setInt(13, o.getKnownCatalogPlanetCount());
                            ops.setString(14, o.getDiagnosticMessage());
                            ops.setString(15, classifyFailureCategory(o));
                            ops.setLong(16, o.getDurationMs());
                            ops.addBatch();
                        }
                        ops.executeBatch();
                    }
                }
                conn.commit();
                return cfg.getSurveyId();
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            }
        }
    }

    public List<PersistenceModels.SavedSurveyRecord> listSurveys(
            String searchQuery, String missionFilter, int limit) throws SQLException {
        int safeLimit = clampLimit(limit);
        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        String mission = missionFilter == null ? "ALL" : missionFilter.trim().toUpperCase(Locale.ROOT);

        String sql = """
                SELECT survey_id, region_name, center_ra_deg, center_dec_deg, radius_deg, mission_filter,
                       discovered_stars_count, eligible_targets_count, analyzed_targets_count,
                       transit_like_count, needs_verification_count, fp_warning_count,
                       no_detection_count, failed_targets_count, elapsed_ms, cancelled,
                       summary_json, started_at, completed_at
                FROM survey_executions
                WHERE (? = '' OR LOWER(region_name) LIKE ? OR LOWER(survey_id) LIKE ?)
                  AND (? = 'ALL' OR UPPER(mission_filter) = ?)
                ORDER BY completed_at DESC
                LIMIT ?
                """;
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            String like = "%" + q + "%";
            ps.setString(1, q);
            ps.setString(2, like);
            ps.setString(3, like);
            ps.setString(4, mission);
            ps.setString(5, mission);
            ps.setInt(6, safeLimit);

            List<PersistenceModels.SavedSurveyRecord> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(mapSurveyRow(rs));
                }
            }
            return out;
        }
    }

    public Optional<PersistenceModels.SavedSurveyRecord> loadSurvey(String surveyId) throws SQLException {
        String sql = """
                SELECT survey_id, region_name, center_ra_deg, center_dec_deg, radius_deg, mission_filter,
                       discovered_stars_count, eligible_targets_count, analyzed_targets_count,
                       transit_like_count, needs_verification_count, fp_warning_count,
                       no_detection_count, failed_targets_count, elapsed_ms, cancelled,
                       summary_json, started_at, completed_at
                FROM survey_executions
                WHERE survey_id = ?
                """;
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            ps.setString(1, surveyId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapSurveyRow(rs)) : Optional.empty();
            }
        }
    }

    public void deleteSurvey(String surveyId) throws SQLException {
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM survey_executions WHERE survey_id = ?")) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            ps.setString(1, surveyId);
            ps.executeUpdate();
        }
    }

    public void setFavoriteTarget(
            String targetName, double raDeg, double decDeg, String mission,
            Double apparentMag, boolean favorite, String notes) throws SQLException {
        Objects.requireNonNull(targetName, "targetName");
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO astronomical_targets (
                         target_id, canonical_name, ra_deg, dec_deg, primary_mission,
                         apparent_mag, is_favorite, notes, created_at, updated_at
                     ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())
                     ON CONFLICT (canonical_name) DO UPDATE SET
                         is_favorite = EXCLUDED.is_favorite,
                         notes = COALESCE(EXCLUDED.notes, astronomical_targets.notes),
                         primary_mission = COALESCE(EXCLUDED.primary_mission, astronomical_targets.primary_mission),
                         updated_at = NOW()
                     """)) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            ps.setString(1, UUID.randomUUID().toString());
            ps.setString(2, targetName.trim());
            ps.setDouble(3, normalizeRa(raDeg));
            ps.setDouble(4, Math.max(-90.0, Math.min(90.0, decDeg)));
            ps.setString(5, mission);
            setNullableDouble(ps, 6, apparentMag != null ? apparentMag : Double.NaN);
            ps.setBoolean(7, favorite);
            ps.setString(8, notes);
            ps.executeUpdate();
        }
    }

    public List<PersistenceModels.FavoriteTargetRecord> listFavoriteTargets(int limit) throws SQLException {
        int safeLimit = clampLimit(limit);
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT target_id, canonical_name, ra_deg, dec_deg, primary_mission,
                            apparent_mag, is_favorite, notes, updated_at
                     FROM astronomical_targets
                     WHERE is_favorite = TRUE
                     ORDER BY updated_at DESC
                     LIMIT ?
                     """)) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            ps.setInt(1, safeLimit);
            List<PersistenceModels.FavoriteTargetRecord> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    double magVal = getNullableDouble(rs, "apparent_mag");
                    out.add(new PersistenceModels.FavoriteTargetRecord(
                            rs.getString("target_id"),
                            rs.getString("canonical_name"),
                            rs.getDouble("ra_deg"),
                            rs.getDouble("dec_deg"),
                            rs.getString("primary_mission"),
                            Double.isFinite(magVal) ? magVal : null,
                            rs.getBoolean("is_favorite"),
                            rs.getString("notes"),
                            toInstant(rs.getTimestamp("updated_at"))));
                }
            }
            return out;
        }
    }

    public int upsertCatalogExoplanets(List<CatalogExoplanet> planets) throws SQLException {
        if (planets == null || planets.isEmpty()) return 0;
        try (Connection conn = dbConfig.openConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO catalog_exoplanets (
                        catalog_planet_id, planet_name, host_name, ra_deg, dec_deg,
                        orbital_period_days, orbital_period_err, planet_radius_earth, planet_radius_err,
                        planet_mass_earth, semi_major_axis_au, equilibrium_temp_k,
                        discovery_method, discovery_year, catalog_table, reference_label, retrieved_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (planet_name) DO UPDATE SET
                        orbital_period_days = EXCLUDED.orbital_period_days,
                        planet_radius_earth = EXCLUDED.planet_radius_earth,
                        equilibrium_temp_k = EXCLUDED.equilibrium_temp_k,
                        retrieved_at = EXCLUDED.retrieved_at
                    """)) {
                ps.setQueryTimeout(30);
                int count = 0;
                for (CatalogExoplanet p : planets) {
                    ps.setString(1, UUID.randomUUID().toString());
                    ps.setString(2, p.planetName());
                    ps.setString(3, p.hostName());
                    ps.setDouble(4, p.raDeg());
                    ps.setDouble(5, p.decDeg());
                    setNullableDouble(ps, 6, p.orbitalPeriodDays());
                    setNullableDouble(ps, 7, p.orbitalPeriodErr());
                    setNullableDouble(ps, 8, p.planetRadiusEarth());
                    setNullableDouble(ps, 9, p.planetRadiusErr());
                    setNullableDouble(ps, 10, p.planetMassEarth());
                    setNullableDouble(ps, 11, p.semiMajorAxisAu());
                    setNullableDouble(ps, 12, p.equilibriumTempK());
                    ps.setString(13, p.discoveryMethod());
                    ps.setObject(14, p.discoveryYear(), Types.INTEGER);
                    ps.setString(15, p.catalogTable() != null ? p.catalogTable() : "pscomppars");
                    ps.setString(16, p.reference());
                    ps.setTimestamp(17, Timestamp.from(p.retrievedAt()));
                    ps.addBatch();
                    count++;
                    if (count % 500 == 0) {
                        ps.executeBatch();
                    }
                }
                ps.executeBatch();
                conn.commit();
                return count;
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            }
        }
    }

    public void recordExport(String entityType, String entityId, String format, Path outputPath) throws SQLException {
        try (Connection conn = dbConfig.openConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO export_history (export_id, entity_type, entity_id, export_format, output_path, exported_at)
                     VALUES (?, ?, ?, ?, ?, NOW())
                     """)) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            ps.setString(1, UUID.randomUUID().toString());
            ps.setString(2, entityType);
            ps.setString(3, entityId);
            ps.setString(4, format);
            ps.setString(5, outputPath.toAbsolutePath().toString());
            ps.executeUpdate();
        }
    }

    public void exportSessionToJson(PersistenceModels.SavedAnalysisSession session, Path outputPath) throws IOException {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(outputPath, "outputPath");
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }
        StringBuilder sb = new StringBuilder(2048);
        sb.append("{\n");
        sb.append("  \"sessionId\": ").append(jsonStr(session.sessionId())).append(",\n");
        sb.append("  \"sessionName\": ").append(jsonStr(session.sessionName())).append(",\n");
        sb.append("  \"targetName\": ").append(jsonStr(session.targetName())).append(",\n");
        sb.append("  \"mission\": ").append(jsonStr(session.mission())).append(",\n");
        sb.append("  \"sourceFileName\": ").append(jsonStr(session.sourceFileName())).append(",\n");
        sb.append("  \"cachedFileSha256\": ").append(jsonStr(session.cachedFileSha256())).append(",\n");
        sb.append("  \"epochCount\": ").append(session.epochCount()).append(",\n");
        sb.append("  \"baselineDays\": ").append(Double.isFinite(session.baselineDays()) ? String.format(Locale.US, "%.6f", session.baselineDays()) : "null").append(",\n");
        sb.append("  \"workflowStage\": ").append(jsonStr(session.workflowStage())).append(",\n");
        sb.append("  \"provenanceNotes\": ").append(jsonStr(session.provenanceNotes())).append(",\n");
        sb.append("  \"scientificLimitations\": ").append(jsonStr(session.scientificLimitations())).append(",\n");
        sb.append("  \"snapshot\": ").append(session.snapshotJson() != null && !session.snapshotJson().isBlank() ? session.snapshotJson() : "{}").append('\n');
        sb.append("}\n");
        Files.writeString(outputPath, sb.toString(), StandardCharsets.UTF_8);
    }

    private String upsertManagedFile(Connection conn, ManagedFileCacheService.CachedFileEntry entry) throws SQLException {
        try (PreparedStatement sel = conn.prepareStatement(
                "SELECT file_id, cache_path FROM managed_file_cache WHERE sha256_hex = ? AND size_bytes = ?")) {
            sel.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            sel.setString(1, entry.sha256Hex());
            sel.setLong(2, entry.sizeBytes());
            try (ResultSet rs = sel.executeQuery()) {
                if (rs.next()) {
                    String existingId = rs.getString(1);
                    String existingPath = rs.getString(2);
                    if (existingPath == null || !Files.isRegularFile(Path.of(existingPath))) {
                        try (PreparedStatement upd = conn.prepareStatement(
                                "UPDATE managed_file_cache SET cache_path = ?, verified_at = NOW() WHERE file_id = ?")) {
                            upd.setQueryTimeout(dbConfig.getQueryTimeoutSec());
                            upd.setString(1, entry.cachePath().toString());
                            upd.setString(2, existingId);
                            upd.executeUpdate();
                        }
                    }
                    return existingId;
                }
            }
        }
        try (PreparedStatement ins = conn.prepareStatement("""
                INSERT INTO managed_file_cache (
                    file_id, logical_name, cache_path, sha256_hex, size_bytes, media_type, verified_at
                ) VALUES (?, ?, ?, ?, ?, ?, NOW())
                """)) {
            ins.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            ins.setString(1, entry.fileId());
            ins.setString(2, entry.logicalName());
            ins.setString(3, entry.cachePath().toString());
            ins.setString(4, entry.sha256Hex());
            ins.setLong(5, entry.sizeBytes());
            ins.setString(6, entry.mediaType());
            ins.executeUpdate();
            return entry.fileId();
        }
    }

    private List<PersistenceModels.SavedCandidateRecord> loadCandidatesForSession(Connection conn, String sessionId)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT candidate_id, rank_index, period_days, t0_bjd, duration_hours, depth_ppm,
                       depth_err_ppm, sde, snr, physical_rp_over_rs, physical_b, physical_a_over_rs,
                       physical_chi2_red, planet_radius_earth, semi_major_axis_au, equilibrium_temp_k,
                       vetting_category, odd_even_sigma, secondary_snr, vetting_summary
                FROM transit_candidates
                WHERE session_id = ?
                ORDER BY rank_index ASC
                """)) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            ps.setString(1, sessionId);
            List<PersistenceModels.SavedCandidateRecord> list = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new PersistenceModels.SavedCandidateRecord(
                            rs.getString("candidate_id"),
                            rs.getInt("rank_index"),
                            rs.getDouble("period_days"),
                            getNullableDouble(rs, "t0_bjd"),
                            getNullableDouble(rs, "duration_hours"),
                            getNullableDouble(rs, "depth_ppm"),
                            getNullableDouble(rs, "depth_err_ppm"),
                            getNullableDouble(rs, "sde"),
                            getNullableDouble(rs, "snr"),
                            getNullableDouble(rs, "physical_rp_over_rs"),
                            getNullableDouble(rs, "physical_b"),
                            getNullableDouble(rs, "physical_a_over_rs"),
                            getNullableDouble(rs, "physical_chi2_red"),
                            getNullableDouble(rs, "planet_radius_earth"),
                            getNullableDouble(rs, "semi_major_axis_au"),
                            getNullableDouble(rs, "equilibrium_temp_k"),
                            rs.getString("vetting_category"),
                            getNullableDouble(rs, "odd_even_sigma"),
                            getNullableDouble(rs, "secondary_snr"),
                            rs.getString("vetting_summary")));
                }
            }
            return list;
        }
    }

    private List<PersistenceModels.SavedSkyMatch> loadMatchesForImage(Connection conn, String imageId)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT match_id, host_name, ra_deg, dec_deg, pixel_x, pixel_y,
                       planet_count, planets_summary, reference_label
                FROM sky_vision_matches
                WHERE image_id = ?
                ORDER BY planet_count DESC, host_name ASC
                """)) {
            ps.setQueryTimeout(dbConfig.getQueryTimeoutSec());
            ps.setString(1, imageId);
            List<PersistenceModels.SavedSkyMatch> list = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new PersistenceModels.SavedSkyMatch(
                            rs.getString("match_id"),
                            rs.getString("host_name"),
                            rs.getDouble("ra_deg"),
                            rs.getDouble("dec_deg"),
                            getNullableDouble(rs, "pixel_x"),
                            getNullableDouble(rs, "pixel_y"),
                            rs.getInt("planet_count"),
                            rs.getString("planets_summary"),
                            rs.getString("reference_label")));
                }
            }
            return list;
        }
    }

    private static PersistenceModels.SavedAnalysisSession mapSessionRow(
            ResultSet rs, List<PersistenceModels.SavedCandidateRecord> cands) throws SQLException {
        return new PersistenceModels.SavedAnalysisSession(
                rs.getString("session_id"),
                rs.getString("session_name"),
                rs.getString("target_name"),
                rs.getString("mission"),
                rs.getString("source_file_name"),
                rs.getString("cache_path"),
                rs.getString("sha256_hex"),
                rs.getLong("size_bytes"),
                rs.getInt("epoch_count"),
                getNullableDouble(rs, "baseline_days"),
                rs.getString("preprocessing_config_json"),
                rs.getString("bls_config_json"),
                rs.getString("workflow_stage"),
                rs.getString("status"),
                rs.getString("provenance_notes"),
                rs.getString("scientific_limitations"),
                rs.getString("snapshot_json"),
                toInstant(rs.getTimestamp("created_at")),
                toInstant(rs.getTimestamp("updated_at")),
                cands);
    }

    private static PersistenceModels.SavedSkyField mapSkyFieldRow(
            ResultSet rs, List<PersistenceModels.SavedSkyMatch> matches) throws SQLException {
        return new PersistenceModels.SavedSkyField(
                rs.getString("image_id"),
                rs.getString("image_name"),
                rs.getString("cache_path"),
                rs.getString("sha256_hex"),
                rs.getLong("size_bytes"),
                rs.getInt("width_px"),
                rs.getInt("height_px"),
                getNullableDouble(rs, "center_ra_deg"),
                getNullableDouble(rs, "center_dec_deg"),
                getNullableDouble(rs, "radius_deg"),
                getNullableDouble(rs, "pixel_scale_arcsec"),
                rs.getString("wcs_source"),
                rs.getString("wcs_json"),
                toInstant(rs.getTimestamp("catalog_retrieved_at")),
                rs.getString("notes"),
                toInstant(rs.getTimestamp("created_at")),
                matches);
    }

    private static PersistenceModels.SavedSurveyRecord mapSurveyRow(ResultSet rs) throws SQLException {
        return new PersistenceModels.SavedSurveyRecord(
                rs.getString("survey_id"),
                rs.getString("region_name"),
                rs.getDouble("center_ra_deg"),
                rs.getDouble("center_dec_deg"),
                rs.getDouble("radius_deg"),
                rs.getString("mission_filter"),
                rs.getInt("discovered_stars_count"),
                rs.getInt("eligible_targets_count"),
                rs.getInt("analyzed_targets_count"),
                rs.getInt("transit_like_count"),
                rs.getInt("needs_verification_count"),
                rs.getInt("fp_warning_count"),
                rs.getInt("no_detection_count"),
                rs.getInt("failed_targets_count"),
                rs.getLong("elapsed_ms"),
                rs.getBoolean("cancelled"),
                rs.getString("summary_json"),
                toInstant(rs.getTimestamp("started_at")),
                toInstant(rs.getTimestamp("completed_at")));
    }

    private static String classifyFailureCategory(SurveyTargetOutcome o) {
        if (o.getOutcomeStatus() != SurveyTargetOutcome.OutcomeStatus.FAILED) {
            return null;
        }
        String d = o.getDiagnosticMessage().toLowerCase(Locale.ROOT);
        if (d.contains("timed out") || d.contains("closed") || d.contains("http")) {
            return "TRANSIENT_NETWORK_TIMEOUT";
        }
        if (d.contains("no compatible") || d.contains("unsupported")) {
            return "UNSUPPORTED_OBSERVATION_PRODUCT";
        }
        if (d.contains("too few") || d.contains("baseline") || d.contains("cadence")) {
            return "INSUFFICIENT_OBSERVATION_COVERAGE";
        }
        return "ANALYSIS_ERROR";
    }

    private static void setNullableDouble(PreparedStatement ps, int idx, double val) throws SQLException {
        if (Double.isFinite(val)) {
            ps.setDouble(idx, val);
        } else {
            ps.setNull(idx, Types.DOUBLE);
        }
    }

    private static double getNullableDouble(ResultSet rs, String col) throws SQLException {
        double v = rs.getDouble(col);
        return rs.wasNull() ? Double.NaN : v;
    }

    private static Instant toInstant(Timestamp ts) {
        return ts != null ? ts.toInstant() : Instant.now();
    }

    private static int clampLimit(int limit) {
        return Math.max(1, Math.min(DbConfig.MAX_QUERY_LIMIT, limit));
    }

    private static double normalizeRa(double raDeg) {
        double m = raDeg % 360.0;
        return m < 0.0 ? m + 360.0 : m;
    }

    private static String jsonStr(String s) {
        if (s == null) return "null";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r") + "\"";
    }
}
