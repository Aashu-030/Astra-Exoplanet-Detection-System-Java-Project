package org.astra.core.precision;

/**
 * Phase 6B scientific execution modes balancing speed, depth of modeling, and computational budget.
 */
public enum AnalysisMode {
    RAPID_SCAN("Rapid Scan", "Fast BLS periodogram + rule-based vetting for high-throughput survey screening"),
    PRECISION_ANALYSIS("Precision Analysis", "Adaptive detrending + Transit Least Squares (TLS) + limb-darkened physical fit + ML vetting"),
    DEEP_RESEARCH("Deep Research", "Multi-observation stitching + GP/spline detrending + TLS + bounded MCMC posterior sampling + ML vetting");

    private final String displayName;
    private final String description;

    AnalysisMode(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }
}
