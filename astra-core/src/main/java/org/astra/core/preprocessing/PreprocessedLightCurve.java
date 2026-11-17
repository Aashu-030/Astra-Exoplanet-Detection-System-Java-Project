package org.astra.core.preprocessing;

import org.astra.core.model.LightCurve;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable, reproducible output of the ASTRA light-curve preprocessing pipeline.
 * Preserves the original observations, normalized series, estimated stellar trend,
 * detrended series, outlier rejection masks, and observational segment boundaries.
 */
public final class PreprocessedLightCurve {

    private final LightCurve rawLightCurve;
    private final LightCurve normalizedLightCurve;
    private final LightCurve detrendedLightCurve;
    private final double[] fullTimestamps;
    private final double[] fullNormalizedFlux;
    private final double[] fullTrendBaseline;
    private final boolean[] outlierMask;
    private final List<ObservationSegment> segments;
    private final PreprocessingConfig config;
    private final PreprocessingStatistics statistics;

    public PreprocessedLightCurve(
            LightCurve rawLightCurve,
            LightCurve normalizedLightCurve,
            LightCurve detrendedLightCurve,
            double[] fullTimestamps,
            double[] fullNormalizedFlux,
            double[] fullTrendBaseline,
            boolean[] outlierMask,
            List<ObservationSegment> segments,
            PreprocessingConfig config,
            PreprocessingStatistics statistics
    ) {
        this.rawLightCurve = Objects.requireNonNull(rawLightCurve, "rawLightCurve must not be null");
        this.normalizedLightCurve = Objects.requireNonNull(normalizedLightCurve, "normalizedLightCurve must not be null");
        this.detrendedLightCurve = Objects.requireNonNull(detrendedLightCurve, "detrendedLightCurve must not be null");
        this.fullTimestamps = Arrays.copyOf(Objects.requireNonNull(fullTimestamps), fullTimestamps.length);
        this.fullNormalizedFlux = Arrays.copyOf(Objects.requireNonNull(fullNormalizedFlux), fullNormalizedFlux.length);
        this.fullTrendBaseline = Arrays.copyOf(Objects.requireNonNull(fullTrendBaseline), fullTrendBaseline.length);
        this.outlierMask = Arrays.copyOf(Objects.requireNonNull(outlierMask), outlierMask.length);
        this.segments = Collections.unmodifiableList(List.copyOf(Objects.requireNonNull(segments)));
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.statistics = Objects.requireNonNull(statistics, "statistics must not be null");
    }

    /**
     * Original unmutated input LightCurve (e.g., in electrons/sec).
     */
    public LightCurve getRawLightCurve() {
        return rawLightCurve;
    }

    /**
     * Normalized LightCurve containing only valid (non-outlier) epochs, centered at median = 1.0.
     */
    public LightCurve getNormalizedLightCurve() {
        return normalizedLightCurve;
    }

    /**
     * Final detrended and outlier-cleaned LightCurve centered at 1.0, ready for transit search.
     */
    public LightCurve getDetrendedLightCurve() {
        return detrendedLightCurve;
    }

    /**
     * All input timestamps (aligned 1-to-1 with rawLightCurve).
     */
    public double[] getFullTimestamps() {
        return Arrays.copyOf(fullTimestamps, fullTimestamps.length);
    }

    /**
     * Normalized flux for all input epochs (including masked outliers, aligned 1-to-1 with rawLightCurve).
     */
    public double[] getFullNormalizedFlux() {
        return Arrays.copyOf(fullNormalizedFlux, fullNormalizedFlux.length);
    }

    /**
     * Estimated low-frequency stellar brightness trend at all input epochs (in normalized relative units).
     */
    public double[] getFullTrendBaseline() {
        return Arrays.copyOf(fullTrendBaseline, fullTrendBaseline.length);
    }

    /**
     * Boolean mask aligned with rawLightCurve where true indicates the sample was rejected as an anomalous outlier.
     */
    public boolean[] getOutlierMask() {
        return Arrays.copyOf(outlierMask, outlierMask.length);
    }

    /**
     * Contiguous observational segments separated by temporal gaps exceeding config.gapThresholdDays().
     */
    public List<ObservationSegment> getSegments() {
        return segments;
    }

    /**
     * Exact configuration parameters used to produce this result.
     */
    public PreprocessingConfig getConfig() {
        return config;
    }

    /**
     * Quantitative signal and noise statistics before and after preprocessing.
     */
    public PreprocessingStatistics getStatistics() {
        return statistics;
    }
}
