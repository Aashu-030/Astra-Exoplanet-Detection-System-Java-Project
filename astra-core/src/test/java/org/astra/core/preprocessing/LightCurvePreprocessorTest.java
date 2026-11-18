package org.astra.core.preprocessing;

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

@DisplayName("LightCurvePreprocessor Scientific & Transit-Preservation Tests")
class LightCurvePreprocessorTest {

    private LightCurvePreprocessor preprocessor;

    @BeforeEach
    void setUp() {
        preprocessor = new LightCurvePreprocessor();
    }

    @Test
    @DisplayName("1. RobustStatistics should compute exact median, MAD, and point-to-point scatter")
    void testRobustStatisticsCalculations() {
        double[] oddData = {10.0, 2.0, 5.0, 8.0, 1000.0}; // sorted: 2, 5, 8, 10, 1000 -> median = 8.0
        assertEquals(8.0, RobustStatistics.median(oddData), 1e-12);
        // deviations from 8: |2-8|=6, |5-8|=3, |8-8|=0, |10-8|=2, |1000-8|=992 -> sorted: 0, 2, 3, 6, 992 -> MAD = 3.0
        assertEquals(3.0, RobustStatistics.mad(oddData), 1e-12);
        assertEquals(3.0 * RobustStatistics.MAD_TO_STD_FACTOR, RobustStatistics.robustSigma(oddData), 1e-12);

        double[] evenData = {1.0, 2.0, 3.0, 4.0};
        assertEquals(2.5, RobustStatistics.median(evenData), 1e-12);
        assertEquals(1.0, RobustStatistics.mad(evenData), 1e-12);
    }

    @Test
    @DisplayName("2. Constant stellar brightness + Gaussian noise normalization and noise recovery")
    void testConstantBrightnessWithGaussianNoise() {
        Random rng = new Random(424242L);
        int n = 1000;
        double baseFlux = 500_000.0; // e-/s
        double relSigma = 0.0005;    // 500 ppm Gaussian noise
        double[] time = new double[n];
        double[] flux = new double[n];
        double[] err = new double[n];

        for (int i = 0; i < n; i++) {
            time[i] = 2455000.0 + i * 0.0204; // ~29.4 min Kepler long cadence
            flux[i] = baseFlux * (1.0 + rng.nextGaussian() * relSigma);
            err[i] = baseFlux * relSigma;
        }

        LightCurve raw = new LightCurve("SYNTHETIC-GAUSSIAN", time, flux, err);
        PreprocessedLightCurve result = preprocessor.process(raw);

        PreprocessingStatistics stats = result.getStatistics();
        assertEquals(baseFlux, stats.rawMedianFlux(), baseFlux * 0.001);
        assertEquals(1.0, stats.normalizedMedianFlux(), 1e-4);
        assertEquals(1.0, stats.detrendedMedianFlux(), 1e-4);
        // Recovered scatter should be close to 500 ppm (within 15% sample variance)
        assertEquals(500.0, stats.pointToPointSigmaPpm(), 75.0);
        assertEquals(0.0005, stats.detrendedRobustSigma(), 0.0001);
    }

    @Test
    @DisplayName("3. Irregular sampling & missing measurement gaps should partition into separate segments")
    void testGapDetectionAndSegmentPartitioning() {
        Random rng = new Random(10101L);
        int n = 600;
        double[] time = new double[n];
        double[] flux = new double[n];
        double[] err = new double[n];

        double currentT = 2455000.0;
        for (int i = 0; i < n; i++) {
            if (i == 200) {
                currentT += 1.5; // 1.5 day downlink gap
            } else if (i == 420) {
                currentT += 0.8; // 0.8 day safe-mode gap
            } else {
                // Irregular jittered sampling around 0.02 days
                currentT += 0.018 + rng.nextDouble() * 0.004;
            }
            time[i] = currentT;
            flux[i] = 100_000.0 * (1.0 + rng.nextGaussian() * 0.0002);
            err[i] = 20.0;
        }

        LightCurve raw = new LightCurve("SYNTHETIC-GAPPED", time, flux, err);
        PreprocessingConfig cfg = new PreprocessingConfig(4.0, 10.0, true, 0.25, 2.0, true);
        PreprocessedLightCurve result = preprocessor.process(raw, cfg);

        List<ObservationSegment> segments = result.getSegments();
        assertEquals(3, segments.size(), "Must identify 3 contiguous segments separated by 2 gaps > 0.25d");
        assertEquals(0, segments.get(0).startIndex());
        assertEquals(199, segments.get(0).endIndex());
        assertEquals(200, segments.get(1).startIndex());
        assertEquals(419, segments.get(1).endIndex());
        assertEquals(1.5, segments.get(1).gapBeforeDays(), 1e-9);
        assertEquals(420, segments.get(2).startIndex());
        assertEquals(599, segments.get(2).endIndex());
        assertEquals(0.8, segments.get(2).gapBeforeDays(), 1e-9);
    }

