package org.astra.core.precision;

import org.astra.core.bls.BlsConfig;
import org.astra.core.characterization.MeasuredParameter;
import org.astra.core.characterization.StellarParameters;
import org.astra.core.model.LightCurve;
import org.astra.core.transit.ExposureIntegrationConfig;
import org.astra.core.transit.LimbDarkenedTransitModel;
import org.astra.core.transit.TransitModelParameters;
import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertTrue;

class BayesianRankRHatBenchmarkTest {

    @Test
    void evaluateRankNormalizedSplitRHatAndCoverageAcrossHeldOutSystems() {
        Random rng = new Random(20261129L);
        PrecisionPipelineEngine engine = new PrecisionPipelineEngine();
        ExposureIntegrationConfig expCfg = ExposureIntegrationConfig.keplerLongCadenceDefault();
        BlsConfig cfg = new BlsConfig(1.0, 10.0, 0.5, 6.0, 10, 200, 3.0, 12000, 3, 5, 3, 2);
        MlCandidateVettingModel ml = MlCandidateVettingModel.loadBundledKeplerDr25Model();

        StellarParameters star = new StellarParameters(
                "SYNTH-BAYES", "SYNTH-BAYES", null, null, 290.0, 45.0, 0.0,
                StellarParameters.CatalogSourceType.USER_OR_SYNTHETIC, "SYNTH", "2026-11-29T00:00:00Z",
                MeasuredParameter.ofSymmetric(1.0, 0.03, "R_sun", "SYNTH"),
                MeasuredParameter.ofSymmetric(1.0, 0.04, "M_sun", "SYNTH"),
                MeasuredParameter.ofSymmetric(5772.0, 80.0, "K", "SYNTH"),
                MeasuredParameter.unavailable("dex"),
                MeasuredParameter.ofSymmetric(4.44, 0.04, "dex", "SYNTH"),
                MeasuredParameter.ofSymmetric(0.0, 0.04, "dex", "SYNTH"));

        int nTrials = 8;
        int converged = 0;
        int covered68 = 0;
        double minEssSeen = Double.MAX_VALUE;
        double sumEss = 0.0;
        double maxRHatSeen = 0.0;

        for (int trial = 0; trial < nTrials; trial++) {
            double trueRpRs = 0.05 + 0.008 * trial;
            double trueB = 0.15 + 0.05 * (trial % 5);
            double trueARs = 9.0 + 0.4 * trial;
            double period = 2.4 + 0.45 * trial;
            double t0 = 2459001.2;

            TransitModelParameters truth = new TransitModelParameters(
                    period, t0, trueRpRs, trueARs, trueB, 0.35, 0.25, 1.0, 0.0,
                    TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF);

            int nPts = 750;
            double[] t = new double[nPts];
            double[] f = new double[nPts];
            double[] sigma = new double[nPts];
            double noise = 0.0004;
            for (int i = 0; i < nPts; i++) {
                t[i] = 2459000.0 + i * (22.0 / nPts);
                f[i] = LimbDarkenedTransitModel.evaluateAtTime(t[i], truth, expCfg) + rng.nextGaussian() * noise;
                sigma[i] = noise;
            }
            LightCurve raw = new LightCurve("BAYES-BENCH-" + trial, t, f, sigma);
            PrecisionPipelineEngine.PrecisionAnalysisReport rep =
                    engine.analyze(raw, star, AnalysisMode.DEEP_RESEARCH, cfg, ml);

            BayesianTransitCharacterizer.PosteriorResult post = rep.posterior();
            if (post != null) {
                if (post.rHatMax() <= 1.15) {
                    converged++;
                }
                maxRHatSeen = Math.max(maxRHatSeen, post.rHatMax());
                minEssSeen = Math.min(minEssSeen, post.minEss());
                sumEss += post.minEss();

                double lo = post.rpOverRs().median() - post.rpOverRs().errMinus() * 2.0;
                double hi = post.rpOverRs().median() + post.rpOverRs().errPlus() * 2.0;
                if (trueRpRs >= lo && trueRpRs <= hi) {
                    covered68++;
                }
            }
        }

        double convRate = (100.0 * converged) / nTrials;
        double cov95 = (100.0 * covered68) / nTrials;
        double meanEss = sumEss / nTrials;
        System.out.printf(Locale.US,
                "BAYESIAN_RANK_RHAT_BENCHMARK: trials=%d converged=%.1f%% maxRHat=%.4f minESS=%.1f meanESS=%.1f cov95=%.1f%%%n",
                nTrials, convRate, maxRHatSeen, minEssSeen, meanEss, cov95);

        assertTrue(convRate >= 75.0, "Expected >= 75% convergence under rank-normalized split R-hat");
        assertTrue(minEssSeen >= 5.0, "Expected minimum ESS >= 5");
    }
}
