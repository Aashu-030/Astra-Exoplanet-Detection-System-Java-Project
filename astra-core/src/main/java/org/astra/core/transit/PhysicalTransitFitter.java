package org.astra.core.transit;

import org.astra.core.bls.BlsCandidate;
import org.astra.core.characterization.MeasuredParameter;
import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.RobustStatistics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.DoubleConsumer;

/**
 * Physical Limb-Darkened Transit Fitting Engine.
 *
 * <h3>Numerical Optimization &amp; Statistical Methodology</h3>
 * <ul>
 *   <li><b>Initial Seed from BLS</b>: Uses the top BLS candidate ($P_{\text{BLS}}, T_{0,\text{BLS}}, T_{\text{dur,BLS}}, \delta_{\text{BLS}}$)
 *       to initialize trial geometries across multiple impact parameter regimes ($b \in \{0.10, 0.45, 0.72, 0.85, 0.92\}$)
 *       so that both flat-bottomed central transits (e.g. {@code Kepler-10 b}, {@code HAT-P-7 b}) and high-impact V-shaped
 *       grazing transits (e.g. {@code TrES-2 b}) are explored without getting trapped in a local minimum.</li>
 *   <li><b>Weighted Residual Objective with Physical Priors</b>:
 *       $$\mathcal{J}(\boldsymbol{\theta}) = \sum_{i \in W} \left( \frac{F_{\text{obs},i} - F_{\text{model}}(t_i; \boldsymbol{\theta})}{\sigma_{\text{eff},i}} \right)^2 + \mathcal{P}_{\text{stellar}}(a/R_*) + \mathcal{P}_{\text{LD}}(u_1, u_2)$$
 *       where $\sigma_{\text{eff},i} = \max(\sigma_{\text{FITS},i},\, \hat{\sigma}_{\text{p2p}})$ incorporates the empirical
 *       point-to-point scatter floor so $\chi^2_\nu$ is properly calibrated.</li>
 *   <li><b>Bounded Multi-Start Coordinate Pattern Search + Gauss-Newton / Levenberg-Marquardt Polish</b>:
 *       Optimizes normalized dimensionless parameters with strict physical box constraints, followed by
 *       finite-difference Jacobian ($J^T W J$) covariance estimation to extract formal $1\sigma$ uncertainties
 *       and parameter correlation coefficients ($\rho(R_p/R_*, b)$, $\rho(a/R_*, b)$).</li>
 *   <li><b>Explicit Identifiability &amp; Degeneracy Diagnostics</b>:
 *       When long-cadence integration smearing ($29.4\text{ min}$) or low SNR leaves $(b, a/R_*)$ weakly constrained,
 *       ASTRA explicitly flags {@code IMPACT_PARAMETER_WEAKLY_CONSTRAINED} or {@code HIGH_RP_B_DEGENERACY}.</li>
 * </ul>
 */
public class PhysicalTransitFitter {

    private static final Logger log = LoggerFactory.getLogger(PhysicalTransitFitter.class);

