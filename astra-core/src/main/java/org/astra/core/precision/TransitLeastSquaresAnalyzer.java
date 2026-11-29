package org.astra.core.precision;

import org.astra.core.bls.BlsConfig;
import org.astra.core.bls.BoxLeastSquaresAnalyzer;
import org.astra.core.characterization.StellarParameters;
import org.astra.core.model.LightCurve;
import org.astra.core.transit.ExposureIntegrationConfig;
import org.astra.core.transit.LimbDarkenedTransitModel;
import org.astra.core.transit.TransitModelParameters;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Phase 6B Java-native Transit Least Squares (TLS) detector inspired by Hippke & Heller (2019).
 * Replaces flat-box templates with physical limb-darkened ingress/egress templates integrated
 * over finite exposure time, with stellar-density-aware duration bounds.
 */
public final class TransitLeastSquaresAnalyzer {

    private static final int TEMPLATE_BINS = 64;

    public record TlsCandidate(
            double periodDays,
            double epochBjd,
            double durationHours,
            double depthPpm,
            double tlsSde,
            double snr,
            double deltaChi2,
            double oddEvenSigma,
            double secondaryEclipseSigma,
            double deltaBicVsBox
    ) {}

    public record TlsResult(
            String targetId,
            int periodsEvaluated,
            long elapsedMillis,
            List<TlsCandidate> topCandidates
    ) {}

