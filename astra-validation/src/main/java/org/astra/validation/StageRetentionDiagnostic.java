package org.astra.validation;

import org.astra.core.bls.BlsConfig;
import org.astra.core.bls.BoxLeastSquaresAnalyzer;
import org.astra.core.characterization.MeasuredParameter;
import org.astra.core.characterization.StellarParameters;
import org.astra.core.model.LightCurve;
import org.astra.core.precision.AdaptiveLightCurvePreprocessor;
import org.astra.core.precision.MlCandidateVettingModel;
import org.astra.core.precision.TransitLeastSquaresAnalyzer;
import org.astra.core.preprocessing.LightCurvePreprocessor;
import org.astra.core.preprocessing.PreprocessingConfig;
import org.astra.core.transit.ExposureIntegrationConfig;
import org.astra.core.transit.LimbDarkenedTransitModel;
import org.astra.core.transit.TransitModelParameters;

import java.util.Locale;
import java.util.Random;

/**
 * Phase 6C Milestone 1 diagnostic: measures stage-by-stage candidate retention
 * across Preprocessing -> BLS -> TLS -> ML Vetting to pinpoint the Phase 6B recall regression.
 */
public final class StageRetentionDiagnostic {

    public static void main(String[] args) {
        int total = 200; // 100 planted planets + 100 null controls
        int planted = 0, nulls = 0;
        int blsRawPass = 0, blsAdaptivePass = 0, tlsAdaptivePass = 0;
        int hybridPassNoMlGate = 0, hybridPassWithMlGate = 0;
        int blsFp = 0, tlsFp = 0, hybridFpNoMlGate = 0, hybridFpWithMlGate = 0;

        LightCurvePreprocessor basePre = new LightCurvePreprocessor();
        AdaptiveLightCurvePreprocessor adaptPre = new AdaptiveLightCurvePreprocessor();
        BoxLeastSquaresAnalyzer bls = new BoxLeastSquaresAnalyzer();
        TransitLeastSquaresAnalyzer tls = new TransitLeastSquaresAnalyzer();
        MlCandidateVettingModel ml = MlCandidateVettingModel.loadBundledKeplerDr25Model();
        BlsConfig cfg = new BlsConfig(1.0, 8.0, 0.8, 5.0, 6, 150, 2.0, 4000, 2, 4, 3, 2);

        StellarParameters star = new StellarParameters(
                "DIAG", "DIAG", null, null, 290.0, 45.0, 0.0,
                StellarParameters.CatalogSourceType.USER_OR_SYNTHETIC, "DIAG", "2026-11-29T00:00:00Z",
                MeasuredParameter.ofSymmetric(1.0, 0.04, "R_sun", "DIAG"),
                MeasuredParameter.ofSymmetric(1.0, 0.05, "M_sun", "DIAG"),
                MeasuredParameter.ofSymmetric(5778.0, 100.0, "K", "DIAG"),
                MeasuredParameter.unavailable("dex"),
                MeasuredParameter.ofSymmetric(4.44, 0.05, "dex", "DIAG"),
                MeasuredParameter.ofSymmetric(0.0, 0.05, "dex", "DIAG"));

        for (int i = 0; i < total; i++) {
            Random rng = new Random(10000L + i);
            boolean hasPlanet = (i % 2 == 0);
            double trueP = 1.5 + rng.nextDouble() * 4.5;
            double rpRs = hasPlanet ? (0.025 + rng.nextDouble() * 0.065) : 0.0;
            LightCurve raw = synth("DIAG-" + i, trueP, rpRs, rng);

            LightCurve cBase = basePre.process(raw, PreprocessingConfig.defaultTransitPreserving()).getDetrendedLightCurve();
            LightCurve cAdapt = adaptPre.preprocess(raw, 18.0).detrendedCurve();

            var bResBase = bls.analyze(cBase, cfg, null, null);
            var bResAdapt = bls.analyze(cAdapt, cfg, null, null);
            var tResAdapt = tls.search(cAdapt, star, cfg);

            double sdeBlsBase = bResBase.getCandidates().isEmpty() ? 0.0 : bResBase.getCandidates().get(0).sde();
            double sdeBlsAdapt = bResAdapt.getCandidates().isEmpty() ? 0.0 : bResAdapt.getCandidates().get(0).sde();
            double sdeTlsAdapt = tResAdapt.topCandidates().isEmpty() ? 0.0 : tResAdapt.topCandidates().get(0).tlsSde();

            double bestSde = Math.max(sdeBlsAdapt, sdeTlsAdapt);
            double snr = !bResAdapt.getCandidates().isEmpty() ? bResAdapt.getCandidates().get(0).depthSnr() : 0.0;
            double depthPpm = !bResAdapt.getCandidates().isEmpty() ? bResAdapt.getCandidates().get(0).transitDepth() * 1e6 : 100.0;
            double dur = !bResAdapt.getCandidates().isEmpty() ? bResAdapt.getCandidates().get(0).durationHours() : 2.5;
            double p = !bResAdapt.getCandidates().isEmpty() ? bResAdapt.getCandidates().get(0).periodDays() : 2.0;
            double expectedDur = 13.0 * Math.cbrt(p / 365.25);
            double mlProb = ml.predict(new double[]{
                    Math.min(500.0, Math.max(0.0, snr)), Math.log10(Math.max(1.0, depthPpm)),
                    Math.min(50.0, dur), Math.min(10.0, dur / Math.max(0.2, expectedDur)),
                    5778.0, 1.0, 4.44, snr / Math.sqrt(Math.max(0.5, dur))
            }).probability();

            if (hasPlanet) {
                planted++;
                if (sdeBlsBase >= 6.5) blsRawPass++;
                if (sdeBlsAdapt >= 6.5) blsAdaptivePass++;
                if (sdeTlsAdapt >= 5.5) tlsAdaptivePass++;
                if (bestSde >= 6.5) hybridPassNoMlGate++;
                if (bestSde >= 6.5 && mlProb >= 0.45) hybridPassWithMlGate++;
            } else {
                nulls++;
                if (sdeBlsBase >= 6.5) blsFp++;
                if (sdeTlsAdapt >= 5.5) tlsFp++;
                if (bestSde >= 6.5) hybridFpNoMlGate++;
                if (bestSde >= 6.5 && mlProb >= 0.45) hybridFpWithMlGate++;
            }
        }

        System.out.printf(Locale.ROOT,
                "STAGE RETENTION (Planted=%d, Null=%d):%n"
                        + "  1. Baseline Pre + BLS (SDE>=6.5): TP=%d/%d (%.1f%%), FP=%d/%d%n"
                        + "  2. Adaptive Pre + BLS (SDE>=6.5): TP=%d/%d (%.1f%%)%n"
                        + "  3. Adaptive Pre + TLS (SDE>=5.5): TP=%d/%d (%.1f%%), FP=%d/%d%n"
                        + "  4. Hybrid BLS+TLS (no ML gate):   TP=%d/%d (%.1f%%), FP=%d/%d%n"
                        + "  5. Hybrid BLS+TLS + ML>=0.45 gate: TP=%d/%d (%.1f%%), FP=%d/%d%n",
                planted, nulls,
                blsRawPass, planted, 100.0 * blsRawPass / planted, blsFp, nulls,
                blsAdaptivePass, planted, 100.0 * blsAdaptivePass / planted,
                tlsAdaptivePass, planted, 100.0 * tlsAdaptivePass / planted, tlsFp, nulls,
                hybridPassNoMlGate, planted, 100.0 * hybridPassNoMlGate / planted, hybridFpNoMlGate, nulls,
                hybridPassWithMlGate, planted, 100.0 * hybridPassWithMlGate / planted, hybridFpWithMlGate, nulls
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
