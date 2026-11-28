package org.astra.core.survey;

import java.util.Objects;

/**
 * Individual exoplanet transit candidate produced by blind survey analysis.
 * Uses evidence-based vetting categories rather than fabricated probabilities.
 */
public final class SurveyCandidateResult {

    public enum VettingCategory {
        TRANSIT_LIKE,
        NEEDS_VERIFICATION,
        FALSE_POSITIVE_WARNING
    }

    public enum CatalogMatchStatus {
        RECOVERED_KNOWN_PLANET,
        KNOWN_HOST_NEW_SIGNAL,
        UNCATALOGED_CANDIDATE
    }

    private final String candidateId;
    private final String surveyId;
    private final String targetName;
    private final String primaryMission;
    private final double raDeg;
    private final double decDeg;
    private final int planetIndex;
    private final double periodDays;
    private final double t0Bjd;
    private final double durationHours;
    private final double depthPpm;
    private final double sde;
    private final double snr;
    private final double radiusEarth;
    private final double semiMajorAxisAu;
    private final double equilibriumTempK;
    private final double oddEvenSigma;
    private final double secondaryDepthSigma;
    private final double vShapeScore;
    private final VettingCategory vettingCategory;
    private final String vettingSummary;
    private final CatalogMatchStatus catalogMatchStatus;
    private final String matchedCatalogPlanet;
    private final double periodDeltaPercent;
    private final String provenanceNote;

    public SurveyCandidateResult(
            String candidateId,
            String surveyId,
            String targetName,
            String primaryMission,
            double raDeg,
            double decDeg,
            int planetIndex,
            double periodDays,
            double t0Bjd,
            double durationHours,
            double depthPpm,
            double sde,
            double snr,
            double radiusEarth,
            double semiMajorAxisAu,
            double equilibriumTempK,
            double oddEvenSigma,
            double secondaryDepthSigma,
            double vShapeScore,
            VettingCategory vettingCategory,
            String vettingSummary,
            CatalogMatchStatus catalogMatchStatus,
            String matchedCatalogPlanet,
            double periodDeltaPercent,
            String provenanceNote) {
        this.candidateId = Objects.requireNonNull(candidateId, "candidateId");
        this.surveyId = Objects.requireNonNull(surveyId, "surveyId");
        this.targetName = Objects.requireNonNull(targetName, "targetName");
        this.primaryMission = primaryMission == null ? "UNKNOWN" : primaryMission;
        this.raDeg = raDeg;
        this.decDeg = decDeg;
        this.planetIndex = planetIndex;
        this.periodDays = periodDays;
        this.t0Bjd = t0Bjd;
        this.durationHours = durationHours;
        this.depthPpm = depthPpm;
        this.sde = sde;
        this.snr = snr;
        this.radiusEarth = radiusEarth;
        this.semiMajorAxisAu = semiMajorAxisAu;
        this.equilibriumTempK = equilibriumTempK;
        this.oddEvenSigma = oddEvenSigma;
        this.secondaryDepthSigma = secondaryDepthSigma;
        this.vShapeScore = vShapeScore;
        this.vettingCategory = Objects.requireNonNull(vettingCategory, "vettingCategory");
        this.vettingSummary = vettingSummary == null ? "" : vettingSummary;
        this.catalogMatchStatus = Objects.requireNonNull(catalogMatchStatus, "catalogMatchStatus");
        this.matchedCatalogPlanet = matchedCatalogPlanet;
        this.periodDeltaPercent = periodDeltaPercent;
        this.provenanceNote = provenanceNote == null ? "MAST_LIGHTCURVE_BLIND_BLS" : provenanceNote;
    }

    public String getCandidateId() { return candidateId; }
    public String getSurveyId() { return surveyId; }
    public String getTargetName() { return targetName; }
    public String getPrimaryMission() { return primaryMission; }
    public double getRaDeg() { return raDeg; }
    public double getDecDeg() { return decDeg; }
    public int getPlanetIndex() { return planetIndex; }
    public double getPeriodDays() { return periodDays; }
    public double getT0Bjd() { return t0Bjd; }
    public double getDurationHours() { return durationHours; }
    public double getDepthPpm() { return depthPpm; }
    public double getSde() { return sde; }
    public double getSnr() { return snr; }
    public double getRadiusEarth() { return radiusEarth; }
    public double getSemiMajorAxisAu() { return semiMajorAxisAu; }
    public double getEquilibriumTempK() { return equilibriumTempK; }
    public double getOddEvenSigma() { return oddEvenSigma; }
    public double getSecondaryDepthSigma() { return secondaryDepthSigma; }
    public double getVShapeScore() { return vShapeScore; }
    public VettingCategory getVettingCategory() { return vettingCategory; }
    public String getVettingSummary() { return vettingSummary; }
    public CatalogMatchStatus getCatalogMatchStatus() { return catalogMatchStatus; }
    public String getMatchedCatalogPlanet() { return matchedCatalogPlanet; }
    public double getPeriodDeltaPercent() { return periodDeltaPercent; }
    public String getProvenanceNote() { return provenanceNote; }
}