    public TlsResult search(LightCurve lc, StellarParameters star, BlsConfig config) {
        Objects.requireNonNull(lc, "lc");
        Objects.requireNonNull(config, "config");
        long t0 = System.currentTimeMillis();

        int n = lc.size();
        if (n < 25) {
            return new TlsResult(lc.getTargetId(), 0, 0L, List.of());
        }

        double[] time = lc.getTime();
        double[] flux = lc.getFlux();
        double[] err = lc.getFluxError();

        // Normalize to unit baseline and compute inverse-variance weights
        double[] res = new double[n];
        double[] invVar = new double[n];
        double sumW = 0.0;
        double sumWF = 0.0;
        for (int i = 0; i < n; i++) {
            double s = (err != null && Double.isFinite(err[i]) && err[i] > 1e-7) ? err[i] : 1e-3;
            double w = 1.0 / (s * s);
            invVar[i] = w;
            sumW += w;
            sumWF += w * flux[i];
        }
        double meanFlux = sumW > 0 ? sumWF / sumW : 1.0;
        double nullChi2 = 0.0;
        for (int i = 0; i < n; i++) {
            res[i] = flux[i] - meanFlux;
            nullChi2 += invVar[i] * res[i] * res[i];
        }

        // Build physical limb-darkened template profile (depth normalized to 1.0 at mid-transit)
        double u1 = 0.40;
        double u2 = 0.26;
        if (star != null && star.effectiveTempKelvin() != null && star.effectiveTempKelvin().isAvailable()) {
            // Smooth Claret-like quadratic LD approximation across Teff
            double tNorm = Math.max(0.0, Math.min(1.0, (star.effectiveTempKelvin().value() - 3000.0) / 4000.0));
            u1 = 0.52 - 0.22 * tNorm;
            u2 = 0.20 + 0.12 * tNorm;
        }
        double[] template = buildNormalizedTemplate(u1, u2);

        double baseline = time[n - 1] - time[0];
        double minP = Math.max(0.35, config.minPeriodDays());
        double maxP = Math.min(config.maxPeriodDays(), Math.max(minP + 0.5, baseline * 0.85));

        // Stellar density ratio (rho_star / rho_sun) for physical duration bounds
        double rhoRatio = 1.0;
        if (star != null && star.massSolar() != null && star.radiusSolar() != null
                && star.massSolar().isAvailable() && star.radiusSolar().isAvailable()
                && star.massSolar().value() > 0.05 && star.radiusSolar().value() > 0.05) {
            rhoRatio = star.massSolar().value() / Math.pow(star.radiusSolar().value(), 3.0);
        }

        // Optimal frequency step ~ (1 / (3 * baseline)) * (T_dur / P)
        List<Double> periods = new ArrayList<>(4096);
        double fMin = 1.0 / maxP;
        double fMax = 1.0 / minP;
        double freq = fMin;
        while (freq <= fMax && periods.size() < 25_000) {
            periods.add(1.0 / freq);
            double pCur = 1.0 / freq;
            double expectedDurDays = (13.0 / 24.0) * Math.cbrt(pCur / 365.25) / Math.cbrt(Math.max(0.05, rhoRatio));
            double df = Math.max(1e-5, (expectedDurDays / pCur) / (2.5 * Math.max(2.0, baseline)));
            freq += df;
        }

        int numP = periods.size();
        double[] srScores = new double[numP];
        double[] bestT0s = new double[numP];
        double[] bestDurs = new double[numP];
        double[] bestDepths = new double[numP];

        int phaseBins = 200;
        double[] binSumW = new double[phaseBins];
        double[] binSumWR = new double[phaseBins];

        for (int pi = 0; pi < numP; pi++) {
            double p = periods.get(pi);
            Arrays.fill(binSumW, 0.0);
            Arrays.fill(binSumWR, 0.0);

            for (int i = 0; i < n; i++) {
                double ph = ((time[i] - time[0]) % p) / p;
                if (ph < 0) ph += 1.0;
                int b = Math.min(phaseBins - 1, (int) (ph * phaseBins));
                binSumW[b] += invVar[i];
                binSumWR[b] += invVar[i] * res[i];
            }

            // Physical transit duration bounds around stellar-density expectation (wider when star is unknown)
            double expectedQ = ((13.0 / 24.0) * Math.cbrt(p / 365.25) / Math.cbrt(Math.max(0.05, rhoRatio))) / p;
            double minQ = Math.max(0.008, expectedQ * 0.40);
            double maxQ = Math.min(0.16, Math.max(minQ * 1.5, expectedQ * (star == null ? 2.60 : 1.95)));

            double bestSr = 0.0;
            double bestPhaseCenter = 0.0;
            double bestQ = expectedQ;
            double bestDepth = 0.0;

            for (int durBins = Math.max(2, (int) Math.round(minQ * phaseBins));
                 durBins <= Math.max(3, (int) Math.round(maxQ * phaseBins));
                 durBins += Math.max(1, durBins / 4)) {

                for (int start = 0; start < phaseBins; start++) {
                    double num = 0.0;
                    double den = 0.0;
                    for (int k = 0; k < durBins; k++) {
                        int b = (start + k) % phaseBins;
                        int tIdx = Math.min(TEMPLATE_BINS - 1, (k * TEMPLATE_BINS) / durBins);
                        double g = template[tIdx];
                        num += g * binSumWR[b];
                        den += g * g * binSumW[b];
                    }
                    // Transit must be a flux dip (depth > 0 -> num < 0)
                    if (den > 0 && num < 0) {
                        double depth = -num / den;
                        double sr = Math.sqrt((num * num) / den);
                        if (sr > bestSr) {
                            bestSr = sr;
                            bestPhaseCenter = ((start + durBins * 0.5) % phaseBins) / phaseBins;
                            bestQ = (double) durBins / phaseBins;
                            bestDepth = depth;
                        }
                    }
                }
            }

            srScores[pi] = bestSr;
            bestT0s[pi] = time[0] + bestPhaseCenter * p;
            bestDurs[pi] = bestQ * p * 24.0;
            bestDepths[pi] = bestDepth;
        }

        // Compute TLS SDE = (SR - median(SR)) / MAD(SR)
        double[] sortedSr = srScores.clone();
        Arrays.sort(sortedSr);
        double medSr = sortedSr[sortedSr.length / 2];
        double[] absDev = new double[sortedSr.length];
        for (int i = 0; i < sortedSr.length; i++) absDev[i] = Math.abs(srScores[i] - medSr);
        Arrays.sort(absDev);
        double madSr = Math.max(1e-6, 1.4826 * absDev[absDev.length / 2]);

        List<Integer> peakIndices = new ArrayList<>();
        for (int i = 0; i < numP; i++) {
            double sde = (srScores[i] - medSr) / madSr;
            if (sde >= 4.0) {
                peakIndices.add(i);
            }
        }
        peakIndices.sort(Comparator.comparingDouble((Integer i) -> srScores[i]).reversed());

        List<TlsCandidate> top = new ArrayList<>();
        for (int idx : peakIndices) {
            double p = periods.get(idx);
            boolean harmonicDup = false;
            for (TlsCandidate existing : top) {
                double ratio = p / existing.periodDays();
                if (Math.abs(ratio - 1.0) < 0.03 || Math.abs(ratio - 2.0) < 0.04 || Math.abs(ratio - 0.5) < 0.03) {
                    harmonicDup = true;
                    break;
                }
            }
            if (harmonicDup) continue;

            double tlsSde = (srScores[idx] - medSr) / madSr;
            double deltaChi2 = srScores[idx] * srScores[idx];
            double snr = srScores[idx];
            double oddEvenSig = computeOddEvenSigma(time, res, invVar, p, bestT0s[idx], bestDurs[idx] / 24.0);
            double secSig = computeSecondarySigma(time, res, invVar, p, bestT0s[idx], bestDurs[idx] / 24.0);
            double deltaBicVsBox = computeDeltaBicVsBox(
                    time, res, invVar, p, bestT0s[idx], bestDurs[idx] / 24.0, bestDepths[idx], template);

            top.add(new TlsCandidate(
                    p, bestT0s[idx], bestDurs[idx], bestDepths[idx] * 1e6,
                    tlsSde, snr, deltaChi2, oddEvenSig, secSig, deltaBicVsBox
            ));
            if (top.size() >= Math.max(1, config.topCandidatesCount())) break;
        }

        long elapsed = System.currentTimeMillis() - t0;
        return new TlsResult(lc.getTargetId(), numP, elapsed, top);
    }

