package org.astra.validation;

import org.astra.astronomy.model.Mission;
import org.astra.astronomy.model.ObservationMetadata;
import org.astra.core.bls.BlsConfig;
import org.astra.core.bls.BoxLeastSquaresAnalyzer;
import org.astra.core.characterization.CharacterizationAssumptions;
import org.astra.core.characterization.MeasuredParameter;
import org.astra.core.characterization.PlanetaryCharacterizationEngine;
import org.astra.core.characterization.StellarParameters;
import org.astra.core.model.LightCurve;
import org.astra.core.pipeline.AnalysisOutcomeCategory;
import org.astra.core.preprocessing.LightCurvePreprocessor;
import org.astra.core.preprocessing.PreprocessingConfig;
import org.astra.core.survey.SurveyTargetOutcome;
import org.astra.core.transit.ExposureIntegrationConfig;
import org.astra.core.transit.PhysicalTransitFitter;
import org.astra.core.transit.TransitFitConfig;
import org.astra.validation.vetting.TransitVettingEngine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 5D Numerical & Processing Edge-Case Reliability Tests.
 * Verifies that malformed, noisy, gapped, constant, duplicate-timestamp, and
 * insufficient-coverage inputs produce controlled, scientifically honest outcomes
 * rather than uncontrolled exceptions.
 */
class Phase5DNumericalEdgeCasesTest {

    private final LightCurvePreprocessor preprocessor = new LightCurvePreprocessor();
    private final BoxLeastSquaresAnalyzer bls = new BoxLeastSquaresAnalyzer();
    private final PhysicalTransitFitter fitter = new PhysicalTransitFitter();
    private final PlanetaryCharacterizationEngine charEngine = new PlanetaryCharacterizationEngine();
    private final TransitVettingEngine vettingEngine = new TransitVettingEngine();

    @Test
    void testNaNInfinityAndDuplicateTimestampsHandledCleanly() {
        int n = 180;
        double[] t = new double[n];
        double[] f = new double[n];
        double[] e = new double[n];
        for (int i = 0; i < n; i++) {
            t[i] = 2455000.0 + (i / 2) * 0.04; // intentional duplicate timestamps!
            f[i] = 1.0;
            e[i] = 0.0005;
        }
        f[5] = Double.NaN;
        f[15] = Double.POSITIVE_INFINITY;
        e[25] = Double.NaN;
        t[35] = Double.NaN;

        LightCurve nanLc = new LightCurve("EDGE_NAN", t, f, e);
        assertThrows(SecurityException.class,
                () -> preprocessor.process(nanLc, PreprocessingConfig.defaultTransitPreserving()),
                "NumericalBoundsValidator must reject non-finite NaN/Inf values");

        // Now verify duplicate finite timestamps are handled cleanly without crashing
        f[5] = 1.0;
        f[15] = 1.0;
        e[25] = 0.0005;
        t[35] = t[34];
        LightCurve dupLc = new LightCurve("EDGE_DUP", t, f, e);
        var prep = preprocessor.process(dupLc, PreprocessingConfig.defaultTransitPreserving());
        assertNotNull(prep);
        assertTrue(prep.getDetrendedLightCurve().size() >= 20);

        BlsConfig cfg = new BlsConfig(0.5, 1.5, 0.5, 12.0, 10, 200, 4.0, 2000, 3, 3, 3, 2);
        var periodogram = bls.analyze(prep.getDetrendedLightCurve(), cfg, null, null);
        assertNotNull(periodogram);
    }

    @Test
    void testNearConstantFluxAndExtremeNoiseDoNotCrash() {
        int n = 250;
        double[] t = new double[n];
        double[] f = new double[n];
        double[] e = new double[n];
        Random rng = new Random(42);
        for (int i = 0; i < n; i++) {
            t[i] = 2455000.0 + i * 0.05;
            f[i] = 1.0; // exact constant flux
            e[i] = 1e-6;
        }
        LightCurve constLc = new LightCurve("EDGE_CONST", t, f, e);
        var prepConst = preprocessor.process(constLc, PreprocessingConfig.defaultTransitPreserving());
        BlsConfig cfg = new BlsConfig(0.5, 4.0, 0.5, 12.0, 10, 200, 4.0, 2000, 3, 3, 3, 2);
        var blsConst = bls.analyze(prepConst.getDetrendedLightCurve(), cfg, null, null);
        assertNotNull(blsConst);
        if (!blsConst.getCandidates().isEmpty()) {
            assertTrue(blsConst.getTopCandidate().sde() < 6.5 || !Double.isFinite(blsConst.getTopCandidate().sde()),
                    "Constant flux should not yield a strong transit detection");
        }

        // Extreme noise + large 15-day gap + irregular cadence
        double[] tNoisy = new double[n];
        double[] fNoisy = new double[n];
        double[] eNoisy = new double[n];
        for (int i = 0; i < n; i++) {
            tNoisy[i] = 2455000.0 + i * 0.05 + (i > n / 2 ? 15.0 : 0.0) + rng.nextDouble() * 0.01;
            fNoisy[i] = 1.0 + rng.nextGaussian() * 0.15;
            eNoisy[i] = 0.15;
        }
        LightCurve noisyLc = new LightCurve("EDGE_NOISY_GAP", tNoisy, fNoisy, eNoisy);
        var prepNoisy = preprocessor.process(noisyLc, PreprocessingConfig.defaultTransitPreserving());
        var blsNoisy = bls.analyze(prepNoisy.getDetrendedLightCurve(), cfg, null, null);
        assertNotNull(blsNoisy);
    }

