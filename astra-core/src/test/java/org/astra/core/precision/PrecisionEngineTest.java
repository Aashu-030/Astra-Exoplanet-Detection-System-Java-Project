package org.astra.core.precision;

import org.astra.core.bls.BlsConfig;
import org.astra.core.characterization.MeasuredParameter;
import org.astra.core.characterization.StellarParameters;
import org.astra.core.model.LightCurve;
import org.astra.core.transit.ExposureIntegrationConfig;
import org.astra.core.transit.LimbDarkenedTransitModel;
import org.astra.core.transit.TransitModelParameters;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class PrecisionEngineTest {

    private static LightCurve buildSyntheticTransitCurve(double periodDays, double t0, double rpRs, int flares) {
        int n = 900;
        double[] t = new double[n];
        double[] f = new double[n];
        double[] e = new double[n];
        TransitModelParameters params = new TransitModelParameters(
                periodDays, t0, rpRs, 11.0, 0.30, 0.40, 0.25, 1.0, 0.0,
                TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF);
        ExposureIntegrationConfig expCfg = ExposureIntegrationConfig.keplerLongCadenceDefault();
        Random rng = new Random(12345L);
        for (int i = 0; i < n; i++) {
            t[i] = 2459000.0 + i * (25.0 / n);
            double trend = 1.0 + 0.0015 * Math.sin(2.0 * Math.PI * (t[i] - t[0]) / 6.5);
            double transit = LimbDarkenedTransitModel.evaluateAtTime(t[i], params, expCfg);
            f[i] = trend * transit + rng.nextGaussian() * 0.00035;
            e[i] = 0.00035;
        }
        // Inject positive stellar flares
        for (int k = 0; k < flares; k++) {
            int idx = 100 + k * 170;
            if (idx + 1 < n) {
                f[idx] += 0.015;
                f[idx + 1] += 0.006;
            }
        }
        return new LightCurve("SYNTH-TLS-1", t, f, e);
    }

    @Test
    void adaptivePreprocessorMasksFlaresAndEstimatesBeta() {
        LightCurve raw = buildSyntheticTransitCurve(3.14, 2459001.2, 0.08, 3);
        AdaptiveLightCurvePreprocessor pre = new AdaptiveLightCurvePreprocessor();
        AdaptiveLightCurvePreprocessor.AdaptiveResult res = pre.preprocess(raw, 18.0, 3.14, 2459001.2, 2.5);
        assertTrue(res.flaresMasked() >= 3, "Expected injected flares to be masked");
        assertTrue(res.redNoiseBeta() >= 1.0 && res.redNoiseBeta() <= 4.0);
        assertTrue(res.cdppPpm() > 50.0);
    }

    @Test
    void tlsAndPrecisionModesRecoverInjectedPlanet() {
        double truePeriod = 3.1415;
        LightCurve raw = buildSyntheticTransitCurve(truePeriod, 2459001.2, 0.085, 2);
        StellarParameters star = new StellarParameters(
                "SYNTH-TLS-1", "SYNTH-TLS-1", null, null, 290.0, 45.0, 0.0,
                StellarParameters.CatalogSourceType.USER_OR_SYNTHETIC, "SYNTH", "2026-11-29T00:00:00Z",
                MeasuredParameter.ofSymmetric(1.0, 0.04, "R_sun", "SYNTH"),
                MeasuredParameter.ofSymmetric(1.0, 0.05, "M_sun", "SYNTH"),
                MeasuredParameter.ofSymmetric(5750.0, 120.0, "K", "SYNTH"),
                MeasuredParameter.unavailable("dex"),
                MeasuredParameter.ofSymmetric(4.44, 0.05, "dex", "SYNTH"),
                MeasuredParameter.ofSymmetric(0.0, 0.05, "dex", "SYNTH"));
        PrecisionPipelineEngine engine = new PrecisionPipelineEngine();
        BlsConfig cfg = new BlsConfig(1.0, 10.0, 0.5, 6.0, 10, 200, 3.0, 15000, 3, 5, 3, 2);
        MlCandidateVettingModel ml = MlCandidateVettingModel.loadBundledKeplerDr25Model();
        assertEquals(24, ml.getTrees().size());
        assertTrue(ml.isEnabledByDefault());
        assertTrue(ml.getHeldOutPrAuc() > 0.70);
        assertTrue(ml.getHeldOutBrier() < 0.15);

        PrecisionPipelineEngine.PrecisionAnalysisReport rapid = engine.analyze(
                raw, star, AnalysisMode.RAPID_SCAN, cfg, ml);
        PrecisionPipelineEngine.PrecisionAnalysisReport deep = engine.analyze(
                raw, star, AnalysisMode.DEEP_RESEARCH, cfg, ml);

        assertEquals(truePeriod, rapid.bestPeriodDays(), 0.04, "RAPID_SCAN should recover period");
        assertEquals(truePeriod, deep.bestPeriodDays(), 0.03, "DEEP_RESEARCH should recover period");
        assertTrue(deep.tlsSde() >= 6.0, "TLS SDE should be strong: " + deep.tlsSde());
        assertNotNull(deep.physicalFit());
        assertNotNull(deep.posterior());
        assertTrue(deep.posterior().rHatMax() < 1.25, "MCMC R-hat should converge: " + deep.posterior().rHatMax());
        assertTrue(deep.posterior().minEss() >= 5.0);
        assertNotNull(deep.mlVetting());

        HybridTransitDetector hybrid = new HybridTransitDetector();
        LightCurve detrended = new AdaptiveLightCurvePreprocessor().preprocess(raw, 18.0).detrendedCurve();
        HybridTransitDetector.HybridResult hRes = hybrid.detect(detrended, star, cfg, ml);
        assertFalse(hRes.candidates().isEmpty());
        assertEquals(truePeriod, hRes.candidates().get(0).periodDays(), 0.03);
        assertEquals("DETECTION_CANDIDATE", hRes.candidates().get(0).disposition());
    }
}