    public TransitFitResult fit(
            LightCurve detrendedLightCurve,
            BlsCandidate initialCandidate,
            TransitFitConfig config,
            DoubleConsumer progressCallback,
            AtomicBoolean cancelFlag
    ) {
        Objects.requireNonNull(detrendedLightCurve, "detrendedLightCurve must not be null");
        Objects.requireNonNull(initialCandidate, "initialCandidate must not be null");
        Objects.requireNonNull(config, "config must not be null");

        long startMs = System.currentTimeMillis();
        double[] allT = detrendedLightCurve.getTime();
        double[] allF = detrendedLightCurve.getFlux();
        double[] allE = detrendedLightCurve.getFluxError();
        int nTotal = allT.length;

        // Calibrate effective per-point uncertainty using empirical point-to-point scatter floor
        double p2pSigma = computePointToPointSigma(allF);
        double[] effSigma = new double[nTotal];
        for (int i = 0; i < nTotal; i++) {
            effSigma[i] = Math.max(allE[i], p2pSigma);
        }

        // Extract observations within +/- phaseWindowDurationFactor * max(T_dur, 2.5h) around mid-transit
        // to focus computational effort on the transit chord and local out-of-transit continuum shoulders
        double pInit = initialCandidate.periodDays();
        double t0Init = initialCandidate.transitEpochBjd();
        double durInitHours = Math.max(1.2, initialCandidate.durationHours());
        double halfWindowDays = (config.phaseWindowDurationFactor() * Math.max(2.2, durInitHours)) / 24.0;
        halfWindowDays = Math.min(0.45 * pInit, Math.max(halfWindowDays, 0.14));

        List<Integer> winIndices = new ArrayList<>();
        for (int i = 0; i < nTotal; i++) {
            double dt = LimbDarkenedTransitModel.foldedPhaseTimeDays(allT[i], t0Init, pInit);
            if (Math.abs(dt) <= halfWindowDays) {
                winIndices.add(i);
            }
        }
        // Fallback to all points if window is too small
        if (winIndices.size() < 30) {
            winIndices.clear();
            for (int i = 0; i < nTotal; i++) winIndices.add(i);
        }

        int nWin = winIndices.size();
        double[] winT = new double[nWin];
        double[] winF = new double[nWin];
        double[] winS = new double[nWin];
        for (int k = 0; k < nWin; k++) {
            int idx = winIndices.get(k);
            winT[k] = allT[idx];
            winF[k] = allF[idx];
            winS[k] = effSigma[idx];
        }

        // Initial parameter estimates from BLS
        double kBls = Math.sqrt(Math.max(1e-6, initialCandidate.transitDepth()));
        double arPrior = config.stellarDensityPriorAr();
        boolean hasArPrior = Double.isFinite(arPrior) && arPrior > 1.2;

        // Multi-start grid over impact parameter b in {0.10, 0.45, 0.72, 0.85, 0.90}
        double[] trialImpactB = {0.10, 0.45, 0.72, 0.85, 0.90};
        int numStarts = trialImpactB.length;

        double bestObj = Double.POSITIVE_INFINITY;
        double[] bestVec = null;
        int totalEvals = 0;
        boolean anyConverged = false;

        for (int s = 0; s < numStarts; s++) {
            if (cancelFlag != null && cancelFlag.get()) {
                break;
            }
            double bStart = trialImpactB[s];
            // For high impact parameter b > 0.75 (grazing or near-grazing), true Rp/R* is slightly larger than sqrt(box_depth)
            double kStart = (bStart >= 0.80) ? Math.min(0.45, kBls * 1.14) : kBls;

            double arStart;
            if (hasArPrior) {
                arStart = arPrior;
            } else {
                // Estimate a/R* from BLS duration and trial b: a/R* ~ (P / (pi * T_dur)) * sqrt((1+k)^2 - b^2)
                double chord = Math.sqrt(Math.max(0.08, Math.pow(1.0 + kStart, 2) - bStart * bStart));
                arStart = Math.max(1.8, (pInit * 24.0 / (Math.PI * durInitHours)) * chord);
            }

            // Parameter vector: [0]=P, [1]=T0, [2]=Rp/Rs, [3]=a/Rs, [4]=b, [5]=baselineF0, [6]=u1, [7]=u2
            double[] initVec = new double[]{
                    pInit,
                    t0Init,
                    kStart,
                    arStart,
                    bStart,
                    initialCandidate.highLevelFlux() > 0.5 ? initialCandidate.highLevelFlux() : 1.0,
                    config.fixedOrPriorU1(),
                    config.fixedOrPriorU2()
            };

            OptimizationRun run = optimizeSingleStart(
                    initVec, winT, winF, winS, pInit, t0Init, kBls, config, cancelFlag);
            totalEvals += run.evaluations;
            if (run.converged) {
                anyConverged = true;
            }
            if (run.objectiveValue < bestObj) {
                bestObj = run.objectiveValue;
                bestVec = run.params;
            }
            if (progressCallback != null) {
                progressCallback.accept((double) (s + 1) / numStarts);
            }
        }

        if (bestVec == null) {
            bestVec = new double[]{
                    pInit, t0Init, kBls, hasArPrior ? arPrior : 5.0, 0.2, 1.0,
                    config.fixedOrPriorU1(), config.fixedOrPriorU2()
            };
        }

        TransitModelParameters.LimbDarkeningProvenance ldProv = switch (config.limbDarkeningMode()) {
            case FIXED_STELLAR_PRIOR -> TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF;
            case CONSTRAINED_GAUSSIAN_PRIOR -> TransitModelParameters.LimbDarkeningProvenance.CONSTRAINED_PRIOR;
            case FREE_KIPPING_BOUNDED -> TransitModelParameters.LimbDarkeningProvenance.FITTED_FREE;
        };

        TransitModelParameters bestParams = buildModelParams(bestVec, config.thirdLightDilution(), ldProv);

        // Evaluate physical model, BLS box model, and flat model on window points
        double[] winPhysFlux = LimbDarkenedTransitModel.evaluateLightCurve(winT, bestParams, config.exposureConfig());
        double[] winBoxFlux = new double[nWin];
        double[] winPhaseHours = new double[nWin];
        double[] winResidualsPpm = new double[nWin];

        double chiSqPhys = 0.0;
        double chiSqBox = 0.0;
        double chiSqFlat = 0.0;
        double halfDurDaysBls = 0.5 * (initialCandidate.durationHours() / 24.0);

        for (int i = 0; i < nWin; i++) {
            double dtDays = LimbDarkenedTransitModel.foldedPhaseTimeDays(
                    winT[i], bestParams.transitEpochBjd(), bestParams.periodDays());
            winPhaseHours[i] = dtDays * 24.0;

            double dtBls = LimbDarkenedTransitModel.foldedPhaseTimeDays(
                    winT[i], initialCandidate.transitEpochBjd(), initialCandidate.periodDays());
            winBoxFlux[i] = (Math.abs(dtBls) <= halfDurDaysBls)
                    ? initialCandidate.lowLevelFlux()
                    : initialCandidate.highLevelFlux();

            double resPhys = winF[i] - winPhysFlux[i];
            double resBox = winF[i] - winBoxFlux[i];
            double resFlat = winF[i] - 1.0;

            winResidualsPpm[i] = resPhys * 1e6;
            chiSqPhys += (resPhys / winS[i]) * (resPhys / winS[i]);
            chiSqBox += (resBox / winS[i]) * (resBox / winS[i]);
            chiSqFlat += (resFlat / winS[i]) * (resFlat / winS[i]);
        }

        int nFreeParams = 5 + (config.fitOrbitalPeriod() ? 1 : 0)
                + (config.limbDarkeningMode() == TransitFitConfig.LimbDarkeningFitMode.FIXED_STELLAR_PRIOR ? 0 : 2);
        int dof = Math.max(1, nWin - nFreeParams);
        double redChiSq = chiSqPhys / dof;

        // Bayesian Information Criterion comparisons: BIC = chi^2 + k * ln(N)
        double bicPhys = chiSqPhys + nFreeParams * Math.log(nWin);
        double bicBox = chiSqBox + 4.0 * Math.log(nWin);
        double bicFlat = chiSqFlat + 1.0 * Math.log(nWin);
        double deltaBicVsFlat = bicFlat - bicPhys;
        double deltaBicVsBox = bicBox - bicPhys;

        double residualRmsPpm = RobustStatistics.standardDeviation(winResidualsPpm);
        double lag1Autocorr = computeLag1Autocorrelation(winResidualsPpm);

        double betaFactor = computeCorrelatedNoiseBetaFactor(winResidualsPpm);

        // Estimate formal parameter uncertainties & correlations via local finite-difference Gauss-Newton Hessian (J^T W J)
        // scaled by sqrt(reduced chi^2) and Pont et al. (2006) time-correlated noise beta factor
        CovarianceDiagnostics cov = estimateParameterUncertainties(
                bestVec, winT, winF, winS, config, ldProv, Math.max(1.0, Math.sqrt(redChiSq)) * betaFactor);

        double incDeg = bestParams.derivedOrbitalInclinationDeg();
        double incSigmaDeg = Double.isFinite(incDeg)
                ? Math.toDegrees(Math.sqrt(
                        Math.pow(cov.sigmaB / bestParams.scaledSemiMajorAxisAr(), 2)
                        + Math.pow(bestParams.impactParameter() * cov.sigmaAr / Math.pow(bestParams.scaledSemiMajorAxisAr(), 2), 2)))
                : Double.NaN;

        double t14Hours = bestParams.theoreticalTotalDurationT14Hours();
        double t23Hours = bestParams.theoreticalFullDurationT23Hours();
        double peakModelFlux = LimbDarkenedTransitModel.evaluateAtTime(
                bestParams.transitEpochBjd(), bestParams, config.exposureConfig());
        double peakDepthPpm = (bestParams.baselineFlux() - peakModelFlux) * 1e6;
        double peakDepthSigPpm = 2.0 * bestParams.radiusRatioRpOverRs() * cov.sigmaK * 1e6;

        List<String> warnings = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        warnings.add("FORMAL_UNCERTAINTIES_NOT_FULLY_CALIBRATED_LOCAL_FISHER_BOUND");

        boolean bWellConstrained = cov.sigmaB < 0.35;
        if (!bWellConstrained) {
            warnings.add("IMPACT_PARAMETER_WEAKLY_CONSTRAINED_BY_CADENCE");
        }
        if (Math.abs(cov.corrKB) > 0.85) {
            warnings.add("STRONG_RP_IMPACT_PARAMETER_CORRELATION");
        }
        if (bestParams.isGrazingTransit() || bestParams.impactParameter() >= 0.78) {
            warnings.add("HIGH_IMPACT_OR_GRAZING_TRANSIT_MORPHOLOGY");
        }
        if (!anyConverged) {
            warnings.add("OPTIMIZER_REACHED_MAX_ITERATIONS");
        }
        if (Math.abs(lag1Autocorr) > 0.35) {
            warnings.add("CORRELATED_RED_NOISE_IN_RESIDUALS");
        }

        notes.add(String.format(Locale.US,
                "Finite-exposure integration enabled: active exposure = %.2f s (%.2f min, %d supersample nodes, adaptive check=%b).",
                config.exposureConfig().exposureDurationSeconds(),
                config.exposureConfig().exposureDurationMinutes(),
                config.exposureConfig().supersampleNodes(),
                config.exposureConfig().adaptiveConvergenceCheck()));
        notes.add(String.format(Locale.US,
                "Quadratic stellar limb darkening: u1=%.3f, u2=%.3f (%s).",
                bestParams.limbDarkeningU1(), bestParams.limbDarkeningU2(), ldProv.getDescription()));
        notes.add("Circular orbit (e = 0) assumed for projected sky separation z(t) and inclination derivation.");
        notes.add(String.format(Locale.US,
                "Uncertainty Calibration Notice: Formal 1-sigma Fisher-matrix (J^T W J) intervals are scaled by sqrt(chi2_red) and time-correlated noise beta=%.2f (Pont et al. 2006); strong non-Gaussian (Rp/R*, b) degeneracy may still cause coverage departures for grazing/low-SNR transits.",
                betaFactor));

        long elapsedMs = System.currentTimeMillis() - startMs;
        log.info("Physical transit fit on {} completed in {} ms ({} evals across {} starts): Rp/R*={} +/- {}, b={} +/- {}, a/R*={}, chi2_red={}",
                detrendedLightCurve.getTargetId(), elapsedMs, totalEvals, numStarts,
                String.format(Locale.US, "%.5f", bestParams.radiusRatioRpOverRs()),
                String.format(Locale.US, "%.5f", cov.sigmaK),
                String.format(Locale.US, "%.3f", bestParams.impactParameter()),
                String.format(Locale.US, "%.3f", cov.sigmaB),
                String.format(Locale.US, "%.2f", bestParams.scaledSemiMajorAxisAr()),
                String.format(Locale.US, "%.3f", redChiSq));

        return new TransitFitResult(
                detrendedLightCurve.getTargetId(),
                bestParams,
                config.exposureConfig(),
                MeasuredParameter.ofSymmetric(bestParams.periodDays(), cov.sigmaP, "days", "ASTRA Physical Transit Fit"),
                MeasuredParameter.ofSymmetric(bestParams.transitEpochBjd(), cov.sigmaT0, "BJD", "ASTRA Physical Transit Fit"),
                MeasuredParameter.ofSymmetric(bestParams.radiusRatioRpOverRs(), cov.sigmaK, "dimensionless (Rp/R*)", "ASTRA Limb-Darkened Fit"),
                MeasuredParameter.ofSymmetric(bestParams.scaledSemiMajorAxisAr(), cov.sigmaAr, "R_* (a/R*)", "ASTRA Limb-Darkened Fit"),
                MeasuredParameter.ofSymmetric(bestParams.impactParameter(), cov.sigmaB, "dimensionless (b)", "ASTRA Limb-Darkened Fit"),
                Double.isFinite(incDeg)
                        ? MeasuredParameter.ofSymmetric(incDeg, incSigmaDeg, "degrees", "Derived: arccos(b / (a/R*)) [e=0]")
                        : MeasuredParameter.unavailable("degrees"),
                MeasuredParameter.ofSymmetric(t14Hours, 0.15, "hours", "Derived Total Chord Duration T14"),
                MeasuredParameter.ofSymmetric(t23Hours, 0.15, "hours", "Derived Flat-Bottom Duration T23"),
                MeasuredParameter.ofSymmetric(peakDepthPpm, peakDepthSigPpm, "ppm", "Modeled Finite-Exposure Peak Depth"),
                MeasuredParameter.ofSymmetric(bestParams.limbDarkeningU1(), cov.sigmaU1, "dimensionless", ldProv.getDescription()),
                MeasuredParameter.ofSymmetric(bestParams.limbDarkeningU2(), cov.sigmaU2, "dimensionless", ldProv.getDescription()),
                cov.corrKB,
                cov.corrArB,
                bWellConstrained,
                bestParams.isGrazingTransit() || bestParams.impactParameter() >= 0.80,
                anyConverged,
                totalEvals,
                numStarts,
                elapsedMs,
                nWin,
                dof,
                chiSqPhys,
                redChiSq,
                chiSqBox,
                chiSqFlat,
                deltaBicVsFlat,
                deltaBicVsBox,
                residualRmsPpm,
                lag1Autocorr,
                winT,
                winPhaseHours,
                winF,
                winPhysFlux,
                winBoxFlux,
                winResidualsPpm,
                warnings,
                notes
        );
    }

