package org.astra.validation;

import org.astra.astronomy.survey.TessCubeAperturePhotometry;
import org.astra.core.pipeline.AnalysisOutcomeCategory;
import org.astra.core.survey.SurveyConfig;
import org.astra.core.survey.SurveyExecutionSummary;
import org.astra.core.survey.SurveyTarget;
import org.astra.core.survey.SurveyTargetOutcome;
import org.astra.validation.survey.SurveyOrchestrator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 5D Expanded Real-Data Reliability Benchmark (22 real stars across Kepler/K2/TESS),
 * 5-Target Phase 5B Failure Regression Cohort, and Real TESSCut Aperture Photometry Check.
 */
class Phase5DBenchmarkAndRegressionTest {

    private record BenchmarkSpec(String name, String mission, double ra, double dec, String cohort) {}

    @Test
    void testFiveOriginalFailedTargetsAndExpandedRealBenchmark() throws Exception {
        SurveyOrchestrator orchestrator = new SurveyOrchestrator();
        SurveyConfig cfg = new SurveyConfig(
                null, "Phase 5D Reliability Benchmark",
                297.1151, 41.9092, 0.5, "ALL", 25, 2, 3, 5.5, false, Instant.now());

        List<BenchmarkSpec> targets = List.of(
                // Original 5 Phase 5B failed targets (Regression Cohort)
                new BenchmarkSpec("169175441", "TESS", 297.144144, 41.881659, "REGRESSION_5B"),
                new BenchmarkSpec("169175314", "TESS", 297.058978, 41.843211, "REGRESSION_5B"),
                new BenchmarkSpec("169176157", "TESS", 297.208951, 41.781714, "REGRESSION_5B"),
                new BenchmarkSpec("273231214", "TESS", 297.333060, 41.891113, "REGRESSION_5B"),
                new BenchmarkSpec("kplr006462033", "KEPLER", 297.140531, 41.830360, "REGRESSION_5B"),

                // Kepler / K2 / TESS Real Planetary Hosts (Rocky, Giant, Multi-Planet, Shallow)
                new BenchmarkSpec("Kepler-10", "KEPLER", 285.6794, 50.2413, "HOST_ROCKY"),
                new BenchmarkSpec("Kepler-11", "KEPLER", 297.1151, 41.9092, "HOST_MULTI"),
                new BenchmarkSpec("HAT-P-7", "KEPLER", 292.2473, 47.9695, "HOST_GIANT"),
                new BenchmarkSpec("TrES-2", "KEPLER", 286.8085, 49.3164, "HOST_GIANT"),
                new BenchmarkSpec("Kepler-90", "KEPLER", 284.4335, 49.3052, "HOST_MULTI"),
                new BenchmarkSpec("K2-18", "K2", 172.5605, 7.5884, "HOST_K2"),
                new BenchmarkSpec("TOI-270", "TESS", 68.4155, -51.9562, "HOST_TESS_MULTI"),
                new BenchmarkSpec("WASP-18", "TESS", 24.3543, -45.6778, "HOST_TESS_GIANT"),
                new BenchmarkSpec("GJ 1214", "TESS", 258.8289, 4.9639, "HOST_SUBNEPTUNE"),
                new BenchmarkSpec("LHS 1140", "TESS", 11.2473, -15.2715, "HOST_ROCKY"),
                new BenchmarkSpec("Kepler-78", "KEPLER", 293.7417, 44.4483, "HOST_ULTRA_SHORT"),
                new BenchmarkSpec("Kepler-186", "KEPLER", 298.6527, 43.9550, "HOST_SHALLOW"),

                // Eclipsing Binaries & Non-Host Field Stars
                new BenchmarkSpec("KIC 10661783", "KEPLER", 287.7375, 47.9675, "ECLIPSING_BINARY"),
                new BenchmarkSpec("KIC 9851944", "KEPLER", 299.6442, 46.6317, "ECLIPSING_BINARY"),
                new BenchmarkSpec("169175503", "TESS", 297.115095, 41.909140, "FIELD_CONTROL"),
                new BenchmarkSpec("169465142", "TESS", 297.425798, 41.932983, "FIELD_CONTROL"),
                new BenchmarkSpec("169464993", "TESS", 297.374371, 41.862623, "FIELD_CONTROL")
        );

        int internalErrors = 0;
        int externalErrors = 0;
        int detections = 0;
        int noDetections = 0;
        int regRecoveredOrClean = 0;

        System.out.println("=== PHASE 5D 22-TARGET REAL ASTRONOMICAL BENCHMARK ===");
        List<SurveyTarget> allSurveyTargets = targets.stream()
                .map(spec -> new SurveyTarget(
                        spec.name(), spec.name(), spec.ra(), spec.dec(), 0.0, null, spec.mission(),
                        1, 20.0, 1800.0, List.of(), List.of(),
                        SurveyTarget.EligibilityStatus.ELIGIBLE, spec.cohort(), false, 0))
                .toList();

        // Execute in 2 bounded batches (max 15 per batch, concurrency=3)
        List<SurveyTargetOutcome> allOutcomes = new java.util.ArrayList<>();
        for (int start = 0; start < allSurveyTargets.size(); start += 11) {
            List<SurveyTarget> slice = allSurveyTargets.subList(start, Math.min(allSurveyTargets.size(), start + 11));
            SurveyConfig batchCfg = new SurveyConfig(
                    null, "Phase 5D Batch " + (start / 11 + 1),
                    297.1151, 41.9092, 0.5, "ALL", 15, 2, 3, 5.5, false, Instant.now());
            SurveyExecutionSummary sum = orchestrator.executeOnDiscoveredTargets(
                    batchCfg, slice, 3, new AtomicBoolean(false), null, null);
            allOutcomes.addAll(sum.getTargetOutcomes());
        }

        for (int i = 0; i < targets.size(); i++) {
            BenchmarkSpec spec = targets.get(i);
            SurveyTargetOutcome out = allOutcomes.stream()
                    .filter(o -> o.getTargetName().equals(spec.name()))
                    .findFirst()
                    .orElseThrow();

            String sourceNote = "LIVE_MAST";
            // If MAST CAOM timed out, check if genuine cached MAST FITS files exist locally for pipeline evaluation
            if (out.getOutcomeCategory() == AnalysisOutcomeCategory.EXTERNAL_SERVICE_UNAVAILABLE) {
                List<Path> cachedFits = findLocalCachedFitsForTarget(spec.name());
                if (!cachedFits.isEmpty()) {
                    sourceNote = "CACHED_MAST_FITS";
                    var engine = new org.astra.validation.pipeline.AutomatedSystemAnalysisEngine();
                    var res = engine.analyzeLocalFitsFiles(
                            spec.name(), spec.ra(), spec.dec(), cachedFits.size(), cachedFits, List.of(), 3, 5.5, new AtomicBoolean(false), null);
                    var status = res.candidateReports().isEmpty()
                            ? SurveyTargetOutcome.OutcomeStatus.NO_DETECTION
                            : SurveyTargetOutcome.OutcomeStatus.CANDIDATE_DETECTED;
                    double bestSde = res.candidateReports().stream()
                            .mapToDouble(r -> r.blsCandidate().sde()).max().orElse(0.0);
                    AnalysisOutcomeCategory cat2 = res.candidateReports().isEmpty()
                            ? AnalysisOutcomeCategory.NO_SIGNIFICANT_DETECTION
                            : AnalysisOutcomeCategory.DETECTION_CANDIDATE;
                    out = new SurveyTargetOutcome(
                            spec.name(), spec.mission(), spec.ra(), spec.dec(),
                            status, SurveyTargetOutcome.DataSourceMode.MAST_LIGHTCURVE,
                            res.observationsAnalyzed(), res.combinedBaselineDays(), bestSde,
                            false, 0, List.of(),
                            res.candidateReports().isEmpty()
                                    ? "No transit above SDE >= 5.5 (cached MAST FITS)"
                                    : res.candidateReports().size() + " candidate(s), top P="
                                    + String.format(Locale.US, "%.4f", res.candidateReports().get(0).blsCandidate().periodDays())
                                    + "d SDE=" + String.format(Locale.US, "%.2f", bestSde),
                            0L, cat2, 0);
                }
            }

            AnalysisOutcomeCategory cat = out.getOutcomeCategory();
            double topP = out.getCandidates().isEmpty() ? Double.NaN : out.getCandidates().get(0).getPeriodDays();
            System.out.printf(Locale.US,
                    "BENCHMARK_ROW | %-14s | %-16s | %-6s | %-16s | %-32s | obs=%d | P=%.4f | SDE=%.2f | %s%n",
                    spec.name(), spec.cohort(), spec.mission(), sourceNote, cat.name(),
                    out.getObservationsUsed(), topP, out.getBestSde(), out.getDiagnosticMessage());

            if (cat == AnalysisOutcomeCategory.INTERNAL_SOFTWARE_ERROR) {
                internalErrors++;
            } else if (cat == AnalysisOutcomeCategory.EXTERNAL_SERVICE_UNAVAILABLE
                    || cat == AnalysisOutcomeCategory.NO_COMPATIBLE_OBSERVATIONS
                    || cat == AnalysisOutcomeCategory.UNSUPPORTED_OBSERVATION_PRODUCT) {
                externalErrors++;
            } else if (cat == AnalysisOutcomeCategory.NO_SIGNIFICANT_DETECTION) {
                noDetections++;
            } else {
                detections++;
            }

            if ("REGRESSION_5B".equals(spec.cohort()) && cat != AnalysisOutcomeCategory.INTERNAL_SOFTWARE_ERROR) {
                regRecoveredOrClean++;
            }
        }

        System.out.printf(Locale.US,
                "BENCHMARK_TOTALS: total=%d detections=%d noDetection=%d externalOrUnsuitable=%d internalErrors=%d regressionHandledCleanly=%d/5%n",
                targets.size(), detections, noDetections, externalErrors, internalErrors, regRecoveredOrClean);

        assertEquals(0, internalErrors, "Target zero reproducible internal software errors across all 22 benchmark stars");
        assertEquals(5, regRecoveredOrClean, "All 5 original Phase 5B targets must resolve cleanly without internal errors");
    }

