package org.astra.core.model;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable representation of an astronomical time-series light curve.
 * Times are typically in Barycentric Julian Date (BJD) or Kepler/TESS Barycentric Julian Day (BKJD/BTJD).
 * Flux values are normalized or calibrated electron counts per second.
 */
public final class LightCurve {

    private final String targetId;
    private final double[] time;
    private final double[] flux;
    private final double[] fluxError;

    public LightCurve(String targetId, double[] time, double[] flux, double[] fluxError) {
        this.targetId = Objects.requireNonNull(targetId, "targetId must not be null");
        Objects.requireNonNull(time, "time array must not be null");
        Objects.requireNonNull(flux, "flux array must not be null");
        Objects.requireNonNull(fluxError, "fluxError array must not be null");

        if (time.length != flux.length || time.length != fluxError.length) {
            throw new IllegalArgumentException(String.format(
                    "Dimension mismatch: time=%d, flux=%d, fluxError=%d",
                    time.length, flux.length, fluxError.length));
        }

        this.time = Arrays.copyOf(time, time.length);
        this.flux = Arrays.copyOf(flux, flux.length);
        this.fluxError = Arrays.copyOf(fluxError, fluxError.length);
    }

    public String getTargetId() {
        return targetId;
    }

    public int size() {
        return time.length;
    }

    public boolean isEmpty() {
        return time.length == 0;
    }

    public double[] getTime() {
        return Arrays.copyOf(time, time.length);
    }

    public double[] getFlux() {
        return Arrays.copyOf(flux, flux.length);
    }

    public double[] getFluxError() {
        return Arrays.copyOf(fluxError, fluxError.length);
    }

    public double getTimeAt(int index) {
        return time[index];
    }

    public double getFluxAt(int index) {
        return flux[index];
    }

    public double getFluxErrorAt(int index) {
        return fluxError[index];
    }

    @Override
    public String toString() {
        return "LightCurve[targetId=" + targetId + ", points=" + time.length + "]";
    }
}