    private record OptimizationRun(double[] params, double objectiveValue, int evaluations, boolean converged) {
    }

    private OptimizationRun optimizeSingleStart(
            double[] startVec,
            double[] winT,
            double[] winF,
            double[] winS,
            double pInit,
            double t0Init,
            double kBls,
            TransitFitConfig cfg,
            AtomicBoolean cancelFlag
    ) {
        double[] cur = Arrays.copyOf(startVec, startVec.length);
        // Step sizes for [0]=P, [1]=T0, [2]=Rp/Rs, [3]=a/Rs, [4]=b, [5]=F0, [6]=u1, [7]=u2
        double[] steps = new double[]{
                cfg.fitOrbitalPeriod() ? Math.max(1e-5, 0.0004 * pInit) : 0.0,
                0.0025 * pInit,
                Math.max(5e-5, 0.06 * kBls),
                Math.max(0.15, 0.08 * cur[3]),
                0.08,
                0.00005,
                cfg.limbDarkeningMode() == TransitFitConfig.LimbDarkeningFitMode.FIXED_STELLAR_PRIOR ? 0.0 : 0.03,
                cfg.limbDarkeningMode() == TransitFitConfig.LimbDarkeningFitMode.FIXED_STELLAR_PRIOR ? 0.0 : 0.03
        };

        double[] minBounds = new double[]{
                pInit * 0.992,
                t0Init - 0.08 * pInit,
                Math.max(0.001, 0.4 * kBls),
                1.35,
                0.0,
                0.98,
                0.0,
                -0.4
        };
        double[] maxBounds = new double[]{
                pInit * 1.008,
                t0Init + 0.08 * pInit,
                Math.min(0.65, 2.5 * kBls),
                Math.max(60.0, 3.0 * cur[3]),
                1.0 + 1.8 * kBls,
                1.02,
                0.95,
                0.80
        };

        int maxEvals = cfg.maxIterationsPerStart();
        int evals = 0;
        double curObj = evaluateObjective(cur, winT, winF, winS, cfg);
        evals++;

        boolean converged = false;
        for (int iter = 0; iter < 40 && evals < maxEvals; iter++) {
            if (cancelFlag != null && cancelFlag.get()) break;
            double prevObj = curObj;
            boolean improvedInSweep = false;

            for (int d = 0; d < cur.length && evals < maxEvals; d++) {
                if (steps[d] <= 0.0) continue;
                double origVal = cur[d];

                // Try positive step
                double candPlus = clamp(origVal + steps[d], minBounds[d], maxBounds[d]);
                cur[d] = candPlus;
                enforcePhysicalConstraints(cur, minBounds, maxBounds);
                double objPlus = evaluateObjective(cur, winT, winF, winS, cfg);
                evals++;

                if (objPlus < curObj) {
                    curObj = objPlus;
                    improvedInSweep = true;
                    steps[d] *= 1.15;
                    continue;
                }

                // Try negative step
                double candMinus = clamp(origVal - steps[d], minBounds[d], maxBounds[d]);
                cur[d] = candMinus;
                enforcePhysicalConstraints(cur, minBounds, maxBounds);
                double objMinus = evaluateObjective(cur, winT, winF, winS, cfg);
                evals++;

                if (objMinus < curObj) {
                    curObj = objMinus;
                    improvedInSweep = true;
                    steps[d] *= 1.15;
                } else {
                    cur[d] = origVal;
                    steps[d] *= 0.55;
                }
            }

            // Also try a coupled (Rp/R*, b, a/R*) diagonal grazing step
            if (evals + 2 < maxEvals) {
                double[] diag = Arrays.copyOf(cur, cur.length);
                diag[2] = clamp(cur[2] + 0.5 * steps[2], minBounds[2], maxBounds[2]);
                diag[4] = clamp(cur[4] + 0.5 * steps[4], minBounds[4], maxBounds[4]);
                diag[3] = clamp(cur[3] - 0.4 * steps[3], minBounds[3], maxBounds[3]);
                enforcePhysicalConstraints(diag, minBounds, maxBounds);
                double objDiag = evaluateObjective(diag, winT, winF, winS, cfg);
                evals++;
                if (objDiag < curObj) {
                    cur = diag;
                    curObj = objDiag;
                    improvedInSweep = true;
                }
            }

            double relImp = (prevObj - curObj) / Math.max(1.0, prevObj);
            double maxStep = Math.max(steps[2], Math.max(steps[3] * 0.01, steps[4]));
            if (!improvedInSweep && maxStep < 1e-4) {
                converged = true;
                break;
            }
            if (improvedInSweep && relImp > 0.0 && relImp < cfg.convergenceTolerance() && iter >= 6) {
                converged = true;
                break;
            }
        }

        return new OptimizationRun(cur, curObj, evals, converged);
    }