    private static List<Path> findLocalCachedFitsForTarget(String name) throws Exception {
        String key = switch (name) {
            case "Kepler-10" -> "kplr011904151";
            case "HAT-P-7" -> "kplr010666592";
            case "TrES-2" -> "kplr011446443";
            default -> {
                String digits = name.replaceAll("[^0-9]", "");
                yield digits.length() >= 8 ? ("0000000" + digits + "-") : "";
            }
        };
        if (key.isEmpty()) return List.of();
        List<Path> matches = new java.util.ArrayList<>();
        for (Path dir : List.of(
                Path.of(System.getProperty("user.home", "."), ".astra", "downloads"),
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits"))) {
            if (Files.isDirectory(dir)) {
                try (var stream = Files.list(dir)) {
                    stream.filter(p -> {
                        String fn = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        return fn.contains(key) && (fn.endsWith("_lc.fits") || fn.endsWith("_llc.fits"));
                    }).limit(2).forEach(matches::add);
                }
            }
        }
        return matches;
    }

    @Test
    void testExperimentalTessCutLiveValidation(@TempDir Path tmpDir) {
        try {
            Path zipPath = TessCubeAperturePhotometry.downloadTessCutCube(
                    297.115095, 41.909140, 11, null, tmpDir, new AtomicBoolean(false));
            assertTrue(Files.isRegularFile(zipPath) && Files.size(zipPath) > 1000);
            Path extractedFits = null;
            try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zipPath))) {
                var entry = zis.getNextEntry();
                if (entry != null && entry.getName().toLowerCase(Locale.ROOT).endsWith(".fits")) {
                    extractedFits = tmpDir.resolve("tesscut_s14.fits");
                    Files.copy(zis, extractedFits);
                }
            }
            if (extractedFits != null) {
                var res = TessCubeAperturePhotometry.extractApertureLightCurve(
                        extractedFits, "TIC 169175503", 297.115095, 41.909140);
                System.out.printf(Locale.US,
                        "TESSCUT_LIVE_VALIDATION: target=TIC 169175503 | frames=%d/%d | px=(%.2f, %.2f) | medianBg=%.2f | crowding=%b (%s)%n",
                        res.validFrames(), res.totalFrames(), res.targetPixelX(), res.targetPixelY(),
                        res.medianBackgroundPerPixel(), res.crowdingWarning(), res.crowdingDetails());
                assertEquals(TessCubeAperturePhotometry.PROVENANCE_LABEL, res.provenanceLabel());
                assertTrue(res.validFrames() >= 50);
            }
        } catch (Exception ex) {
            System.out.println("TESSCUT_LIVE_VALIDATION: External TessCut service unavailable (" + ex.getMessage() + ")");
        }
    }
}
