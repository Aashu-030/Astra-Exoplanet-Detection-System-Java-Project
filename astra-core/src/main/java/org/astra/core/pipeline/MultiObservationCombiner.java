package org.astra.core.pipeline;

import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.ObservationSegment;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.astra.core.preprocessing.PreprocessingStatistics;
import org.astra.core.preprocessing.RobustStatistics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Combines multiple independently normalized and detrended {@link PreprocessedLightCurve}
 * observations (e.g. multiple Kepler quarters or TESS sectors) into a unified multi-observation
 * time series while preserving time standards, flux uncertainties, segment boundaries,
 * and cadence compatibility checks.
 */
public final class MultiObservationCombiner {

    private static final Logger log = LoggerFactory.getLogger(MultiObservationCombiner.class);
    private static final double MAX_CADENCE_RATIO = 3.0;
    private static final double DUPLICATE_TIME_TOLERANCE_DAYS = 1e-6;

    public record CombinationOutcome(
            PreprocessedLightCurve combinedLightCurve,
            int observationsCombined,
            double totalBaselineDays,
            double minCadenceMinutes,
            double maxCadenceMinutes,
            List<String> warnings
    ) {
    }

    private MultiObservationCombiner() {
    }

    /**
     * Combines compatible preprocessed observations in chronological order.
     * Each input observation must already be normalized and detrended to baseline ~1.0.
     */
    public static CombinationOutcome combine(List<PreprocessedLightCurve> observations) {
        Objects.requireNonNull(observations, "observations must not be null");
        if (observations.isEmpty()) {
            throw new IllegalArgumentException("At least one preprocessed observation is required.");
        }
        if (observations.size() == 1) {
            PreprocessedLightCurve single = observations.get(0);
            double[] t = single.getDetrendedLightCurve().getTime();
            double baseline = t.length > 1 ? (t[t.length - 1] - t[0]) : 0.0;
            double cadMin = single.getStatistics().medianCadenceDays() * 1440.0;
            return new CombinationOutcome(single, 1, baseline, cadMin, cadMin, List.of());
        }

        List<PreprocessedLightCurve> sorted = new ArrayList<>(observations);
        sorted.sort(Comparator.comparingDouble(o -> o.getDetrendedLightCurve().getTime()[0]));

        List<String> warnings = new ArrayList<>();
        String baseTarget = sorted.get(0).getDetrendedLightCurve().getTargetId();
        double refCadence = sorted.get(0).getStatistics().medianCadenceDays();
        double minCad = refCadence * 1440.0;
        double maxCad = minCad;

        List<Double> tList = new ArrayList<>();
        List<Double> fList = new ArrayList<>();
        List<Double> eList = new ArrayList<>();
        List<ObservationSegment> segments = new ArrayList<>();

        double lastTime = Double.NEGATIVE_INFINITY;
        int totalInputEpochs = 0;
        int totalRejected = 0;

        for (int idx = 0; idx < sorted.size(); idx++) {
            PreprocessedLightCurve obs = sorted.get(idx);
            LightCurve lc = obs.getDetrendedLightCurve();
            if (!lc.getTargetId().equalsIgnoreCase(baseTarget)) {
                warnings.add("Observation #" + (idx + 1) + " target '" + lc.getTargetId()
                        + "' differs from primary '" + baseTarget + "'; verify target identity.");
            }
            double cadDays = obs.getStatistics().medianCadenceDays();
            double cadMin = cadDays * 1440.0;
            minCad = Math.min(minCad, cadMin);
            maxCad = Math.max(maxCad, cadMin);
            if (refCadence > 0 && (cadDays / refCadence > MAX_CADENCE_RATIO
                    || refCadence / cadDays > MAX_CADENCE_RATIO)) {
                warnings.add(String.format(Locale.US,
                        "Mixed cadence detected (%.2f min vs %.2f min); finite-exposure integration uses primary cadence.",
                        cadMin, refCadence * 1440.0));
            }

            totalInputEpochs += obs.getStatistics().inputEpochCount();
            totalRejected += obs.getStatistics().rejectedOutlierCount();

            double[] t = lc.getTime();
            double[] f = lc.getFlux();
            double[] e = lc.getFluxError();

            int segStart = tList.size();
            double gapBefore = (segStart > 0 && t.length > 0) ? Math.max(0.0, t[0] - lastTime) : 0.0;
            for (int i = 0; i < t.length; i++) {
                if (t[i] > lastTime + DUPLICATE_TIME_TOLERANCE_DAYS) {
                    tList.add(t[i]);
                    fList.add(f[i]);
                    eList.add(e[i]);
                    lastTime = t[i];
                }
            }
            int segEnd = tList.size() - 1;
            if (segEnd >= segStart) {
                segments.add(new ObservationSegment(
                        segments.size(),
                        segStart,
                        segEnd,
                        tList.get(segStart),
                        tList.get(segEnd),
                        gapBefore
                ));
            }
        }

        int n = tList.size();
        double[] tArr = new double[n];
        double[] fArr = new double[n];
        double[] eArr = new double[n];
        double[] ones = new double[n];
        boolean[] noMask = new boolean[n];
        for (int i = 0; i < n; i++) {
            tArr[i] = tList.get(i);
            fArr[i] = fList.get(i);
            eArr[i] = eList.get(i);
            ones[i] = 1.0;
        }

        LightCurve combinedLc = new LightCurve(baseTarget, tArr, fArr, eArr);
        double median = RobustStatistics.median(fArr);
        double mad = RobustStatistics.mad(fArr);
        double robustSigma = 1.4826 * mad;
        double stdDev = computeStdDev(fArr);
        double p2pPpm = computeP2pSigmaPpm(fArr);
        double baselineDays = tArr[n - 1] - tArr[0];
        double medianCadenceDays = (minCad + maxCad) * 0.5 / 1440.0;

        PreprocessingStatistics stats = new PreprocessingStatistics(
                totalInputEpochs,
                n,
                totalRejected,
                segments.size(),
                medianCadenceDays,
                median,
                mad,
                robustSigma,
                median,
                robustSigma,
                median,
                mad,
                robustSigma,
                stdDev,
                p2pPpm
        );

        PreprocessedLightCurve combined = new PreprocessedLightCurve(
                combinedLc,
                combinedLc,
                combinedLc,
                tArr,
                fArr,
                ones,
                noMask,
                segments,
                sorted.get(0).getConfig(),
                stats
        );

        log.info("Combined {} observations for {}: {} epochs, {} segments, baseline={} d",
                sorted.size(), baseTarget, n, segments.size(), String.format(Locale.US, "%.2f", baselineDays));

        return new CombinationOutcome(combined, sorted.size(), baselineDays, minCad, maxCad, warnings);
    }

    private static double computeStdDev(double[] arr) {
        if (arr.length < 2) return 0.0;
        double sum = 0.0;
        for (double v : arr) sum += v;
        double mean = sum / arr.length;
        double sq = 0.0;
        for (double v : arr) {
            double d = v - mean;
            sq += d * d;
        }
        return Math.sqrt(sq / (arr.length - 1));
    }

    private static double computeP2pSigmaPpm(double[] arr) {
        if (arr.length < 2) return 0.0;
        double[] diffs = new double[arr.length - 1];
        for (int i = 0; i < diffs.length; i++) {
            diffs[i] = arr[i + 1] - arr[i];
        }
        return (1.4826 * RobustStatistics.mad(diffs) / Math.sqrt(2.0)) * 1_000_000.0;
    }
}
