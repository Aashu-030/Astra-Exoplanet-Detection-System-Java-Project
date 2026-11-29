package org.astra.validation;

import org.astra.astronomy.fits.FitsLightCurveReader;
import org.astra.astronomy.mast.MastObservationFinder;
import org.astra.core.bls.BlsConfig;
import org.astra.core.model.LightCurve;
import org.astra.core.precision.AnalysisMode;
import org.astra.core.precision.HybridTransitDetector;
import org.astra.core.precision.MlCandidateVettingModel;
import org.astra.core.precision.PrecisionPipelineEngine;
import org.astra.storage.DbConfig;
import org.astra.storage.ManagedFileCacheService;
import org.astra.storage.PrecisionRepository;
import org.astra.storage.StorageQuotaManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Phase 6C HORIZON Real Astronomical Benchmark (100 distinct real stellar targets):
 * Discovers compatible Kepler/K2/TESS observations via MAST + local pinned cache,
 * executes rolling Download -> Validate -> Hybrid BLS+TLS Analyze -> Persist -> Evict,
 * and reports acquisition outcomes separately from scientific detection accuracy.
 */
public final class HorizonRealCohortBenchmark {

    private record RealTarget(String sourceId, String name, double ra, double dec, int knownPlanets, String provenance) {}

    public static void main(String[] args) throws Exception {
        int limit = args.length > 0 ? Integer.parseInt(args[0]) : 100;
        DbConfig dbCfg = DbConfig.fromEnvironment();
        PrecisionRepository repo = new PrecisionRepository(dbCfg);
        StorageQuotaManager quota = new StorageQuotaManager();
        ManagedFileCacheService cache = new ManagedFileCacheService();
        DynamicObservationPipeline pipeline = new DynamicObservationPipeline(quota, cache);
        MlCandidateVettingModel ml = MlCandidateVettingModel.loadBundledKeplerDr25Model();
        BlsConfig blsCfg = new BlsConfig(0.5, 25.0, 0.5, 8.0, 8, 200, 2.5, 12000, 2, 4, 3, 2);

        // Fetch distinct real stellar targets (prioritizing confirmed hosts + TRAPPIST-1 + Kepler/K2/TESS)
        List<RealTarget> targets = new ArrayList<>();
        try (Connection conn = dbCfg.openConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     (SELECT source_id, primary_name, ra_deg, dec_deg, confirmed_planet_count, provenance
                      FROM stellar_sources WHERE source_id = 'EXO:TRAPPIST-1' LIMIT 1)
                     UNION ALL
                     (SELECT source_id, primary_name, ra_deg, dec_deg, confirmed_planet_count, provenance
                      FROM stellar_sources WHERE source_id LIKE 'EXO:%' AND confirmed_planet_count > 0
                      ORDER BY source_id ASC LIMIT ?)
                     """)) {
            ps.setInt(1, Math.max(1, limit - 1));
            try (ResultSet rs = ps.executeQuery()) {
                Map<String, RealTarget> dedup = new LinkedHashMap<>();
                while (rs.next()) {
                    RealTarget rt = new RealTarget(rs.getString(1), rs.getString(2),
                            rs.getDouble(3), rs.getDouble(4), rs.getInt(5), rs.getString(6));
                    dedup.putIfAbsent(rt.sourceId(), rt);
                }
                targets.addAll(dedup.values());
            }
        }

        // Index local cached FITS by target keyword for fast offline/pinned reuse
        List<Path> localFits = new ArrayList<>();
        for (Path dir : List.of(
                Path.of("astra-astronomy/src/test/resources/fits"),
                Path.of(System.getProperty("user.home", "."), ".astra", "downloads"))) {
            if (Files.isDirectory(dir)) {
                try (var s = Files.list(dir)) {
                    s.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".fits"))
                            .forEach(localFits::add);
                }
            }
        }

        MastObservationFinder mastFinder = new MastObservationFinder();
        Path rollingDir = quota.downloadsDir().resolve("horizon_rolling");
        Files.createDirectories(rollingDir);

        var attempted = new java.util.concurrent.atomic.AtomicInteger(0);
        var acquired = new java.util.concurrent.atomic.AtomicInteger(0);
        var analyzed = new java.util.concurrent.atomic.AtomicInteger(0);
        var detected = new java.util.concurrent.atomic.AtomicInteger(0);
        var marginal = new java.util.concurrent.atomic.AtomicInteger(0);
        var nonDet = new java.util.concurrent.atomic.AtomicInteger(0);
        var noObs = new java.util.concurrent.atomic.AtomicInteger(0);
        var extFail = new java.util.concurrent.atomic.AtomicInteger(0);
        var unsupported = new java.util.concurrent.atomic.AtomicInteger(0);
        var internalErr = new java.util.concurrent.atomic.AtomicInteger(0);
        long t0 = System.currentTimeMillis();

        List<RealTarget> cohort = targets.subList(0, Math.min(limit, targets.size()));
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        try {
            List<java.util.concurrent.Callable<Void>> tasks = new ArrayList<>();
            for (RealTarget rt : cohort) {
                tasks.add(() -> {
                    int idx = attempted.incrementAndGet();
                    try {
                        Path fitsPath = matchKnownLocalFits(rt.name(), localFits);
                        boolean downloadedFresh = false;
                        if (fitsPath == null) {
                            var prods = mastFinder.findTimeSeriesObservations(rt.ra(), rt.dec());
                            if (prods.isEmpty()) {
                                noObs.incrementAndGet();
                                return null;
                            }
                            StorageQuotaManager.Reservation res = quota.tryReserve(8L * 1024 * 1024, 0L);
                            try {
                                fitsPath = mastFinder.downloadProduct(prods.get(0), rollingDir);
                                downloadedFresh = true;
                            } finally {
                                quota.release(res);
                            }
                        }
                        acquired.incrementAndGet();
                        var outcome = pipeline.processLocalOrCachedFits(
                                fitsPath, null, AnalysisMode.PRECISION_ANALYSIS, blsCfg, ml, 0L, downloadedFresh);
                        if (downloadedFresh) {
                            Files.deleteIfExists(fitsPath);
                        }
                        analyzed.incrementAndGet();
                        var rep = outcome.report();
                        if (rep.blsSde() >= HybridTransitDetector.CALIBRATED_BLS_SDE_THRESHOLD
                                || rep.tlsSde() >= HybridTransitDetector.CALIBRATED_TLS_SDE_THRESHOLD) {
                            detected.incrementAndGet();
                        } else if (rep.blsSde() >= HybridTransitDetector.MARGINAL_BLS_SDE_FLOOR
                                || rep.tlsSde() >= HybridTransitDetector.MARGINAL_TLS_SDE_FLOOR) {
                            marginal.incrementAndGet();
                        } else {
                            nonDet.incrementAndGet();
                        }
                        System.out.printf(Locale.ROOT,
                                "[%3d/%d] %-18s | P=%.4fd BLS=%.2f TLS=%.2f ML=%.3f | evicted=%s%n",
                                idx, cohort.size(), rt.name(), rep.bestPeriodDays(), rep.blsSde(), rep.tlsSde(),
                                rep.mlVetting() != null ? rep.mlVetting().probability() : Double.NaN,
                                outcome.evictedAfterAnalysis());
                    } catch (IllegalArgumentException | UnsupportedOperationException e) {
                        unsupported.incrementAndGet();
                    } catch (java.io.IOException e) {
                        extFail.incrementAndGet();
                    } catch (Exception e) {
                        internalErr.incrementAndGet();
                    }
                    return null;
                });
            }
            for (var f : pool.invokeAll(tasks)) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }

        long elapsed = System.currentTimeMillis() - t0;
        int att = attempted.get(), acq = acquired.get(), ana = analyzed.get();
        int det = detected.get(), mar = marginal.get(), nd = nonDet.get();
        double acqRate = (double) acq / Math.max(1, att);
        double detRate = (double) det / Math.max(1, ana);
        double ramMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024.0 * 1024.0);

        repo.upsertBenchmarkRun(new PrecisionRepository.BenchmarkRunRecord(
                "horizon-real-" + att, "PRECISION_HYBRID", "REAL_DISTINCT_TARGETS",
                att, ana, detRate, acqRate, null, null, null, null, elapsed, ramMb, "COMPLETED"
        ));
        System.out.printf(Locale.ROOT,
                "REAL BENCHMARK SUMMARY (%d ms): Attempted=%d Acquired=%d (%.1f%%) Analyzed=%d | Detected=%d Marginal=%d NonDet=%d | NoObs=%d ExtFail=%d Unsup=%d Err=%d%n",
                elapsed, att, acq, acqRate * 100.0, ana, det, mar, nd,
                noObs.get(), extFail.get(), unsupported.get(), internalErr.get());
    }

    private static Path matchKnownLocalFits(String name, List<Path> localFits) {
        String n = name.toLowerCase(Locale.ROOT);
        String key = switch (n) {
            case "kepler-10" -> "011904151";
            case "hat-p-7" -> "010666592";
            case "tres-2" -> "011446443";
            default -> null;
        };
        if (key == null) return null;
        for (Path p : localFits) {
            if (p.getFileName().toString().contains(key)) return p;
        }
        return null;
    }
}
