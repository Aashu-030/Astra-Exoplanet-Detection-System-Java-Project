package org.astra.core.pipeline;

/**
 * Precise scientific and operational outcome classifications for ASTRA analyses and surveys.
 * Distinguishes valid scientific non-detections from external service errors, unsuitable data,
 * and internal software errors.
 */
public enum AnalysisOutcomeCategory {
    DETECTION_CANDIDATE("Detection Candidate", false),
    NO_SIGNIFICANT_DETECTION("No Significant Detection", false),
    ADDITIONAL_VERIFICATION_REQUIRED("Additional Verification Required", false),
    SIGNIFICANT_FALSE_POSITIVE_WARNING("Significant False-Positive Warning", false),
    NO_COMPATIBLE_OBSERVATIONS("No Compatible Observations", true),
    INSUFFICIENT_OBSERVATION_COVERAGE("Insufficient Observation Coverage", true),
    UNSUPPORTED_OBSERVATION_PRODUCT("Unsupported Observation Product", true),
    EXTERNAL_SERVICE_UNAVAILABLE("External Service Unavailable", true),
    INVALID_INPUT("Invalid Input", true),
    CANCELLED("Cancelled", true),
    INTERNAL_SOFTWARE_ERROR("Internal Software Error", true);

    private final String displayName;
    private final boolean nonAnalysisOutcome;

    AnalysisOutcomeCategory(String displayName, boolean nonAnalysisOutcome) {
        this.displayName = displayName;
        this.nonAnalysisOutcome = nonAnalysisOutcome;
    }

    public String getDisplayName() {
        return displayName;
    }

    public boolean isNonAnalysisOutcome() {
        return nonAnalysisOutcome;
    }
}
