package org.astra.desktop;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.astra.astronomy.fits.FitsLightCurveReader;
import org.astra.astronomy.skyvision.SkyVisionCatalogClient;
import org.astra.astronomy.skyvision.SkyVisionService;
import org.astra.core.bls.BlsConfig;
import org.astra.core.bls.BoxLeastSquaresAnalyzer;
import org.astra.core.characterization.*;
import org.astra.core.pipeline.AnalysisOutcomeCategory;
import org.astra.core.preprocessing.LightCurvePreprocessor;
import org.astra.core.preprocessing.PreprocessingConfig;
import org.astra.core.survey.*;
import org.astra.core.transit.ExposureIntegrationConfig;
import org.astra.core.transit.PhysicalTransitFitter;
import org.astra.core.transit.TransitFitConfig;
import org.astra.desktop.export.AstraPdfReportGenerator;
import org.astra.desktop.state.AstraState;
import org.astra.storage.PersistenceModels;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 6 Release Verification:
 * - All 4 Scientific PDF Report Types (Individual, Sky Vision, Survey, Comparison)
 * - Performance Profiling (Catalog, FITS, Preprocessing, BLS, Physical Fit, Memory)
 * - Detection Threshold Audit & CSV Formula Injection Neutralization
 */
class Phase6ReleaseAndPdfTest {

    @Test
    void testPdfReportsPerformanceAndSecurity(@TempDir Path tmpDir) throws Exception {
        Runtime rt = Runtime.getRuntime();
        long memBefore = rt.totalMemory() - rt.freeMemory();

        // 1. Profile Catalog Load
        long t0 = System.nanoTime();
        var catalog = new SkyVisionCatalogClient().getAllCatalogRecords(false);
        long catalogMs = (System.nanoTime() - t0) / 1_000_000L;

        // 2. Profile Real Kepler-10 FITS Ingestion + Preprocessing + BLS + Physical Fit
        Path fitsPath = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits");
        t0 = System.nanoTime();
        var ds = new FitsLightCurveReader().read(fitsPath);
        long fitsMs = (System.nanoTime() - t0) / 1_000_000L;

        t0 = System.nanoTime();
        var prep = new LightCurvePreprocessor().process(ds.getLightCurve(), PreprocessingConfig.defaultTransitPreserving());
        long prepMs = (System.nanoTime() - t0) / 1_000_000L;

        t0 = System.nanoTime();
        var periodogram = new BoxLeastSquaresAnalyzer().analyze(
                prep.getDetrendedLightCurve(), BlsConfig.defaultShortPeriodSearch(), null, null);
        long blsMs = (System.nanoTime() - t0) / 1_000_000L;

        t0 = System.nanoTime();
        var fit = new PhysicalTransitFitter().fit(
                prep.getDetrendedLightCurve(), periodogram.getTopCandidate(),
                new TransitFitConfig(new ExposureIntegrationConfig(1625.35, 11, true, 0.5),
                        TransitFitConfig.LimbDarkeningFitMode.CONSTRAINED_GAUSSIAN_PRIOR,
                        0.40, 0.26, 0.08, Double.NaN, Double.NaN, 0.0, true, 400, 1e-6, 3.5),
                null, null);
        long fitMs = (System.nanoTime() - t0) / 1_000_000L;

        AstraState state = new AstraState();
        state.setDataset(ds);
        state.setSourceFilePath(fitsPath);
        state.setPreprocessed(prep);
        state.setPeriodogram(periodogram);
        state.setModelingAndVettingResults(fit, null, null, null);

        // 3. Individual Analysis PDF
        Path indPdf = tmpDir.resolve("kepler10_analysis.pdf");
        AstraPdfReportGenerator.exportIndividualAnalysisPdf(state, indPdf);
        assertTrue(Files.size(indPdf) > 5000);
        try (PDDocument doc = Loader.loadPDF(indPdf.toFile())) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }

        // 4. Sky Vision PDF
        SkyVisionService sv = new SkyVisionService();
        var svImg = sv.loadImage(Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler90_field_dss2_red.fits"));
        var svRes = sv.identifyExoplanetsInImage(svImg, 0.02, true);
        Path skyPdf = tmpDir.resolve("kepler90_skyvision.pdf");
        AstraPdfReportGenerator.exportSkyVisionPdf(svRes, skyPdf);
        assertTrue(Files.size(skyPdf) > 2000);

        // 5. Survey PDF + Threshold Audit + CSV Formula Injection Check
        SurveyCandidateResult weakCand = new SurveyCandidateResult(
                "c1", "s1", "=CMD|'/C calc'!A0", "TESS", 10.0, 10.0, 1,
                1.2, 2459000.0, 1.5, 500.0, 5.85, 6.0, 1.5, 0.02, 1200.0,
                0.5, 0.4, 0.5, SurveyCandidateResult.VettingCategory.TRANSIT_LIKE,
                "Weak signal", SurveyCandidateResult.CatalogMatchStatus.UNCATALOGED_CANDIDATE,
                null, Double.NaN, "TEST");
        SurveyTargetOutcome weakOut = new SurveyTargetOutcome(
                "=CMD|'/C calc'!A0", "TESS", 10.0, 10.0,
                SurveyTargetOutcome.OutcomeStatus.CANDIDATE_DETECTED,
                SurveyTargetOutcome.DataSourceMode.MAST_LIGHTCURVE, 1, 27.0, 5.85,
                false, 0, List.of(weakCand), "Marginal SDE=5.85", 100L);
        assertEquals(AnalysisOutcomeCategory.ADDITIONAL_VERIFICATION_REQUIRED, weakOut.getOutcomeCategory(),
                "Signals with SDE < 7.0 must require additional verification rather than primary DETECTION_CANDIDATE");

        SurveyConfig scfg = SurveyConfig.defaults("Phase 6 Audit Field", 297.1151, 41.9092, 0.25);
        assertEquals(6.5, scfg.getMinSdeThreshold(), 1e-6);
        SurveyExecutionSummary sum = new SurveyExecutionSummary(
                scfg, Instant.now(), Instant.now(), 1200L, false,
                1, 1, 1, 0, 1, 0, 0, 0, 0, 1, List.of(), List.of(weakOut), List.of(weakCand));
        Path survPdf = tmpDir.resolve("survey_report.pdf");
        AstraPdfReportGenerator.exportSurveyPdf(sum, survPdf);
        assertTrue(Files.size(survPdf) > 1500);

        Path csvOut = tmpDir.resolve("formula_safe.csv");
        SurveyResultExporter.exportCsv(sum, csvOut);
        String csvText = Files.readString(csvOut);
        assertTrue(csvText.contains("\"'=CMD"), "CSV export must neutralize formula injection prefix '='");

        // 6. Comparative Session PDF
        var sessA = new PersistenceModels.SavedAnalysisSession(
                "sA", "Kepler-10 Run A", "KIC 11904151", "KEPLER", "k10.fits", null, "abc", 100L,
                4058, 88.7, "{}", "{}", "VETTED", "COMPLETED", "Test", "None", "{}", Instant.now(), Instant.now(), List.of());
        var sessB = new PersistenceModels.SavedAnalysisSession(
                "sB", "Kepler-10 Run B", "KIC 11904151", "KEPLER", "k10.fits", null, "abc", 100L,
                4058, 88.7, "{}", "{}", "VETTED", "COMPLETED", "Test", "None", "{}", Instant.now(), Instant.now(), List.of());
        Path cmpPdf = tmpDir.resolve("comparison.pdf");
        AstraPdfReportGenerator.exportSessionComparisonPdf(sessA, sessB, cmpPdf);
        assertTrue(Files.size(cmpPdf) > 1500);

        long memAfter = rt.totalMemory() - rt.freeMemory();
        System.out.printf(Locale.US,
                "PHASE6_PERF_METRICS: catalogRecords=%d (%dms) | fitsIngest=%dms | preprocess=%dms | bls=%dms | physicalFit=%dms | heapDeltaMB=%.1f%n",
                catalog.size(), catalogMs, fitsMs, prepMs, blsMs, fitMs, (memAfter - memBefore) / (1024.0 * 1024.0));
    }
}
