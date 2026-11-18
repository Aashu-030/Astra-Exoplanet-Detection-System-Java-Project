package org.astra.validation.vetting;

import org.astra.core.characterization.CatalogPlanetReference;
import org.astra.core.characterization.MeasuredParameter;
import org.astra.core.transit.TransitFitResult;

import java.util.List;
import java.util.Objects;

/**
 * Comprehensive False-Positive Vetting &amp; Evidence-Based Candidate Assessment Report.
 *
 * <p>Strictly adheres to scientific honesty rules:
 * <ul>
 *   <li>Does <b>not</b> invent a numerical percentage probability of planethood.</li>
 *   <li>Does <b>not</b> classify a newly detected signal as a confirmed planet from photometry alone.</li>
 *   <li>Treats grazing morphology ($b > 1 - R_p/R_*$) as requiring additional follow-up rather than automatic false-positive rejection.</li>
 *   <li>Explicitly marks pixel-level centroid shift checks as {@code NOT_PERFORMED_NO_PIXEL_CENTROID_DATA} when operating on 1D extracted light curves.</li>
 *   <li>Separates ASTRA's independent photometric assessment from external NASA Exoplanet Archive catalog metadata.</li>
 * </ul>
 */
public record TransitVettingReport(
        String targetId,
        CandidateAssessmentCategory assessmentCategory,
        String assessmentSummary,

        // A. Odd-Even Transit Consistency
        int oddTransitCount,
        int evenTransitCount,
        MeasuredParameter oddTransitDepthPpm,
        MeasuredParameter evenTransitDepthPpm,
        double oddEvenDepthDifferencePpm,
        double oddEvenSignificanceSigma,
        boolean oddEvenConsistent,

        // B. Secondary Eclipse Search (Circular phase 0.5 + General Out-of-Transit Phase Scan)
        MeasuredParameter phase05SecondaryDepthPpm,
        double phase05SecondarySnr,
        double maxSecondaryPhase,
        MeasuredParameter maxSecondaryDepthPpm,
        double maxSecondarySnr,
        boolean significantSecondaryEclipseDetected,
        String secondaryEclipseInterpretationNote,

        // C. Transit Morphology Diagnostics
        double durationRatioT23OverT14,
        double fittedImpactParameterB,
        double derivedPlanetRadiusRjup,
        String morphologyClassification,
        boolean GrazingMorphology,
        boolean eclipseDepthExceedsPlanetaryRegime,

        // D. Individual Transit Event Consistency
        int observedTransitEventsCount,
        double transitToTransitDepthScatterPpm,
        double maxSingleEventDepthDominanceRatio,
        boolean transitEventsConsistent,

        // E. Residual & Red-Noise Diagnostics
        double physicalModelReducedChiSquared,
        double deltaBicPhysicalVsFlat,
        double deltaBicPhysicalVsBox,
        double residualRmsPpm,
        double residualLag1Autocorrelation,
        boolean significantRedNoiseDetected,

        // F. Contamination, Centroid Status & External Catalog Evidence
        double crowdingFractionCrowdsap,
        double estimatedThirdLightDilution,
        String centroidVettingStatus,
        String externalCatalogStatus,

        List<String> supportingEvidence,
        List<String> warningFlags
) {
    public enum CandidateAssessmentCategory {
        PLANETARY_INTERPRETATION_PLAUSIBLE(
                "Planetary Interpretation Plausible",
                "Consistent periodic transit signal with physical radius Rp < 2.0 R_Jup, odd-even depth agreement (< 3.0 sigma), and no non-planetary secondary eclipse."),
        ADDITIONAL_VERIFICATION_REQUIRED(
                "Additional Verification Required",
                "Transit-like signal detected, but grazing/V-shaped morphology, moderate odd-even/residual structure, or incomplete event coverage requires radial-velocity or high-resolution follow-up."),
        SIGNIFICANT_FALSE_POSITIVE_WARNING(
                "Significant False-Positive Warning",
                "Strong eclipsing-binary or instrumental false-positive indicator detected (e.g., >= 3.0 sigma odd-even depth mismatch, non-thermal secondary eclipse, or stellar companion radius > 2.2 R_Jup)."),
        TRANSIT_LIKE_SIGNAL_DETECTED(
                "Transit-Like Signal Detected",
                "Statistically significant periodic dip detected; stellar parameters or multi-transit coverage insufficient for full physical vetting."),
        INSUFFICIENT_EVIDENCE(
                "Insufficient Evidence",
                "Signal fails statistical detection thresholds (SDE < 6.5 or Delta-BIC < 15) or has fewer than 2 clean transit events.");

        private final String displayName;
        private final String definition;

        CandidateAssessmentCategory(String displayName, String definition) {
            this.displayName = displayName;
            this.definition = definition;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getDefinition() {
            return definition;
        }
    }

    public TransitVettingReport {
        Objects.requireNonNull(targetId, "targetId must not be null");
        Objects.requireNonNull(assessmentCategory, "assessmentCategory must not be null");
        supportingEvidence = List.copyOf(Objects.requireNonNull(supportingEvidence));
        warningFlags = List.copyOf(Objects.requireNonNull(warningFlags));
    }
}
