package org.astra.validation;

import org.astra.core.bls.BlsConfig;
import org.astra.core.characterization.MeasuredParameter;
import org.astra.core.characterization.StellarParameters;
import org.astra.core.model.LightCurve;
import org.astra.core.precision.AnalysisMode;
import org.astra.core.precision.HybridTransitDetector;
import org.astra.core.precision.MlCandidateVettingModel;
import org.astra.core.precision.PrecisionPipelineEngine;
import org.astra.core.transit.ExposureIntegrationConfig;
import org.astra.core.transit.LimbDarkenedTransitModel;
import org.astra.core.transit.TransitModelParameters;

import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import java.util.stream.IntStream;

/**
 * Phase 6C Milestone 1 Quality Gate:
 * Evaluates Baseline (RAPID_SCAN) vs Corrected Hybrid (PRECISION_ANALYSIS) on a
 * separate held-out 500-target end-to-end cohort (250 planted + 250 null controls).
 */
public final class PrecisionQualityGateBenchmark {

    public static void main(String[] args) {
        int nTargets = args.length > 0 ? Integer.parseInt(args[0]) : 500;
        MlCandidateVettingModel ml = MlCandidateVettingModel.loadBundledKeplerDr25Model();
        BlsConfig cfg = new BlsConfig(1.0, 8.0, 0.8, 5.0, 6, 150, 2.0, 4000, 2, 4, 3, 1);
        StellarParameters star = new StellarParameters(
                "QG", "QG", null, null, 290.0, 45.0, 0.0,
                StellarParameters.CatalogSourceType.USER_OR_SYNTHETIC, "QG", "2026-11-29T00:00:00Z",
                MeasuredParameter.ofSymmetric(1.0, 0.04, "R_sun", "QG"),
                MeasuredParameter.ofSymmetric(1.0, 0.05, "M_sun", "QG"),
                MeasuredParameter.ofSymmetric(5778.0, 100.0, "K", "QG"),
                MeasuredParameter.unavailable("dex"),
                MeasuredParameter.ofSymmetric(4.44, 0.05, "dex", "QG"),
                MeasuredParameter.ofSymmetric(0.0, 0.05, "dex", "QG"));

        long t0 = System.currentTimeMillis();
        int[] counts = IntStream.range(0, nTargets).parallel().mapToObj(i -> {
            PrecisionPipelineEngine engine = new PrecisionPipelineEngine();
            Random rng = new Random(700_000L + i);
            boolean hasPlanet = (i % 2 == 0);
            double trueP = 1.5 + rng.nextDouble() * 4.5;
            double rpRs = hasPlanet ? (0.025 + rng.nextDouble() * 0.065) : 0.0;
            LightCurve raw = synth("QG-" + i, trueP, rpRs, rng);

            var rBase = engine.analyze(raw, star, AnalysisMode.RAPID_SCAN, cfg, ml);
            var rHyb = engine.analyze(raw, star, AnalysisMode.PRECISION_ANALYSIS, cfg, ml);

            boolean baseDet = rBase.blsSde() >= HybridTransitDetector.CALIBRATED_BLS_SDE_THRESHOLD;
            // Hybrid detection uses calibrated BLS (6.5) OR calibrated TLS (5.8); ML is advisory only!
            boolean hybDet = (rHyb.blsSde() >= HybridTransitDetector.CALIBRATED_BLS_SDE_THRESHOLD)
                    || (rHyb.tlsSde() >= HybridTransitDetector.CALIBRATED_TLS_SDE_THRESHOLD);
            boolean hybPeriodOk = !hasPlanet || (Double.isFinite(rHyb.bestPeriodDays())
                    && Math.abs(rHyb.bestPeriodDays() - trueP) / trueP < 0.02);

            return new int[]{
                    (hasPlanet && baseDet) ? 1 : 0, (!hasPlanet && baseDet) ? 1 : 0,
                    (hasPlanet && !baseDet) ? 1 : 0, (!hasPlanet && !baseDet) ? 1 : 0,
                    (hasPlanet && hybDet && hybPeriodOk) ? 1 : 0, (!hasPlanet && hybDet) ? 1 : 0,
                    (hasPlanet && !(hybDet && hybPeriodOk)) ? 1 : 0, (!hasPlanet && !hybDet) ? 1 : 0
            };
        }).reduce(new int[8], (a, b) -> {
            int[] c = new int[8];
            for (int k = 0; k < 8; k++) c[k] = a[k] + b[k];
            return c;
        });

        long elapsed = System.currentTimeMillis() - t0;
        double baseRec = (double) counts[0] / Math.max(1, counts[0] + counts[2]);
        double basePre = (double) counts[0] / Math.max(1, counts[0] + counts[1]);
        double hybRec = (double) counts[4] / Math.max(1, counts[4] + counts[6]);
        double hybPre = (double) counts[4] / Math.max(1, counts[4] + counts[5]);
        double hybFpr = (double) counts[5] / Math.max(1, counts[5] + counts[7]);
        double hybFnr = (double) counts[6] / Math.max(1, counts[4] + counts[6]);

        System.out.printf(Locale.ROOT,
                "QUALITY GATE (N=%d, %dms):%n"
                        + "  BASELINE (RAPID_SCAN):        Recall=%.4f  Precision=%.4f  (TP=%d FP=%d FN=%d TN=%d)%n"
                        + "  CORRECTED HYBRID (PRECISION): Recall=%.4f  Precision=%.4f  FPR=%.4f  FNR=%.4f  (TP=%d FP=%d FN=%d TN=%d)%n",
                nTargets, elapsed,
                baseRec, basePre, counts[0], counts[1], counts[2], counts[3],
                hybRec, hybPre, hybFpr, hybFnr, counts[4], counts[5], counts[6], counts[7]
        );
    }

    private static LightCurve synth(String id, double period, double rpRs, Random rng) {
        int n = 450;
        double[] t = new double[n];
        double[] f = new double[n];
        double[] e = new double[n];
        TransitModelParameters params = new TransitModelParameters(
                period, 2459001.0, Math.max(0.005, rpRs), 10.0, 0.3, 0.4, 0.25, 1.0, 0.0,
                TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF);
        ExposureIntegrationConfig exp = ExposureIntegrationConfig.keplerLongCadenceDefault();
        for (int i = 0; i < n; i++) {
            t[i] = 2459000.0 + i * (18.0 / n);
            double transit = rpRs > 0 ? LimbDarkenedTransitModel.evaluateAtTime(t[i], params, exp) : 1.0;
            double red = 1.0 + 0.0005 * Math.sin(2.0 * Math.PI * (t[i] - t[0]) / 5.2);
            f[i] = red * transit + rng.nextGaussian() * 0.00035;
            e[i] = 0.00035;
        }
        return new LightCurve(id, t, f, e);
    }
}
