package org.astra.core.survey;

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
    }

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