    @Test
    void testMissingStellarParametersAndPhysicalFitEdgeCase() {
        int n = 300;
        double[] t = new double[n];
        double[] f = new double[n];
        double[] e = new double[n];
        for (int i = 0; i < n; i++) {
            t[i] = 2455000.0 + i * 0.04;
            double phase = ((t[i] - 2455000.5) % 2.5) / 2.5;
            boolean inTr = Math.abs(phase) < 0.03 || Math.abs(phase - 1.0) < 0.03;
            f[i] = inTr ? 0.996 : 1.0;
            e[i] = 0.0005;
        }
        LightCurve lc = new LightCurve("EDGE_MISSING_STAR", t, f, e);
        var prep = preprocessor.process(lc, PreprocessingConfig.defaultTransitPreserving());
        BlsConfig cfg = new BlsConfig(1.0, 5.0, 0.5, 12.0, 10, 250, 4.0, 3000, 3, 3, 3, 2);
        var periodogram = bls.analyze(prep.getDetrendedLightCurve(), cfg, null, null);
        assertFalse(periodogram.getCandidates().isEmpty());
        var cand = periodogram.getTopCandidate();

        StellarParameters missingStar = new StellarParameters(
                "EDGE_MISSING_STAR", "EDGE_MISSING_STAR", null, null,
                0.0, 0.0, Double.NaN, StellarParameters.CatalogSourceType.USER_OR_SYNTHETIC,
                "UNAVAILABLE", "2026-11-29T00:00:00Z",
                MeasuredParameter.unavailable("R_sun"),
                MeasuredParameter.unavailable("M_sun"),
                MeasuredParameter.unavailable("K"),
                MeasuredParameter.unavailable("log(L_sun)"),
                MeasuredParameter.unavailable("dex"),
                MeasuredParameter.unavailable("dex"));
        var assumptions = new CharacterizationAssumptions(
                0.0, CharacterizationAssumptions.REDISTRIBUTION_FULL_UNIFORM, "Uniform", true, 2000, 42L);
        var charRes = charEngine.characterize(
                "EDGE_MISSING_STAR", cand, missingStar, assumptions, null);
        assertNotNull(charRes);
        assertFalse(charRes.planetRadiusEarthMonteCarlo().isAvailable(),
                "Missing stellar radius must yield unavailable (NaN) Rp rather than fabricated number");

        TransitFitConfig fitCfg = new TransitFitConfig(
                ExposureIntegrationConfig.instantaneous(),
                TransitFitConfig.LimbDarkeningFitMode.CONSTRAINED_GAUSSIAN_PRIOR,
                0.40, 0.26, 0.08, Double.NaN, Double.NaN, 0.0, true, 400, 1e-6, 3.5);
        var fitRes = fitter.fit(prep.getDetrendedLightCurve(), cand, fitCfg, null, null);
        assertNotNull(fitRes);
        ObservationMetadata meta = new ObservationMetadata(
                "EDGE_MISSING_STAR", Mission.KEPLER, "EDGE_MISSING_STAR",
                0.0, 0.0, Double.NaN, "SAP_FLUX", "e-/s", "BJD", "TDB", "d",
                2454833.0, 0.0, 2455000.0, 2455012.0, n, n, 1765.0, 1765.0, "LONG", 1.0);
        var vet = vettingEngine.vetCandidate(prep.getDetrendedLightCurve(), meta, cand, fitRes, charRes);
        assertNotNull(vet);
    }

    @Test
    void testOutcomeCategoryDistinguishesNonDetectionFromFailures() {
        var noDet = new SurveyTargetOutcome("T1", "TESS", 10.0, 10.0,
                SurveyTargetOutcome.OutcomeStatus.NO_DETECTION, SurveyTargetOutcome.DataSourceMode.MAST_LIGHTCURVE,
                2, 50.0, 4.2, false, 0, List.of(), "No periodic transit above SDE >= 5.5", 500);
        assertEquals(AnalysisOutcomeCategory.NO_SIGNIFICANT_DETECTION, noDet.getOutcomeCategory());
        assertFalse(noDet.getOutcomeCategory().isNonAnalysisOutcome());

        var netFail = new SurveyTargetOutcome("T2", "TESS", 10.0, 10.0,
                SurveyTargetOutcome.OutcomeStatus.FAILED, SurveyTargetOutcome.DataSourceMode.NONE,
                0, 0.0, 0.0, false, 0, List.of(), "request timed out", 500);
        assertEquals(AnalysisOutcomeCategory.EXTERNAL_SERVICE_UNAVAILABLE, netFail.getOutcomeCategory());
        assertTrue(netFail.getOutcomeCategory().isNonAnalysisOutcome());

        var noObs = new SurveyTargetOutcome("T3", "KEPLER", 10.0, 10.0,
                SurveyTargetOutcome.OutcomeStatus.FAILED, SurveyTargetOutcome.DataSourceMode.NONE,
                0, 0.0, 0.0, false, 0, List.of(), "No compatible Kepler/K2/TESS time-series FITS observations found", 500);
        assertEquals(AnalysisOutcomeCategory.NO_COMPATIBLE_OBSERVATIONS, noObs.getOutcomeCategory());
    }
}