    @Test
    @DisplayName("4. Positive flares and single-point glitches are masked while preserving shallow & deep transits")
    void testOutlierMaskingAndTransitDepthPreservation() {
        Random rng = new Random(20261118L);
        int n = 1500; // ~30.6 days at 0.0204d cadence
        double cadence = 0.020434;
        double[] time = new double[n];
        double[] flux = new double[n];
        double[] err = new double[n];

        double period = 5.0;       // 5.0 day orbital period
        double t0 = 2455002.0;     // transit center
        double duration = 0.14;    // 3.36 hours transit duration (~7 cadences per transit)
        double injectedDepth = 0.0080; // 8,000 ppm (0.8%) transit depth
        double noiseSigma = 0.00025;   // 250 ppm noise -> single-point SNR = 32 sigma!

        for (int i = 0; i < n; i++) {
            double t = 2455000.0 + i * cadence;
            time[i] = t;

            // Slow sinusoidal starspot rotational trend (amplitude 1.5%, period 14 days)
            double stellarTrend = 1.0 + 0.015 * Math.sin(2.0 * Math.PI * (t - 2455000.0) / 14.0);

            // Periodic planetary transits
            double phaseDist = Math.abs(((t - t0) % period + period + 0.5 * period) % period - 0.5 * period);
            double transitFactor = (phaseDist <= 0.5 * duration) ? (1.0 - injectedDepth) : 1.0;

            double noise = rng.nextGaussian() * noiseSigma;
            flux[i] = 250_000.0 * stellarTrend * transitFactor + 250_000.0 * noise;
            err[i] = 250_000.0 * noiseSigma;
        }

        // Inject 5 positive stellar flares / cosmic ray spikes (+15 sigma to +40 sigma)
        int[] flareIndices = {50, 310, 620, 910, 1250};
        for (int idx : flareIndices) {
            flux[idx] += 250_000.0 * 0.012; // +1.2% spike
        }
        // Inject 2 isolated single-cadence instrumental dropouts (-20 sigma for 1 point only)
        flux[400] -= 250_000.0 * 0.006;
        flux[1100] -= 250_000.0 * 0.007;

        LightCurve raw = new LightCurve("SYNTHETIC-TRANSIT-PRESERVATION", time, flux, err);
        PreprocessingConfig cfg = PreprocessingConfig.defaultTransitPreserving();
        PreprocessedLightCurve result = preprocessor.process(raw, cfg);

        boolean[] mask = result.getOutlierMask();
        // Verify all 5 positive flares were masked
        for (int idx : flareIndices) {
            assertTrue(mask[idx], "Positive flare at index " + idx + " must be masked");
        }
        // Verify isolated single-cadence dropouts were masked
        assertTrue(mask[400], "Single-cadence dropout at index 400 must be masked");
        assertTrue(mask[1100], "Single-cadence dropout at index 1100 must be masked");

        // Verify ZERO in-transit points were masked and measure recovered transit depth and duration
        LightCurve detrended = result.getDetrendedLightCurve();
        double[] detT = detrended.getTime();
        double[] detF = detrended.getFlux();

        int inTransitCount = 0;
        double inTransitSum = 0.0;
        int outOfTransitCount = 0;
        double outOfTransitSum = 0.0;

        for (int i = 0; i < detT.length; i++) {
            double t = detT[i];
            double phaseDist = Math.abs(((t - t0) % period + period + 0.5 * period) % period - 0.5 * period);
            if (phaseDist <= 0.5 * duration) {
                inTransitCount++;
                inTransitSum += detF[i];
            } else if (phaseDist > duration) {
                outOfTransitCount++;
                outOfTransitSum += detF[i];
            }
        }

        // Across 30.6 days with P=5.0d, there are 6 transits * ~7 cadences = ~42 in-transit points
        assertTrue(inTransitCount >= 36, "All in-transit epochs must be preserved, found: " + inTransitCount);

        double meanInTransit = inTransitSum / inTransitCount;
        double meanOutOfTransit = outOfTransitSum / outOfTransitCount;
        double measuredDepth = meanOutOfTransit - meanInTransit;
        double relativeDistortion = Math.abs(measuredDepth - injectedDepth) / injectedDepth;

        // Transit depth must be preserved within < 3% of the injected 8000 ppm depth
        assertEquals(injectedDepth, measuredDepth, 0.00025,
                String.format("Injected depth %.6f vs recovered %.6f (distortion %.2f%%)",
                        injectedDepth, measuredDepth, relativeDistortion * 100.0));
    }

