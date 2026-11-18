package org.astra.core.bls;

import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.RobustStatistics;
import org.astra.core.security.NumericalBoundsValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.DoubleConsumer;

/**
 * Research-Grade Box Least Squares (BLS) Exoplanet Transit Detection Engine.
 *
 * <p>Implements the exact weighted least-squares formulation of Kovács, Zucker &amp; Mazeh (2002),
 * <i>"A box-fitting algorithm in the search for periodic transits"</i>, A&amp;A 391, 369–377:
 *
 * <ul>
 *   <li>Inverse-variance weights: $w_i = \sigma_i^{-2} / \sum_k \sigma_k^{-2}$ such that $\sum w_i = 1$.</li>
 *   <li>Weighted zero-mean centered flux: $\tilde{x}_i = x_i - \bar{x}_w$ where $\bar{x}_w = \sum w_i x_i$.</li>
 *   <li>For each trial period $P$, phases $\phi_i = ((t_i - t_{\min}) \bmod P) / P \in [0, 1)$ are binned into
 *       $M$ phase bins, accumulating bin weights $r_m = \sum_{i \in B_m} w_i$ and weighted flux sums
 *       $s_m = \sum_{i \in B_m} w_i \tilde{x}_i$.</li>
 *   <li>Using circular prefix sums of length $2M$, any trial box $[j_1, j_2]$ of width $k$ bins has
 *       cumulative weight $r = \sum_{m=j_1}^{j_2} r_m$ and cumulative deficit $s = \sum_{m=j_1}^{j_2} s_m$.</li>
 *   <li>Only boxes with $s < 0$ (brightness dips where in-transit flux $L < H$) are evaluated, maximizing
 *       the Signal Residue power:
 *       $$SR(P) = \max_{j_1, k} \sqrt{\frac{s^2}{r(1 - r)}}$$
 *       and corresponding weighted chi-squared reduction $\Delta \chi^2 = \left(\sum \sigma_i^{-2}\right) \frac{s^2}{r(1-r)}$.</li>
 * </ul>
 */
public class BoxLeastSquaresAnalyzer {

    private static final Logger log = LoggerFactory.getLogger(BoxLeastSquaresAnalyzer.class);

    /**
     * Performs a transit search after masking out a known or higher-ranked transit candidate window
     * $[T_0 + k P_{\text{mask}} \pm 0.65 T_{\text{dur,mask}}]$ to enable multi-planet iterative discovery
     * (e.g., uncovering ultra-short rocky planets beneath a deeper outer planet transit).
     */
    public LightCurve maskTransitCandidate(LightCurve input, double periodDays, double t0Bjd, double durationHours) {
        Objects.requireNonNull(input, "input must not be null");
        double halfWindowDays = (durationHours / 24.0) * 0.65;

        double[] t = input.getTime();
        double[] f = input.getFlux();
        double[] e = input.getFluxError();

        int keep = 0;
        boolean[] drop = new boolean[t.length];
        for (int i = 0; i < t.length; i++) {
            double phaseDist = Math.abs(((t[i] - t0Bjd) % periodDays + periodDays + 0.5 * periodDays) % periodDays - 0.5 * periodDays);
            if (phaseDist <= halfWindowDays) {
                drop[i] = true;
            } else {
                keep++;
            }
        }

        double[] ct = new double[keep];
        double[] cf = new double[keep];
        double[] ce = new double[keep];
        int idx = 0;
        for (int i = 0; i < t.length; i++) {
            if (!drop[i]) {
                ct[idx] = t[i];
                cf[idx] = f[i];
                ce[idx] = e[i];
                idx++;
            }
        }
        return new LightCurve(input.getTargetId(), ct, cf, ce);
    }
    public BlsPeriodogram analyze(LightCurve lightCurve) {
        return analyze(lightCurve, BlsConfig.defaultShortPeriodSearch(), null, null);
    }