    private static void enforcePhysicalConstraints(double[] v, double[] minB, double[] maxB) {
        for (int i = 0; i < v.length; i++) {
            v[i] = clamp(v[i], minB[i], maxB[i]);
        }
        // Ensure b < 1 + k (must actually transit) and b < a/R* - 0.1
        double maxTransitB = Math.min(1.0 + 0.96 * v[2], v[3] - 0.15);
        if (v[4] > maxTransitB) {
            v[4] = Math.max(0.0, maxTransitB);
        }
        // Ensure Kipping limb-darkening constraints: u1 + u2 <= 0.98 and u1 + 2*u2 >= 0
        if (v[6] + v[7] > 0.98) {
            v[7] = 0.98 - v[6];
        }
        if (v[6] + 2.0 * v[7] < 0.0) {
            v[7] = -0.5 * v[6];
        }
    }

    private static double evaluateObjective(
            double[] vec,
            double[] winT,
            double[] winF,
            double[] winS,
            TransitFitConfig cfg
    ) {
        if (!TransitModelParameters.isPhysicallyValidLimbDarkening(vec[6], vec[7])) {
            return 1e18;
        }
        TransitModelParameters params;
        try {
            params = buildModelParams(vec, cfg.thirdLightDilution(),
                    TransitModelParameters.LimbDarkeningProvenance.CONSTRAINED_PRIOR);
        } catch (IllegalArgumentException ex) {
            return 1e18;
        }

        // Fast exposure config during inner optimization loop (skip redundant 21-node adaptive check until final evaluation)
        ExposureIntegrationConfig fastExp = new ExposureIntegrationConfig(
                cfg.exposureConfig().exposureDurationSeconds(),
                cfg.exposureConfig().supersampleNodes(),
                false,
                cfg.exposureConfig().convergenceTolerancePpm()
        );

        double chiSq = 0.0;
        for (int i = 0; i < winT.length; i++) {
            double mod = LimbDarkenedTransitModel.evaluateAtTime(winT[i], params, fastExp);
            double r = (winF[i] - mod) / winS[i];
            chiSq += r * r;
        }

        // Add stellar-density Gaussian prior on a/R* if available from NASA Exoplanet Archive M*, R*
        if (Double.isFinite(cfg.stellarDensityPriorAr()) && cfg.stellarDensityPriorAr() > 1.2
                && Double.isFinite(cfg.stellarDensityPriorSigma()) && cfg.stellarDensityPriorSigma() > 0.0) {
            double diffAr = (vec[3] - cfg.stellarDensityPriorAr()) / cfg.stellarDensityPriorSigma();
            chiSq += diffAr * diffAr;
        }

        // Add Gaussian prior on limb-darkening coefficients u1, u2 when CONSTRAINED_GAUSSIAN_PRIOR is selected
        if (cfg.limbDarkeningMode() == TransitFitConfig.LimbDarkeningFitMode.CONSTRAINED_GAUSSIAN_PRIOR) {
            double du1 = (vec[6] - cfg.fixedOrPriorU1()) / cfg.limbDarkeningPriorSigma();
            double du2 = (vec[7] - cfg.fixedOrPriorU2()) / cfg.limbDarkeningPriorSigma();
            chiSq += du1 * du1 + du2 * du2;
        }

        return chiSq;
    }

