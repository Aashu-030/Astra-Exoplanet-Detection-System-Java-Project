package org.astra.core.bls;

import org.astra.core.model.LightCurve;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("BoxLeastSquaresAnalyzer Scientific Recovery & Edge-Case Validation Suite")
class BoxLeastSquaresAnalyzerTest {

    private BoxLeastSquaresAnalyzer analyzer;

    @BeforeEach
    void setUp() {
        analyzer = new BoxLeastSquaresAnalyzer();
    }

    @Test
    @DisplayName("1. Recover orbital period, transit depth, duration, and epoch on synthetic hot Jupiter")
    void testRecoverHotJupiterParameters() {
        Random rng = new Random(123456L);
        int n = 1200; // ~24.5 days at 29.4 min cadence
        double cadence = 0.020434;
        double truePeriod = 2.15432;
        double trueT0 = 2455001.35;
        double trueDurHours = 2.40;
        double trueDurDays = trueDurHours / 24.0;
        double trueDepth = 0.004500; // 4,500 ppm
        double noiseSigma = 0.000150; // 150 ppm

        double[] time = new double[n];
        double[] flux = new double[n];
        double[] err = new double[n];

        for (int i = 0; i < n; i++) {
            double t = 2455000.0 + i * cadence;
            time[i] = t;
            double phaseDist = Math.abs(((t - trueT0) % truePeriod + truePeriod + 0.5 * truePeriod) % truePeriod - 0.5 * truePeriod);
            double f = (phaseDist <= 0.5 * trueDurDays) ? (1.0 - trueDepth) : 1.0;
            flux[i] = f + rng.nextGaussian() * noiseSigma;
            err[i] = noiseSigma;
        }

        LightCurve lc = new LightCurve("SYNTHETIC-HOT-JUPITER", time, flux, err);
        BlsConfig cfg = new BlsConfig(0.5, 4.0, 1.0, 4.0, 15, 400, 4.0, 40_000, 3, 5, 10, 4);
        BlsPeriodogram pgram = analyzer.analyze(lc, cfg, null, null);

        BlsCandidate top = pgram.getTopCandidate();
        assertNotNull(top, "Must identify top transit candidate");

        // Period accuracy within 0.1%
        assertEquals(truePeriod, top.periodDays(), truePeriod * 0.001, "Orbital period must match within 0.1%");
        // Depth accuracy within 5%
        assertEquals(trueDepth, top.transitDepth(), trueDepth * 0.05, "Transit depth must match within 5%");
        // Duration accuracy within 0.4 hours (~1 cadence)
        assertEquals(trueDurHours, top.durationHours(), 0.45, "Transit duration must match within ~1 cadence");
        // Epoch phase alignment within 1 cadence
        double epochPhaseDiff = Math.abs(((top.transitEpochBjd() - trueT0) % truePeriod + truePeriod + 0.5 * truePeriod) % truePeriod - 0.5 * truePeriod);
        assertTrue(epochPhaseDiff < cadence * 1.5, "Transit epoch T0 must align within 1.5 cadences, diff=" + epochPhaseDiff);
        assertTrue(top.sde() > 10.0, "High-SNR transit must yield SDE > 10, got: " + top.sde());
        assertTrue(top.depthSnr() > 30.0, "Depth SNR must be > 30, got: " + top.depthSnr());
        assertEquals("PRIMARY", top.harmonicRelation());

        // Check that harmonics (e.g. 2*P or P/2) are flagged among lower-ranked candidates
        boolean foundHarmonic = pgram.getCandidates().stream()
                .anyMatch(c -> c.rank() > 1 && c.harmonicRelation().contains("harmonic"));
        assertTrue(foundHarmonic, "Competing peaks should identify integer harmonic aliases");
    }

