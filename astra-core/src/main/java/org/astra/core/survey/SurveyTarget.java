package org.astra.core.survey;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Discovered astronomical target star within a wide-field survey region.
 */
public final class SurveyTarget {

    public enum EligibilityStatus {
        ELIGIBLE,
        FILTERED_OUT,
        NO_TIMESERIES
    }

    private final String targetId;
    private final String targetName;
    private final double raDeg;
    private final double decDeg;
    private final double angularSeparationArcmin;
    private final Double apparentMagnitude;
    private final String primaryMission;
    private final int observationCount;
    private final double estimatedBaselineDays;
    private final double minCadenceSeconds;
    private final List<String> observationIds;
    private final List<String> dataUrls;
    private final EligibilityStatus eligibilityStatus;
    private final String eligibilityReason;
    private final boolean knownCatalogHost;
    private final int knownCatalogPlanetCount;

    public SurveyTarget(
            String targetId,
            String targetName,
            double raDeg,
            double decDeg,
            double angularSeparationArcmin,
            Double apparentMagnitude,
            String primaryMission,
            int observationCount,
            double estimatedBaselineDays,
            double minCadenceSeconds,
            List<String> observationIds,
            List<String> dataUrls,
            EligibilityStatus eligibilityStatus,
            String eligibilityReason,
            boolean knownCatalogHost,
            int knownCatalogPlanetCount) {
        this.targetId = Objects.requireNonNull(targetId, "targetId");
        this.targetName = Objects.requireNonNull(targetName, "targetName");
        this.raDeg = raDeg;
        this.decDeg = decDeg;
        this.angularSeparationArcmin = angularSeparationArcmin;
        this.apparentMagnitude = apparentMagnitude;
        this.primaryMission = primaryMission == null ? "UNKNOWN" : primaryMission;
        this.observationCount = observationCount;
        this.estimatedBaselineDays = estimatedBaselineDays;
        this.minCadenceSeconds = minCadenceSeconds;
        this.observationIds = observationIds == null ? List.of() : Collections.unmodifiableList(observationIds);
        this.dataUrls = dataUrls == null ? List.of() : Collections.unmodifiableList(dataUrls);
        this.eligibilityStatus = Objects.requireNonNull(eligibilityStatus, "eligibilityStatus");
        this.eligibilityReason = eligibilityReason == null ? "" : eligibilityReason;
        this.knownCatalogHost = knownCatalogHost;
        this.knownCatalogPlanetCount = knownCatalogPlanetCount;
    }

    public String getTargetId() { return targetId; }
    public String getTargetName() { return targetName; }
    public double getRaDeg() { return raDeg; }
    public double getDecDeg() { return decDeg; }
    public double getAngularSeparationArcmin() { return angularSeparationArcmin; }
    public Double getApparentMagnitude() { return apparentMagnitude; }
    public String getPrimaryMission() { return primaryMission; }
    public int getObservationCount() { return observationCount; }
    public double getEstimatedBaselineDays() { return estimatedBaselineDays; }
    public double getMinCadenceSeconds() { return minCadenceSeconds; }
    public List<String> getObservationIds() { return observationIds; }
    public List<String> getDataUrls() { return dataUrls; }
    public EligibilityStatus getEligibilityStatus() { return eligibilityStatus; }
    public String getEligibilityReason() { return eligibilityReason; }
    public boolean isKnownCatalogHost() { return knownCatalogHost; }
    public int getKnownCatalogPlanetCount() { return knownCatalogPlanetCount; }
}
