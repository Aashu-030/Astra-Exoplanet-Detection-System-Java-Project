package org.astra.core.preprocessing;

/**
 * Immutable configuration for the ASTRA transit-preserving light-curve preprocessing pipeline.
 *
 * @param upperSigmaClip         threshold for clipping positive outliers (flares, cosmic rays) in units of robust sigma (e.g. 4.0)
 * @param lowerSigmaClip         threshold for clipping negative outliers in units of robust sigma (e.g. 12.0 — asymmetric to preserve transits)
 * @param protectConsecutiveDips if true, negative deviations spanning >= 2 consecutive cadences are never clipped as outliers
 * @param gapThresholdDays       time gap in days that triggers segment splitting (e.g. 0.5 days = 12 hours)
 * @param detrendWindowDays      full temporal window width in days for sliding-median trend estimation (e.g. 2.0 days, must be >> transit duration)
 * @param detrendEnabled         if true, estimates and divides out the stellar baseline trend
 */
public record PreprocessingConfig(
        double upperSigmaClip,
        double lowerSigmaClip,
        boolean protectConsecutiveDips,
        double gapThresholdDays,
        double detrendWindowDays,
        boolean detrendEnabled
) {
    public PreprocessingConfig {
        if (upperSigmaClip <= 0.0 || !Double.isFinite(upperSigmaClip)) {
            throw new IllegalArgumentException("upperSigmaClip must be finite and positive: " + upperSigmaClip);
        }
        if (lowerSigmaClip <= 0.0 || !Double.isFinite(lowerSigmaClip)) {
            throw new IllegalArgumentException("lowerSigmaClip must be finite and positive: " + lowerSigmaClip);
        }
        if (gapThresholdDays <= 0.0 || !Double.isFinite(gapThresholdDays)) {
            throw new IllegalArgumentException("gapThresholdDays must be finite and positive: " + gapThresholdDays);
        }
        if (detrendWindowDays <= 0.0 || !Double.isFinite(detrendWindowDays)) {
            throw new IllegalArgumentException("detrendWindowDays must be finite and positive: " + detrendWindowDays);
        }
    }

    /**
     * Default research-grade transit-preserving configuration for Kepler and TESS long/short cadence observations.
     * - Upper sigma clip: 4.0 sigma (removes flares and positive cosmic rays)
     * - Lower sigma clip: 10.0 sigma + consecutive dip protection (preserves shallow and deep planetary transits)
     * - Gap threshold: 0.25 days (6 hours)
     * - Detrend window: 2.0 days (48 hours — >10x typical 2-4 hour transit duration)
     */
    public static PreprocessingConfig defaultTransitPreserving() {
        return new PreprocessingConfig(4.0, 10.0, true, 0.25, 2.0, true);
    }
}
