package org.astra.core.precision;

import org.astra.core.characterization.StellarParameters;
import org.astra.core.model.LightCurve;
import org.astra.core.transit.ExposureIntegrationConfig;
import org.astra.core.transit.LimbDarkenedTransitModel;
import org.astra.core.transit.TransitFitResult;
import org.astra.core.transit.TransitModelParameters;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;
import java.util.Random;

/**
 * Phase 6B bounded Metropolis-Hastings MCMC posterior sampler around the physical
 * limb-darkened transit fit, accounting for correlated noise (Pont beta scaling),
 * stellar radius/mass priors, (Rp/R*, b) degeneracy, and Gelman-Rubin R-hat / ESS diagnostics.
 */
public final class BayesianTransitCharacterizer {

    private static final double SOLAR_RADIUS_IN_EARTH = 109.076;

    public record PosteriorEstimate(double median, double errMinus, double errPlus) {}

    public record PosteriorResult(
            PosteriorEstimate rpOverRs,
            PosteriorEstimate impactParameterB,
            PosteriorEstimate aOverRs,
            PosteriorEstimate planetRadiusEarth,
            double rHatMax,
            double minEss,
            double acceptanceRate,
            int totalSamples
    ) {}

    public PosteriorResult samplePosterior(
            LightCurve lc,
            TransitFitResult mapFit,
            StellarParameters star,
            double redNoiseBeta,
            int chains,
            int stepsPerChain,
            long seed) {
        Objects.requireNonNull(lc, "lc");
        Objects.requireNonNull(mapFit, "mapFit");

        int nChains = Math.max(2, Math.min(8, chains));
        int nSteps = Math.max(200, Math.min(4000, stepsPerChain));
        int burnIn = nSteps / 3;
        int keptPerChain = nSteps - burnIn;

        double[] t = lc.getTime();
        double[] f = lc.getFlux();
        double[] e = lc.getFluxError();
        double beta = Double.isFinite(redNoiseBeta) && redNoiseBeta >= 1.0 ? redNoiseBeta : 1.0;

        TransitModelParameters p0 = mapFit.bestFitParameters();
        // Keep all in-transit + ingress/egress points plus a bounded out-of-transit baseline sample
        double period = p0.periodDays();
        double t0 = p0.transitEpochBjd();
        double aRs0 = Math.max(2.0, p0.scaledSemiMajorAxisAr());
        double halfWindowPhase = Math.min(0.12, Math.max(0.025, 1.35 / Math.max(2.0, aRs0)));

        int count = 0;
        for (int i = 0; i < t.length; i++) {
            double ph = Math.abs((((t[i] - t0) % period) + period) % period);
            if (ph > period * 0.5) ph = period - ph;
            if (ph / period <= halfWindowPhase || (i % 30 == 0)) count++;
        }
        double[] subT = new double[count];
        double[] subF = new double[count];
        double[] subInvVar = new double[count];
        int idx = 0;
        for (int i = 0; i < t.length; i++) {
            double ph = Math.abs((((t[i] - t0) % period) + period) % period);
            if (ph > period * 0.5) ph = period - ph;
            if (ph / period <= halfWindowPhase || (i % 30 == 0)) {
                subT[idx] = t[i];
                subF[idx] = f[i];
                double sig = (e != null && Double.isFinite(e[i]) && e[i] > 1e-7) ? e[i] * beta : 1e-3 * beta;
                subInvVar[idx] = 1.0 / (sig * sig);
                idx++;
            }
        }

        double u1 = p0.limbDarkeningU1();
        double u2 = p0.limbDarkeningU2();
        ExposureIntegrationConfig expCfg = mapFit.exposureConfig() != null
                ? mapFit.exposureConfig() : ExposureIntegrationConfig.keplerLongCadenceDefault();

        double[][][] chainSamples = new double[nChains][3][keptPerChain];
        double[] allRpRs = new double[nChains * keptPerChain];
        double[] allB = new double[nChains * keptPerChain];
        double[] allARs = new double[nChains * keptPerChain];
        double[] allRpEarth = new double[nChains * keptPerChain];

        double rStarMean = (star != null && star.radiusSolar() != null && star.radiusSolar().isAvailable())
                ? star.radiusSolar().value() : 1.0;
        double rStarErr = (star != null && star.radiusSolar() != null && Double.isFinite(star.radiusSolar().upperUncertainty()))
                ? Math.max(0.02, star.radiusSolar().upperUncertainty()) : 0.05 * rStarMean;

        int totalAccepted = 0;
        int totalProposed = 0;
        Random rng = new Random(seed);

        double sigRpRs = (mapFit.fittedRadiusRatioRpOverRs() != null && Double.isFinite(mapFit.fittedRadiusRatioRpOverRs().upperUncertainty()) && mapFit.fittedRadiusRatioRpOverRs().upperUncertainty() > 1e-5)
                ? mapFit.fittedRadiusRatioRpOverRs().upperUncertainty() : Math.max(0.0005, p0.radiusRatioRpOverRs() * 0.015);
        double sigB = (mapFit.fittedImpactParameterB() != null && Double.isFinite(mapFit.fittedImpactParameterB().upperUncertainty()) && mapFit.fittedImpactParameterB().upperUncertainty() > 1e-3)
                ? mapFit.fittedImpactParameterB().upperUncertainty() : 0.03;
        double sigARs = (mapFit.fittedScaledSemiMajorAxisAr() != null && Double.isFinite(mapFit.fittedScaledSemiMajorAxisAr().upperUncertainty()) && mapFit.fittedScaledSemiMajorAxisAr().upperUncertainty() > 1e-3)
                ? mapFit.fittedScaledSemiMajorAxisAr().upperUncertainty() : Math.max(0.10, aRs0 * 0.02);

        for (int c = 0; c < nChains; c++) {
            double curRpRs = clamp(p0.radiusRatioRpOverRs() + rng.nextGaussian() * sigRpRs * 0.5, 0.002, 0.35);
            double curB = clamp(p0.impactParameter() + rng.nextGaussian() * sigB * 0.5, 0.0, 0.96);
            double curARs = clamp(aRs0 + rng.nextGaussian() * sigARs * 0.5, 1.8, 120.0);
            double curLogP = logPosterior(subT, subF, subInvVar, period, t0, curRpRs, curB, curARs, u1, u2, expCfg, aRs0);

            double stepRpRs = sigRpRs * 1.1;
            double stepB = sigB * 1.1;
            double stepARs = sigARs * 1.1;
            int acc0 = 0, acc1 = 0, acc2 = 0;

            for (int s = 0; s < nSteps; s++) {
                // 1. Update Rp/R*
                double propRpRs = curRpRs + rng.nextGaussian() * stepRpRs;
                totalProposed++;
                if (propRpRs > 0.001 && propRpRs < 0.40) {
                    double propLogP = logPosterior(subT, subF, subInvVar, period, t0, propRpRs, curB, curARs, u1, u2, expCfg, aRs0);
                    if (propLogP >= curLogP || Math.log(rng.nextDouble()) < (propLogP - curLogP)) {
                        curRpRs = propRpRs;
                        curLogP = propLogP;
                        totalAccepted++;
                        if (s < burnIn) acc0++;
                    }
                }
                // 2. Correlated (b, a/R*) move along constant-duration ridge T14 ~ sqrt(1-b^2)/(a/R*)
                double propB = curB + rng.nextGaussian() * stepB;
                totalProposed++;
                if (propB >= 0.0 && propB <= 0.96) {
                    double durScale = Math.sqrt(Math.max(0.05, 1.0 - propB * propB))
                            / Math.sqrt(Math.max(0.05, 1.0 - curB * curB));
                    double propARsRidge = clamp(curARs * durScale, 1.5, 150.0);
                    double propLogP = logPosterior(subT, subF, subInvVar, period, t0, curRpRs, propB, propARsRidge, u1, u2, expCfg, aRs0);
                    if (propLogP >= curLogP || Math.log(rng.nextDouble()) < (propLogP - curLogP)) {
                        curB = propB;
                        curARs = propARsRidge;
                        curLogP = propLogP;
                        totalAccepted++;
                        if (s < burnIn) acc1++;
                    }
                }
                // 3. Update a/R*
                double propARs = curARs + rng.nextGaussian() * stepARs;
                totalProposed++;
                if (propARs > 1.5 && propARs < 150.0) {
                    double propLogP = logPosterior(subT, subF, subInvVar, period, t0, curRpRs, curB, propARs, u1, u2, expCfg, aRs0);
                    if (propLogP >= curLogP || Math.log(rng.nextDouble()) < (propLogP - curLogP)) {
                        curARs = propARs;
                        curLogP = propLogP;
                        totalAccepted++;
                        if (s < burnIn) acc2++;
                    }
                }

                if (s < burnIn && (s + 1) % 50 == 0) {
                    stepRpRs = adaptStep(stepRpRs, acc0 / 50.0, 1e-5, 0.1);
                    stepB = adaptStep(stepB, acc1 / 50.0, 1e-3, 0.35);
                    stepARs = adaptStep(stepARs, acc2 / 50.0, 1e-2, 10.0);
                    acc0 = acc1 = acc2 = 0;
                }
                if (s >= burnIn) {
                    int k = s - burnIn;
                    chainSamples[c][0][k] = curRpRs;
                    chainSamples[c][1][k] = curB;
                    chainSamples[c][2][k] = curARs;
                    int flat = c * keptPerChain + k;
                    allRpRs[flat] = curRpRs;
                    allB[flat] = curB;
                    allARs[flat] = curARs;
                    double rStarDraw = Math.max(0.08, rStarMean + rng.nextGaussian() * rStarErr);
                    allRpEarth[flat] = curRpRs * rStarDraw * SOLAR_RADIUS_IN_EARTH;
                }
            }
        }

        double rHat0 = computeRHat(chainSamples, 0);
        double rHat1 = computeRHat(chainSamples, 1);
        double rHat2 = computeRHat(chainSamples, 2);
        double rHatMax = Math.max(rHat0, Math.max(rHat1, rHat2));

        double ess0 = computeEss(chainSamples[0][0]) * nChains;
        double ess1 = computeEss(chainSamples[0][1]) * nChains;
        double ess2 = computeEss(chainSamples[0][2]) * nChains;
        double minEss = Math.min(ess0, Math.min(ess1, ess2));

        return new PosteriorResult(
                summarize(allRpRs),
                summarize(allB),
                summarize(allARs),
                summarize(allRpEarth),
                rHatMax,
                minEss,
                totalProposed > 0 ? (double) totalAccepted / totalProposed : 0.0,
                nChains * keptPerChain
        );
    }