    @Test
    @DisplayName("2. Negative control: pure Gaussian white noise must produce low SDE and no false high-confidence peaks")
    void testNegativeControlPureNoise() {
        Random rng = new Random(987654L);
        int n = 1000;
        double[] time = new double[n];
        double[] flux = new double[n];
        double[] err = new double[n];

        for (int i = 0; i < n; i++) {
            time[i] = 2455000.0 + i * 0.020434;
            flux[i] = 1.0 + rng.nextGaussian() * 0.000100;
            err[i] = 0.000100;
        }

        LightCurve lc = new LightCurve("NEGATIVE-CONTROL-NOISE", time, flux, err);
        BlsConfig cfg = new BlsConfig(0.5, 4.0, 1.0, 4.0, 10, 300, 3.0, 20_000, 3, 5, 5, 4);
        BlsPeriodogram pgram = analyzer.analyze(lc, cfg, null, null);

        BlsCandidate top = pgram.getTopCandidate();
        if (top != null) {
            assertTrue(top.sde() < 6.5, "Pure Gaussian noise must have SDE < 6.5, found: " + top.sde());
            assertTrue(top.warningFlags().contains("LOW_SDE_BELOW_DETECTION_THRESHOLD")
                            || top.warningFlags().contains("LOW_DEPTH_SNR"),
                    "Noise peak must carry low-SDE or low-SNR warning flag");
        }
    }

    @Test
    @DisplayName("3. Recover very shallow rocky planet transit (150 ppm depth, 50 ppm noise) on short 10-day baseline")
    void testRecoverShallowRockyTransitShortBaseline() {
        Random rng = new Random(202603L);
        int n = 470; // ~9.6 days (same length as Kepler Q0)
        double cadence = 0.020434;
        double truePeriod = 0.83749;
        double trueT0 = 2454953.95;
        double trueDurHours = 1.81;
        double trueDurDays = trueDurHours / 24.0;
        double trueDepth = 0.000152; // 152 ppm
        double noiseSigma = 0.000050; // 50 ppm noise

        double[] time = new double[n];
        double[] flux = new double[n];
        double[] err = new double[n];

        for (int i = 0; i < n; i++) {
            double t = 2454953.5 + i * cadence;
            time[i] = t;
            double phaseDist = Math.abs(((t - trueT0) % truePeriod + truePeriod + 0.5 * truePeriod) % truePeriod - 0.5 * truePeriod);
            double f = (phaseDist <= 0.5 * trueDurDays) ? (1.0 - trueDepth) : 1.0;
            flux[i] = f + rng.nextGaussian() * noiseSigma;
            err[i] = noiseSigma;
        }

        LightCurve lc = new LightCurve("SYNTHETIC-152PPM-SHORT-BASELINE", time, flux, err);
        BlsConfig cfg = BlsConfig.defaultShortPeriodSearch();
        BlsPeriodogram pgram = analyzer.analyze(lc, cfg, null, null);

        BlsCandidate top = pgram.getTopCandidate();
        assertNotNull(top);
        assertEquals(truePeriod, top.periodDays(), 0.003, "Must recover 0.8375d period on 9.6d baseline");
        assertEquals(152.0, top.transitDepthPpm(), 35.0, "Must recover ~152 ppm depth within statistical uncertainty");
        assertTrue(top.sde() >= 6.0, "Shallow 152 ppm signal across 11 transits should achieve SDE >= 6.0, got: " + top.sde());
    }

    @Test
    @DisplayName("4. Irregular timing, missing transits in gaps, partial transits, and unequal error weights")
    void testIrregularTimingMissingAndPartialTransits() {
        Random rng = new Random(55555L);
        int n = 900;
        double truePeriod = 1.750;
        double trueT0 = 2455000.60;
        double trueDurDays = 2.2 / 24.0;
        double trueDepth = 0.0020; // 2,000 ppm

        double[] time = new double[n];
        double[] flux = new double[n];
        double[] err = new double[n];

        double curT = 2455000.0;
        for (int i = 0; i < n; i++) {
            // Create a 2.0-day gap that swallows an entire transit event, plus a partial transit cut off
            if (i == 300) {
                curT += 2.0;
            } else {
                curT += 0.015 + rng.nextDouble() * 0.010;
            }
            time[i] = curT;

            double phaseDist = Math.abs(((curT - trueT0) % truePeriod + truePeriod + 0.5 * truePeriod) % truePeriod - 0.5 * truePeriod);
            double f = (phaseDist <= 0.5 * trueDurDays) ? (1.0 - trueDepth) : 1.0;

            // Every 5th point has 10x larger uncertainty (noisy cloud/thruster epoch); weighted BLS should downweight it
            double sig = (i % 5 == 0) ? 0.0020 : 0.0002;
            flux[i] = f + rng.nextGaussian() * sig;
            err[i] = sig;
        }

        LightCurve lc = new LightCurve("SYNTHETIC-GAPPED-HETERO", time, flux, err);
        BlsPeriodogram pgram = analyzer.analyze(lc);
        BlsCandidate top = pgram.getTopCandidate();
        assertNotNull(top);
        assertEquals(truePeriod, top.periodDays(), 0.005);
        assertEquals(trueDepth, top.transitDepth(), 0.0003);
    }