    @Test
    @DisplayName("5. Shallow planetary transit preservation across different SNR regimes")
    void testShallowTransitPreservation() {
        Random rng = new Random(77777L);
        int n = 1200;
        double cadence = 0.0204;
        double period = 3.5;
        double t0 = 2455001.2;
        double duration = 0.12;
        double shallowDepth = 0.0012; // 1,200 ppm (Neptune/Super-Earth size)
        double noiseSigma = 0.0002;   // 200 ppm noise (per-point SNR = 6)

        double[] time = new double[n];
        double[] flux = new double[n];
        double[] err = new double[n];

        for (int i = 0; i < n; i++) {
            double t = 2455000.0 + i * cadence;
            time[i] = t;
            double trend = 1.0 + 0.005 * Math.cos(2.0 * Math.PI * (t - 2455000.0) / 10.0);
            double phaseDist = Math.abs(((t - t0) % period + period + 0.5 * period) % period - 0.5 * period);
            double transit = (phaseDist <= 0.5 * duration) ? (1.0 - shallowDepth) : 1.0;
            flux[i] = 100_000.0 * trend * transit + 100_000.0 * rng.nextGaussian() * noiseSigma;
            err[i] = 100_000.0 * noiseSigma;
        }

        LightCurve raw = new LightCurve("SYNTHETIC-SHALLOW-SNR6", time, flux, err);
        PreprocessedLightCurve result = preprocessor.process(raw);

        LightCurve det = result.getDetrendedLightCurve();
        double inSum = 0.0;
        int inCnt = 0;
        for (int i = 0; i < det.size(); i++) {
            double t = det.getTimeAt(i);
            double phaseDist = Math.abs(((t - t0) % period + period + 0.5 * period) % period - 0.5 * period);
            if (phaseDist <= 0.5 * duration) {
                inSum += det.getFluxAt(i);
                inCnt++;
            }
        }
        double recoveredDepth = 1.0 - (inSum / inCnt);
        assertEquals(shallowDepth, recoveredDepth, 0.00015, "Shallow 1200 ppm transit depth preserved within 150 ppm");
    }

    @Test
    @DisplayName("6. Reject invalid NaN, Infinite, and non-monotonic timestamps")
    void testRejectInvalidNumericalInputs() {
        double[] badTime = {100.0, 101.0, 100.5}; // non-monotonic
        double[] flux = {1.0, 1.0, 1.0};
        double[] err = {0.01, 0.01, 0.01};
        LightCurve nonMonotonic = new LightCurve("BAD-TIME", badTime, flux, err);
        assertThrows(SecurityException.class, () -> preprocessor.process(nonMonotonic));

        double[] validTime = {100.0, 101.0, 102.0};
        double[] nanFlux = {1.0, Double.NaN, 1.0};
        LightCurve nanLc = new LightCurve("BAD-NAN", validTime, nanFlux, err);
        assertThrows(SecurityException.class, () -> preprocessor.process(nanLc));
    }

    @Test
    @DisplayName("7. Reproducibility and performance benchmark on 50,000-point dataset")
    void testLargeDatasetPerformanceAndReproducibility() {
        Random rng = new Random(99999L);
        int n = 50_000; // Full ~3-year Kepler long-cadence dataset size
        double[] time = new double[n];
        double[] flux = new double[n];
        double[] err = new double[n];

        for (int i = 0; i < n; i++) {
            time[i] = 2455000.0 + i * 0.0204;
            flux[i] = 100_000.0 * (1.0 + 0.002 * Math.sin(i * 0.001) + rng.nextGaussian() * 0.0003);
            err[i] = 30.0;
        }

        LightCurve largeLc = new LightCurve("SYNTHETIC-50K-BENCHMARK", time, flux, err);
        long startNs = System.nanoTime();
        PreprocessedLightCurve run1 = preprocessor.process(largeLc);
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;

        PreprocessedLightCurve run2 = preprocessor.process(largeLc);

        assertTrue(elapsedMs < 3000, "50,000-point preprocessing should complete in < 3000 ms, took: " + elapsedMs + " ms");
        assertArrayEquals(run1.getDetrendedLightCurve().getFlux(), run2.getDetrendedLightCurve().getFlux(), 0.0,
                "Outputs must be bit-for-bit reproducible across runs");
        assertArrayEquals(run1.getFullTrendBaseline(), run2.getFullTrendBaseline(), 0.0);
        assertArrayEquals(run1.getOutlierMask(), run2.getOutlierMask());
    }