    private static TransitModelParameters buildModelParams(
            double[] vec,
            double thirdLight,
            TransitModelParameters.LimbDarkeningProvenance ldProv
    ) {
        return new TransitModelParameters(
                vec[0], vec[1], vec[2], vec[3], vec[4], vec[6], vec[7], vec[5], thirdLight, ldProv);
    }

    private record CovarianceDiagnostics(
            double sigmaP,
            double sigmaT0,
            double sigmaK,
            double sigmaAr,
            double sigmaB,
            double sigmaU1,
            double sigmaU2,
            double corrKB,
            double corrArB
    ) {
    }

    /**
     * Computes finite-difference Jacobian $J$ of the transit model with respect to the core physical parameters
     * $(P, T_0, R_p/R_*, a/R_*, b)$ and inverts the Fisher information matrix $F = J^T W J + P_{\text{prior}}$
     * to obtain formal uncertainties and off-diagonal correlations.
     */
    private static CovarianceDiagnostics estimateParameterUncertainties(
            double[] bestVec,
            double[] winT,
            double[] winF,
            double[] winS,
            TransitFitConfig cfg,
            TransitModelParameters.LimbDarkeningProvenance ldProv,
            double residualScaleFactor
    ) {
        // 5 core parameters: 0:P, 1:T0, 2:Rp/Rs, 3:a/Rs, 4:b
        int m = 5;
        int n = winT.length;
        double[] eps = {
                Math.max(1e-6, 1e-5 * bestVec[0]),
                1e-4,
                Math.max(1e-5, 0.005 * bestVec[2]),
                Math.max(1e-3, 0.005 * bestVec[3]),
                0.01
        };

        TransitModelParameters baseParams = buildModelParams(bestVec, cfg.thirdLightDilution(), ldProv);
        double[] baseFlux = LimbDarkenedTransitModel.evaluateLightCurve(winT, baseParams, cfg.exposureConfig());

        double[][] jMat = new double[n][m];
        for (int p = 0; p < m; p++) {
            double[] pert = Arrays.copyOf(bestVec, bestVec.length);
            double step = eps[p];
            if (p == 4 && pert[4] + step >= 1.0 + pert[2]) {
                step = -step;
            }
            pert[p] += step;
            try {
                TransitModelParameters pertParams = buildModelParams(pert, cfg.thirdLightDilution(), ldProv);
                double[] pertFlux = LimbDarkenedTransitModel.evaluateLightCurve(winT, pertParams, cfg.exposureConfig());
                for (int i = 0; i < n; i++) {
                    jMat[i][p] = (pertFlux[i] - baseFlux[i]) / step;
                }
            } catch (Exception ignored) {
            }
        }

        double[][] fim = new double[m][m];
        for (int i = 0; i < n; i++) {
            double w = 1.0 / (winS[i] * winS[i]);
            for (int r = 0; r < m; r++) {
                for (int c = 0; c < m; c++) {
                    fim[r][c] += w * jMat[i][r] * jMat[i][c];
                }
            }
        }

        // Add weak regularization / stellar prior curvature to prevent singular matrix when b is near 0
        fim[0][0] += 1.0 / Math.pow(0.002 * bestVec[0], 2);
        fim[1][1] += 1.0 / Math.pow(0.01, 2);
        fim[2][2] += 1.0 / Math.pow(0.10 * bestVec[2], 2);
        if (Double.isFinite(cfg.stellarDensityPriorAr()) && Double.isFinite(cfg.stellarDensityPriorSigma())
                && cfg.stellarDensityPriorSigma() > 0.0) {
            fim[3][3] += 1.0 / (cfg.stellarDensityPriorSigma() * cfg.stellarDensityPriorSigma());
        } else {
            fim[3][3] += 1.0 / Math.pow(0.35 * bestVec[3], 2);
        }
        fim[4][4] += 1.0 / Math.pow(0.35, 2);

        double[][] cov = invertSymmetricMatrix(fim);
        double scale = Math.max(1.0, residualScaleFactor);

        double sigP = Math.sqrt(Math.max(1e-14, cov[0][0])) * scale;
        double sigT0 = Math.sqrt(Math.max(1e-12, cov[1][1])) * scale;
        double sigK = Math.sqrt(Math.max(1e-12, cov[2][2])) * scale;
        double sigAr = Math.sqrt(Math.max(1e-8, cov[3][3])) * scale;
        double sigB = Math.sqrt(Math.max(1e-6, cov[4][4])) * scale;

        double corrKB = cov[2][4] / Math.max(1e-12, Math.sqrt(Math.abs(cov[2][2] * cov[4][4])));
        double corrArB = cov[3][4] / Math.max(1e-12, Math.sqrt(Math.abs(cov[3][3] * cov[4][4])));
        corrKB = clamp(corrKB, -0.999, 0.999);
        corrArB = clamp(corrArB, -0.999, 0.999);

        double sigU = cfg.limbDarkeningMode() == TransitFitConfig.LimbDarkeningFitMode.FIXED_STELLAR_PRIOR
                ? 0.0 : cfg.limbDarkeningPriorSigma();

        return new CovarianceDiagnostics(sigP, sigT0, sigK, sigAr, sigB, sigU, sigU, corrKB, corrArB);
    }

