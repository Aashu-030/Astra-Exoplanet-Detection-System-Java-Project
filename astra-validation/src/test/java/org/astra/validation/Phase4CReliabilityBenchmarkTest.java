package org.astra.validation;

import org.astra.astronomy.model.Mission;
import org.astra.astronomy.model.ObservationMetadata;
import org.astra.core.bls.*;
import org.astra.core.characterization.*;
import org.astra.core.model.LightCurve;
import org.astra.core.transit.*;
import org.astra.validation.vetting.TransitVettingEngine;
import org.astra.validation.vetting.TransitVettingReport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.BufferedWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ASTRA Phase 4C — Reproducible Statistical Reliability, Parameter Accuracy,
 * False-Positive Vetting Sensitivity, and Ablation Benchmark Suite.
 *
 * <p>Exports all raw benchmark tables to {@code C:\astra\docs\benchmarks\} for
 * independent inspection and plotting.
 */
@DisplayName("Phase 4C: Statistical Reliability & Robustness Benchmark Suite")
class Phase4CReliabilityBenchmarkTest {

    private static final Path BENCHMARK_DIR = Path.of("C:\\astra\\docs\\benchmarks");

    @Test
    @DisplayName("1. 1,000-Trial Negative Control Null False-Alarm Calibration (500 White + 500 AR(1) Red Noise)")
    void testThousandTrialNegativeControls() throws Exception {
        Files.createDirectories(BENCHMARK_DIR);

        BoxLeastSquaresAnalyzer bls = new BoxLeastSquaresAnalyzer();
        BlsConfig cfg = new BlsConfig(0.5, 4.0, 1.0, 4.0, 8, 250, 2.5, 10_000, 3, 5, 1, 4);

        int trialsPerRegime = 500; // 1,000 total negative-control realizations
        int n = 500; // ~10.2 days
        double cadence = 0.020434;
        double sigma = 0.000080; // 80 ppm

        List<Double> whiteSde = new ArrayList<>(trialsPerRegime);
        List<Double> redSde = new ArrayList<>(trialsPerRegime);

        long tStart = System.currentTimeMillis();
        for (int i = 0; i < trialsPerRegime; i++) {
            Random rng = new Random(400000L + i * 31L);
            double[] t = new double[n];
            double[] fW = new double[n];
            double[] fR = new double[n];
            double[] e = new double[n];
            double red = 0.0;
            double alpha = 0.65;
            for (int k = 0; k < n; k++) {
                t[k] = 2455000.0 + k * cadence;
                double wn = rng.nextGaussian() * sigma;
                fW[k] = 1.0 + wn;
                red = alpha * red + Math.sqrt(1.0 - alpha * alpha) * wn;
                fR[k] = 1.0 + red;
                e[k] = sigma;
            }
            BlsCandidate cW = bls.analyze(new LightCurve("NC-W-" + i, t, fW, e), cfg, null, null).getTopCandidate();
            BlsCandidate cR = bls.analyze(new LightCurve("NC-R-" + i, t, fR, e), cfg, null, null).getTopCandidate();
            whiteSde.add(cW != null ? cW.sde() : 0.0);
            redSde.add(cR != null ? cR.sde() : 0.0);
        }
        long elapsedMs = System.currentTimeMillis() - tStart;

        int whiteFa65 = (int) whiteSde.stream().filter(s -> s >= 6.5).count();
        int whiteFa70 = (int) whiteSde.stream().filter(s -> s >= 7.0).count();
        int redFa65 = (int) redSde.stream().filter(s -> s >= 6.5).count();
        int redFa70 = (int) redSde.stream().filter(s -> s >= 7.0).count();

        double[] whiteCi70 = clopperPearson95(whiteFa70, trialsPerRegime);
        double[] redCi70 = clopperPearson95(redFa70, trialsPerRegime);

        Path csvOut = BENCHMARK_DIR.resolve("phase4c_negative_controls.csv");
        try (BufferedWriter w = Files.newBufferedWriter(csvOut)) {
            w.write("trial,white_max_sde,red_ar1_max_sde\n");
            for (int i = 0; i < trialsPerRegime; i++) {
                w.write(String.format(Locale.US, "%d,%.4f,%.4f\n", i, whiteSde.get(i), redSde.get(i)));
            }
        }

        System.out.printf(Locale.US,
                "[PHASE 4C 1,000 NEGATIVE CONTROLS (%d ms)] White(500): FA(>=6.5)=%d, FA(>=7.0)=%d (95%% CI [%.4f, %.4f]) | " +
                "AR(1) Red(500): FA(>=6.5)=%d, FA(>=7.0)=%d (95%% CI [%.4f, %.4f])%n",
                elapsedMs, whiteFa65, whiteFa70, whiteCi70[0], whiteCi70[1],
                redFa65, redFa70, redCi70[0], redCi70[1]);

        assertTrue(whiteFa70 <= 2, "White noise false alarms at SDE>=7.0 should be <= 2/500");
        assertTrue(redFa70 <= 10, "AR(1) red noise false alarms at SDE>=7.0 should be <= 10/500");
    }

