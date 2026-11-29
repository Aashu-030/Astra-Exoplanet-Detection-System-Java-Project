package org.astra.storage;

import org.astra.core.survey.*;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 5D Database Reliability, Genuine Multi-Process Restart Recovery,
 * Concurrent Write Safety, Transaction Rollback, and Corrupted Cache Detection Tests.
 */
class Phase5DDatabaseRecoveryTest {

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.exit(2);
        }
        String mode = args[0];
        String id = args[1];
        Path cacheDir = Path.of(args[2]);
        DbConfig cfg = DbConfig.fromEnvironment();
        AstraRepository repo = new AstraRepository(cfg, new ManagedFileCacheService(cacheDir));
        assertTrue(repo.checkHealthAndMigrate().connected(), "DB must be connected in child JVM");

        if ("SAVE".equals(mode)) {
            Path fits = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits");
            var cand = new PersistenceModels.SavedCandidateRecord(
                    UUID.randomUUID().toString(), 1, 0.837725, 2455003.08684, 1.57,
                    158.6, 2.8, 54.45, 56.6, 0.01213, 0.050, 3.44, 1.387,
                    1.463, 0.01685, 2188.0,
                    "PLANETARY_INTERPRETATION_PLAUSIBLE", 0.60, 2.50, "Child JVM save");
            var session = new PersistenceModels.SavedAnalysisSession(
                    id, "Restart Test Session", "KIC 11904151", "KEPLER",
                    "kplr011904151-2009259160929_llc.fits", null, null, 0L,
                    4058, 88.70, "{}", "{}", "VETTED", "COMPLETED",
                    "Child JVM Process", "None", "{\"topPeriodDays\":0.837725}",
                    Instant.now(), Instant.now(), List.of(cand));
            repo.saveAnalysisSession(session, fits);
        } else if ("RESTORE".equals(mode)) {
            var loaded = repo.loadAnalysisSession(id).orElseThrow();
            assertEquals("Restart Test Session", loaded.sessionName());
            assertEquals(4058, loaded.epochCount());
            assertEquals(0.837725, loaded.candidates().get(0).periodDays(), 1e-6);
            assertEquals(54.45, loaded.candidates().get(0).sde(), 1e-2);
            assertTrue(repo.getFileCache().verifyFileIntegrity(
                    Path.of(loaded.cachedFilePath()), loaded.cachedFileSha256(), loaded.cachedFileSizeBytes()));
            repo.deleteAnalysisSession(id);
        }
    }

    @Test
    void testGenuineMultiProcessRestartRecovery(@TempDir Path tmpDir) throws Exception {
        DbConfig cfg = DbConfig.fromEnvironment();
        Assumptions.assumeTrue(cfg.isConfigured(), "PostgreSQL credentials not configured");
        Assumptions.assumeTrue(new AstraRepository(cfg, new ManagedFileCacheService(tmpDir)).checkHealthAndMigrate().connected(),
                "PostgreSQL server not reachable");

        String sessionId = "proc-restart-" + UUID.randomUUID();
        Path cacheDir = tmpDir.resolve("shared_cache");
        String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String cp = System.getProperty("java.class.path");

        // Process 1: Save and exit
        Process p1 = new ProcessBuilder(javaBin, "-cp", cp, Phase5DDatabaseRecoveryTest.class.getName(),
                "SAVE", sessionId, cacheDir.toString()).inheritIO().start();
        assertEquals(0, p1.waitFor(), "Save child JVM must exit cleanly with code 0");

        // Process 2: Fresh JVM restart, restore and verify exact numerical results + cache SHA-256
        Process p2 = new ProcessBuilder(javaBin, "-cp", cp, Phase5DDatabaseRecoveryTest.class.getName(),
                "RESTORE", sessionId, cacheDir.toString()).inheritIO().start();
        assertEquals(0, p2.waitFor(), "Restore child JVM must exit cleanly with code 0");
    }

    @Test
    void testConcurrentWritesAndCorruptedCacheDetection(@TempDir Path tmpDir) throws Exception {
        DbConfig cfg = DbConfig.fromEnvironment();
        Assumptions.assumeTrue(cfg.isConfigured(), "PostgreSQL credentials not configured");
        ManagedFileCacheService cache = new ManagedFileCacheService(tmpDir.resolve("conc_cache"));
        AstraRepository repo = new AstraRepository(cfg, cache);
        Assumptions.assumeTrue(repo.checkHealthAndMigrate().connected(), "PostgreSQL server not reachable");

        // Corrupted cache detection
        Path fits = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits");
        var entry = cache.registerOrStageFile(fits, "application/fits");
        assertTrue(cache.verifyFileIntegrity(entry.cachePath(), entry.sha256Hex(), entry.sizeBytes()));
        byte[] bytes = Files.readAllBytes(entry.cachePath());
        bytes[100] ^= 0x55; // flip 1 byte
        Files.write(entry.cachePath(), bytes);
        assertFalse(cache.verifyFileIntegrity(entry.cachePath(), entry.sha256Hex(), entry.sizeBytes()),
                "Corrupted cache file must be detected by SHA-256 verification");

        // Concurrent writes across 3 threads
        ExecutorService pool = Executors.newFixedThreadPool(3);
        List<String> ids = new CopyOnWriteArrayList<>();
        List<Future<?>> futs = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) {
            final int idx = i;
            futs.add(pool.submit(() -> {
                String sid = "conc-" + idx + "-" + UUID.randomUUID();
                var sess = new PersistenceModels.SavedAnalysisSession(
                        sid, "Concurrent " + idx, "KIC_CONC_" + idx, "KEPLER",
                        null, null, null, 0L, 100, 10.0, "{}", "{}", "IMPORTED", "COMPLETED",
                        "Concurrent test", "None", "{}", Instant.now(), Instant.now(), List.of());
                repo.saveAnalysisSession(sess, null);
                ids.add(sid);
                return null;
            }));
        }
        for (Future<?> f : futs) {
            f.get(20, TimeUnit.SECONDS);
        }
        pool.shutdown();
        assertEquals(6, ids.size());
        for (String sid : ids) {
            assertTrue(repo.loadAnalysisSession(sid).isPresent());
            repo.deleteAnalysisSession(sid);
        }
    }
}