    /**
     * Runs a BLS transit search with custom configuration, optional progress callback, and cancellation token.
     *
     * @param lightCurve       detrended or normalized input LightCurve
     * @param config           BLS search parameters
     * @param progressCallback optional callback receiving completion fraction in [0.0, 1.0]
     * @param cancelFlag       optional cancellation flag; if set to true, search terminates cleanly
     * @return complete BlsPeriodogram with ranked candidates and spectrum
     */
    public BlsPeriodogram analyze(
            LightCurve lightCurve,
            BlsConfig config,
            DoubleConsumer progressCallback,
            AtomicBoolean cancelFlag
    ) {
        long startNs = System.nanoTime();
        Objects.requireNonNull(lightCurve, "lightCurve must not be null");
        Objects.requireNonNull(config, "config must not be null");

        if (lightCurve.size() < Math.max(10, config.minInTransitPoints() * 2)) {
            throw new IllegalArgumentException("LightCurve has too few points (" + lightCurve.size() + ") for BLS search");
        }
        NumericalBoundsValidator.validateLightCurve(lightCurve);

        int n = lightCurve.size();
        double[] time = lightCurve.getTime();
        double[] flux = lightCurve.getFlux();
        double[] err = lightCurve.getFluxError();

        double tMin = time[0];
        double tMax = time[n - 1];
        double baselineDays = tMax - tMin;
        if (baselineDays <= 0.0) {
            throw new IllegalArgumentException("Observation baseline must be strictly positive: " + baselineDays);
        }

        // Step 1: Compute normalized inverse-variance weights w_i and weighted zero-mean flux xTilde_i
        double[] invVar = new double[n];
        double sumInvVar = 0.0;
        for (int i = 0; i < n; i++) {
            double sigma = (err[i] > 1e-9 && Double.isFinite(err[i])) ? err[i] : 1e-4;
            double iv = 1.0 / (sigma * sigma);
            invVar[i] = iv;
            sumInvVar += iv;
        }
        if (sumInvVar <= 0.0 || !Double.isFinite(sumInvVar)) {
            throw new IllegalArgumentException("Invalid total inverse variance weight: " + sumInvVar);
        }

        double[] w = new double[n];
        double weightedMeanFlux = 0.0;
        for (int i = 0; i < n; i++) {
            w[i] = invVar[i] / sumInvVar;
            weightedMeanFlux += w[i] * flux[i];
        }

        double[] xTilde = new double[n];
        for (int i = 0; i < n; i++) {
            xTilde[i] = flux[i] - weightedMeanFlux;
        }

        // Relative timestamps dt_i = t_i - tMin for fast modulo folding
        double[] dt = new double[n];
        for (int i = 0; i < n; i++) {
            dt[i] = time[i] - tMin;
        }

        // Step 2: Generate scientifically justified frequency grid -> sorted ascending trialPeriods
        double[] trialPeriods = generateTrialPeriods(baselineDays, config);
        int numPeriods = trialPeriods.length;

        double[] srSpectrum = new double[numPeriods];
        double[] bestDurHours = new double[numPeriods];
        double[] bestDepth = new double[numPeriods];
        double[] bestT0Offset = new double[numPeriods];

        double minDurDays = config.minDurationHours() / 24.0;
        double maxDurDays = config.maxDurationHours() / 24.0;
        int mBins = config.phaseBins();

        // Step 3: Evaluate BLS across the frequency grid using bounded parallel worker chunks
        int threads = Math.min(config.workerThreads(), numPeriods);
        AtomicInteger completedCounter = new AtomicInteger(0);

        if (threads <= 1 || numPeriods < 200) {
            evaluatePeriodSlice(0, numPeriods, trialPeriods, dt, w, xTilde, mBins,
                    minDurDays, maxDurDays, config.durationGridSteps(), config.minInTransitPoints(),
                    srSpectrum, bestDurHours, bestDepth, bestT0Offset,
                    completedCounter, numPeriods, progressCallback, cancelFlag);
        } else {
            ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
                Thread t = new Thread(r, "astra-bls-worker");
                t.setDaemon(true);
                return t;
            });
            try {
                List<Callable<Void>> tasks = new ArrayList<>(threads);
                int chunkSize = (numPeriods + threads - 1) / threads;
                for (int t = 0; t < threads; t++) {
                    final int startIdx = t * chunkSize;
                    final int endIdx = Math.min(numPeriods, startIdx + chunkSize);
                    if (startIdx >= endIdx) break;
                    tasks.add(() -> {
                        evaluatePeriodSlice(startIdx, endIdx, trialPeriods, dt, w, xTilde, mBins,
                                minDurDays, maxDurDays, config.durationGridSteps(), config.minInTransitPoints(),
                                srSpectrum, bestDurHours, bestDepth, bestT0Offset,
                                completedCounter, numPeriods, progressCallback, cancelFlag);
                        return null;
                    });
                }
                List<Future<Void>> futures = pool.invokeAll(tasks);
                for (Future<Void> f : futures) {
                    f.get();
                }
            } catch (Exception ex) {
                throw new RuntimeException("Parallel BLS execution failed: " + ex.getMessage(), ex);
            } finally {
                pool.shutdownNow();
            }
        }

        // Step 4: Normalize SR spectrum to Signal Detection Efficiency (SDE) using robust local/global MAD
        double[] sdeSpectrum = computeSdeSpectrum(srSpectrum);

        // Step 5: Extract, refine, and rank top distinct candidate peaks + classify harmonics
        List<BlsCandidate> candidates = extractAndRankCandidates(
                lightCurve, time, flux, w, xTilde, sumInvVar, weightedMeanFlux,
                tMin, baselineDays, trialPeriods, srSpectrum, sdeSpectrum,
                bestDurHours, bestDepth, bestT0Offset, config
        );

        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        if (progressCallback != null) {
            progressCallback.accept(1.0);
        }

        BlsCandidate top = candidates.isEmpty() ? null : candidates.get(0);
        log.info("BLS search completed on {} ({} pts, baseline={} d): {} periods evaluated in {} ms. Top P={} d (SDE={}, depth={} ppm)",
                lightCurve.getTargetId(), n, String.format("%.2f", baselineDays), numPeriods, elapsedMs,
                top != null ? String.format("%.6f", top.periodDays()) : "NONE",
                top != null ? String.format("%.2f", top.sde()) : "0.0",
                top != null ? String.format("%.1f", top.transitDepthPpm()) : "0.0");

        return new BlsPeriodogram(
                lightCurve.getTargetId(),
                trialPeriods,
                srSpectrum,
                sdeSpectrum,
                bestDurHours,
                bestDepth,
                candidates,
                config,
                baselineDays,
                numPeriods,
                elapsedMs
        );
    }

    /**
     * Generates a uniform-in-frequency grid sorted in ascending order of orbital period $P = 1/f$.
     * Optimal frequency step: $\Delta f = \frac{\tau_{\min} / P_{\max}}{\text{oversampling} \times T_{\text{baseline}}}$.
     */
    public double[] generateTrialPeriods(double baselineDays, BlsConfig config) {
        double fMin = 1.0 / config.maxPeriodDays();
        double fMax = 1.0 / config.minPeriodDays();
        double minDurDays = config.minDurationHours() / 24.0;

        // Characteristic duty cycle q_char at intermediate period
        double pChar = Math.sqrt(config.minPeriodDays() * config.maxPeriodDays());
        double qChar = Math.max(0.005, Math.min(0.15, minDurDays / pChar));
        double df = qChar / (config.oversamplingFactor() * Math.max(baselineDays, 1.0));

        long rawSteps = (long) Math.ceil((fMax - fMin) / df) + 1;
        int numSteps = (int) Math.max(50, Math.min(rawSteps, config.maxTrialPeriods()));
        double actualDf = (fMax - fMin) / Math.max(1, numSteps - 1);

        double[] periods = new double[numSteps];
        // Populate in ascending order of period (descending frequency from fMax down to fMin)
        for (int i = 0; i < numSteps; i++) {
            double freq = fMax - i * actualDf;
            periods[i] = 1.0 / freq;
        }
        return periods;
    }

    private void evaluatePeriodSlice(
            int startIdx,
            int endIdx,
            double[] trialPeriods,
            double[] dt,
            double[] w,
            double[] xTilde,
            int mBins,
            double minDurDays,
            double maxDurDays,
            int durSteps,
            int minInTransitPts,
            double[] srSpectrum,
            double[] bestDurHours,
            double[] bestDepth,
            double[] bestT0Offset,
            AtomicInteger completedCounter,
            int totalPeriods,
            DoubleConsumer progressCallback,
            AtomicBoolean cancelFlag
    ) {
        int n = dt.length;
        int twoM = 2 * mBins;

        // Reusable thread-local primitive buffers (zero per-period heap allocations)
        double[] binR = new double[mBins];
        double[] binS = new double[mBins];
        int[] binCount = new int[mBins];

        double[] prefR = new double[twoM + 1];
        double[] prefS = new double[twoM + 1];
        int[] prefC = new int[twoM + 1];

        for (int pIdx = startIdx; pIdx < endIdx; pIdx++) {
            if (cancelFlag != null && cancelFlag.get()) {
                return;
            }

            double p = trialPeriods[pIdx];
            double invP = 1.0 / p;

            Arrays.fill(binR, 0.0);
            Arrays.fill(binS, 0.0);
            Arrays.fill(binCount, 0);

            // Fold timestamps into M phase bins
            for (int i = 0; i < n; i++) {
                double cycles = dt[i] * invP;
                double phase = cycles - Math.floor(cycles);
                int bin = (int) (phase * mBins);
                if (bin >= mBins) bin = mBins - 1;
                else if (bin < 0) bin = 0;

                binR[bin] += w[i];
                binS[bin] += w[i] * xTilde[i];
                binCount[bin]++;
            }

            // Build circular prefix sums of length 2M
            for (int m = 0; m < twoM; m++) {
                int src = (m < mBins) ? m : (m - mBins);
                prefR[m + 1] = prefR[m] + binR[src];
                prefS[m + 1] = prefS[m] + binS[src];
                prefC[m + 1] = prefC[m] + binCount[src];
            }

            // Determine valid bin widths k corresponding to [minDurDays, maxDurDays]
            // Physical duty cycle q = T_dur / P is capped at 0.25 (transits never last >25% of an orbit)
            double qMin = Math.max(1.0 / mBins, minDurDays * invP);
            double qMax = Math.min(0.25, maxDurDays * invP);

            int kMin = Math.max(1, (int) Math.floor(qMin * mBins));
            int kMax = Math.max(kMin, Math.min(mBins / 4, (int) Math.ceil(qMax * mBins)));
            int kStep = Math.max(1, (kMax - kMin) / Math.max(1, durSteps));

            double maxSr = 0.0;
            double optDurH = minDurDays * 24.0;
            double optDepth = 0.0;
            double optCenterPhase = 0.0;

            for (int k = kMin; k <= kMax; k += kStep) {
                for (int j1 = 0; j1 < mBins; j1++) {
                    int j2 = j1 + k;
                    int pts = prefC[j2] - prefC[j1];
                    if (pts < minInTransitPts) {
                        continue;
                    }

                    double s = prefS[j2] - prefS[j1];
                    // Only consider flux dips (s < 0)
                    if (s >= 0.0) {
                        continue;
                    }

                    double r = prefR[j2] - prefR[j1];
                    if (r <= 1e-7 || r >= 0.5) {
                        continue;
                    }

                    double srSq = (s * s) / (r * (1.0 - r));
                    if (srSq > maxSr * maxSr) {
                        maxSr = Math.sqrt(srSq);
                        optDepth = -s / (r * (1.0 - r));
                        optDurH = ((double) k / mBins) * p * 24.0;
                        optCenterPhase = ((j1 + 0.5 * k) / mBins) % 1.0;
                    }
                }
            }

            srSpectrum[pIdx] = maxSr;
            bestDurHours[pIdx] = optDurH;
            bestDepth[pIdx] = optDepth;
            bestT0Offset[pIdx] = optCenterPhase * p;

            int done = completedCounter.incrementAndGet();
            if (progressCallback != null && (done % 500 == 0 || done == totalPeriods)) {
                progressCallback.accept((double) done / totalPeriods);
            }
        }
    }

    /**
     * Computes Signal Detection Efficiency (SDE) across the SR spectrum.
     * Subtracts a wide running median continuum (to remove long-period red-noise trend in SR)
     * and normalizes by the robust scatter $1.4826 \times \text{MAD}(SR - B_{SR})$ using unclipped signed residuals.
     */
    private double[] computeSdeSpectrum(double[] srSpectrum) {
        int len = srSpectrum.length;
        double[] sde = new double[len];
        if (len == 0) return sde;

        // Detrend slow baseline drift in SR spectrum using a wide window
        int halfWin = Math.max(25, len / 10);
        double[] signedResiduals = new double[len];
        double[] buf = new double[2 * halfWin + 1];

        int stride = Math.max(1, halfWin / 8);
        for (int i = 0; i < len; i += stride) {
            int l = Math.max(0, i - halfWin);
            int r = Math.min(len - 1, i + halfWin);
            int cnt = 0;
            for (int j = l; j <= r; j += 2) {
                buf[cnt++] = srSpectrum[j];
            }
            double localMed = RobustStatistics.medianSlice(buf, 0, cnt);
            int nextI = Math.min(len, i + stride);
            for (int k = i; k < nextI; k++) {
                signedResiduals[k] = srSpectrum[k] - localMed;
            }
        }

        double robSigma = RobustStatistics.robustSigmaFromCenter(signedResiduals, 0.0);
        if (robSigma <= 1e-12) {
            robSigma = RobustStatistics.standardDeviation(signedResiduals);
        }
        if (robSigma <= 1e-12) {
            return sde;
        }

        for (int i = 0; i < len; i++) {
            sde[i] = Math.max(0.0, signedResiduals[i] / robSigma);
        }
        return sde;
    }

    /**
     * Identifies distinct local maxima in the BLS periodogram, performs exact unbinned evaluation of
     * in-transit epochs, observed transit counts, formal depth uncertainty, and harmonic relationships.
     */
    private List<BlsCandidate> extractAndRankCandidates(
            LightCurve lightCurve,
            double[] time,
            double[] flux,
            double[] w,
            double[] xTilde,
            double sumInvVar,
            double weightedMeanFlux,
            double tMin,
            double baselineDays,
            double[] trialPeriods,
            double[] srSpectrum,
            double[] sdeSpectrum,
            double[] bestDurHours,
            double[] bestDepth,
            double[] bestT0Offset,
            BlsConfig config
    ) {
        int numPeriods = trialPeriods.length;
        Integer[] indices = new Integer[numPeriods];
        for (int i = 0; i < numPeriods; i++) {
            indices[i] = i;
        }
        // Sort period indices by descending SDE (or SR)
        Arrays.sort(indices, Comparator.comparingDouble((Integer i) -> sdeSpectrum[i]).reversed());

        List<BlsCandidate> selected = new ArrayList<>();
        List<Double> selectedPeriods = new ArrayList<>();

        for (int idx : indices) {
            if (selected.size() >= config.topCandidatesCount()) {
                break;
            }
            if (srSpectrum[idx] <= 0.0) {
                break;
            }

            double p = trialPeriods[idx];
            // Skip if within 1.5% of an already-selected peak (same peak shoulder)
            boolean tooClose = false;
            for (double existingP : selectedPeriods) {
                if (Math.abs(p - existingP) / existingP < 0.015) {
                    tooClose = true;
                    break;
                }
            }
            if (tooClose) {
                continue;
            }

            // Refine exact in-transit statistics on the unbinned data around this candidate
            double t0Binned = tMin + bestT0Offset[idx];
            double durH = bestDurHours[idx];
            double durDays = durH / 24.0;

            // Fine 2D local grid refinement over epoch offset (+-1.5 phase bins) and duration (+-15%)
            // to eliminate discrete phase-bin quantization error on T0, duration, and depth
            double binWidthDays = p / config.phaseBins();
            double bestLocalSr = -1.0;
            double t0 = t0Binned;
            double rExact = 0.0;
            double sExact = 0.0;
            int inTransitPts = 0;

            for (int dStep = -2; dStep <= 2; dStep++) {
                double candDurDays = durDays * (1.0 + dStep * 0.05);
                if (candDurDays < config.minDurationHours() / 24.0 || candDurDays > config.maxDurationHours() / 24.0) {
                    continue;
                }
                double halfDur = 0.5 * candDurDays;
                for (int tStep = -4; tStep <= 4; tStep++) {
                    double candT0 = t0Binned + tStep * 0.35 * binWidthDays;
                    double rTry = 0.0;
                    double sTry = 0.0;
                    int ptsTry = 0;
                    for (int i = 0; i < time.length; i++) {
                        double phaseDist = Math.abs(((time[i] - candT0) % p + p + 0.5 * p) % p - 0.5 * p);
                        if (phaseDist <= halfDur) {
                            rTry += w[i];
                            sTry += w[i] * xTilde[i];
                            ptsTry++;
                        }
                    }
                    if (ptsTry >= config.minInTransitPoints() && rTry > 1e-7 && rTry < 0.5 && sTry < 0.0) {
                        double srTry = Math.sqrt((sTry * sTry) / (rTry * (1.0 - rTry)));
                        if (srTry > bestLocalSr) {
                            bestLocalSr = srTry;
                            t0 = candT0;
                            durDays = candDurDays;
                            durH = candDurDays * 24.0;
                            rExact = rTry;
                            sExact = sTry;
                            inTransitPts = ptsTry;
                        }
                    }
                }
            }
            // Shift refined T0 so it falls cleanly inside [tMin, tMin + p)
            while (t0 < tMin) t0 += p;
            while (t0 >= tMin + p) t0 -= p;

            // If unbinned box slightly shifted from binned box, fall back to binned estimates
            double depth;
            double highFlux;
            double lowFlux;
            double srVal = srSpectrum[idx];
            if (inTransitPts >= config.minInTransitPoints() && rExact > 1e-7 && rExact < 0.5 && sExact < 0.0) {
                depth = -sExact / (rExact * (1.0 - rExact));
                lowFlux = weightedMeanFlux + sExact / rExact;
                highFlux = weightedMeanFlux - sExact / (1.0 - rExact);
                srVal = Math.sqrt((sExact * sExact) / (rExact * (1.0 - rExact)));
            } else {
                depth = bestDepth[idx];
                highFlux = weightedMeanFlux;
                lowFlux = weightedMeanFlux - depth;
                rExact = Math.max(1e-4, (double) inTransitPts / time.length);
            }

            // Count distinct observed transits that actually contribute a flux deficit
            // (prevents a single massive planetary transit or flare from folding with flat noise windows at sub-multiples)
            List<PhaseFolder.PredictedTransitEvent> events = PhaseFolder.inspectTransitEvents(
                    lightCurve, p, t0, durH, highFlux);
            int observedTransits = 0;
            int contributingDipEvents = 0;
            double maxSingleEventFraction = 0.0;
            for (PhaseFolder.PredictedTransitEvent ev : events) {
                if (ev.observed()) {
                    observedTransits++;
                    if (ev.measuredDepthPpm() > 0.15 * depth * 1_000_000.0) {
                        contributingDipEvents++;
                    }
                    double eventFluxDeficit = Math.max(0.0, (highFlux - ev.meanInTransitFlux()) * ev.inTransitPoints());
                    double totalFluxDeficit = Math.max(1e-12, depth * inTransitPts);
                    maxSingleEventFraction = Math.max(maxSingleEventFraction, eventFluxDeficit / totalFluxDeficit);
                }
            }

            if (observedTransits < config.minObservedTransits()
                    || contributingDipEvents < Math.min(2, config.minObservedTransits())
                    || inTransitPts < config.minInTransitPoints()) {
                continue;
            }

            // Formal 1-sigma transit depth uncertainty from weighted least squares:
            // Use the effective point-to-point empirical noise floor if formal photon-noise errors
            // underestimate the actual residual scatter (e.g. stellar granulation / correlated noise).
            double empiricalP2pSigma = RobustStatistics.pointToPointRobustSigma(flux);
            double effectiveSumInvVar = sumInvVar;
            if (empiricalP2pSigma > 1e-7) {
                double empiricalSumInvVar = time.length / (empiricalP2pSigma * empiricalP2pSigma);
                effectiveSumInvVar = Math.min(sumInvVar, empiricalSumInvVar);
            }
            double depthUnc = 1.0 / Math.sqrt(effectiveSumInvVar * rExact * (1.0 - rExact));
            double depthSnr = depth / depthUnc;
            double chiSqRed = effectiveSumInvVar * (srVal * srVal);

            // Check harmonic relationship against higher-ranked candidates
            String harmonicRel = classifyHarmonicRelation(p, selected);

            // Generate diagnostic warning flags
            List<String> warnings = new ArrayList<>();
            if (sdeSpectrum[idx] < 6.5) {
                warnings.add("LOW_SDE_BELOW_DETECTION_THRESHOLD");
            }
            if (depthSnr < 7.0) {
                warnings.add("LOW_DEPTH_SNR");
            }
            if (observedTransits < 3) {
                warnings.add("FEW_OBSERVED_TRANSITS");
            }
            if (!"PRIMARY".equals(harmonicRel)) {
                warnings.add("PERIOD_HARMONIC_OR_ALIAS");
            }
            if ((durDays / p) > 0.15) {
                warnings.add("WIDE_DUTY_CYCLE_SUSPECTED_EB_OR_SINUSOID");
            }
            if (maxSingleEventFraction > 0.65) {
                warnings.add("SINGLE_TRANSIT_DOMINATED_ALIAS");
            }

            selectedPeriods.add(p);
            selected.add(new BlsCandidate(
                    selected.size() + 1,
                    p,
                    t0,
                    durH,
                    durDays / p,
                    depth,
                    depthUnc,
                    depthSnr,
                    srVal,
                    sdeSpectrum[idx],
                    highFlux,
                    lowFlux,
                    observedTransits,
                    inTransitPts,
                    chiSqRed,
                    harmonicRel,
                    List.copyOf(warnings)
            ));
        }

        return selected;
    }

    /**
     * Checks whether candidate period {@code p} is an integer ratio harmonic ($1:2, 2:1, 1:3, 3:1, 2:3, 3:2$)
     * of any higher-ranked candidate.
     */
    private String classifyHarmonicRelation(double p, List<BlsCandidate> higherRanked) {
        int[][] ratios = {{2, 1}, {1, 2}, {3, 1}, {1, 3}, {3, 2}, {2, 3}, {4, 1}, {1, 4}};
        for (BlsCandidate prev : higherRanked) {
            double p0 = prev.periodDays();
            for (int[] r : ratios) {
                double expected = p0 * ((double) r[0] / r[1]);
                if (Math.abs(p - expected) / expected < 0.012) {
                    return String.format("%d:%d harmonic of Rank #%d (P=%.5fd)", r[0], r[1], prev.rank(), p0);
                }
            }
        }
        return "PRIMARY";
    }
}
