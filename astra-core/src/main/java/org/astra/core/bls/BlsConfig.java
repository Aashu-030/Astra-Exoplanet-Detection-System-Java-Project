package org.astra.core.bls;

/**
 * Immutable configuration for the Box Least Squares (BLS) periodic transit search engine.
 *
 * @param minPeriodDays              minimum trial orbital period in days (> 0)
 * @param maxPeriodDays              maximum trial orbital period in days (> minPeriodDays)
 * @param minDurationHours           minimum trial transit duration in hours (> 0)
 * @param maxDurationHours           maximum trial transit duration in hours (>= minDurationHours)
 * @param durationGridSteps          number of trial duration steps between minDurationHours and maxDurationHours
 * @param phaseBins                  number of phase bins M used per folded period (e.g., 200 to 2000)
 * @param oversamplingFactor         frequency grid oversampling factor (typically 3.0 to 5.0)
 * @param maxTrialPeriods            safety cap on total trial periods to bound CPU/memory consumption
 * @param minObservedTransits        minimum distinct observed transit events required for a valid candidate (e.g. 3)
 * @param minInTransitPoints         minimum total in-transit data points required (e.g. 5)
 * @param topCandidatesCount         maximum number of ranked non-overlapping candidate peaks to report
 * @param workerThreads              number of bounded worker threads for parallel period search
 */
public record BlsConfig(
        double minPeriodDays,
        double maxPeriodDays,
        double minDurationHours,
        double maxDurationHours,
        int durationGridSteps,
        int phaseBins,
        double oversamplingFactor,
        int maxTrialPeriods,
        int minObservedTransits,
        int minInTransitPoints,
        int topCandidatesCount,
        int workerThreads
) {
    public static final int ABSOLUTE_MAX_TRIAL_PERIODS = 500_000;
    public static final int ABSOLUTE_MAX_PHASE_BINS = 10_000;

    public BlsConfig {
        if (!Double.isFinite(minPeriodDays) || minPeriodDays <= 0.01) {
            throw new IllegalArgumentException("minPeriodDays must be finite and > 0.01: " + minPeriodDays);
        }
        if (!Double.isFinite(maxPeriodDays) || maxPeriodDays <= minPeriodDays) {
            throw new IllegalArgumentException("maxPeriodDays must be finite and > minPeriodDays (" + minPeriodDays + "): " + maxPeriodDays);
        }
        if (!Double.isFinite(minDurationHours) || minDurationHours <= 0.05) {
            throw new IllegalArgumentException("minDurationHours must be finite and > 0.05: " + minDurationHours);
        }
        if (!Double.isFinite(maxDurationHours) || maxDurationHours < minDurationHours || maxDurationHours > 72.0) {
            throw new IllegalArgumentException("maxDurationHours must be in [minDurationHours, 72.0]: " + maxDurationHours);
        }
        if (durationGridSteps < 1 || durationGridSteps > 200) {
            throw new IllegalArgumentException("durationGridSteps must be in [1, 200]: " + durationGridSteps);
        }
        if (phaseBins < 20 || phaseBins > ABSOLUTE_MAX_PHASE_BINS) {
            throw new IllegalArgumentException("phaseBins must be in [20, " + ABSOLUTE_MAX_PHASE_BINS + "]: " + phaseBins);
        }
        if (!Double.isFinite(oversamplingFactor) || oversamplingFactor < 0.5 || oversamplingFactor > 50.0) {
            throw new IllegalArgumentException("oversamplingFactor must be in [0.5, 50.0]: " + oversamplingFactor);
        }
        if (maxTrialPeriods < 10 || maxTrialPeriods > ABSOLUTE_MAX_TRIAL_PERIODS) {
            throw new IllegalArgumentException("maxTrialPeriods must be in [10, " + ABSOLUTE_MAX_TRIAL_PERIODS + "]: " + maxTrialPeriods);
        }
        if (minObservedTransits < 1 || minObservedTransits > 100) {
            throw new IllegalArgumentException("minObservedTransits must be in [1, 100]: " + minObservedTransits);
        }
        if (minInTransitPoints < 1 || minInTransitPoints > 1000) {
            throw new IllegalArgumentException("minInTransitPoints must be in [1, 1000]: " + minInTransitPoints);
        }
        if (topCandidatesCount < 1 || topCandidatesCount > 50) {
            throw new IllegalArgumentException("topCandidatesCount must be in [1, 50]: " + topCandidatesCount);
        }
        if (workerThreads < 1 || workerThreads > 64) {
            throw new IllegalArgumentException("workerThreads must be in [1, 64]: " + workerThreads);
        }
    }

    /**
     * Default research configuration for short-to-intermediate period exoplanet transit searches (0.3 to 4.0 days).
     */
    public static BlsConfig defaultShortPeriodSearch() {
        int threads = Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors()));
        return new BlsConfig(
                0.3,    // minPeriodDays
                4.0,    // maxPeriodDays
                0.8,    // minDurationHours
                5.0,    // maxDurationHours
                15,     // durationGridSteps
                400,    // phaseBins
                5.0,    // oversamplingFactor
                60_000, // maxTrialPeriods
                3,      // minObservedTransits
                5,      // minInTransitPoints
                10,     // topCandidatesCount
                threads
        );
    }
}
