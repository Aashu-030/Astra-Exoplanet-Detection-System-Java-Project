package org.astra.desktop;

/**
 * Centralized ASTRA application identity and build version constants (Phase 6G AETHER).
 */
public final class AstraVersion {
    public static final String APP_NAME = "ASTRA";
    public static final String FORMAL_NAME = "Astronomical Signal & Transit Research Analyzer";
    public static final String SEMANTIC_VERSION = "1.0.0";
    public static final String BUILD_EDITION = "NOCTIS";
    public static final String WINDOW_TITLE = "ASTRA — Astronomical Signal & Transit Research Analyzer";
    public static final String SIDEBAR_VERSION_BADGE = "ASTRA v" + SEMANTIC_VERSION + " • " + BUILD_EDITION;

    private AstraVersion() {
    }
}
