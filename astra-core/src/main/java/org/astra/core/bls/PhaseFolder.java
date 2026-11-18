package org.astra.core.bls;

import org.astra.core.model.LightCurve;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Phase-folding, binned profile generation, and individual transit window inspection utility.
 */
public final class PhaseFolder {

    private PhaseFolder() {
    }

    /**
     * Single phase-folded observation point with phase in [-0.5, +0.5) centered on mid-transit T0 = 0.0.
     */
    public record FoldedPoint(
            double phaseDays,
            double phaseNormalized,
            double flux,
            double fluxError,
            double originalTimeBjd,
            int transitNumber
    ) implements Comparable<FoldedPoint> {
        @Override
        public int compareTo(FoldedPoint o) {
            return Double.compare(this.phaseDays, o.phaseDays);
        }
    }

    /**
     * Summary of an individual predicted transit occurrence across the observation baseline.
     */
    public record PredictedTransitEvent(
            int transitIndex,
            double midTransitBjd,
            double ingressBjd,
            double egressBjd,
            int inTransitPoints,
            double meanInTransitFlux,
            double measuredDepthPpm,
            boolean observed
    ) {
    }

    /**
     * Folds a LightCurve around period {@code periodDays} and mid-transit epoch {@code t0Bjd},
     * shifting phases into {@code [-0.5 * periodDays, +0.5 * periodDays)} so the transit is centered at 0.0.
     */
    public static List<FoldedPoint> foldCentered(LightCurve lightCurve, double periodDays, double t0Bjd) {
        Objects.requireNonNull(lightCurve, "lightCurve must not be null");
        if (periodDays <= 0.0 || !Double.isFinite(periodDays)) {
            throw new IllegalArgumentException("periodDays must be positive and finite");
        }

        int n = lightCurve.size();
        double[] time = lightCurve.getTime();
        double[] flux = lightCurve.getFlux();
        double[] err = lightCurve.getFluxError();

        List<FoldedPoint> folded = new ArrayList<>(n);
        double halfP = 0.5 * periodDays;

        for (int i = 0; i < n; i++) {
            double dt = time[i] - t0Bjd;
            int transitNum = (int) Math.round(dt / periodDays);
            double phaseDays = dt - transitNum * periodDays;
            // Ensure strictly in [-halfP, +halfP)
            while (phaseDays < -halfP) phaseDays += periodDays;
            while (phaseDays >= halfP) phaseDays -= periodDays;
            double phaseNorm = phaseDays / periodDays;

            folded.add(new FoldedPoint(phaseDays, phaseNorm, flux[i], err[i], time[i], transitNum));
        }

        folded.sort(null);
        return folded;
    }

    /**
     * Inspects each predicted transit window across the observation baseline to determine which
     * transits were actually observed vs missed in data gaps.
     */
    public static List<PredictedTransitEvent> inspectTransitEvents(
            LightCurve lightCurve,
            double periodDays,
            double t0Bjd,
            double durationHours,
            double highLevelFlux
    ) {
        List<PredictedTransitEvent> events = new ArrayList<>();
        if (lightCurve.isEmpty() || periodDays <= 0.0) {
            return events;
        }

        double[] time = lightCurve.getTime();
        double[] flux = lightCurve.getFlux();
        double startT = time[0];
        double endT = time[time.length - 1];
        double halfDurDays = (durationHours / 24.0) * 0.5;

        int minK = (int) Math.floor((startT - t0Bjd) / periodDays);
        int maxK = (int) Math.ceil((endT - t0Bjd) / periodDays);

        int idx = 1;
        for (int k = minK; k <= maxK; k++) {
            double center = t0Bjd + k * periodDays;
            double ingress = center - halfDurDays;
            double egress = center + halfDurDays;
            if (egress < startT || ingress > endT) {
                continue;
            }

            int count = 0;
            double sum = 0.0;
            for (int i = 0; i < time.length; i++) {
                if (time[i] >= ingress && time[i] <= egress) {
                    count++;
                    sum += flux[i];
                }
            }
            double meanFlux = (count > 0) ? (sum / count) : Double.NaN;
            double depthPpm = (count > 0) ? (highLevelFlux - meanFlux) * 1_000_000.0 : 0.0;

            events.add(new PredictedTransitEvent(
                    idx++,
                    center,
                    ingress,
                    egress,
                    count,
                    meanFlux,
                    depthPpm,
                    count > 0
            ));
        }

        return events;
    }

    /**
     * Peak-preserving min/max envelope downsampler for visualizing large time series or periodograms
     * without losing narrow 1-3 cadence transit dips or sharp periodogram peaks.
     *
     * @param x         sorted x coordinates
     * @param y         y coordinates
     * @param maxPoints maximum number of output points (must be >= 4)
     * @return 2D array {@code double[2][outLen]} where {@code [0]} is x and {@code [1]} is y
     */
    public static double[][] downsamplePeakPreserving(double[] x, double[] y, int maxPoints) {
        if (x.length != y.length) {
            throw new IllegalArgumentException("Dimension mismatch");
        }
        int n = x.length;
        if (n <= maxPoints || maxPoints < 4) {
            return new double[][]{Arrays.copyOf(x, n), Arrays.copyOf(y, n)};
        }

        int numBuckets = maxPoints / 2;
        double[] outX = new double[numBuckets * 2];
        double[] outY = new double[numBuckets * 2];
        int outIdx = 0;

        for (int b = 0; b < numBuckets; b++) {
            int start = (int) ((long) b * n / numBuckets);
            int end = (int) ((long) (b + 1) * n / numBuckets);
            if (end <= start) end = Math.min(n, start + 1);

            int minI = start;
            int maxI = start;
            for (int i = start + 1; i < end; i++) {
                if (y[i] < y[minI]) minI = i;
                if (y[i] > y[maxI]) maxI = i;
            }

            if (minI <= maxI) {
                outX[outIdx] = x[minI];
                outY[outIdx++] = y[minI];
                if (maxI != minI) {
                    outX[outIdx] = x[maxI];
                    outY[outIdx++] = y[maxI];
                }
            } else {
                outX[outIdx] = x[maxI];
                outY[outIdx++] = y[maxI];
                outX[outIdx] = x[minI];
                outY[outIdx++] = y[minI];
            }
        }

        return new double[][]{
                Arrays.copyOf(outX, outIdx),
                Arrays.copyOf(outY, outIdx)
        };
    }
}
