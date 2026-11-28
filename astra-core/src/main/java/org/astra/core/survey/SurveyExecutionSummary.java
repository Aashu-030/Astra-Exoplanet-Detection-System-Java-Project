package org.astra.core.survey;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Aggregated wide-field survey execution summary, ready for UI presentation, export, and future DB persistence.
 */
public final class SurveyExecutionSummary {

    private final SurveyConfig config;
    private final Instant startedAt;
    private final Instant completedAt;
    private final long elapsedMs;
    private final boolean cancelled;
    private final int discoveredStarsCount;
    private final int eligibleTargetsCount;
    private final int analyzedTargetsCount;
    private final int transitLikeCount;
    private final int needsVerificationCount;
    private final int falsePositiveWarningCount;
    private final int noDetectionCount;
    private final int failedTargetsCount;
    private final int recoveredKnownPlanetsCount;
    private final int uncatalogedCandidatesCount;
    private final List<SurveyTarget> discoveredTargets;
    private final List<SurveyTargetOutcome> targetOutcomes;
    private final List<SurveyCandidateResult> rankedCandidates;

    public SurveyExecutionSummary(
            SurveyConfig config,
            Instant startedAt,
            Instant completedAt,
            long elapsedMs,
            boolean cancelled,
            int discoveredStarsCount,
            int eligibleTargetsCount,
            int analyzedTargetsCount,
            int transitLikeCount,
            int needsVerificationCount,
            int falsePositiveWarningCount,
            int noDetectionCount,
            int failedTargetsCount,
            int recoveredKnownPlanetsCount,
            int uncatalogedCandidatesCount,
            List<SurveyTarget> discoveredTargets,
            List<SurveyTargetOutcome> targetOutcomes,
            List<SurveyCandidateResult> rankedCandidates) {
        this.config = Objects.requireNonNull(config, "config");
        this.startedAt = Objects.requireNonNull(startedAt, "startedAt");
        this.completedAt = Objects.requireNonNull(completedAt, "completedAt");
        this.elapsedMs = elapsedMs;
        this.cancelled = cancelled;
        this.discoveredStarsCount = discoveredStarsCount;
        this.eligibleTargetsCount = eligibleTargetsCount;
        this.analyzedTargetsCount = analyzedTargetsCount;
        this.transitLikeCount = transitLikeCount;
        this.needsVerificationCount = needsVerificationCount;
        this.falsePositiveWarningCount = falsePositiveWarningCount;
        this.noDetectionCount = noDetectionCount;
        this.failedTargetsCount = failedTargetsCount;
        this.recoveredKnownPlanetsCount = recoveredKnownPlanetsCount;
        this.uncatalogedCandidatesCount = uncatalogedCandidatesCount;
        this.discoveredTargets = discoveredTargets == null ? List.of() : Collections.unmodifiableList(discoveredTargets);
        this.targetOutcomes = targetOutcomes == null ? List.of() : Collections.unmodifiableList(targetOutcomes);
        this.rankedCandidates = rankedCandidates == null ? List.of() : Collections.unmodifiableList(rankedCandidates);
    }

    public SurveyConfig getConfig() { return config; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public long getElapsedMs() { return elapsedMs; }
    public boolean isCancelled() { return cancelled; }
    public int getDiscoveredStarsCount() { return discoveredStarsCount; }
    public int getEligibleTargetsCount() { return eligibleTargetsCount; }
    public int getAnalyzedTargetsCount() { return analyzedTargetsCount; }
    public int getTransitLikeCount() { return transitLikeCount; }
    public int getNeedsVerificationCount() { return needsVerificationCount; }
    public int getFalsePositiveWarningCount() { return falsePositiveWarningCount; }
    public int getNoDetectionCount() { return noDetectionCount; }
    public int getFailedTargetsCount() { return failedTargetsCount; }
    public int getRecoveredKnownPlanetsCount() { return recoveredKnownPlanetsCount; }
    public int getUncatalogedCandidatesCount() { return uncatalogedCandidatesCount; }
    public List<SurveyTarget> getDiscoveredTargets() { return discoveredTargets; }
    public List<SurveyTargetOutcome> getTargetOutcomes() { return targetOutcomes; }
    public List<SurveyCandidateResult> getRankedCandidates() { return rankedCandidates; }
}
