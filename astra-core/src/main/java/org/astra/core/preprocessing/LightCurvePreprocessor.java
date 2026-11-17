package org.astra.core.preprocessing;

import org.astra.core.model.LightCurve;
import org.astra.core.security.NumericalBoundsValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Research-Grade Transit-Preserving Light Curve Preprocessing Pipeline.
 *
 * <p>Implements the mathematical pipeline required prior to Box Least Squares (BLS) transit search:
 * <ol>
 *   <li>Strict numerical bounds and monotonic timestamp validation.</li>
 *   <li>Temporal gap detection and contiguous segment partitioning.</li>
 *   <li>Robust median flux normalization (unitless relative flux centered at 1.0).</li>
 *   <li>Segment-bounded sliding median stellar baseline trend estimation.</li>
 *   <li>Transit-preserving asymmetric outlier masking around the estimated baseline.</li>
 *   <li>Trend division and error propagation producing a detrended LightCurve.</li>
 * </ol>
 *
 * <h3>Transit Preservation Safeguards</h3>
 * <ul>
 *   <li><b>Asymmetric Clipping</b>: Positive spikes (flares, cosmic rays) are clipped aggressively
 *       (e.g., +4.0 robust sigma), whereas negative excursions use a relaxed threshold (e.g., -10.0 sigma)
 *       so legitimate planetary transit dips are not mistaken for outliers.</li>
 *   <li><b>Consecutive Cadence Protection</b>: Real planetary transits span multiple consecutive
 *       cadences (typically 2-15 hours), whereas instrumental single-point drop-outs last 1 cadence.
 *       When {@code protectConsecutiveDips} is enabled, negative deviations lasting >= 2 consecutive points
 *       are protected from lower-sigma clipping.</li>
 *   <li><b>Detrend Window Calibration</b>: Because the sample median of a window has a 50% breakdown point,
 *       a sliding time window of width $W \gg T_{dur}$ (e.g. $W = 2.0$ days vs $T_{dur} \approx 0.12$ days)
 *       contains < 10% in-transit points, preventing the baseline filter from tracking into the transit dip.</li>
 *   <li><b>Gap-Bounded Filtering</b>: Sliding windows never bridge across observational gaps exceeding
 *       {@code gapThresholdDays}, avoiding post-gap thermal settle boundary artifacts.</li>
 * </ul>
 */
public class LightCurvePreprocessor {

    private static final Logger log = LoggerFactory.getLogger(LightCurvePreprocessor.class);

    /**
     * Runs the preprocessing pipeline using the default transit-preserving configuration.
     */
    public PreprocessedLightCurve process(LightCurve rawLightCurve) {
        return process(rawLightCurve, PreprocessingConfig.defaultTransitPreserving());
    }