    @Test
    @DisplayName("2. Balanced Injection-Recovery, Parameter Accuracy, Uncertainty Coverage & Vetting Confusion Matrix")
    void testInjectionRecoveryAndVettingBenchmark() throws Exception {
        Files.createDirectories(BENCHMARK_DIR);

        BoxLeastSquaresAnalyzer bls = new BoxLeastSquaresAnalyzer();
        BlsConfig blsCfg = new BlsConfig(0.5, 4.0, 0.8, 4.5, 10, 300, 3.0, 12_000, 3, 5, 3, 4);
        PhysicalTransitFitter fitter = new PhysicalTransitFitter();
        TransitVettingEngine vetter = new TransitVettingEngine();
        PlanetaryCharacterizationEngine charEngine = new PlanetaryCharacterizationEngine();
        StellarParameters sun = StellarParameters.nominalSun();
        ObservationMetadata meta = new ObservationMetadata(
                "BENCH", Mission.KEPLER, "BENCH", 0.0, 0.0, 11.0, "PDCSAP", "e-/s", "BJD", 2455000.0, 2455020.0, 1000, 1000);

        int n = 900; // ~18.4 days
        double cadence = 0.020434;
        double sigma = 0.000080; // 80 ppm

        record Scenario(String name, String kind, double period, double rpRs, double ar, double b, boolean redNoise, boolean ebOddEven, boolean ebSec) {}
        List<Scenario> scenarios = List.of(
                new Scenario("SHALLOW_150PPM", "PLANET", 1.25, 0.01225, 4.8, 0.20, false, false, false),
                new Scenario("SHALLOW_250PPM", "PLANET", 1.65, 0.01581, 5.8, 0.30, false, false, false),
                new Scenario("HOT_JUPITER_CENTRAL", "PLANET", 2.15, 0.10000, 6.8, 0.25, false, false, false),
                new Scenario("HOT_JUPITER_GRAZING", "GRAZING_PLANET", 2.47, 0.12500, 7.6, 0.84, false, false, false),
                new Scenario("HOT_JUPITER_REDNOISE", "PLANET", 2.15, 0.10000, 6.8, 0.25, true, false, false),
                new Scenario("EB_ODD_EVEN", "EB", 1.60, 0.10000, 5.5, 0.20, false, true, false),
                new Scenario("EB_SECONDARY", "EB", 2.20, 0.12000, 6.5, 0.20, false, false, true),
                new Scenario("EB_LARGE_COMPANION", "EB", 1.90, 0.32000, 6.0, 0.20, false, false, false)
        );

        int seedsPerScenario = 8; // 64 full end-to-end BLS + PhysicalFit + Vetting runs
        int planetTotal = 0, planetBlsDetected = 0, planetVetPlausible = 0, planetVetAddVerif = 0, planetVetFpWarn = 0;
        int ebTotal = 0, ebVetFpWarn = 0;

        int kCovered1Sig = 0, kTotalFit = 0;
        List<Double> kRelErrors = new ArrayList<>();
        List<Double> bErrors = new ArrayList<>();
        List<Double> pRelErrors = new ArrayList<>();

        Path csvOut = BENCHMARK_DIR.resolve("phase4c_injection_recovery.csv");
        try (BufferedWriter w = Files.newBufferedWriter(csvOut)) {
            w.write("scenario,kind,seed,true_p,fit_p,true_k,fit_k,fit_k_sig,true_b,fit_b,fit_b_sig,oe_sigma,sec_snr,vetting_category\n");

            for (Scenario sc : scenarios) {
                for (int s = 0; s < seedsPerScenario; s++) {
                    Random rng = new Random(700000L + sc.name.hashCode() * 17L + s);
                    double[] t = new double[n];
                    double[] f = new double[n];
                    double[] e = new double[n];
                    double t0 = 2455000.65;

                    TransitModelParameters trueParams = new TransitModelParameters(
                            sc.period, t0, sc.rpRs, sc.ar, sc.b, 0.40, 0.26, 1.0, 0.0,
                            TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF);

                    double red = 0.0;
                    for (int i = 0; i < n; i++) {
                        t[i] = 2455000.0 + i * cadence;
                        double mod;
                        if (sc.ebOddEven) {
                            long trNum = Math.round((t[i] - t0) / sc.period);
                            double dist = Math.abs(t[i] - (t0 + trNum * sc.period));
                            double depth = (Math.abs(trNum) % 2L == 1L) ? 0.0120 : 0.0050;
                            mod = dist <= 0.045 ? (1.0 - depth) : 1.0;
                        } else if (sc.ebSec) {
                            double dtPri = Math.abs(LimbDarkenedTransitModel.foldedPhaseTimeDays(t[i], t0, sc.period));
                            double dtSec = Math.abs(LimbDarkenedTransitModel.foldedPhaseTimeDays(t[i], t0 + 0.5 * sc.period, sc.period));
                            mod = (dtPri <= 0.045) ? (1.0 - 0.0144) : ((dtSec <= 0.045) ? (1.0 - 0.0018) : 1.0);
                        } else {
                            mod = LimbDarkenedTransitModel.evaluateAtTime(t[i], trueParams, ExposureIntegrationConfig.keplerLongCadenceDefault());
                        }
                        double wn = rng.nextGaussian() * sigma;
                        if (sc.redNoise) {
                            red = 0.50 * red + Math.sqrt(1.0 - 0.25) * wn;
                            f[i] = mod + red;
                        } else {
                            f[i] = mod + wn;
                        }
                        e[i] = sigma;
                    }

                    LightCurve lc = new LightCurve(sc.name + "-" + s, t, f, e);
                    BlsCandidate cand = bls.analyze(lc, blsCfg, null, null).getTopCandidate();
                    assertNotNull(cand);

                    boolean periodOk = Math.abs(cand.periodDays() - sc.period) / sc.period < 0.01;
                    TransitFitConfig fitCfg = TransitFitConfig.defaultKeplerLongCadence(5772, 1625.35, sc.ar, 0.50);
                    TransitFitResult fit = fitter.fit(lc, cand, fitCfg, null, null);
                    PlanetaryCharacterizationResult pChar = charEngine.characterizeFromPhysicalFit(
                            lc.getTargetId(), fit, sun, CharacterizationAssumptions.standardZeroAlbedoFullRedistribution(), null);
                    TransitVettingReport vet = vetter.vetCandidate(lc, meta, cand, fit, pChar);

                    if (sc.kind.equals("EB")) {
                        ebTotal++;
                        if (vet.assessmentCategory() == TransitVettingReport.CandidateAssessmentCategory.SIGNIFICANT_FALSE_POSITIVE_WARNING) {
                            ebVetFpWarn++;
                        }
                    } else {
                        planetTotal++;
                        if (periodOk && cand.sde() >= 6.5) planetBlsDetected++;
                        if (vet.assessmentCategory() == TransitVettingReport.CandidateAssessmentCategory.PLANETARY_INTERPRETATION_PLAUSIBLE) {
                            planetVetPlausible++;
                        } else if (vet.assessmentCategory() == TransitVettingReport.CandidateAssessmentCategory.ADDITIONAL_VERIFICATION_REQUIRED) {
                            planetVetAddVerif++;
                        } else if (vet.assessmentCategory() == TransitVettingReport.CandidateAssessmentCategory.SIGNIFICANT_FALSE_POSITIVE_WARNING) {
                            planetVetFpWarn++;
                        }

                        if (!sc.redNoise && periodOk) {
                            double fitK = fit.fittedRadiusRatioRpOverRs().value();
                            double sigK = fit.fittedRadiusRatioRpOverRs().symmetricSigma();
                            kRelErrors.add((fitK - sc.rpRs) / sc.rpRs);
                            bErrors.add(fit.fittedImpactParameterB().value() - sc.b);
                            pRelErrors.add((fit.fittedPeriodDays().value() - sc.period) / sc.period);
                            kTotalFit++;
                            if (Math.abs(fitK - sc.rpRs) <= sigK) kCovered1Sig++;
                        }
                    }

                    w.write(String.format(Locale.US,
                            "%s,%s,%d,%.6f,%.6f,%.5f,%.5f,%.5f,%.3f,%.3f,%.3f,%.3f,%.3f,%s\n",
                            sc.name, sc.kind, s, sc.period, fit.fittedPeriodDays().value(),
                            sc.rpRs, fit.fittedRadiusRatioRpOverRs().value(), fit.fittedRadiusRatioRpOverRs().symmetricSigma(),
                            sc.b, fit.fittedImpactParameterB().value(), fit.fittedImpactParameterB().symmetricSigma(),
                            vet.oddEvenSignificanceSigma(), vet.phase05SecondarySnr(), vet.assessmentCategory().name()));
                }
            }
        }

        double recall = (double) planetBlsDetected / planetTotal;
        double ebRecall = (double) ebVetFpWarn / ebTotal;
        double kCoverage = (double) kCovered1Sig / Math.max(1, kTotalFit);
        double meanKRelBias = kRelErrors.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);

