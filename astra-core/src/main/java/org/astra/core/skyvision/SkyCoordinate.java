package org.astra.core.skyvision;

import java.util.Locale;

/**
 * Immutable J2000 celestial sky coordinate (Right Ascension and Declination in degrees).
 * Right Ascension is normalized to {@code [0, 360)} degrees; Declination is bounded to {@code [-90, 90]} degrees.
 */
public record SkyCoordinate(double raDeg, double decDeg) {

    public SkyCoordinate {
        if (!Double.isFinite(raDeg) || !Double.isFinite(decDeg)) {
            throw new IllegalArgumentException("Sky coordinates must be finite: RA=" + raDeg + ", Dec=" + decDeg);
        }
        if (decDeg < -90.0 || decDeg > 90.0) {
            throw new IllegalArgumentException("Declination out of physical range [-90, 90]: " + decDeg);
        }
        raDeg = normalizeRa(raDeg);
    }

    /**
     * Normalizes Right Ascension into {@code [0.0, 360.0)} degrees.
     */
    public static double normalizeRa(double raDeg) {
        double mod = raDeg % 360.0;
        return mod < 0.0 ? mod + 360.0 : (mod == 360.0 ? 0.0 : mod);
    }

    /**
     * Formats coordinates in standard sexagesimal HMS / DMS representation.
     */
    public String formatSexagesimal() {
        double totalHours = raDeg / 15.0;
        int hh = (int) Math.floor(totalHours);
        double remMin = (totalHours - hh) * 60.0;
        int mm = (int) Math.floor(remMin);
        double ss = (remMin - mm) * 60.0;
        if (ss >= 59.995) {
            ss = 0.0;
            mm++;
        }
        if (mm >= 60) {
            mm = 0;
            hh = (hh + 1) % 24;
        }

        char sign = decDeg >= 0 ? '+' : '-';
        double absDec = Math.abs(decDeg);
        int dd = (int) Math.floor(absDec);
        double remArcMin = (absDec - dd) * 60.0;
        int dm = (int) Math.floor(remArcMin);
        double ds = (remArcMin - dm) * 60.0;
        if (ds >= 59.95) {
            ds = 0.0;
            dm++;
        }
        if (dm >= 60) {
            dm = 0;
            dd++;
        }

        return String.format(Locale.US, "%02dh %02dm %05.2fs  %c%02d\u00b0 %02d' %04.1f\"",
                hh, mm, ss, sign, dd, dm, ds);
    }
}
