package org.astra.core.precision;

import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.RobustStatistics;

import java.util.Arrays;
import java.util.Objects;

/**
 * Phase 6B adaptive light-curve preprocessor with asymmetric flare masking,
 * iterative transit-preserving continuum detrending, and Pont et al. (2006)
 * correlated red-noise beta estimation.
 */
public final class AdaptiveLightCurvePreprocessor {

    public record AdaptiveResult(
            LightCurve detrendedCurve,
            int flaresMasked,
            int outliersRemoved,
            double redNoiseBeta,
            double cdppPpm,
            double whiteNoisePpm,
            double attenuationFraction
    ) {}

    public AdaptiveResult preprocess(LightCurve raw, double windowHours) {
        return preprocess(raw, windowHours, Double.NaN, Double.NaN, Double.NaN);
    }

    public AdaptiveResult preprocess(
            LightCurve raw,
            double windowHours,
            double knownOrTrialPeriodDays,
            double knownOrTrialEpochBjd,
            double knownOrTrialDurationHours) {
        Objects.requireNonNull(raw, "raw");
        int n = raw.size();
        if (n < 10) {
            return new AdaptiveResult(raw, 0, 0, 1.0, 0.0, 0.0, 0.0);
        }

        double[] t = raw.getTime();
        double[] f = raw.getFlux();
        double[] err = raw.getFluxError();

        double medianFlux = RobustStatistics.median(f);
        if (!Double.isFinite(medianFlux) || Math.abs(medianFlux) < 1e-12) {
            medianFlux = 1.0;
        }
        double[] normF = new double[n];
        double[] normErr = new double[n];
        for (int i = 0; i < n; i++) {
            normF[i] = f[i] / medianFlux;
            normErr[i] = (err != null && Double.isFinite(err[i]) && err[i] > 0) ? err[i] / medianFlux : Double.NaN;
        }

        // 1. Asymmetric flare & positive-spike masking (protect negative transit dips!)
        boolean[] masked = new boolean[n];
        int flares = 0;
        int outliers = 0;
        double mad = RobustStatistics.robustSigma(normF);
        if (!Double.isFinite(mad) || mad < 1e-7) mad = 1e-4;
        double med = RobustStatistics.median(normF);

        for (int i = 0; i < n; i++) {
            double dev = normF[i] - med;
            if (dev > 4.5 * mad) {
                masked[i] = true;
                flares++;
                // Check exponential decay tail (next 1-2 points elevated > 2.5*mad)
                if (i + 1 < n && (normF[i + 1] - med) > 2.5 * mad) {
                    masked[i + 1] = true;
                    flares++;
                }
            } else if (dev < -12.0 * mad) {
                // Extreme single-point drop glitch; check neighbors so real deep transits are preserved
                boolean leftLow = (i > 0) && (normF[i - 1] - med) < -3.0 * mad;
                boolean rightLow = (i + 1 < n) && (normF[i + 1] - med) < -3.0 * mad;
                if (!leftLow && !rightLow) {
                    masked[i] = true;
                    outliers++;
                }
            }
        }

        // 2. Optional in-transit mask during continuum estimation to avoid transit-depth attenuation
        boolean hasTrialEphemeris = Double.isFinite(knownOrTrialPeriodDays) && knownOrTrialPeriodDays > 0
                && Double.isFinite(knownOrTrialEpochBjd)
                && Double.isFinite(knownOrTrialDurationHours) && knownOrTrialDurationHours > 0;
        boolean[] transitMask = new boolean[n];
        if (hasTrialEphemeris) {
            double halfDurDays = (knownOrTrialDurationHours / 24.0) * 0.65;
            for (int i = 0; i < n; i++) {
                double phase = Math.abs(((t[i] - knownOrTrialEpochBjd) % knownOrTrialPeriodDays + knownOrTrialPeriodDays)
                        % knownOrTrialPeriodDays);
                if (phase > knownOrTrialPeriodDays * 0.5) {
                    phase = knownOrTrialPeriodDays - phase;
                }
                if (phase <= halfDurDays) {
                    transitMask[i] = true;
                }
            }
        }

        // 3. Sliding-window robust continuum (Tukey biweight-inspired clipped median)
        double halfWinDays = Math.max(0.15, windowHours / 48.0);
        double[] trendMasked = estimateContinuum(t, normF, masked, transitMask, halfWinDays);
        double[] trendUnmasked = hasTrialEphemeris
                ? estimateContinuum(t, normF, masked, new boolean[n], halfWinDays)
                : trendMasked;

        // Build clean detrended LightCurve (dropping flare/glitch points)
        int kept = 0;
        for (int i = 0; i < n; i++) {
            if (!masked[i] && Double.isFinite(normF[i]) && Double.isFinite(trendMasked[i]) && trendMasked[i] > 0) {
                kept++;
            }
        }
        if (kept < 10) {
            return new AdaptiveResult(raw, flares, outliers, 1.0, 0.0, 0.0, 0.0);
        }

        double[] outT = new double[kept];
        double[] outF = new double[kept];
        double[] outE = new double[kept];
        int idx = 0;
        double sumSqDiff = 0.0;
        int diffCount = 0;
        double prevRes = Double.NaN;

        for (int i = 0; i < n; i++) {
            if (!masked[i] && Double.isFinite(normF[i]) && Double.isFinite(trendMasked[i]) && trendMasked[i] > 0) {
                outT[idx] = t[i];
                outF[idx] = normF[i] / trendMasked[i];
                outE[idx] = Double.isFinite(normErr[i]) ? (normErr[i] / trendMasked[i]) : mad;
                if (idx > 0 && !transitMask[i] && Double.isFinite(prevRes)) {
                    double d = outF[idx] - prevRes;
                    sumSqDiff += d * d;
                    diffCount++;
                }
                if (!transitMask[i]) {
                    prevRes = outF[idx];
                }
                idx++;
            }
        }

        double whiteNoise = diffCount > 5 ? Math.sqrt(sumSqDiff / (2.0 * diffCount)) : mad;
        double beta = estimateRedNoiseBeta(outT, outF, whiteNoise);
        double cdppPpm = whiteNoise * beta * 1e6;

        // Estimate transit-depth attenuation if trial ephemeris is known
        double attenuation = 0.0;
        if (hasTrialEphemeris) {
            double depthMasked = 0.0;
            double depthUnmasked = 0.0;
            int cnt = 0;
            for (int i = 0; i < n; i++) {
                if (!masked[i] && transitMask[i] && trendMasked[i] > 0 && trendUnmasked[i] > 0) {
                    depthMasked += (1.0 - normF[i] / trendMasked[i]);
                    depthUnmasked += (1.0 - normF[i] / trendUnmasked[i]);
                    cnt++;
                }
            }
            if (cnt > 0 && depthMasked > 1e-6) {
                attenuation = Math.max(0.0, Math.min(1.0, (depthMasked - depthUnmasked) / depthMasked));
            }
        }

        LightCurve detrended = new LightCurve(raw.getTargetId(), outT, outF, outE);
        return new AdaptiveResult(detrended, flares, outliers, beta, cdppPpm, whiteNoise * 1e6, attenuation);
    }