    private double logPosterior(
            double[] t, double[] f, double[] invVar,
            double period, double t0, double rpRs, double b, double aRs,
            double u1, double u2, ExposureIntegrationConfig expCfg, double aRsPriorMean) {
        TransitModelParameters params = new TransitModelParameters(
                period, t0, rpRs, aRs, b, u1, u2, 1.0, 0.0,
                TransitModelParameters.LimbDarkeningProvenance.CONSTRAINED_PRIOR);
        double chi2 = 0.0;
        for (int i = 0; i < t.length; i++) {
            double pred = LimbDarkenedTransitModel.evaluateAtTime(t[i], params, expCfg);
            double d = f[i] - pred;
            chi2 += invVar[i] * d * d;
        }
        // Weak physical prior on a/R* around MAP/stellar density expectation
        double priorSig = Math.max(1.5, 0.35 * aRsPriorMean);
        double z = (aRs - aRsPriorMean) / priorSig;
        return -0.5 * (chi2 + z * z);
    }

    private static PosteriorEstimate summarize(double[] samples) {
        double[] s = samples.clone();
        Arrays.sort(s);
        double q16 = quantile(s, 0.16);
        double q50 = quantile(s, 0.50);
        double q84 = quantile(s, 0.84);
        return new PosteriorEstimate(q50, Math.max(0.0, q50 - q16), Math.max(0.0, q84 - q50));
    }

