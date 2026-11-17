package org.astra.core.preprocessing;

import java.util.Arrays;

/**
 * Robust statistical estimators for astronomical time series.
 * Resilient against solar/stellar flares, cosmic rays, and planetary transit dips.
 */
public final class RobustStatistics {

    /**
     * Conversion constant from Median Absolute Deviation (MAD) to Gaussian standard deviation:
     * 1 / Phi^-1(0.75) ≈ 1.482602218505602
     */
    public static final double MAD_TO_STD_FACTOR = 1.482602218505602;

    private RobustStatistics() {
    }

    /**
     * Computes the exact median of a non-empty array of finite values.
     * Performs a defensive copy so the input array is never mutated.
     */
    public static double median(double[] values) {
        if (values == null || values.length == 0) {
            throw new IllegalArgumentException("Cannot compute median of null or empty array");
        }
        double[] copy = new double[values.length];
        int count = 0;
        for (double v : values) {
            if (Double.isFinite(v)) {
                copy[count++] = v;
            }
        }
        if (count == 0) {
            throw new IllegalArgumentException("Array contains no finite values");
        }
        Arrays.sort(copy, 0, count);
        int mid = count / 2;
        if (count % 2 == 1) {
            return copy[mid];
        } else {
            return 0.5 * (copy[mid - 1] + copy[mid]);
        }
    }

    /**
     * Computes the median of a slice [startInclusive, endExclusive) without mutating the source array.
     */
    public static double medianSlice(double[] values, int startInclusive, int endExclusive) {
        int len = endExclusive - startInclusive;
        if (len <= 0) {
            throw new IllegalArgumentException("Empty slice");
        }
        double[] slice = new double[len];
        int count = 0;
        for (int i = startInclusive; i < endExclusive; i++) {
            double v = values[i];
            if (Double.isFinite(v)) {
                slice[count++] = v;
            }
        }
        if (count == 0) {
            return Double.NaN;
        }
        Arrays.sort(slice, 0, count);
        int mid = count / 2;
        return (count % 2 == 1) ? slice[mid] : 0.5 * (slice[mid - 1] + slice[mid]);
    }

    /**
     * Computes the Median Absolute Deviation (MAD) from the median:
     * MAD = median(|x - median(x)|)
     */
    public static double mad(double[] values) {
        double med = median(values);
        return madFromCenter(values, med);
    }

    /**
     * Computes the Median Absolute Deviation (MAD) around a pre-computed central tendency.
     */
    public static double madFromCenter(double[] values, double center) {
        double[] deviations = new double[values.length];
        int count = 0;
        for (double v : values) {
            if (Double.isFinite(v)) {
                deviations[count++] = Math.abs(v - center);
            }
        }
        if (count == 0) {
            throw new IllegalArgumentException("Array contains no finite values");
        }
        Arrays.sort(deviations, 0, count);
        int mid = count / 2;
        return (count % 2 == 1) ? deviations[mid] : 0.5 * (deviations[mid - 1] + deviations[mid]);
    }

    /**
     * Computes the robust Gaussian-equivalent standard deviation:
     * sigma_MAD = 1.4826 * MAD
     */
    public static double robustSigma(double[] values) {
        return MAD_TO_STD_FACTOR * mad(values);
    }

    /**
     * Computes the robust Gaussian-equivalent standard deviation around a known center.
     */
    public static double robustSigmaFromCenter(double[] values, double center) {
        return MAD_TO_STD_FACTOR * madFromCenter(values, center);
    }

    /**
     * Computes the robust point-to-point scatter using first differences:
     * sigma_p2p = (1.4826 / sqrt(2)) * median(|x_{i+1} - x_i|)
     * This estimator measures high-frequency white photometric noise independently of low-frequency stellar trends or transits.
     */
    public static double pointToPointRobustSigma(double[] values) {
        if (values == null || values.length < 2) {
            return 0.0;
        }
        double[] diffs = new double[values.length - 1];
        int count = 0;
        for (int i = 0; i < values.length - 1; i++) {
            double d = Math.abs(values[i + 1] - values[i]);
            if (Double.isFinite(d)) {
                diffs[count++] = d;
            }
        }
        if (count == 0) {
            return 0.0;
        }
        Arrays.sort(diffs, 0, count);
        int mid = count / 2;
        double medDiff = (count % 2 == 1) ? diffs[mid] : 0.5 * (diffs[mid - 1] + diffs[mid]);
        return (MAD_TO_STD_FACTOR / Math.sqrt(2.0)) * medDiff;
    }

    /**
     * Computes classic arithmetic mean of finite elements.
     */
    public static double mean(double[] values) {
        double sum = 0.0;
        int count = 0;
        for (double v : values) {
            if (Double.isFinite(v)) {
                sum += v;
                count++;
            }
        }
        return count > 0 ? sum / count : Double.NaN;
    }

    /**
     * Computes sample standard deviation of finite elements.
     */
    public static double standardDeviation(double[] values) {
        double m = mean(values);
        if (Double.isNaN(m)) return Double.NaN;
        double sumSq = 0.0;
        int count = 0;
        for (double v : values) {
            if (Double.isFinite(v)) {
                double diff = v - m;
                sumSq += diff * diff;
                count++;
            }
        }
        return count > 1 ? Math.sqrt(sumSq / (count - 1)) : 0.0;
    }
}
