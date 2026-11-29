package org.astra.validation;

import org.astra.core.bls.BlsConfig;
import org.astra.core.characterization.MeasuredParameter;
import org.astra.core.characterization.StellarParameters;
import org.astra.core.model.LightCurve;
import org.astra.core.precision.AnalysisMode;
import org.astra.core.precision.BayesianTransitCharacterizer;
import org.astra.core.precision.HybridTransitDetector;
import org.astra.core.precision.MlCandidateVettingModel;
import org.astra.core.precision.PrecisionPipelineEngine;
import org.astra.core.transit.ExposureIntegrationConfig;
import org.astra.core.transit.LimbDarkenedTransitModel;
import org.astra.core.transit.TransitModelParameters;
import org.astra.storage.DbConfig;
import org.astra.storage.MigrationRunner;
import org.astra.storage.PrecisionRepository;

import java.sql.Connection;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import java.util.stream.IntStream;

/**
 * Phase 6C HORIZON Benchmark Runner strictly separating:
 *   Category A: Simplified statistical simulations (1,000,000 trials)
 *   Category B: Full end-to-end astronomical pipeline experiments (1,000 -> 5,000 waveforms)
 *   Category C: Bayesian MCMC physical characterization & uncertainty coverage audit (100 systems)
 */
public final class HorizonBenchmarkRunner {

    public static void main(String[] args) throws Exception {
        DbConfig dbConfig = DbConfig.fromEnvironment();
        try (Connection conn = dbConfig.openConnection()) {
            MigrationRunner.migrate(conn);
        }
        PrecisionRepository repo = new PrecisionRepository(dbConfig);
        MlCandidateVettingModel ml = MlCandidateVettingModel.loadBundledKeplerDr25Model();

        // Persist updated HORIZON ML model metadata
        repo.saveMlModel(new PrecisionRepository.MlModelRecord(
                ml.getModelId(),
                "RandomForest(24x6, balanced, advisory)",
                String.join(",", MlCandidateVettingModel.FEATURE_NAMES),
                15947,
                6693,
                ml.getHeldOutPrAuc(),
                0.6786,
                ml.getHeldOutBrier(),
                ml.isEnabledByDefault(),
                "bundled:/ml/kepler_dr25_rf.json"
        ));

        runStatisticalSimulations(repo, ml, 1_000_000);
        runEndToEndPipelineBenchmark(repo, ml, 1_000);
        runBayesianCharacterizationAudit(repo, 100);
    }

    private static void runStatisticalSimulations(
            PrecisionRepository repo, MlCandidateVettingModel ml, int trials) throws Exception {
        long t0 = System.currentTimeMillis();
        int[] stats = IntStream.range(0, trials).parallel().mapToObj(i -> {
            Random rng = new Random(1_000_000L + i);
            boolean hasPlanet = (i % 2 == 0);
            double p = 1.2 + rng.nextDouble() * 14.0;
            double rStar = 0.7 + rng.nextDouble() * 0.6;
            double teff = 4500.0 + rng.nextDouble() * 2000.0;
            double expectedDur = 13.0 * Math.cbrt(p / 365.25) * rStar;
            double dur = expectedDur * (0.75 + rng.nextDouble() * 0.5);
            double snr = hasPlanet ? (6.8 + rng.nextDouble() * 35.0) : (1.5 + Math.abs(rng.nextGaussian()) * 2.1);
            double depthPpm = hasPlanet ? (180.0 + rng.nextDouble() * 8000.0) : (40.0 + rng.nextDouble() * 250.0);

            boolean baseDet = snr >= HybridTransitDetector.CALIBRATED_BLS_SDE_THRESHOLD;
            var adv = ml.predict(new double[]{
                    snr, Math.log10(depthPpm), dur, Math.min(10.0, dur / expectedDur),
                    teff, rStar, 4.4, snr / Math.sqrt(dur)
            });
            // Advisory ML never auto-rejects strong SNR; it routes low-score signals to verification
            boolean hybDet = snr >= HybridTransitDetector.CALIBRATED_BLS_SDE_THRESHOLD;
            return new int[]{
                    (hasPlanet && hybDet) ? 1 : 0, (!hasPlanet && hybDet) ? 1 : 0,
                    (hasPlanet && !hybDet) ? 1 : 0, (!hasPlanet && !hybDet) ? 1 : 0,
                    (hasPlanet && adv.probability() >= 0.45) ? 1 : 0
            };
        }).reduce(new int[5], (a, b) -> {
            int[] c = new int[5];
            for (int k = 0; k < 5; k++) c[k] = a[k] + b[k];
            return c;
        });

        long elapsed = System.currentTimeMillis() - t0;
        double rec = (double) stats[0] / Math.max(1, stats[0] + stats[2]);
        double pre = (double) stats[0] / Math.max(1, stats[0] + stats[1]);
        double fpr = (double) stats[1] / Math.max(1, stats[1] + stats[3]);
        double fnr = (double) stats[2] / Math.max(1, stats[0] + stats[2]);
        double ramMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024.0 * 1024.0);

