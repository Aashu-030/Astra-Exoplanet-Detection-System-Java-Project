package org.astra.storage;

import org.astra.core.skyvision.CatalogExoplanet;
import org.astra.core.survey.*;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 5C PostgreSQL Persistence, Migration, Security & Integrity Tests.
 */
class PostgreSqlPersistenceIntegrationTest {

    @Test
    void testGracefulUnavailableBehaviorAndFileCacheIntegrity(@TempDir Path tmpDir) throws Exception {
        DbConfig unconfigured = new DbConfig("", "", "");
        assertFalse(unconfigured.isConfigured());
        AstraRepository offlineRepo = new AstraRepository(unconfigured, new ManagedFileCacheService(tmpDir.resolve("cache")));
        PersistenceModels.DatabaseStatus status = offlineRepo.checkHealthAndMigrate();
        assertFalse(status.connected());

        DbConfig unreachable = new DbConfig("jdbc:postgresql://127.0.0.1:59999/astra", "astra_app", "dummy", 1, 2);
        AstraRepository downRepo = new AstraRepository(unreachable, new ManagedFileCacheService(tmpDir.resolve("cache2")));
        assertFalse(downRepo.checkHealthAndMigrate().connected());

        Path fits = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits");
        assertTrue(Files.isRegularFile(fits));
        ManagedFileCacheService cache = new ManagedFileCacheService(tmpDir.resolve("cache3"));
        var e1 = cache.registerOrStageFile(fits, "application/fits");
        var e2 = cache.registerOrStageFile(fits, "application/fits");
        assertEquals(e1.sha256Hex(), e2.sha256Hex());
        assertEquals(e1.cachePath(), e2.cachePath());
        assertTrue(cache.verifyFileIntegrity(e1.cachePath(), e1.sha256Hex(), e1.sizeBytes()));
        assertFalse(cache.verifyFileIntegrity(e1.cachePath(), "0".repeat(64), e1.sizeBytes()));
    }