    /**
     * Runs the preprocessing pipeline with custom configuration parameters.
     *
     * @param rawLightCurve original immutable LightCurve
     * @param config        preprocessing parameters
     * @return immutable PreprocessedLightCurve with full provenance and intermediate series
     */
    public PreprocessedLightCurve process(LightCurve rawLightCurve, PreprocessingConfig config) {
        Objects.requireNonNull(rawLightCurve, "rawLightCurve must not be null");
        Objects.requireNonNull(config, "config must not be null");

        if (rawLightCurve.isEmpty()) {
            throw new IllegalArgumentException("Cannot preprocess an empty LightCurve");
        }

        // Step 1: Validate numerical bounds, finite values, and monotonic timestamps
        NumericalBoundsValidator.validateLightCurve(rawLightCurve);

        int n = rawLightCurve.size();
        double[] time = rawLightCurve.getTime();
        double[] rawFlux = rawLightCurve.getFlux();
        double[] rawErr = rawLightCurve.getFluxError();

        // Step 2: Calculate raw robust statistics and median cadence
        double rawMedian = RobustStatistics.median(rawFlux);
        if (rawMedian <= 0.0 || !Double.isFinite(rawMedian)) {
            throw new IllegalArgumentException("Raw median flux must be strictly positive and finite, found: " + rawMedian);
        }
        double rawMad = RobustStatistics.madFromCenter(rawFlux, rawMedian);
        double rawRobustSigma = RobustStatistics.MAD_TO_STD_FACTOR * rawMad;
        double medianCadence = computeMedianCadence(time);

        // Step 3: Normalize flux to relative units centered at 1.0
        double[] normFlux = new double[n];
        double[] normErr = new double[n];
        for (int i = 0; i < n; i++) {
            normFlux[i] = rawFlux[i] / rawMedian;
            normErr[i] = rawErr[i] / rawMedian;
        }

        // Step 4: Partition observations into contiguous segments separated by temporal gaps
        List<ObservationSegment> segments = partitionSegments(time, config.gapThresholdDays());

        // Step 5: First-pass baseline trend estimation per segment using sliding time-window median
        double[] initialBaseline = new double[n];
        if (config.detrendEnabled()) {
            for (ObservationSegment seg : segments) {
                computeSegmentSlidingMedian(time, normFlux, null, seg.startIndex(), seg.endIndex(),
                        config.detrendWindowDays(), initialBaseline);
            }
        } else {
            Arrays.fill(initialBaseline, 1.0);
        }

        // Step 6: Compute residuals from initial baseline and perform transit-preserving outlier detection
        double[] initialResiduals = new double[n];
        for (int i = 0; i < n; i++) {
            initialResiduals[i] = normFlux[i] - initialBaseline[i];
        }
        // Estimate high-frequency white photometric noise using point-to-point robust scatter
        // directly on the normalized flux (immune to sliding-window trend lag).
        double p2pSigma = RobustStatistics.pointToPointRobustSigma(normFlux);
        double residualRobustSigma = RobustStatistics.robustSigmaFromCenter(initialResiduals, 0.0);
        double noiseSigma = (p2pSigma > 1e-12) ? p2pSigma : Math.max(residualRobustSigma, 1e-9);

        boolean[] outlierMask = detectOutliers(time, normFlux, initialResiduals, segments, noiseSigma, config);

        // Identify coherent downward dips (e.g. candidate transits) so the second-pass continuum
        // baseline does not get pulled down during transit events
        boolean[] baselineExcludeMask = Arrays.copyOf(outlierMask, n);
        if (config.protectConsecutiveDips()) {
            double dipThreshold = -3.0 * Math.max(noiseSigma, 1e-9);
            for (ObservationSegment seg : segments) {
                for (int i = seg.startIndex(); i <= seg.endIndex(); i++) {
                    if (initialResiduals[i] < dipThreshold) {
                        boolean prevDip = (i > seg.startIndex()) && (initialResiduals[i - 1] < dipThreshold);
                        boolean nextDip = (i < seg.endIndex()) && (initialResiduals[i + 1] < dipThreshold);
                        if (prevDip || nextDip) {
                            baselineExcludeMask[i] = true;
                        }
                    }
                }
            }
        }

        // Step 7: Re-estimate clean stellar baseline excluding flagged outliers and coherent transit dips
        double[] finalBaseline = new double[n];
        if (config.detrendEnabled()) {
            for (ObservationSegment seg : segments) {
                computeSegmentSlidingMedian(time, normFlux, baselineExcludeMask, seg.startIndex(), seg.endIndex(),
                        config.detrendWindowDays(), finalBaseline);
            }
        } else {
            Arrays.fill(finalBaseline, 1.0);
        }

        // Step 8: Build clean Normalized and Detrended LightCurves (excluding masked outliers)
        int validCount = 0;
        for (boolean masked : outlierMask) {
            if (!masked) validCount++;
        }

        // Safety fallback: if all points were somehow masked, retain all points
        if (validCount == 0) {
            Arrays.fill(outlierMask, false);
            validCount = n;
        }

        double[] cleanTime = new double[validCount];
        double[] cleanNormFlux = new double[validCount];
        double[] cleanNormErr = new double[validCount];
        double[] cleanDetrendedFlux = new double[validCount];
        double[] cleanDetrendedErr = new double[validCount];

        int idx = 0;
        for (int i = 0; i < n; i++) {
            if (!outlierMask[i]) {
                double b = (finalBaseline[i] > 1e-9) ? finalBaseline[i] : 1.0;
                cleanTime[idx] = time[i];
                cleanNormFlux[idx] = normFlux[i];
                cleanNormErr[idx] = normErr[i];
                cleanDetrendedFlux[idx] = normFlux[i] / b;
                cleanDetrendedErr[idx] = normErr[i] / b;
                idx++;
            }
        }

        LightCurve normalizedLc = new LightCurve(rawLightCurve.getTargetId(), cleanTime, cleanNormFlux, cleanNormErr);
        LightCurve detrendedLc = new LightCurve(rawLightCurve.getTargetId(), cleanTime, cleanDetrendedFlux, cleanDetrendedErr);

        // Step 9: Compute comprehensive signal & noise statistics
        double normMed = RobustStatistics.median(cleanNormFlux);
        double normSig = RobustStatistics.robustSigmaFromCenter(cleanNormFlux, normMed);
        double detMed = RobustStatistics.median(cleanDetrendedFlux);
        double detMad = RobustStatistics.madFromCenter(cleanDetrendedFlux, detMed);
        double detSig = RobustStatistics.MAD_TO_STD_FACTOR * detMad;
        double detStd = RobustStatistics.standardDeviation(cleanDetrendedFlux);
        double p2pPpm = RobustStatistics.pointToPointRobustSigma(cleanDetrendedFlux) * 1_000_000.0;

        int rejectedCount = n - validCount;
        PreprocessingStatistics stats = new PreprocessingStatistics(
                n,
                validCount,
                rejectedCount,
                segments.size(),
                medianCadence,
                rawMedian,
                rawMad,
                rawRobustSigma,
                normMed,
                normSig,
                detMed,
                detMad,
                detSig,
                detStd,
                p2pPpm
        );

        log.info("Preprocessed target {}: {}/{} valid epochs ({} outliers masked), {} segments, p2p scatter = {} ppm",
                rawLightCurve.getTargetId(), validCount, n, rejectedCount, segments.size(), String.format("%.1f", p2pPpm));

        return new PreprocessedLightCurve(
                rawLightCurve,
                normalizedLc,
                detrendedLc,
                time,
                normFlux,
                finalBaseline,
                outlierMask,
                segments,
                config,
                stats
        );
    }