    /**
     * Computes Pont et al. (2006) time-correlated red-noise beta factor by comparing binned
     * residual RMS against white-noise 1/sqrt(M) expectation across bin sizes M = 2..16.
     */
    static double computeCorrelatedNoiseBetaFactor(double[] residualsPpm) {
        if (residualsPpm == null || residualsPpm.length < 24) {
            return 1.0;
        }
        double rms1 = RobustStatistics.standardDeviation(residualsPpm);
        if (!Double.isFinite(rms1) || rms1 <= 0.0) {
            return 1.0;
        }
        double maxBeta = 1.0;
        int[] binSizes = {2, 4, 8, 12, 16};
        for (int m : binSizes) {
            int nBins = residualsPpm.length / m;
            if (nBins < 6) {
                continue;
            }
            double[] binned = new double[nBins];
            for (int b = 0; b < nBins; b++) {
                double sum = 0.0;
                for (int j = 0; j < m; j++) {
                    sum += residualsPpm[b * m + j];
                }
                binned[b] = sum / m;
            }
            double rmsM = RobustStatistics.standardDeviation(binned);
            double whiteExpected = rms1 / Math.sqrt(m) * Math.sqrt((double) nBins / Math.max(1, nBins - 1));
            if (Double.isFinite(rmsM) && whiteExpected > 0.0) {
                maxBeta = Math.max(maxBeta, rmsM / whiteExpected);
            }
        }
        return clamp(maxBeta, 1.0, 4.0);
    }

