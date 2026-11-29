package org.astra.core.survey;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable configuration for a wide-field astronomical exoplanet survey.
 * Designed to be persistence-ready for future relational storage.
 */
public final class SurveyConfig {

    public static final double MAX_RADIUS_DEG = 1.5;
    public static final int MAX_TARGETS_CAP = 25;
    /** Search retention cutoff for retaining candidates in survey results. */
    public static final double DEFAULT_MIN_SDE = 6.5;
    /** High-confidence threshold required for automatic DETECTION_CANDIDATE classification. */
    public static final double STRONG_CANDIDATE_SDE = 7.0;
    /** Marginal SDE floor below STRONG_CANDIDATE_SDE routed to ADDITIONAL_VERIFICATION_REQUIRED. */
    public static final double MARGINAL_VERIFICATION_MIN_SDE = 5.5;

    private final String surveyId;
    private final String regionName;
    private final double centerRaDeg;
    private final double centerDecDeg;
    private final double radiusDeg;
    private final String missionFilter;
    private final int maxTargets;
    private final int maxObservationsPerTarget;
    private final int maxPlanetsPerTarget;
    private final double minSdeThreshold;
    private final boolean enableTessCutExperimental;
    private final Instant createdAt;

    public SurveyConfig(
            String surveyId,
            String regionName,
            double centerRaDeg,
            double centerDecDeg,
            double radiusDeg,
            String missionFilter,
            int maxTargets,
            int maxObservationsPerTarget,
            int maxPlanetsPerTarget,
            double minSdeThreshold,
            boolean enableTessCutExperimental,
            Instant createdAt) {
        if (!Double.isFinite(centerRaDeg) || centerRaDeg < 0.0 || centerRaDeg >= 360.0) {
            throw new IllegalArgumentException("RA must be in [0, 360) deg: " + centerRaDeg);
        }
        if (!Double.isFinite(centerDecDeg) || centerDecDeg < -90.0 || centerDecDeg > 90.0) {
            throw new IllegalArgumentException("Dec must be in [-90, 90] deg: " + centerDecDeg);
        }
        if (!Double.isFinite(radiusDeg) || radiusDeg <= 0.0 || radiusDeg > MAX_RADIUS_DEG) {
            throw new IllegalArgumentException("Search radius must be in (0, " + MAX_RADIUS_DEG + "] deg: " + radiusDeg);
        }
        if (maxTargets < 1 || maxTargets > MAX_TARGETS_CAP) {
            throw new IllegalArgumentException("maxTargets must be in [1, " + MAX_TARGETS_CAP + "]: " + maxTargets);
        }
        if (maxObservationsPerTarget < 1 || maxObservationsPerTarget > 12) {
            throw new IllegalArgumentException("maxObservationsPerTarget must be in [1, 12]");
        }
        if (maxPlanetsPerTarget < 1 || maxPlanetsPerTarget > 6) {
            throw new IllegalArgumentException("maxPlanetsPerTarget must be in [1, 6]");
        }
        if (!Double.isFinite(minSdeThreshold) || minSdeThreshold < 3.0 || minSdeThreshold > 20.0) {
            throw new IllegalArgumentException("minSdeThreshold must be in [3.0, 20.0]");
        }

        this.surveyId = (surveyId == null || surveyId.isBlank()) ? UUID.randomUUID().toString() : surveyId.trim();
        this.regionName = (regionName == null || regionName.isBlank()) ? "Custom Sky Region" : regionName.trim();
        this.centerRaDeg = centerRaDeg;
        this.centerDecDeg = centerDecDeg;
        this.radiusDeg = radiusDeg;
        this.missionFilter = (missionFilter == null || missionFilter.isBlank()) ? "ALL" : missionFilter.trim().toUpperCase();
        this.maxTargets = maxTargets;
        this.maxObservationsPerTarget = maxObservationsPerTarget;
        this.maxPlanetsPerTarget = maxPlanetsPerTarget;
        this.minSdeThreshold = minSdeThreshold;
        this.enableTessCutExperimental = enableTessCutExperimental;
        this.createdAt = Objects.requireNonNullElseGet(createdAt, Instant::now);
    }

    public static SurveyConfig defaults(String regionName, double raDeg, double decDeg, double radiusDeg) {
        return new SurveyConfig(
                UUID.randomUUID().toString(),
                regionName,
                raDeg,
                decDeg,
                Math.min(MAX_RADIUS_DEG, Math.max(0.05, radiusDeg)),
                "ALL",
                12,
                3,
                4,
                DEFAULT_MIN_SDE,
                false,
                Instant.now());
    }

    public String getSurveyId() { return surveyId; }
    public String getRegionName() { return regionName; }
    public double getCenterRaDeg() { return centerRaDeg; }
    public double getCenterDecDeg() { return centerDecDeg; }
    public double getRadiusDeg() { return radiusDeg; }
    public String getMissionFilter() { return missionFilter; }
    public int getMaxTargets() { return maxTargets; }
    public int getMaxObservationsPerTarget() { return maxObservationsPerTarget; }
    public int getMaxPlanetsPerTarget() { return maxPlanetsPerTarget; }
    public double getMinSdeThreshold() { return minSdeThreshold; }
    public boolean isEnableTessCutExperimental() { return enableTessCutExperimental; }
    public Instant getCreatedAt() { return createdAt; }
}