    /**
     * Divides a monotonic timestamp array into contiguous observational segments whenever
     * {@code time[i] - time[i-1] > gapThresholdDays}.
     */
    public List<ObservationSegment> partitionSegments(double[] time, double gapThresholdDays) {
        List<ObservationSegment> segments = new ArrayList<>();
        if (time.length == 0) {
            return segments;
        }

        int segStart = 0;
        double gapBefore = 0.0;
        int segIdx = 0;

        for (int i = 1; i < time.length; i++) {
            double dt = time[i] - time[i - 1];
            if (dt > gapThresholdDays) {
                segments.add(new ObservationSegment(
                        segIdx++,
                        segStart,
                        i - 1,
                        time[segStart],
                        time[i - 1],
                        gapBefore
                ));
                segStart = i;
                gapBefore = dt;
            }
        }

        segments.add(new ObservationSegment(
                segIdx,
                segStart,
                time.length - 1,
                time[segStart],
                time[time.length - 1],
                gapBefore
        ));

        return segments;
    }

    /**
     * Computes a time-windowed sliding median strictly within a single contiguous segment [startIdx, endIdx].
     * Uses two-pointer window bounds [left, right] such that |time[j] - time[i]| <= halfWindowDays.
     */
    private void computeSegmentSlidingMedian(
            double[] time,
            double[] flux,
            boolean[] excludeMask,
            int startIdx,
            int endIdx,
            double windowDays,
            double[] outBaseline
    ) {
        double halfWindow = 0.5 * windowDays;
        int left = startIdx;
        int right = startIdx;

        int maxWindowLen = endIdx - startIdx + 1;
        double[] buffer = new double[maxWindowLen];

        for (int i = startIdx; i <= endIdx; i++) {
            double ti = time[i];

            while (left < i && (ti - time[left]) > halfWindow) {
                left++;
            }
            while (right < endIdx && (time[right + 1] - ti) <= halfWindow) {
                right++;
            }

            int count = 0;
            for (int j = left; j <= right; j++) {
                if (excludeMask == null || !excludeMask[j]) {
                    double v = flux[j];
                    if (Double.isFinite(v)) {
                        buffer[count++] = v;
                    }
                }
            }

            if (count == 0) {
                outBaseline[i] = flux[i];
            } else {
                Arrays.sort(buffer, 0, count);
                int mid = count / 2;
                outBaseline[i] = (count % 2 == 1) ? buffer[mid] : 0.5 * (buffer[mid - 1] + buffer[mid]);
            }
        }
    }