    private double[] buildNormalizedTemplate(double u1, double u2) {
        double[] t = new double[TEMPLATE_BINS];
        double rpRs = 0.08;
        double aRs = 10.0;
        double b = 0.35;
        double durPhase = 0.08;
        double maxDrop = 1e-9;
        TransitModelParameters params = new TransitModelParameters(
                1.0, 1.0, rpRs, aRs, b, u1, u2, 1.0, 0.0,
                TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF);
        ExposureIntegrationConfig expCfg = ExposureIntegrationConfig.keplerLongCadenceDefault();
        for (int i = 0; i < TEMPLATE_BINS; i++) {
            double x = ((i + 0.5) / TEMPLATE_BINS - 0.5) * durPhase;
            // Use LimbDarkenedTransitModel over phase [-durPhase/2, +durPhase/2]
            double modelFlux = LimbDarkenedTransitModel.evaluateAtTime(1.0 + x, params, expCfg);
            double drop = Math.max(0.0, 1.0 - modelFlux);
            t[i] = drop;
            if (drop > maxDrop) maxDrop = drop;
        }
        for (int i = 0; i < TEMPLATE_BINS; i++) {
            t[i] /= maxDrop;
        }
        return t;
    }

    private static double computeOddEvenSigma(
            double[] time, double[] res, double[] invVar, double p, double t0, double durDays) {
        double sumOdd = 0, wOdd = 0, sumEven = 0, wEven = 0;
        double halfDur = durDays * 0.5;
        for (int i = 0; i < time.length; i++) {
            long epochIdx = Math.round((time[i] - t0) / p);
            double dt = Math.abs(time[i] - (t0 + epochIdx * p));
            if (dt <= halfDur) {
                if ((epochIdx & 1L) == 0L) {
                    sumEven += invVar[i] * (-res[i]);
                    wEven += invVar[i];
                } else {
                    sumOdd += invVar[i] * (-res[i]);
                    wOdd += invVar[i];
                }
            }
        }
        if (wOdd <= 0 || wEven <= 0) return 0.0;
        double dOdd = sumOdd / wOdd;
        double dEven = sumEven / wEven;
        double errDiff = Math.sqrt(1.0 / wOdd + 1.0 / wEven);
        return errDiff > 0 ? Math.abs(dOdd - dEven) / errDiff : 0.0;
    }

    private static double computeSecondarySigma(
            double[] time, double[] res, double[] invVar, double p, double t0, double durDays) {
        double sumSec = 0, wSec = 0;
        double halfDur = durDays * 0.5;
        double tSec0 = t0 + 0.5 * p;
        for (int i = 0; i < time.length; i++) {
            long epochIdx = Math.round((time[i] - tSec0) / p);
            double dt = Math.abs(time[i] - (tSec0 + epochIdx * p));
            if (dt <= halfDur) {
                sumSec += invVar[i] * (-res[i]);
                wSec += invVar[i];
            }
        }
        if (wSec <= 0) return 0.0;
        double dSec = sumSec / wSec;
        return dSec > 0 ? dSec * Math.sqrt(wSec) : 0.0;
    }

    private static double computeDeltaBicVsBox(
            double[] time, double[] res, double[] invVar,
            double p, double t0, double durDays, double tlsDepth, double[] template) {
        double halfDur = durDays * 0.5;
        double chi2Tls = 0.0;
        double sumInW = 0.0, sumInWR = 0.0;
        for (int i = 0; i < time.length; i++) {
            long epochIdx = Math.round((time[i] - t0) / p);
            double dt = time[i] - (t0 + epochIdx * p);
            if (Math.abs(dt) <= halfDur) {
                double frac = (dt + halfDur) / durDays;
                int tIdx = Math.max(0, Math.min(TEMPLATE_BINS - 1, (int) (frac * TEMPLATE_BINS)));
                double pred = -tlsDepth * template[tIdx];
                double diff = res[i] - pred;
                chi2Tls += invVar[i] * diff * diff;
                sumInW += invVar[i];
                sumInWR += invVar[i] * res[i];
            }
        }
        if (sumInW <= 0) return 0.0;
        double boxDepth = -sumInWR / sumInW;
        double chi2Box = 0.0;
        for (int i = 0; i < time.length; i++) {
            long epochIdx = Math.round((time[i] - t0) / p);
            double dt = time[i] - (t0 + epochIdx * p);
            if (Math.abs(dt) <= halfDur) {
                double diff = res[i] + boxDepth;
                chi2Box += invVar[i] * diff * diff;
            }
        }
        return chi2Box - chi2Tls;
    }
}
