package org.astra.core.survey;

import org.astra.core.pipeline.AnalysisOutcomeCategory;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Per-target outcome of an automated survey analysis run, preserving no-detection and failed states.
 */
public final class SurveyTargetOutcome {

    public enum OutcomeStatus {
        CANDIDATE_DETECTED,
        NO_DETECTION,
        FAILED,
        SKIPPED
    }

    public enum DataSourceMode {
        MAST_LIGHTCURVE,
        EXPERIMENTAL_TPF_APERTURE_PHOTOMETRY,
        NONE
    }

    private final String targetName;
    private final String primaryMission;
    private final double raDeg;
    private final double decDeg;
    private final OutcomeStatus outcomeStatus;
    private final DataSourceMode dataSourceMode;
    private final int observationsUsed;
    private final double baselineDays;
    private final double bestSde;
    private final boolean knownCatalogHost;
    private final int knownCatalogPlanetCount;
    private final List<SurveyCandidateResult> candidates;
    private final String diagnosticMessage;
    private final long durationMs;
    private final AnalysisOutcomeCategory outcomeCategory;
    private final int retryCount;

    public SurveyTargetOutcome(
            String targetName,
            String primaryMission,
            double raDeg,
            double decDeg,
            OutcomeStatus outcomeStatus,
            DataSourceMode dataSourceMode,
            int observationsUsed,
            double baselineDays,
            double bestSde,
            boolean knownCatalogHost,
            int knownCatalogPlanetCount,
            List<SurveyCandidateResult> candidates,
            String diagnosticMessage,
            long durationMs) {
        this(targetName, primaryMission, raDeg, decDeg, outcomeStatus, dataSourceMode,
                observationsUsed, baselineDays, bestSde, knownCatalogHost, knownCatalogPlanetCount,
                candidates, diagnosticMessage, durationMs, inferCategory(outcomeStatus, candidates, diagnosticMessage), 0);
    }

    public SurveyTargetOutcome(
            String targetName,
            String primaryMission,
            double raDeg,
            double decDeg,
            OutcomeStatus outcomeStatus,
            DataSourceMode dataSourceMode,
            int observationsUsed,
            double baselineDays,
            double bestSde,
            boolean knownCatalogHost,
            int knownCatalogPlanetCount,
            List<SurveyCandidateResult> candidates,
            String diagnosticMessage,
            long durationMs,
            AnalysisOutcomeCategory outcomeCategory,
            int retryCount) {
        this.targetName = Objects.requireNonNull(targetName, "targetName");
        this.primaryMission = primaryMission == null ? "UNKNOWN" : primaryMission;
        this.raDeg = raDeg;
        this.decDeg = decDeg;
        this.outcomeStatus = Objects.requireNonNull(outcomeStatus, "outcomeStatus");
        this.dataSourceMode = Objects.requireNonNull(dataSourceMode, "dataSourceMode");
        this.observationsUsed = observationsUsed;
        this.baselineDays = baselineDays;
        this.bestSde = bestSde;
        this.knownCatalogHost = knownCatalogHost;
        this.knownCatalogPlanetCount = knownCatalogPlanetCount;
        this.candidates = candidates == null ? List.of() : Collections.unmodifiableList(candidates);
        this.diagnosticMessage = diagnosticMessage == null ? "" : diagnosticMessage;
        this.durationMs = durationMs;
        this.outcomeCategory = outcomeCategory != null ? outcomeCategory : inferCategory(outcomeStatus, candidates, diagnosticMessage);
        this.retryCount = Math.max(0, retryCount);
    }

    private static AnalysisOutcomeCategory inferCategory(
            OutcomeStatus status, List<SurveyCandidateResult> cands, String diag) {
        return switch (status) {
            case NO_DETECTION -> AnalysisOutcomeCategory.NO_SIGNIFICANT_DETECTION;
            case SKIPPED -> AnalysisOutcomeCategory.CANCELLED;
            case CANDIDATE_DETECTED -> {
                if (cands != null && !cands.isEmpty()) {
                    SurveyCandidateResult top = cands.get(0);
                    yield switch (top.getVettingCategory()) {
                        case TRANSIT_LIKE -> top.getSde() >= SurveyConfig.STRONG_CANDIDATE_SDE
                                ? AnalysisOutcomeCategory.DETECTION_CANDIDATE
                                : AnalysisOutcomeCategory.ADDITIONAL_VERIFICATION_REQUIRED;
                        case NEEDS_VERIFICATION -> AnalysisOutcomeCategory.ADDITIONAL_VERIFICATION_REQUIRED;
                        case FALSE_POSITIVE_WARNING -> AnalysisOutcomeCategory.SIGNIFICANT_FALSE_POSITIVE_WARNING;
                    };
                }
                yield AnalysisOutcomeCategory.ADDITIONAL_VERIFICATION_REQUIRED;
            }
            case FAILED -> {
                String d = diag == null ? "" : diag.toLowerCase(java.util.Locale.ROOT);
                if (d.contains("no compatible") || d.contains("found 0 compatible")) {
                    yield AnalysisOutcomeCategory.NO_COMPATIBLE_OBSERVATIONS;
                }
                if (d.contains("unsupported") || d.contains("tpf")) {
                    yield AnalysisOutcomeCategory.UNSUPPORTED_OBSERVATION_PRODUCT;
                }
                if (d.contains("too few") || d.contains("baseline") || d.contains("cadence") || d.contains("insufficient")) {
                    yield AnalysisOutcomeCategory.INSUFFICIENT_OBSERVATION_COVERAGE;
                }
                if (d.contains("timed out") || d.contains("closed") || d.contains("http") || d.contains("rate-limited") || d.contains("unavailable")) {
                    yield AnalysisOutcomeCategory.EXTERNAL_SERVICE_UNAVAILABLE;
                }
                if (d.contains("invalid") || d.contains("nan") || d.contains("non-finite") || d.contains("empty") || d.contains("malformed")) {
                    yield AnalysisOutcomeCategory.INVALID_INPUT;
                }
                yield AnalysisOutcomeCategory.INTERNAL_SOFTWARE_ERROR;
            }
        };
    }

    public AnalysisOutcomeCategory getOutcomeCategory() { return outcomeCategory; }
    public int getRetryCount() { return retryCount; }

    public String getTargetName() { return targetName; }
    public String getPrimaryMission() { return primaryMission; }
    public double getRaDeg() { return raDeg; }
    public double getDecDeg() { return decDeg; }
    public OutcomeStatus getOutcomeStatus() { return outcomeStatus; }
    public DataSourceMode getDataSourceMode() { return dataSourceMode; }
    public int getObservationsUsed() { return observationsUsed; }
    public double getBaselineDays() { return baselineDays; }
    public double getBestSde() { return bestSde; }
    public boolean isKnownCatalogHost() { return knownCatalogHost; }
    public int getKnownCatalogPlanetCount() { return knownCatalogPlanetCount; }
    public List<SurveyCandidateResult> getCandidates() { return candidates; }
    public String getDiagnosticMessage() { return diagnosticMessage; }
    public long getDurationMs() { return durationMs; }
}