    private static double[] estimateContinuum(
            double[] t, double[] f, boolean[] masked, boolean[] transitMask, double halfWinDays) {
        int n = t.length;
        double[] trend = new double[n];
        double[] buf = new double[Math.min(n, 512)];
        int left = 0;
        int right = 0;
        for (int i = 0; i < n; i++) {
            double ti = t[i];
            while (left < n && t[left] < ti - halfWinDays) left++;
            while (right < n && t[right] <= ti + halfWinDays) right++;
            int count = 0;
            for (int j = left; j < right && count < buf.length; j++) {
                if (!masked[j] && !transitMask[j] && Double.isFinite(f[j])) {
                    buf[count++] = f[j];
                }
            }
            if (count == 0) {
                trend[i] = 1.0;
            } else {
                Arrays.sort(buf, 0, count);
                double med = buf[count / 2];
                // Iterative 3-sigma clip mean around median for smooth continuum
                double sum = 0.0;
                int c = 0;
                double sumAbs = 0.0;
                for (int k = 0; k < count; k++) sumAbs += Math.abs(buf[k] - med);
                double madLocal = Math.max(1e-6, 1.4826 * (sumAbs / count));
                for (int k = 0; k < count; k++) {
                    if (Math.abs(buf[k] - med) <= 2.8 * madLocal) {
                        sum += buf[k];
                        c++;
                    }
                }
                trend[i] = c > 0 ? (sum / c) : med;
            }
        }
        return trend;
    }

    private static double estimateRedNoiseBeta(double[] t, double[] f, double whiteSigma) {
        if (t.length < 30 || !Double.isFinite(whiteSigma) || whiteSigma <= 1e-8) {
            return 1.0;
        }
        // Bin at ~0.08 days (~2 hours) and compare binned scatter against whiteSigma / sqrt(M)
        double binWidthDays = 0.08;
        double t0 = t[0];
        int maxBins = Math.max(1, (int) Math.ceil((t[t.length - 1] - t0) / binWidthDays) + 1);
        if (maxBins > 5000) return 1.0;

        double[] binSum = new double[maxBins];
        int[] binCount = new int[maxBins];
        for (int i = 0; i < t.length; i++) {
            int b = (int) Math.floor((t[i] - t0) / binWidthDays);
            if (b >= 0 && b < maxBins && Double.isFinite(f[i])) {
                binSum[b] += f[i] - 1.0;
                binCount[b]++;
            }
        }

        double sumSq = 0.0;
        double sumExpectedVar = 0.0;
        int validBins = 0;
        for (int b = 0; b < maxBins; b++) {
            if (binCount[b] >= 2) {
                double mean = binSum[b] / binCount[b];
                sumSq += mean * mean;
                sumExpectedVar += (whiteSigma * whiteSigma) / binCount[b];
                validBins++;
            }
        }
        if (validBins < 4 || sumExpectedVar <= 0) return 1.0;
        double observedVar = sumSq / validBins;
        double expectedVar = sumExpectedVar / validBins;
        double beta = Math.sqrt(Math.max(1.0, observedVar / expectedVar));
        return Math.min(4.0, beta);
    }
}