    private static double quantile(double[] sorted, double q) {
        if (sorted.length == 0) return 0.0;
        double pos = q * (sorted.length - 1);
        int lo = (int) Math.floor(pos);
        int hi = Math.min(sorted.length - 1, lo + 1);
        double frac = pos - lo;
        return sorted[lo] * (1.0 - frac) + sorted[hi] * frac;
    }

    /**
     * Rank-normalized split R-hat (Vehtari et al., 2021): splits each chain in half,
     * rank-normalizes all draws via inverse normal CDF (Blom plotting position),
     * and computes split Gelman-Rubin R-hat.
     */
    private static double computeRHat(double[][][] chains, int paramIdx) {
        int mOrig = chains.length;
        int nOrig = chains[0][paramIdx].length;
        int half = nOrig / 2;
        if (mOrig < 2 || half < 4) return 1.0;

        int m = mOrig * 2;
        int total = m * half;
        double[] flat = new double[total];
        Integer[] order = new Integer[total];
        int idx = 0;
        for (int c = 0; c < mOrig; c++) {
            for (int k = 0; k < half; k++) {
                flat[idx] = chains[c][paramIdx][k];
                order[idx] = idx;
                idx++;
            }
            for (int k = 0; k < half; k++) {
                flat[idx] = chains[c][paramIdx][half + k];
                order[idx] = idx;
                idx++;
            }
        }
        Arrays.sort(order, Comparator.comparingDouble(i -> flat[i]));
        double[] z = new double[total];
        for (int r = 0; r < total; r++) {
            double p = (r + 1.0 - 0.375) / (total + 0.25);
            z[order[r]] = inverseNormalCdf(p);
        }

        double[][] splitChains = new double[m][half];
        for (int c = 0; c < m; c++) {
            System.arraycopy(z, c * half, splitChains[c], 0, half);
        }

        double[] chainMeans = new double[m];
        double grandMean = 0.0;
        for (int c = 0; c < m; c++) {
            double sum = 0.0;
            for (double v : splitChains[c]) sum += v;
            chainMeans[c] = sum / half;
            grandMean += chainMeans[c];
        }
        grandMean /= m;

        double w = 0.0;
        double b = 0.0;
        for (int c = 0; c < m; c++) {
            double s2 = 0.0;
            for (double v : splitChains[c]) {
                double d = v - chainMeans[c];
                s2 += d * d;
            }
            w += s2 / (half - 1);
            double dm = chainMeans[c] - grandMean;
            b += dm * dm;
        }
        w /= m;
        b = (b / (m - 1)) * half;
        if (w <= 1e-18) return 1.0;
        double varHat = ((half - 1.0) / half) * w + (1.0 / half) * b;
        return Math.sqrt(Math.max(1.0, varHat / w));
    }