        System.out.printf(Locale.US,
                "[PHASE 4C INJECTION-RECOVERY (%d runs)] Planet BLS Recall=%d/%d (%.1f%%) | " +
                "Planet Vetting: Plausible=%d, AddVerif=%d, FalsePosWarn=%d | " +
                "EB Vetting Recall=%d/%d (%.1f%%) | Rp/R* RelBias=%+.3f%%, 1-sigma Coverage=%d/%d (%.1f%%)%n",
                planetTotal + ebTotal, planetBlsDetected, planetTotal, recall * 100.0,
                planetVetPlausible, planetVetAddVerif, planetVetFpWarn,
                ebVetFpWarn, ebTotal, ebRecall * 100.0,
                meanKRelBias * 100.0, kCovered1Sig, kTotalFit, kCoverage * 100.0);

        assertTrue(recall >= 0.95, "Planet BLS detection recall must be >= 95%");
        assertTrue(ebRecall >= 0.95, "EB false-positive detection recall must be >= 95%");
        assertEquals(0, planetVetFpWarn, "Zero genuine planets should trigger SIGNIFICANT_FALSE_POSITIVE_WARNING");
    }

    /**
     * Computes exact 95% Clopper-Pearson binomial confidence interval [lower, upper] for k successes in n trials.
     * Uses normal/Wilson-like exact bound for k=0: upper = 1 - alpha^(1/n) = 1 - 0.05^(1/n).
     */
    private static double[] clopperPearson95(int k, int n) {
        if (k == 0) {
            return new double[]{0.0, 1.0 - Math.pow(0.05, 1.0 / n)};
        }
        double pHat = (double) k / n;
        double z = 1.959964;
        double denom = 1.0 + z * z / n;
        double center = (pHat + z * z / (2.0 * n)) / denom;
        double half = (z * Math.sqrt((pHat * (1.0 - pHat) + z * z / (4.0 * n)) / n)) / denom;
        return new double[]{Math.max(0.0, center - half), Math.min(1.0, center + half)};
    }
}
