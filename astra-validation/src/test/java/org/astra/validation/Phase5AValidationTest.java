package org.astra.validation;

import org.astra.astronomy.fits.FitsLightCurveReader;
import org.astra.astronomy.mast.MastObservationFinder;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.skyvision.SkyVisionCatalogClient;
import org.astra.core.bls.BlsConfig;
import org.astra.core.model.LightCurve;
import org.astra.core.pipeline.MultiObservationCombiner;
import org.astra.core.pipeline.MultiPlanetSearchEngine;
import org.astra.core.preprocessing.LightCurvePreprocessor;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.astra.core.preprocessing.PreprocessingConfig;
import org.astra.validation.pipeline.AutomatedSystemAnalysisEngine;
import org.astra.validation.pipeline.BatchAnalysisRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class Phase5AValidationTest {

    @TempDir
    Path tempDir;

    @Test
    void catalogFilteringAndOfflineCacheWorkAcrossThousandsOfPlanets() throws Exception {
        SkyVisionCatalogClient client = new SkyVisionCatalogClient();
        List<SkyVisionCatalogClient.CatalogPlanetRecord> all = client.getAllCatalogRecords(true);
        assertTrue(all.size() >= 5000, "Expected >= 5000 confirmed exoplanets in NASA catalog, got " + all.size());

        List<SkyVisionCatalogClient.CatalogPlanetRecord> rockyShort = SkyVisionCatalogClient.filterCatalogRecords(
                all, null, "Transit", 0.5, 1.8, null, null, 0.5, 2.0, null, null, null, null);
        assertFalse(rockyShort.isEmpty());
        assertTrue(rockyShort.stream().anyMatch(r -> "Kepler-10 b".equalsIgnoreCase(r.planet().planetName())));

        List<SkyVisionCatalogClient.CatalogPlanetRecord> trappist = SkyVisionCatalogClient.filterCatalogRecords(
                all, "TRAPPIST-1", "All Methods", null, null, null, null, null, null, null, null, null, null);
        assertEquals(7, trappist.size(), "TRAPPIST-1 must return all 7 confirmed planets");
    }

    @Test
    void multiObservationCombinerAndIterativeMultiPlanetSearchRecoverBothPlanets() {
        // Synthetic 2-planet system split across 2 separate observation quarters (15d + 15d)
        LightCurve q1 = createSyntheticTwoPlanetQuarter("SYNTH-MULTI-Q1", 2455000.0, 15.0, 0.0204, 1.45, 0.0028, 0.07, 3.30, 0.0018, 0.09, 120e-6, 101L);
        LightCurve q2 = createSyntheticTwoPlanetQuarter("SYNTH-MULTI-Q2", 2455016.0, 15.0, 0.0204, 1.45, 0.0028, 0.07, 3.30, 0.0018, 0.09, 120e-6, 202L);

        LightCurvePreprocessor prep = new LightCurvePreprocessor();
        PreprocessedLightCurve p1 = prep.process(q1, PreprocessingConfig.defaultTransitPreserving());
        PreprocessedLightCurve p2 = prep.process(q2, PreprocessingConfig.defaultTransitPreserving());

        MultiObservationCombiner.CombinationOutcome combo = MultiObservationCombiner.combine(List.of(p1, p2));
        assertEquals(2, combo.observationsCombined());
        assertTrue(combo.totalBaselineDays() > 28.0);

        BlsConfig cfg = new BlsConfig(0.5, 10.0, 0.5, 6.0, 10, 400, 4.0, 20_000, 3, 5, 5, 4);
        MultiPlanetSearchEngine.MultiPlanetSearchResult res = MultiPlanetSearchEngine.search(
                combo.combinedLightCurve(), cfg, 3, 7.0, new AtomicBoolean(false));

        assertTrue(res.detectedCandidates().size() >= 2,
                "Expected >= 2 detected planets in iterative BLS search, got " + res.detectedCandidates().size());
        double pFirst = res.detectedCandidates().get(0).periodDays();
        double pSecond = res.detectedCandidates().get(1).periodDays();
        assertTrue(Math.abs(pFirst - 1.45) < 0.02 || Math.abs(pSecond - 1.45) < 0.02, "Should recover 1.45 d planet");
        assertTrue(Math.abs(pFirst - 3.30) < 0.04 || Math.abs(pSecond - 3.30) < 0.04, "Should recover 3.30 d planet");
    }

    @Test
    void mastDiscoveryAndAutomatedAnalysisOnUnsupportedRealTarget() throws Exception {
        // Discover real MAST observations for K2-18 (RA=172.5605, Dec=7.5884)
        MastObservationFinder finder = new MastObservationFinder();
        List<MastObservationFinder.MastTimeSeriesObservation> obs =
                finder.findTimeSeriesObservations(172.5605, 7.5884);
        assertFalse(obs.isEmpty(), "MAST should return time-series FITS observations for K2-18");

        // Run full 12-stage automated blind pipeline on a previously unsupported real K2/TESS target:
        // K2-18 (RA=172.5605, Dec=7.5884)
        AutomatedSystemAnalysisEngine engine = new AutomatedSystemAnalysisEngine(tempDir.resolve("downloads"));
        AutomatedSystemAnalysisEngine.SystemAnalysisResult res = engine.analyzeSystem(
                "K2-18", 172.5605, 7.5884, List.of(), 1, 2, 7.0,
                new AtomicBoolean(false), null);

        assertTrue(res.observationsDiscovered() >= 1);
        assertEquals(1, res.observationsAnalyzed());
        assertTrue(res.totalCleanEpochs() > 100);
    }

    @Test
    void boundedBatchAnalysisRunsWithErrorIsolationAndCsvExport() throws Exception {
        Path k10 = Path.of("../astra-astronomy/src/test/resources/fits/kplr011904151-2009259160929_llc.fits").normalize();
        Path hatp7 = Path.of("../astra-astronomy/src/test/resources/fits/kplr010666592-2009131105131_llc.fits").normalize();
        Path tres2 = Path.of("../astra-astronomy/src/test/resources/fits/kplr011446443-2009131105131_llc.fits").normalize();
        Path missing = tempDir.resolve("nonexistent_target.fits");

        List<BatchAnalysisRunner.BatchTargetRequest> batch = List.of(
                new BatchAnalysisRunner.BatchTargetRequest("Kepler-10", 285.6794, 50.2413, List.of(), List.of(k10)),
                new BatchAnalysisRunner.BatchTargetRequest("HAT-P-7", 292.2473, 47.9695, List.of(), List.of(hatp7)),
                new BatchAnalysisRunner.BatchTargetRequest("TrES-2", 286.8085, 49.3164, List.of(), List.of(tres2)),
                new BatchAnalysisRunner.BatchTargetRequest("Missing-Error-Isolation", 0.0, 0.0, List.of(), List.of(missing))
        );

        BatchAnalysisRunner runner = new BatchAnalysisRunner(new AutomatedSystemAnalysisEngine(tempDir.resolve("batch_dl")));
        List<BatchAnalysisRunner.BatchTargetOutcome> outcomes = runner.runBatch(
                batch, 2, 1, 2, 7.0, new AtomicBoolean(false), null);

        assertEquals(4, outcomes.size());
        assertEquals(BatchAnalysisRunner.JobStatus.COMPLETED, outcomes.get(0).status());
        assertEquals(BatchAnalysisRunner.JobStatus.COMPLETED, outcomes.get(1).status());
        assertEquals(BatchAnalysisRunner.JobStatus.COMPLETED, outcomes.get(2).status());
        assertEquals(BatchAnalysisRunner.JobStatus.FAILED, outcomes.get(3).status());

        Path csv = tempDir.resolve("batch_summary.csv");
        BatchAnalysisRunner.exportBatchCsv(outcomes, csv);
        assertTrue(csv.toFile().exists() && csv.toFile().length() > 100);
    }

    private static LightCurve createSyntheticTwoPlanetQuarter(
            String targetId, double tStart, double durationDays, double dtDays,
            double p1, double d1, double dur1, double p2, double d2, double dur2, double sigma, long seed) {
        int n = (int) Math.floor(durationDays / dtDays);
        double[] t = new double[n];
        double[] f = new double[n];
        double[] e = new double[n];
        Random rng = new Random(seed);
        for (int i = 0; i < n; i++) {
            t[i] = tStart + i * dtDays;
            double flux = 1.0 + rng.nextGaussian() * sigma;
            double ph1 = ((t[i] - tStart - 0.3) / p1) % 1.0;
            if (ph1 < 0) ph1 += 1.0;
            if (ph1 > 0.5) ph1 -= 1.0;
            if (Math.abs(ph1) * p1 <= 0.5 * dur1) flux -= d1;

            double ph2 = ((t[i] - tStart - 1.1) / p2) % 1.0;
            if (ph2 < 0) ph2 += 1.0;
            if (ph2 > 0.5) ph2 -= 1.0;
            if (Math.abs(ph2) * p2 <= 0.5 * dur2) flux -= d2;

            f[i] = flux;
            e[i] = sigma;
        }
        return new LightCurve(targetId, t, f, e);
    }
}