    /**
     * Transit-preserving asymmetric outlier detector.
     *
     * <p>Uses a local neighborhood median (radius = 12 cadences within the same segment) to evaluate
     * high-frequency spikes/dropouts without false-positive clipping from slow stellar trend curvature at
     * sliding-window edges, while also checking detrended residuals.
     */
    private boolean[] detectOutliers(
            double[] time,
            double[] normFlux,
            double[] residuals,
            List<ObservationSegment> segments,
            double sigma,
            PreprocessingConfig config
    ) {
        int n = residuals.length;
        boolean[] mask = new boolean[n];
        if (sigma <= 0.0 || !Double.isFinite(sigma)) {
            return mask;
        }

        double upperLimit = config.upperSigmaClip() * sigma;
        double lowerLimit = -config.lowerSigmaClip() * sigma;
        double transitDipCoherenceThreshold = -2.5 * sigma;
        int localRadius = 12;
        double[] localBuf = new double[2 * localRadius + 1];

        for (ObservationSegment seg : segments) {
            int sStart = seg.startIndex();
            int sEnd = seg.endIndex();
            for (int i = sStart; i <= sEnd; i++) {
                int l = Math.max(sStart, i - localRadius);
                int r = Math.min(sEnd, i + localRadius);
                int cnt = 0;
                for (int j = l; j <= r; j++) {
                    localBuf[cnt++] = normFlux[j];
                }
                Arrays.sort(localBuf, 0, cnt);
                double localMed = (cnt % 2 == 1) ? localBuf[cnt / 2] : 0.5 * (localBuf[cnt / 2 - 1] + localBuf[cnt / 2]);
                double localDev = normFlux[i] - localMed;
                double globalDev = residuals[i];

                // A point is a positive spike if it exceeds upperLimit relative to BOTH local continuum and global baseline
                if (localDev > upperLimit && globalDev > upperLimit) {
                    mask[i] = true;
                } else if (globalDev < lowerLimit) {
                    if (config.protectConsecutiveDips()) {
                        boolean prevDip = (i > sStart) && (residuals[i - 1] < transitDipCoherenceThreshold);
                        boolean nextDip = (i < sEnd) && (residuals[i + 1] < transitDipCoherenceThreshold);
                        if (!prevDip && !nextDip) {
                            mask[i] = true;
                        }
                    } else {
                        mask[i] = true;
                    }
                }
            }
        }

        return mask;
    }

    private double computeMedianCadence(double[] time) {
        if (time.length < 2) {
            return 0.0;
        }
        double[] diffs = new double[time.length - 1];
        for (int i = 0; i < time.length - 1; i++) {
            diffs[i] = time[i + 1] - time[i];
        }
        return RobustStatistics.median(diffs);
    }
}