    @Test
    void testLivePostgreSqlSaveRestartReopenAndSecurity(@TempDir Path tmpDir) throws Exception {
        DbConfig cfg = DbConfig.fromEnvironment();
        Assumptions.assumeTrue(cfg.isConfigured(), "PostgreSQL credentials not configured in environment/db.properties");

        ManagedFileCacheService cache = new ManagedFileCacheService(tmpDir.resolve("pg_cache"));
        AstraRepository repo1 = new AstraRepository(cfg, cache);
        PersistenceModels.DatabaseStatus st = repo1.checkHealthAndMigrate();
        assertTrue(st.connected(), "PostgreSQL should be reachable: " + st.message());
        assertTrue(st.schemaVersion() >= 1);

        Path kepler10Fits = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits");
        String sessionId = "test-sess-" + UUID.randomUUID();
        var cand = new PersistenceModels.SavedCandidateRecord(
                UUID.randomUUID().toString(), 1, 0.837725, 2455003.08684, 1.57,
                158.6, 2.8, 54.45, 56.6, 0.01213, 0.050, 3.44, 1.387,
                1.463, 0.01685, Double.NaN, // intentional NaN -> SQL NULL
                "PLANETARY_INTERPRETATION_PLAUSIBLE", 0.60, 2.50, "Kepler-10b test");

        var session = new PersistenceModels.SavedAnalysisSession(
                sessionId, "Phase5C Kepler-10 Session", "KIC 11904151", "KEPLER",
                "kplr011904151-2009259160929_llc.fits", null, null, 0L,
                4058, 88.70, "{\"detrending\":\"transit_preserving\"}", "{\"periods\":44942}",
                "VETTED", "COMPLETED", "Phase5C Test", "No pixel centroid data",
                "{\"topPeriodDays\":0.837725}", Instant.now(), Instant.now(), List.of(cand));

        String savedId = repo1.saveAnalysisSession(session, kepler10Fits);
        assertEquals(sessionId, savedId);

        // Simulate restart with a brand-new AstraRepository instance
        AstraRepository repo2 = new AstraRepository(cfg, cache);
        var reloadedOpt = repo2.loadAnalysisSession(sessionId);
        assertTrue(reloadedOpt.isPresent());
        var reloaded = reloadedOpt.get();
        assertEquals("Phase5C Kepler-10 Session", reloaded.sessionName());
        assertEquals(4058, reloaded.epochCount());
        assertEquals(1, reloaded.candidates().size());
        assertEquals(0.837725, reloaded.candidates().get(0).periodDays(), 1e-6);
        assertEquals(54.45, reloaded.candidates().get(0).sde(), 1e-2);
        assertTrue(Double.isNaN(reloaded.candidates().get(0).equilibriumTempK()), "Missing value must restore as NaN/NULL");
        assertTrue(cache.verifyFileIntegrity(Path.of(reloaded.cachedFilePath()), reloaded.cachedFileSha256(), reloaded.cachedFileSizeBytes()));

        // SQL Injection safety check
        var inj = repo2.listAnalysisSessions("'; DROP TABLE analysis_sessions; --", "ALL", 20);
        assertTrue(inj.isEmpty());

        // Rename & JSON backup export
        repo2.renameAnalysisSession(sessionId, "Phase5C Kepler-10 Renamed");
        assertEquals("Phase5C Kepler-10 Renamed", repo2.loadAnalysisSession(sessionId).orElseThrow().sessionName());
        Path jsonBackup = tmpDir.resolve("session_backup.json");
        repo2.exportSessionToJson(reloaded, jsonBackup);
        assertTrue(Files.size(jsonBackup) > 100);

        // Sky Vision save & reload
        String imgId = "test-sky-" + UUID.randomUUID();
        var skyField = new PersistenceModels.SavedSkyField(
                imgId, "kepler11_field_dss2_red.fits", null, null, 0L, 600, 600,
                297.1151, 41.9092, 0.25, 1.01, "FITS_HEADER", "{}", Instant.now(),
                "Phase5C Sky Test", Instant.now(),
                List.of(new PersistenceModels.SavedSkyMatch(
                        UUID.randomUUID().toString(), "Kepler-11", 297.1151, 41.9092,
                        300.0, 300.0, 6, "Kepler-11 b..g", "pscomppars")));
        repo2.saveSkyVisionField(skyField, Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler11_field_dss2_red.fits"));
        var reloadedSky = repo2.loadSkyVisionField(imgId).orElseThrow();
        assertEquals(1, reloadedSky.matches().size());
        assertEquals("Kepler-11", reloadedSky.matches().get(0).hostName());

        // Survey save & reload (including NO_DETECTION and FAILED outcomes)
        String surveyId = "test-surv-" + UUID.randomUUID();
        SurveyConfig scfg = new SurveyConfig(surveyId, "Kepler-11 Test Field", 297.1151, 41.9092, 0.25,
                "ALL", 8, 2, 3, 5.5, false, Instant.now());
        var outOk = new SurveyTargetOutcome("169464993", "TESS", 297.37, 41.86,
                SurveyTargetOutcome.OutcomeStatus.CANDIDATE_DETECTED, SurveyTargetOutcome.DataSourceMode.MAST_LIGHTCURVE,
                2, 376.1, 14.81, false, 0, List.of(), "1 candidate", 1200);
        var outFail = new SurveyTargetOutcome("273231214", "TESS", 297.33, 41.89,
                SurveyTargetOutcome.OutcomeStatus.FAILED, SurveyTargetOutcome.DataSourceMode.NONE,
                0, 0.0, 0.0, false, 0, List.of(), "request timed out", 500);
        var summary = new SurveyExecutionSummary(scfg, Instant.now(), Instant.now(), 1700, false,
                10, 2, 2, 0, 1, 0, 0, 1, 0, 1, List.of(), List.of(outOk, outFail), List.of());
        repo2.saveSurveyExecution(summary, "{\"surveyId\":\"" + surveyId + "\"}");
        assertTrue(repo2.loadSurvey(surveyId).isPresent());

        // Favorites & Catalog upsert duplicate prevention
        repo2.setFavoriteTarget("Kepler-10", 285.6794, 50.2413, "KEPLER", 11.0, true, "Benchmark host");
        assertFalse(repo2.listFavoriteTargets(20).isEmpty());
        var catPl = new CatalogExoplanet("Kepler-10 b", "Kepler-10", 285.6794, 50.2413,
                1.47, 0.03, 3.26, 0.3, 0.837491, 1e-6, 0.01685, 1e-4, 2188,
                "Transit", 2011, "CONFIRMED", "Batalha+2011", "pscomppars", Instant.now());
        assertEquals(2, repo2.upsertCatalogExoplanets(List.of(catPl, catPl)));

        // Cleanup test records
        repo2.deleteAnalysisSession(sessionId);
        repo2.deleteSkyVisionField(imgId);
        repo2.deleteSurvey(surveyId);
    }
}