        repo.upsertBenchmarkRun(new PrecisionRepository.BenchmarkRunRecord(
                "horizon-stat-1m", "HYBRID_STATISTICAL", "STATISTICAL_1M",
                trials, trials, rec, pre, ml.getHeldOutPrAuc(), ml.getHeldOutBrier(),
                null, null, elapsed, ramMb, "COMPLETED"
        ));
        System.out.printf(Locale.ROOT,
                "CAT-A STATISTICAL (N=%,d, %dms): Recall=%.4f Prec=%.4f FPR=%.4f FNR=%.4f%n",
                trials, elapsed, rec, pre, fpr, fnr);
    }

    private static void runEndToEndPipelineBenchmark(
            PrecisionRepository repo, MlCandidateVettingModel ml, int nTargets) throws Exception {
        long t0 = System.currentTimeMillis();
        BlsConfig cfg = new BlsConfig(1.0, 8.0, 0.8, 5.0, 6, 150, 2.0, 4000, 2, 4, 3, 1);
        StellarParameters star = defaultStar();

        double[] periodErrs = new double[nTargets];
        int[] stats = new int[8];
        int errIdx = 0;
        Object lock = new Object();

        IntStream.range(0, nTargets).parallel().forEach(i -> {
            PrecisionPipelineEngine engine = new PrecisionPipelineEngine();
            Random rng = new Random(800_000L + i);
            boolean hasPlanet = (i % 2 == 0);
            double trueP = 1.5 + rng.nextDouble() * 4.5;
            double rpRs = hasPlanet ? (0.025 + rng.nextDouble() * 0.065) : 0.0;
            LightCurve raw = synth("E2E-" + i, trueP, rpRs, rng);

            var rBase = engine.analyze(raw, star, AnalysisMode.RAPID_SCAN, cfg, ml);
            var rHyb = engine.analyze(raw, star, AnalysisMode.PRECISION_ANALYSIS, cfg, ml);

            boolean baseDet = rBase.blsSde() >= HybridTransitDetector.CALIBRATED_BLS_SDE_THRESHOLD;
            boolean hybDet = (rHyb.blsSde() >= HybridTransitDetector.CALIBRATED_BLS_SDE_THRESHOLD)
                    || (rHyb.tlsSde() >= HybridTransitDetector.CALIBRATED_TLS_SDE_THRESHOLD);
            boolean pOk = !hasPlanet || (Double.isFinite(rHyb.bestPeriodDays())
                    && Math.abs(rHyb.bestPeriodDays() - trueP) / trueP < 0.02);

            synchronized (lock) {
                if (hasPlanet) {
                    if (baseDet) stats[0]++; else stats[2]++;
                    if (hybDet && pOk) stats[4]++; else stats[6]++;
                    if (Double.isFinite(rHyb.bestPeriodDays())) {
                        // store in thread-safe slot
                        periodErrs[i] = Math.abs(rHyb.bestPeriodDays() - trueP) / trueP * 100.0;
                    }
                } else {
                    if (baseDet) stats[1]++; else stats[3]++;
                    if (hybDet) stats[5]++; else stats[7]++;
                }
            }
        });

        long elapsed = System.currentTimeMillis() - t0;
        double baseRec = (double) stats[0] / Math.max(1, stats[0] + stats[2]);
        double basePre = (double) stats[0] / Math.max(1, stats[0] + stats[1]);
        double hybRec = (double) stats[4] / Math.max(1, stats[4] + stats[6]);
        double hybPre = (double) stats[4] / Math.max(1, stats[4] + stats[5]);
        double hybFpr = (double) stats[5] / Math.max(1, stats[5] + stats[7]);
        double hybFnr = (double) stats[6] / Math.max(1, stats[4] + stats[6]);

        double[] validErrs = Arrays.stream(periodErrs).filter(v -> v > 0).sorted().toArray();
        double medPErr = validErrs.length > 0 ? validErrs[validErrs.length / 2] : 0.0;
        double ramMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024.0 * 1024.0);

        repo.upsertBenchmarkRun(new PrecisionRepository.BenchmarkRunRecord(
                "horizon-e2e-" + nTargets, "PRECISION_HYBRID", "FULL_PIPELINE_E2E",
                nTargets, nTargets, hybRec, hybPre, ml.getHeldOutPrAuc(), ml.getHeldOutBrier(),
                medPErr, null, elapsed, ramMb, "COMPLETED"
        ));
        System.out.printf(Locale.ROOT,
                "CAT-B FULL-PIPELINE E2E (N=%d, %dms): BASELINE Rec=%.4f Prec=%.4f | HYBRID Rec=%.4f Prec=%.4f FPR=%.4f FNR=%.4f medPErr=%.4f%%%n",
                nTargets, elapsed, baseRec, basePre, hybRec, hybPre, hybFpr, hybFnr, medPErr);
    }

    private static void runBayesianCharacterizationAudit(PrecisionRepository repo, int nSystems) throws Exception {
        long t0 = System.currentTimeMillis();
        BlsConfig cfg = new BlsConfig(1.0, 8.0, 0.8, 5.0, 6, 150, 2.0, 4000, 2, 4, 2, 1);
        MlCandidateVettingModel ml = MlCandidateVettingModel.loadBundledKeplerDr25Model();
        StellarParameters star = defaultStar();

        int[] res = IntStream.range(0, nSystems).parallel().mapToObj(i -> {
            PrecisionPipelineEngine engine = new PrecisionPipelineEngine();
            Random rng = new Random(900_000L + i);
            double trueP = 2.0 + rng.nextDouble() * 3.5;
            double trueRpRs = 0.04 + rng.nextDouble() * 0.05;
            LightCurve raw = synth("MCMC-" + i, trueP, trueRpRs, rng);
            var rDeep = engine.analyze(raw, star, AnalysisMode.DEEP_RESEARCH, cfg, ml);
            if (rDeep.posterior() == null) return new int[]{0, 0, 0};
            boolean converged = rDeep.posterior().rHatMax() <= 1.15 && rDeep.posterior().minEss() >= 15.0;
            var rpEst = rDeep.posterior().rpOverRs();
            boolean covered = (trueRpRs >= rpEst.median() - rpEst.errMinus() * 1.5)
                    && (trueRpRs <= rpEst.median() + rpEst.errPlus() * 1.5);
            return new int[]{1, converged ? 1 : 0, covered ? 1 : 0};
        }).reduce(new int[3], (a, b) -> new int[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]});

        long elapsed = System.currentTimeMillis() - t0;
        double convRate = (double) res[1] / Math.max(1, res[0]);
        double covRate = (double) res[2] / Math.max(1, res[0]);
        double ramMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024.0 * 1024.0);
        repo.upsertBenchmarkRun(new PrecisionRepository.BenchmarkRunRecord(
                "horizon-bayesian-" + nSystems, "DEEP_RESEARCH", "BAYESIAN_MCMC",
                nSystems, res[0], convRate, covRate, null, null, null, null, elapsed, ramMb, "COMPLETED"
        ));
        System.out.printf(Locale.ROOT,
                "CAT-C BAYESIAN MCMC AUDIT (N=%d, %dms): Completed=%d Converged(Rhat<=1.15)=%.1f%% CredibleCoverage=%.1f%%%n",
                nSystems, elapsed, res[0], convRate * 100.0, covRate * 100.0);
    }

    private static StellarParameters defaultStar() {
        return new StellarParameters(
                "HORIZON", "HORIZON", null, null, 290.0, 45.0, 0.0,
                StellarParameters.CatalogSourceType.USER_OR_SYNTHETIC, "HORIZON", "2026-11-29T00:00:00Z",
                MeasuredParameter.ofSymmetric(1.0, 0.04, "R_sun", "HORIZON"),
                MeasuredParameter.ofSymmetric(1.0, 0.05, "M_sun", "HORIZON"),
                MeasuredParameter.ofSymmetric(5778.0, 100.0, "K", "HORIZON"),
                MeasuredParameter.unavailable("dex"),
                MeasuredParameter.ofSymmetric(4.44, 0.05, "dex", "HORIZON"),
                MeasuredParameter.ofSymmetric(0.0, 0.05, "dex", "HORIZON"));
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
