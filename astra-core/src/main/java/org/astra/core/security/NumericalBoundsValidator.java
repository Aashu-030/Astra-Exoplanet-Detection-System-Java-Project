package org.astra.core.security;

import org.astra.core.model.LightCurve;

import java.util.Objects;

/**
 * Defensive validator for astronomical time-series numerical limits,
 * non-finite values (NaN / Inf), array size limits, and temporal consistency.
 */
public final class NumericalBoundsValidator {

    public static final int MAX_TIME_SERIES_POINTS = 5_000_000;
    public static final double MIN_SAFE_BJD = 0.0;
    public static final double MAX_SAFE_BJD = 10_000_000.0; // Several millennia in Julian days

    private NumericalBoundsValidator() {
        // Utility class
    }

    /**
     * Inspects an array allocation request to prevent Integer overflow or OutOfMemoryError attacks.
     *
     * @param requestedSize number of requested elements
     * @param maxElements   upper threshold permitted for this operation
     * @throws SecurityException if requested size exceeds threshold or is non-positive
     */
    public static void checkArrayAllocation(long requestedSize, int maxElements) {
        if (requestedSize <= 0) {
            throw new IllegalArgumentException("Allocation dimension must be strictly positive: " + requestedSize);
        }
        if (requestedSize > maxElements) {
            throw new SecurityException(String.format(
                    "Requested dimension %d exceeds safe allocation limit %d",
                    requestedSize, maxElements));
        }
    }

    /**
     * Validates a LightCurve instance for strict astronomical physical bounds, non-finite values, and temporal ordering.
     *
     * @param lightCurve the light curve to inspect
     * @return true if completely valid
     * @throws SecurityException if security or integrity constraints are breached
     */
    public static boolean validateLightCurve(LightCurve lightCurve) {
        Objects.requireNonNull(lightCurve, "lightCurve must not be null");

        if (lightCurve.size() > MAX_TIME_SERIES_POINTS) {
            throw new SecurityException(String.format(
                    "LightCurve point count (%d) exceeds safety threshold (%d)",
                    lightCurve.size(), MAX_TIME_SERIES_POINTS));
        }

        double[] time = lightCurve.getTime();
        double[] flux = lightCurve.getFlux();
        double[] error = lightCurve.getFluxError();

        double prevTime = Double.NEGATIVE_INFINITY;

        for (int i = 0; i < time.length; i++) {
            double t = time[i];
            double f = flux[i];
            double e = error[i];

            if (Double.isNaN(t) || Double.isInfinite(t)) {
                throw new SecurityException("Non-finite timestamp detected at index " + i + ": " + t);
            }
            if (t < MIN_SAFE_BJD || t > MAX_SAFE_BJD) {
                throw new SecurityException("Timestamp out of safe astronomical bounds at index " + i + ": " + t);
            }
            if (t < prevTime) {
                throw new SecurityException("Non-monotonic timestamp series detected at index " + i + ": " + t + " < " + prevTime);
            }
            prevTime = t;

            if (Double.isNaN(f) || Double.isInfinite(f)) {
                throw new SecurityException("Non-finite flux value detected at index " + i + ": " + f);
            }
            if (Double.isNaN(e) || Double.isInfinite(e) || e < 0.0) {
                throw new SecurityException("Invalid flux uncertainty detected at index " + i + ": " + e);
            }
        }

        return true;
    }
}
