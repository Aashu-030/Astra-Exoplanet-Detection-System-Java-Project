package org.astra.validation;

import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.BlsConfig;
import org.astra.core.bls.BoxLeastSquaresAnalyzer;
import org.astra.core.model.LightCurve;
import org.astra.core.transit.*;
import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 5D Uncertainty Calibration & Held-Out Validation Study.
 * Evaluates empirical 1-sigma coverage, bias, and interval width of PhysicalTransitFitter
 * on separate calibration and held-out synthetic transit populations with AR(1) red noise
 * and varied impact parameters.
 */
class Phase5DUncertaintyCalibrationTest {

    @Test
    void testCorrelatedNoiseBetaCalibrationOnHeldOutTransits() {
        double[] calStats = runCohort(1001L, 16);
        double[] valStats = runCohort(2026L, 16);

        System.out.printf(Locale.US,
                "CALIBRATION_COHORT (N=16): coverage=%.1f%% | meanBias=%.6f | meanSigmaK=%.6f%n",
                calStats[0] * 100.0, calStats[1], calStats[2]);
        System.out.printf(Locale.US,
                "HELD_OUT_COHORT    (N=16): coverage=%.1f%% | meanBias=%.6f | meanSigmaK=%.6f%n",
                valStats[0] * 100.0, valStats[1], valStats[2]);

        // Verify correlated-noise calibration improves over Phase 4C's 37.5% without collapsing or NaN
        assertTrue(valStats[0] >= 0.50,
                "Held-out empirical 1-sigma coverage should improve over Phase 4C 37.5% (got " + (valStats[0] * 100.0) + "%)");
        assertTrue(Double.isFinite(valStats[1]) && Math.abs(valStats[1]) < 0.01,
                "Mean Rp/R* bias must remain small (< 0.01)");
        assertTrue(Double.isFinite(valStats[2]) && valStats[2] > 0.0 && valStats[2] < 0.02,
                "Mean sigma(Rp/R*) must remain physically reasonable, not artificially inflated");
    }

    private double[] runCohort(long seed, int count) {
        Random rng = new Random(seed);
        PhysicalTransitFitter fitter = new PhysicalTransitFitter();
        BoxLeastSquaresAnalyzer bls = new BoxLeastSquaresAnalyzer();
        int covered = 0;
        double biasSum = 0.0;
        double sigmaSum = 0.0;

        for (int i = 0; i < count; i++) {
            double period = 2.4 + (i % 4) * 0.6;
            double t0 = 2455001.1;
            double kTrue = 0.08 + (i % 3) * 0.015;
            double arTrue = 8.5;
            double bTrue = 0.15 + (i % 4) * 0.15;
            var trueParams = new TransitModelParameters(
                    period, t0, kTrue, arTrue, bTrue, 0.35, 0.25, 1.0, 0.0,
                    TransitModelParameters.LimbDarkeningProvenance.CATALOG_SOURCED);

            int n = 400;
            double[] t = new double[n];
            double[] f = new double[n];
            double[] e = new double[n];
            double red = 0.0;
            double whiteSig = 0.0007;
            for (int j = 0; j < n; j++) {
                t[j] = 2455000.0 + j * 0.03;
                double mod = LimbDarkenedTransitModel.evaluateAtTime(
                        t[j], trueParams, ExposureIntegrationConfig.instantaneous());
                red = 0.65 * red + rng.nextGaussian() * 0.0005; // AR(1) correlated red noise
                f[j] = mod + red + rng.nextGaussian() * whiteSig;
                e[j] = whiteSig;
            }
            LightCurve lc = new LightCurve("CAL_" + i, t, f, e);
            BlsCandidate cand = new BlsCandidate(
                    1, period, t0, 2.2, 2.2 / (period * 24.0), kTrue * kTrue,
                    0.0001, 20.0, 0.1, 15.0, 1.0, 1.0 - kTrue * kTrue,
                    4, 25, 100.0, "PRIMARY", java.util.List.of());
            TransitFitConfig cfg = new TransitFitConfig(
                    ExposureIntegrationConfig.instantaneous(),
                    TransitFitConfig.LimbDarkeningFitMode.CONSTRAINED_GAUSSIAN_PRIOR,
                    0.35, 0.25, 0.05, arTrue, 0.5, 0.0, false, 400, 1e-6, 3.5);
            TransitFitResult res = fitter.fit(lc, cand, cfg, null, null);
            double kHat = res.fittedRadiusRatioRpOverRs().value();
            double sigK = res.fittedRadiusRatioRpOverRs().symmetricSigma();
            if (Math.abs(kHat - kTrue) <= sigK) {
                covered++;
            }
            biasSum += (kHat - kTrue);
            sigmaSum += sigK;
        }
        return new double[]{(double) covered / count, biasSum / count, sigmaSum / count};
    }
}
