package org.astra.astronomy.model;

/**
 * Mission-specific quality flags based on the official Kepler and TESS Instrument Handbooks.
 */
public final class QualityFlags {

    // Kepler Bitmask Flags (from Kepler Archive Manual KDMC-10008)
    public static final int KEPLER_ATTITUDE_TWEAK = 1;               // Bit 1
    public static final int KEPLER_SAFE_MODE = 1 << 1;               // Bit 2
    public static final int KEPLER_COARSE_POINT = 1 << 2;            // Bit 3
    public static final int KEPLER_EARTH_POINT = 1 << 3;             // Bit 4
    public static final int KEPLER_ZERO_CROSSING = 1 << 4;           // Bit 5
    public static final int KEPLER_DESATURATION = 1 << 5;            // Bit 6
    public static final int KEPLER_ARGABRIGHTENING = 1 << 6;         // Bit 7
    public static final int KEPLER_COSMIC_RAY_APERTURE = 1 << 7;     // Bit 8
    public static final int KEPLER_MANUAL_EXCLUDE = 1 << 8;          // Bit 9
    public static final int KEPLER_SUDDEN_SENSITIVITY_DROPOUT = 1 << 10; // Bit 11
    public static final int KEPLER_IMPULSIVE_OUTLIER = 1 << 11;      // Bit 12
    public static final int KEPLER_ARGABRIGHTENING_MOD = 1 << 12;    // Bit 13
    public static final int KEPLER_COSMIC_RAY_PIXEL = 1 << 13;       // Bit 14
    public static final int KEPLER_ROLLING_BAND = 1 << 14;           // Bit 15
    public static final int KEPLER_NO_FINE_POINT = 1 << 15;          // Bit 16
    public static final int KEPLER_NO_DATA = 1 << 16;                // Bit 17

    // Kepler Default Mask (Strict default filtering for scientific research)
    public static final int KEPLER_DEFAULT_BITMASK = 
            KEPLER_ATTITUDE_TWEAK | KEPLER_SAFE_MODE | KEPLER_COARSE_POINT | 
            KEPLER_EARTH_POINT | KEPLER_DESATURATION | KEPLER_MANUAL_EXCLUDE | 
            KEPLER_NO_FINE_POINT | KEPLER_NO_DATA;

    // TESS Bitmask Flags (from TESS Science Data Products Description Document)
    public static final int TESS_ATTITUDE_TWEAK = 1;                 // Bit 1
    public static final int TESS_SAFE_MODE = 1 << 1;                 // Bit 2
    public static final int TESS_COARSE_POINT = 1 << 2;              // Bit 3
    public static final int TESS_EARTH_POINT = 1 << 3;               // Bit 4
    public static final int TESS_ARGABRIGHTENING = 1 << 4;           // Bit 5
    public static final int TESS_DESATURATION = 1 << 5;              // Bit 6
    public static final int TESS_MANUAL_EXCLUDE = 1 << 7;            // Bit 8
    public static final int TESS_DISRUPTIVE_EVENT = 1 << 8;          // Bit 9
    public static final int TESS_STRAYLIGHT = 1 << 11;               // Bit 12
    public static final int TESS_PLANET_SEARCH_EXCLUDE = 1 << 12;    // Bit 13

    public static final int TESS_DEFAULT_BITMASK =
            TESS_ATTITUDE_TWEAK | TESS_SAFE_MODE | TESS_COARSE_POINT |
            TESS_EARTH_POINT | TESS_DESATURATION | TESS_MANUAL_EXCLUDE;

    private QualityFlags() {
        // Utility class
    }

    /**
     * Determines whether an observational epoch is flagged as compromised according to the provided mask.
     *
     * @param flagVal raw integer flag value from FITS QUALITY column
     * @param bitmask bitmask of flags to treat as invalidating
     * @return true if any masked bit is active
     */
    public static boolean isFlagged(int flagVal, int bitmask) {
        return (flagVal & bitmask) != 0;
    }
}
