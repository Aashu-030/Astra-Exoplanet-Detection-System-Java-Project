package org.astra.astronomy.model;

/**
 * Astronomical mission identifier.
 */
public enum Mission {
    KEPLER("Kepler", 2454833.0, "BKJD"),
    TESS("TESS", 2457000.0, "BTJD"),
    GENERIC("Generic", 0.0, "BJD");

    private final String displayName;
    private final double bjdOffset;
    private final String timeFormatName;

    Mission(String displayName, double bjdOffset, String timeFormatName) {
        this.displayName = displayName;
        this.bjdOffset = bjdOffset;
        this.timeFormatName = timeFormatName;
    }

    public String getDisplayName() {
        return displayName;
    }

    /**
     * Offset to add to mission-relative time to obtain Barycentric Julian Date (BJD).
     * BKJD: BJD - 2454833.0
     * BTJD: BJD - 2457000.0
     */
    public double getBjdOffset() {
        return bjdOffset;
    }

    public String getTimeFormatName() {
        return timeFormatName;
    }
}