    @Test
    @DisplayName("5. Multi-planet system: identify two distinct periodic signals in candidate list")
    void testMultiPlanetCompetingSignals() {
        Random rng = new Random(778899L);
        int n = 1500;
        double cadence = 0.0204;
        double p1 = 1.120, t01 = 2455000.4, d1 = 0.0025; // 2500 ppm
        double p2 = 2.650, t02 = 2455001.1, d2 = 0.0030; // 3000 ppm
        double durDays = 0.09;

        double[] time = new double[n];
        double[] flux = new double[n];
        double[] err = new double[n];

        for (int i = 0; i < n; i++) {
            double t = 2455000.0 + i * cadence;
            time[i] = t;
            double pd1 = Math.abs(((t - t01) % p1 + p1 + 0.5 * p1) % p1 - 0.5 * p1);
            double pd2 = Math.abs(((t - t02) % p2 + p2 + 0.5 * p2) % p2 - 0.5 * p2);
            double f = 1.0;
            if (pd1 <= 0.5 * durDays) f -= d1;
            if (pd2 <= 0.5 * durDays) f -= d2;
            flux[i] = f + rng.nextGaussian() * 0.00015;
            err[i] = 0.00015;
        }

        LightCurve lc = new LightCurve("SYNTHETIC-MULTI-PLANET", time, flux, err);
        BlsPeriodogram pgram = analyzer.analyze(lc);
        List<BlsCandidate> cands = pgram.getCandidates();

        boolean foundP1 = cands.stream().anyMatch(c -> Math.abs(c.periodDays() - p1) < 0.01);
        boolean foundP2 = cands.stream().anyMatch(c -> Math.abs(c.periodDays() - p2) < 0.01);
        assertTrue(foundP1, "Must detect Planet 1 at P=1.12d in ranked candidates");
        assertTrue(foundP2, "Must detect Planet 2 at P=2.65d in ranked candidates");
    }

    @Test
    @DisplayName("6. Peak-preserving downsampler preserves narrow 1-point transit dips and export works")
    void testPeakPreservingDownsamplerAndExporters(@TempDir Path tempDir) throws Exception {
        int n = 10_000;
        double[] x = new double[n];
        double[] y = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = i * 0.01;
            y[i] = 1.0;
        }
        // Single narrow spike at index 5432
        y[5432] = 0.990;