    private static double inverseNormalCdf(double p) {
        // Acklam's rational approximation for inverse standard normal CDF
        double a1 = -3.969683028665376e+01, a2 = 2.209460984245205e+02, a3 = -2.759285104469687e+02,
                a4 = 1.383577518672690e+02, a5 = -3.066479806614716e+01, a6 = 2.506628277459239e+00;
        double b1 = -5.447609879822406e+01, b2 = 1.615858368580409e+02, b3 = -1.556989798598866e+02,
                b4 = 6.680131188771972e+01, b5 = -1.328068155288572e+01;
        double c1 = -7.784894002430293e-03, c2 = -3.223964580411365e-01, c3 = -2.400758277161838e+00,
                c4 = -2.549732539343734e+00, c5 = 4.374664141464968e+00, c6 = 2.938163982698783e+00;
        double d1 = 7.784695709041462e-03, d2 = 3.224671290700398e-01, d3 = 2.445134137142996e+00,
                d4 = 3.754408661907416e+00;
        double pLow = 0.02425;
        double pHigh = 1.0 - pLow;
        if (p < pLow) {
            double q = Math.sqrt(-2.0 * Math.log(p));
            return (((((c1 * q + c2) * q + c3) * q + c4) * q + c5) * q + c6)
                    / ((((d1 * q + d2) * q + d3) * q + d4) * q + 1.0);
        }
        if (p <= pHigh) {
            double q = p - 0.5;
            double r = q * q;
            return (((((a1 * r + a2) * r + a3) * r + a4) * r + a5) * r + a6) * q
                    / (((((b1 * r + b2) * r + b3) * r + b4) * r + b5) * r + 1.0);
        }
        double q = Math.sqrt(-2.0 * Math.log(1.0 - p));
        return -(((((c1 * q + c2) * q + c3) * q + c4) * q + c5) * q + c6)
                / ((((d1 * q + d2) * q + d3) * q + d4) * q + 1.0);
    }

    private static double computeEss(double[] chain) {
        int n = chain.length;
        if (n < 10) return n;
        double mean = 0.0;
        for (double v : chain) mean += v;
        mean /= n;
        double var = 0.0;
        for (double v : chain) {
            double d = v - mean;
            var += d * d;
        }
        var /= n;
        if (var <= 1e-18) return n;

        double tau = 1.0;
        int maxLag = Math.min(n / 4, 40);
        for (int lag = 1; lag < maxLag; lag++) {
            double cov = 0.0;
            for (int i = 0; i < n - lag; i++) {
                cov += (chain[i] - mean) * (chain[i + lag] - mean);
            }
            double rho = (cov / (n - lag)) / var;
            if (rho <= 0.0) break;
            tau += 2.0 * rho;
        }
        return Math.max(1.0, n / Math.max(1.0, tau));
    }

    private static double adaptStep(double curStep, double accRate, double minStep, double maxStep) {
        double scale = accRate < 0.22 ? 0.75 : (accRate > 0.48 ? 1.25 : 1.0);
        return clamp(curStep * scale, minStep, maxStep);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
