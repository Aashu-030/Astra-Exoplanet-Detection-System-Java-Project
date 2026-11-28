package org.astra.validation.survey;

import nom.tam.fits.Fits;
import nom.tam.fits.FitsFactory;
import nom.tam.fits.ImageHDU;
import org.astra.astronomy.survey.TessCubeAperturePhotometry;
import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.BlsConfig;
import org.astra.core.bls.BoxLeastSquaresAnalyzer;
import org.astra.core.preprocessing.LightCurvePreprocessor;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.astra.core.preprocessing.PreprocessingConfig;
import org.astra.core.survey.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 5B Scientific & Integration Validation:
 * 1. Experimental FITS image-cube aperture photometry (WCS mapping, sky annulus subtraction, quality filtering, BLS recovery).
 * 2. End-to-end wide-field autonomous survey on a genuine Kepler/TESS sky region with mixed host/non-host stars.
 */
class Phase5BValidationTest {

    @Test
    void testTessCubeAperturePhotometryExtractsTransitSignal(@TempDir Path tmpDir) throws Exception {
        Path cubePath = tmpDir.resolve("synthetic_tess_cube.fits");
        int nFrames = 140;
        int h = 11;
        int w = 11;
        float[][][] cube = new float[nFrames][h][w];
        double dtDays = 0.1; // 14-day baseline
        double periodDays = 3.5;

        for (int f = 0; f < nFrames; f++) {
            double t = f * dtDays;
            double phase = (t % periodDays) / periodDays;
            boolean inTransit = phase < 0.04 || phase > 0.96;
            double starScale = inTransit ? (1.0 - 0.008) : 1.0; // 8000 ppm transit

            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    if (f == 10 && x == 5 && y == 5) {
                        cube[f][y][x] = Float.NaN; // bad pixel frame to verify filtering
                        continue;
                    }
                    double r2 = (x - 5.0) * (x - 5.0) + (y - 5.0) * (y - 5.0);
                    double psf = 10000.0 * Math.exp(-r2 / (2.0 * 0.9 * 0.9)) * starScale;
                    double sky = 120.0 + 0.5 * Math.sin(f * 0.2);
                    cube[f][y][x] = (float) (psf + sky);
                }
            }
        }

        try (Fits fits = new Fits()) {
            ImageHDU hdu = (ImageHDU) FitsFactory.hduFactory(cube);
            hdu.getHeader().addValue("CTYPE1", "RA---TAN", "");
            hdu.getHeader().addValue("CTYPE2", "DEC--TAN", "");
            hdu.getHeader().addValue("CRVAL1", 297.1151, "");
            hdu.getHeader().addValue("CRVAL2", 41.9092, "");
            hdu.getHeader().addValue("CRPIX1", 6.0, "");
            hdu.getHeader().addValue("CRPIX2", 6.0, "");
            hdu.getHeader().addValue("CDELT1", -21.0 / 3600.0, "");
            hdu.getHeader().addValue("CDELT2", 21.0 / 3600.0, "");
            hdu.getHeader().addValue("TIMEDEL", dtDays, "");
            hdu.getHeader().addValue("BJDREFI", 2457000, "");
            hdu.getHeader().addValue("BJDREFF", 0.0, "");
            fits.addHDU(hdu);
            fits.write(cubePath.toFile());
        }

        TessCubeAperturePhotometry.AperturePhotometryResult res =
                TessCubeAperturePhotometry.extractApertureLightCurve(
                        cubePath, "SYNTH_TPF_TEST", 297.1151, 41.9092);

        assertEquals(TessCubeAperturePhotometry.PROVENANCE_LABEL, res.provenanceLabel());
        assertEquals(nFrames, res.totalFrames());
        assertEquals(nFrames - 1, res.validFrames());
        assertEquals(5.0, res.targetPixelX(), 0.1);
        assertEquals(5.0, res.targetPixelY(), 0.1);
        assertTrue(res.medianBackgroundPerPixel() > 100.0 && res.medianBackgroundPerPixel() < 140.0);

        PreprocessedLightCurve prep = new LightCurvePreprocessor().process(
                res.lightCurve(), PreprocessingConfig.defaultTransitPreserving());
        var detLc = prep.getDetrendedLightCurve();
        BlsConfig blsCfg = new BlsConfig(1.0, 6.0, 0.5, 12.0, 12, 400, 4.0, 50_000, 3, 5, 5, 4);
        var blsRes = new BoxLeastSquaresAnalyzer().analyze(detLc, blsCfg, null, null);
        assertFalse(blsRes.getCandidates().isEmpty());
        BlsCandidate top = blsRes.getCandidates().get(0);
        assertEquals(periodDays, top.periodDays(), 0.15,
                "Aperture photometry should recover injected 3.5d transit period");
    }

    @Test
    void testEndToEndWideFieldSurveyOnKepler11Region(@TempDir Path tmpDir) throws Exception {
        SurveyConfig cfg = new SurveyConfig(
                null,
                "Kepler-11 / Cygnus Validation Field",
                297.1151,
                41.9092,
                0.25,
                "ALL",
                8,
                2,
                3,
                5.5,
                false,
                Instant.now());

        SurveyOrchestrator orchestrator = new SurveyOrchestrator();
        SurveyExecutionSummary summary = orchestrator.runSurvey(
                cfg,
                3,
                new AtomicBoolean(false),
                (pct, msg) -> System.out.println("[SURVEY " + pct + "%] " + msg),
                null);

        System.out.printf(Locale.US,
                "PHASE5B_SURVEY_SUMMARY: discovered=%d eligible=%d analyzed=%d transitLike=%d verify=%d fpWarn=%d noDet=%d failed=%d recovered=%d uncataloged=%d elapsedMs=%d%n",
                summary.getDiscoveredStarsCount(),
                summary.getEligibleTargetsCount(),
                summary.getAnalyzedTargetsCount(),
                summary.getTransitLikeCount(),
                summary.getNeedsVerificationCount(),
                summary.getFalsePositiveWarningCount(),
                summary.getNoDetectionCount(),
                summary.getFailedTargetsCount(),
                summary.getRecoveredKnownPlanetsCount(),
                summary.getUncatalogedCandidatesCount(),
                summary.getElapsedMs());

        assertTrue(summary.getDiscoveredStarsCount() >= 5,
                "Expected >= 5 discovered stars in Kepler-11 wide field");
        assertTrue(summary.getAnalyzedTargetsCount() >= 5,
                "Expected >= 5 analyzed targets in Kepler-11 wide field");
        assertTrue(summary.getAnalyzedTargetsCount() <= cfg.getMaxTargets(),
                "Analyzed target count must respect maxTargets cap");
        assertTrue(summary.getNoDetectionCount() + summary.getTransitLikeCount()
                        + summary.getNeedsVerificationCount() + summary.getFalsePositiveWarningCount() >= 1,
                "Expected at least 1 successfully analyzed MAST target (detection or no-detection)");
        assertEquals(summary.getAnalyzedTargetsCount(),
                summary.getTargetOutcomes().stream()
                        .filter(o -> o.getOutcomeStatus() != SurveyTargetOutcome.OutcomeStatus.SKIPPED)
                        .count());

        Path csvOut = tmpDir.resolve("survey_validation.csv");
        Path jsonOut = tmpDir.resolve("survey_validation.json");
        SurveyResultExporter.exportCsv(summary, csvOut);
        SurveyResultExporter.exportJson(summary, jsonOut);
        assertTrue(Files.size(csvOut) > 100);
        assertTrue(Files.size(jsonOut) > 100);
        String json = Files.readString(jsonOut);
        assertTrue(json.contains("\"surveyId\""));
        assertTrue(json.contains("\"targetOutcomes\""));
    }
}
