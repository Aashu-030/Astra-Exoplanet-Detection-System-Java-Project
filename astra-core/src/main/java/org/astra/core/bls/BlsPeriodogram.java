package org.astra.core.bls;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable result of a Box Least Squares (BLS) periodogram search.
 * Contains the complete evaluated period grid, raw SR power spectrum, normalized SDE spectrum,
 * ranked candidate peaks, harmonic/alias classifications, and execution diagnostics.
 */
public final class BlsPeriodogram {

    private final String targetId;
    private final double[] trialPeriodsDays;
    private final double[] srPowerSpectrum;
    private final double[] sdeSpectrum;
    private final double[] bestDurationsHours;
    private final double[] bestDepths;
    private final List<BlsCandidate> candidates;
    private final BlsConfig config;
    private final double observationBaselineDays;
    private final int evaluatedPeriodsCount;
    private final long executionTimeMs;

    public BlsPeriodogram(
            String targetId,
            double[] trialPeriodsDays,
            double[] srPowerSpectrum,
            double[] sdeSpectrum,
            double[] bestDurationsHours,
            double[] bestDepths,
            List<BlsCandidate> candidates,
            BlsConfig config,
            double observationBaselineDays,
            int evaluatedPeriodsCount,
            long executionTimeMs
    ) {
        this.targetId = Objects.requireNonNull(targetId, "targetId must not be null");
        this.trialPeriodsDays = Arrays.copyOf(Objects.requireNonNull(trialPeriodsDays), trialPeriodsDays.length);
        this.srPowerSpectrum = Arrays.copyOf(Objects.requireNonNull(srPowerSpectrum), srPowerSpectrum.length);
        this.sdeSpectrum = Arrays.copyOf(Objects.requireNonNull(sdeSpectrum), sdeSpectrum.length);
        this.bestDurationsHours = Arrays.copyOf(Objects.requireNonNull(bestDurationsHours), bestDurationsHours.length);
        this.bestDepths = Arrays.copyOf(Objects.requireNonNull(bestDepths), bestDepths.length);
        this.candidates = Collections.unmodifiableList(List.copyOf(Objects.requireNonNull(candidates)));
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.observationBaselineDays = observationBaselineDays;
        this.evaluatedPeriodsCount = evaluatedPeriodsCount;
        this.executionTimeMs = executionTimeMs;
    }

    public String getTargetId() {
        return targetId;
    }

    public double[] getTrialPeriodsDays() {
        return Arrays.copyOf(trialPeriodsDays, trialPeriodsDays.length);
    }

    public double[] getSrPowerSpectrum() {
        return Arrays.copyOf(srPowerSpectrum, srPowerSpectrum.length);
    }

    public double[] getSdeSpectrum() {
        return Arrays.copyOf(sdeSpectrum, sdeSpectrum.length);
    }

    public double[] getBestDurationsHours() {
        return Arrays.copyOf(bestDurationsHours, bestDurationsHours.length);
    }

    public double[] getBestDepths() {
        return Arrays.copyOf(bestDepths, bestDepths.length);
    }

    public List<BlsCandidate> getCandidates() {
        return candidates;
    }

    public BlsCandidate getTopCandidate() {
        return candidates.isEmpty() ? null : candidates.get(0);
    }

    public BlsConfig getConfig() {
        return config;
    }

    public double getObservationBaselineDays() {
        return observationBaselineDays;
    }

    public int getEvaluatedPeriodsCount() {
        return evaluatedPeriodsCount;
    }

    public long getExecutionTimeMs() {
        return executionTimeMs;
    }
}