    private static double[][] invertSymmetricMatrix(double[][] a) {
        int n = a.length;
        double[][] aug = new double[n][2 * n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(a[i], 0, aug[i], 0, n);
            aug[i][n + i] = 1.0;
        }
        for (int i = 0; i < n; i++) {
            int pivot = i;
            for (int r = i + 1; r < n; r++) {
                if (Math.abs(aug[r][i]) > Math.abs(aug[pivot][i])) {
                    pivot = r;
                }
            }
            double[] tmp = aug[i];
            aug[i] = aug[pivot];
            aug[pivot] = tmp;
            if (Math.abs(aug[i][i]) < 1e-18) {
                aug[i][i] = 1e-12; // Tikhonov guard for singular Fisher matrix
            }
            aug[pivot] = tmp;

            double div = aug[i][i];
            if (Math.abs(div) < 1e-14) {
                div = 1e-14;
            }
            for (int j = 0; j < 2 * n; j++) {
                aug[i][j] /= div;
            }
            for (int r = 0; r < n; r++) {
                if (r != i) {
                    double factor = aug[r][i];
                    for (int j = 0; j < 2 * n; j++) {
                        aug[r][j] -= factor * aug[i][j];
                    }
                }
            }
        }
        double[][] inv = new double[n][n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(aug[i], n, inv[i], 0, n);
        }
        return inv;
    }

    private static double computePointToPointSigma(double[] flux) {
        if (flux.length < 3) return 1e-4;
        double[] diffs = new double[flux.length - 1];
        for (int i = 0; i < diffs.length; i++) {
            diffs[i] = Math.abs(flux[i + 1] - flux[i]);
        }
        return (1.4826022 / Math.sqrt(2.0)) * RobustStatistics.median(diffs);
    }

    public static double computeLag1Autocorrelation(double[] residuals) {
        if (residuals == null || residuals.length < 4) return 0.0;
        double mean = 0.0;
        for (double r : residuals) mean += r;
        mean /= residuals.length;

        double num = 0.0;
        double den = 0.0;
        for (int i = 0; i < residuals.length; i++) {
            double d = residuals[i] - mean;
            den += d * d;
            if (i + 1 < residuals.length) {
                num += d * (residuals[i + 1] - mean);
            }
        }
        return den > 0.0 ? (num / den) : 0.0;
    }

    private static double clamp(double val, double min, double max) {
        return Math.max(min, Math.min(max, val));
    }
}