    @Test
    @DisplayName("8. Export processed light curve to CSV and verify file integrity")
    void testExportProcessedCsv(@TempDir Path tempDir) throws Exception {
        double[] time = {2455000.0, 2455000.02, 2455000.04, 2455000.06, 2455000.08};
        double[] flux = {1000.0, 1001.0, 999.0, 1000.5, 999.5};
        double[] err = {1.0, 1.0, 1.0, 1.0, 1.0};

        LightCurve raw = new LightCurve("EXPORT-TEST", time, flux, err);
        PreprocessedLightCurve res = preprocessor.process(raw);

        Path outCsv = tempDir.resolve("exported_preprocessed.csv");
        PreprocessedLightCurveExporter.exportFullTableCsv(res, outCsv);

        assertTrue(Files.exists(outCsv));
        List<String> lines = Files.readAllLines(outCsv);
        assertTrue(lines.get(0).startsWith("# ASTRA Preprocessed Light Curve Export"));
        assertEquals(11, lines.size()); // 5 comment lines + 1 header + 5 data rows
    }

    @Test
    @DisplayName("9. Multi-depth weak-to-strong signal preservation sweep (100, 150, 200, 300, 1200, 8000 ppm)")
    void testMultiDepthSignalPreservationSweep() {
        double[] depthsPpm = {100.0, 150.0, 200.0, 300.0, 1200.0, 8000.0};
        long[] seeds = {1001L, 2002L, 3003L};
        double[] periods = {1.25, 3.40};
        double duration = 0.10; // 2.4 hours (~5 cadences per transit)
        double cadence = 0.020434; // Kepler long cadence
        int n = 1500; // ~30.65 days baseline

        for (double depthPpm : depthsPpm) {
            double injectedDepth = depthPpm * 1e-6;
            // Set white noise so transit is measurable across folded events (50 ppm noise for shallow, 200 ppm for deep)
            double noiseSigma = (depthPpm <= 300.0) ? 0.000040 : 0.000200;

            for (double period : periods) {
                for (long seed : seeds) {
                    Random rng = new Random(seed);
                    double[] time = new double[n];
                    double[] flux = new double[n];
                    double[] err = new double[n];
                    double t0 = 2455000.8;

                    double currentT = 2455000.0;
                    for (int i = 0; i < n; i++) {
                        if (i == 750) {
                            currentT += 0.65; // observational downlink gap
                        } else {
                            currentT += cadence;
                        }
                        time[i] = currentT;

                        double trend = 1.0 + 0.003 * Math.sin(2.0 * Math.PI * (currentT - 2455000.0) / 12.0);
                        double phaseDist = Math.abs(((currentT - t0) % period + period + 0.5 * period) % period - 0.5 * period);
                        double transit = (phaseDist <= 0.5 * duration) ? (1.0 - injectedDepth) : 1.0;

                        flux[i] = 500_000.0 * trend * transit + 500_000.0 * rng.nextGaussian() * noiseSigma;
                        err[i] = 500_000.0 * noiseSigma;
                    }

                    LightCurve raw = new LightCurve("SWEEP-" + (int) depthPpm + "PPM", time, flux, err);
                    PreprocessedLightCurve res = preprocessor.process(raw);
                    LightCurve det = res.getDetrendedLightCurve();

                    // Verify false rejection rate is < 0.5%
                    double falseRejectionRate = (double) res.getStatistics().rejectedOutlierCount() / n;
                    assertTrue(falseRejectionRate < 0.005,
                            "False rejection rate must be < 0.5% for clean transit signal, found: " + falseRejectionRate);

                    // Measure recovered depth and duration on detrended series
                    double inSum = 0.0;
                    int inCnt = 0;
                    double outSum = 0.0;
                    int outCnt = 0;
                    for (int i = 0; i < det.size(); i++) {
                        double t = det.getTimeAt(i);
                        double phaseDist = Math.abs(((t - t0) % period + period + 0.5 * period) % period - 0.5 * period);
                        if (phaseDist <= 0.5 * duration) {
                            inSum += det.getFluxAt(i);
                            inCnt++;
                        } else if (phaseDist > duration) {
                            outSum += det.getFluxAt(i);
                            outCnt++;
                        }
                    }

                    assertTrue(inCnt >= 20, "Must retain in-transit epochs across baseline");
                    double recoveredDepth = (outSum / outCnt) - (inSum / inCnt);
                    // Tolerance accounts for sample noise over inCnt points (~3.5 * noiseSigma / sqrt(inCnt)) + max 12% median filter attenuation
                    double statisticalTol = 3.5 * (noiseSigma / Math.sqrt(inCnt)) + 0.12 * injectedDepth;
                    assertEquals(injectedDepth, recoveredDepth, statisticalTol,
                            String.format("Depth %.0f ppm (P=%.2fd, seed=%d): injected=%.6f, recovered=%.6f",
                                    depthPpm, period, seed, injectedDepth, recoveredDepth));
                }
            }
        }
    }
}