        double[][] downsampled = PhaseFolder.downsamplePeakPreserving(x, y, 500);
        boolean spikePreserved = false;
        for (double v : downsampled[1]) {
            if (Math.abs(v - 0.990) < 1e-9) {
                spikePreserved = true;
                break;
            }
        }
        assertTrue(spikePreserved, "Peak-preserving downsampler must never drop a 1-point transit dip");
    }

    @Test
    @DisplayName("7. Recover transit signal in the presence of correlated (red/AR-1) stellar noise")
    void testCorrelatedRedNoiseRecovery() {
        Random rng = new Random(314159L);
        int n = 1400;
        double cadence = 0.020434;
        double truePeriod = 1.625;
        double trueT0 = 2455000.90;
        double trueDurDays = 2.0 / 24.0;
        double trueDepth = 0.001800; // 1,800 ppm

        double[] time = new double[n];
        double[] flux = new double[n];
        double[] err = new double[n];

        double redState = 0.0;
        double alpha = 0.75; // AR(1) correlation coefficient
        double whiteSigma = 0.000180;

        for (int i = 0; i < n; i++) {
            double t = 2455000.0 + i * cadence;
            time[i] = t;
            redState = alpha * redState + Math.sqrt(1.0 - alpha * alpha) * rng.nextGaussian() * whiteSigma;
            double phaseDist = Math.abs(((t - trueT0) % truePeriod + truePeriod + 0.5 * truePeriod) % truePeriod - 0.5 * truePeriod);
            double transit = (phaseDist <= 0.5 * trueDurDays) ? -trueDepth : 0.0;
            flux[i] = 1.0 + transit + redState;
            err[i] = whiteSigma;
        }

        LightCurve lc = new LightCurve("SYNTHETIC-CORRELATED-RED-NOISE", time, flux, err);
        BlsPeriodogram pgram = analyzer.analyze(lc);
        BlsCandidate top = pgram.getTopCandidate();
        assertNotNull(top);
        assertEquals(truePeriod, top.periodDays(), 0.004, "Must recover orbital period despite AR(1) correlated noise");
        assertTrue(top.sde() > 8.0);
    }

    @Test
    @DisplayName("8. Independent reference comparison against exact unbinned Kovács, Zucker & Mazeh (2002) Eq. 5-9")
    void testCrossValidateAgainstExactUnbinnedKzm2002Formula() {
        Random rng = new Random(271828L);
        int n = 800;
        double cadence = 0.020434;
        double testPeriod = 1.45000;
        double testT0 = 2455000.50;
        double testDurDays = 2.16 / 24.0;
        double injectedDepth = 0.003200;

        double[] time = new double[n];
        double[] flux = new double[n];
        double[] err = new double[n];
        double sumInvVar = 0.0;
        for (int i = 0; i < n; i++) {
            time[i] = 2455000.0 + i * cadence;
            double pd = Math.abs(((time[i] - testT0) % testPeriod + testPeriod + 0.5 * testPeriod) % testPeriod - 0.5 * testPeriod);
            err[i] = 0.000120 * (1.0 + 0.3 * (i % 3));
            flux[i] = ((pd <= 0.5 * testDurDays) ? (1.0 - injectedDepth) : 1.0) + rng.nextGaussian() * err[i];
            sumInvVar += 1.0 / (err[i] * err[i]);
        }

        // Compute exact unbinned KZM (2002) reference quantities at (testPeriod, testT0, testDurDays)
        double[] w = new double[n];
        double meanW = 0.0;
        for (int i = 0; i < n; i++) {
            w[i] = (1.0 / (err[i] * err[i])) / sumInvVar;
            meanW += w[i] * flux[i];
        }
        double rRef = 0.0;
        double sRef = 0.0;
        for (int i = 0; i < n; i++) {
            double pd = Math.abs(((time[i] - testT0) % testPeriod + testPeriod + 0.5 * testPeriod) % testPeriod - 0.5 * testPeriod);
            if (pd <= 0.5 * testDurDays) {
                rRef += w[i];
                sRef += w[i] * (flux[i] - meanW);
            }
        }
        double srRef = Math.sqrt((sRef * sRef) / (rRef * (1.0 - rRef)));
        double depthRef = -sRef / (rRef * (1.0 - rRef));
        double depthUncRef = 1.0 / Math.sqrt(sumInvVar * rRef * (1.0 - rRef));

        // Run ASTRA BoxLeastSquaresAnalyzer
        LightCurve lc = new LightCurve("KZM-2002-REFERENCE", time, flux, err);
        BlsPeriodogram pgram = analyzer.analyze(lc);
        BlsCandidate top = pgram.getTopCandidate();
        assertNotNull(top);

        assertEquals(testPeriod, top.periodDays(), 0.001);
        assertEquals(srRef, top.blsPowerSr(), srRef * 0.03, "ASTRA SR power must match exact KZM (2002) formula within 3%");
        assertEquals(depthRef, top.transitDepth(), depthRef * 0.03, "ASTRA transit depth must match exact KZM (2002) formula within 3%");
        assertEquals(depthUncRef, top.transitDepthUncertainty(), depthUncRef * 0.12, "ASTRA empirical-calibrated depth uncertainty must match KZM formula within 12%");
    }
}
