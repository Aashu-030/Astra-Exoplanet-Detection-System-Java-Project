package org.astra.core.skyvision;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable FITS World Coordinate System (WCS) astrometric solution supporting
 * {@code TAN} (Gnomonic), {@code TAN-SIP}, {@code SIN} (Orthographic), and {@code ARC} (Zenithal Equidistant)
 * celestial projections with full {@code CD} matrix rotation/skew and optional SIP geometric distortion.
 *
 * <p>Pixel coordinates {@code (x, y)} in public methods use 0-based image indices where {@code (0, 0)}
 * corresponds to FITS 1-based {@code (1.0, 1.0)}.
 */
public record WcsSolution(
        double crval1Deg,
        double crval2Deg,
        double crpix1,
        double crpix2,
        double cd11,
        double cd12,
        double cd21,
        double cd22,
        String ctype1,
        String ctype2,
        int imageWidth,
        int imageHeight,
        double equinox,
        SipDistortion sip,
        String provenance,
        String qualitySummary
) {

    public enum Projection {
        TAN,
        SIN,
        ARC
    }

    public WcsSolution {
        if (!Double.isFinite(crval1Deg) || !Double.isFinite(crval2Deg)
                || crval2Deg < -90.0 || crval2Deg > 90.0) {
            throw new IllegalArgumentException("Invalid CRVAL reference sky coordinates: (" + crval1Deg + ", " + crval2Deg + ")");
        }
        if (!Double.isFinite(crpix1) || !Double.isFinite(crpix2)) {
            throw new IllegalArgumentException("Invalid CRPIX reference pixel coordinates: (" + crpix1 + ", " + crpix2 + ")");
        }
        double det = cd11 * cd22 - cd12 * cd21;
        if (!Double.isFinite(det) || Math.abs(det) < 1e-24) {
            throw new IllegalArgumentException("Degenerate or non-finite WCS CD matrix (det=" + det + ")");
        }
        if (imageWidth <= 0 || imageHeight <= 0) {
            throw new IllegalArgumentException("Image dimensions must be positive: " + imageWidth + "x" + imageHeight);
        }
        Objects.requireNonNull(ctype1, "ctype1 must not be null");
        Objects.requireNonNull(ctype2, "ctype2 must not be null");
        crval1Deg = SkyCoordinate.normalizeRa(crval1Deg);
        provenance = provenance != null ? provenance : "UNKNOWN";
        qualitySummary = qualitySummary != null ? qualitySummary : "";
    }

    public Projection projection() {
        String upper = ctype1.toUpperCase(Locale.ROOT);
        if (upper.contains("-SIN")) {
            return Projection.SIN;
        }
        if (upper.contains("-ARC")) {
            return Projection.ARC;
        }
        if (upper.contains("-TAN")) {
            return Projection.TAN;
        }
        throw new IllegalArgumentException("Unsupported WCS celestial projection: " + ctype1 + " / " + ctype2);
    }

    /**
     * Converts 0-based image pixel coordinates {@code (x0, y0)} to J2000 {@link SkyCoordinate}.
     */
    public SkyCoordinate pixelToSky(double x0, double y0) {
        if (!Double.isFinite(x0) || !Double.isFinite(y0)) {
            throw new IllegalArgumentException("Pixel coordinates must be finite");
        }
        double u = (x0 + 1.0) - crpix1;
        double v = (y0 + 1.0) - crpix2;
        if (sip != null && sip.hasForward()) {
            double[] distorted = sip.applyForward(u, v);
            u = distorted[0];
            v = distorted[1];
        }

        double xiDeg = cd11 * u + cd12 * v;
        double etaDeg = cd21 * u + cd22 * v;

        double xi = Math.toRadians(xiDeg);
        double eta = Math.toRadians(etaDeg);
        double alpha0 = Math.toRadians(crval1Deg);
        double delta0 = Math.toRadians(crval2Deg);
        double r = Math.hypot(xi, eta);

        if (r < 1e-15) {
            return new SkyCoordinate(crval1Deg, crval2Deg);
        }

        double alpha;
        double delta;
        switch (projection()) {
            case TAN -> {
                double c = Math.atan(r);
                double cosC = Math.cos(c);
                double sinC = Math.sin(c);
                double sinDelta = clamp(cosC * Math.sin(delta0) + (eta * sinC * Math.cos(delta0)) / r, -1.0, 1.0);
                delta = Math.asin(sinDelta);
                alpha = alpha0 + Math.atan2(xi * sinC, r * Math.cos(delta0) * cosC - eta * Math.sin(delta0) * sinC);
            }
            case SIN -> {
                if (r > 1.0) {
                    throw new IllegalArgumentException("Pixel falls outside SIN orthographic hemisphere");
                }
                double cosC = Math.sqrt(Math.max(0.0, 1.0 - r * r));
                double sinDelta = clamp(cosC * Math.sin(delta0) + eta * Math.cos(delta0), -1.0, 1.0);
                delta = Math.asin(sinDelta);
                alpha = alpha0 + Math.atan2(xi, Math.cos(delta0) * cosC - eta * Math.sin(delta0));
            }
            case ARC -> {
                double c = r;
                double cosC = Math.cos(c);
                double sinC = Math.sin(c);
                double sinDelta = clamp(cosC * Math.sin(delta0) + (eta * sinC * Math.cos(delta0)) / c, -1.0, 1.0);
                delta = Math.asin(sinDelta);
                alpha = alpha0 + Math.atan2(xi * sinC, c * Math.cos(delta0) * cosC - eta * Math.sin(delta0) * sinC);
            }
            default -> throw new IllegalStateException("Unexpected projection");
        }

        return new SkyCoordinate(Math.toDegrees(alpha), Math.toDegrees(delta));
    }

    /**
     * Converts J2000 sky coordinates {@code (raDeg, decDeg)} to 0-based image {@link PixelCoordinate}.
     * Handles RA {@code 0/360} wraparound seamlessly via spherical trigonometry.
     */
    public PixelCoordinate skyToPixel(double raDeg, double decDeg) {
        if (!Double.isFinite(raDeg) || !Double.isFinite(decDeg) || decDeg < -90.0 || decDeg > 90.0) {
            throw new IllegalArgumentException("Invalid sky coordinate: RA=" + raDeg + ", Dec=" + decDeg);
        }
        double alpha = Math.toRadians(SkyCoordinate.normalizeRa(raDeg));
        double delta = Math.toRadians(decDeg);
        double alpha0 = Math.toRadians(crval1Deg);
        double delta0 = Math.toRadians(crval2Deg);
        double dAlpha = alpha - alpha0;

        double sinD0 = Math.sin(delta0);
        double cosD0 = Math.cos(delta0);
        double sinD = Math.sin(delta);
        double cosD = Math.cos(delta);
        double cosDA = Math.cos(dAlpha);
        double sinDA = Math.sin(dAlpha);

        double cosC = sinD0 * sinD + cosD0 * cosD * cosDA;
        double k;
        switch (projection()) {
            case TAN -> {
                if (cosC <= 1e-12) {
                    throw new IllegalArgumentException("Sky coordinate lies in opposite hemisphere of TAN projection");
                }
                k = 1.0 / cosC;
            }
            case SIN -> {
                if (cosC < 0.0) {
                    throw new IllegalArgumentException("Sky coordinate lies behind SIN orthographic hemisphere");
                }
                k = 1.0;
            }
            case ARC -> {
                double c = Math.acos(clamp(cosC, -1.0, 1.0));
                k = (c < 1e-12) ? 1.0 : c / Math.sin(c);
            }
            default -> throw new IllegalStateException("Unexpected projection");
        }

        double xiDeg = Math.toDegrees(k * cosD * sinDA);
        double etaDeg = Math.toDegrees(k * (cosD0 * sinD - sinD0 * cosD * cosDA));

        double det = cd11 * cd22 - cd12 * cd21;
        double uDist = (cd22 * xiDeg - cd12 * etaDeg) / det;
        double vDist = (-cd21 * xiDeg + cd11 * etaDeg) / det;

        double u = uDist;
        double v = vDist;
        if (sip != null && sip.hasForward()) {
            double[] undistorted = sip.applyReverse(uDist, vDist);
            u = undistorted[0];
            v = undistorted[1];
        }

        double x0 = (crpix1 + u) - 1.0;
        double y0 = (crpix2 + v) - 1.0;
        return new PixelCoordinate(x0, y0);
    }

    /**
     * Computes the sky footprint, field of view, pixel scale, orientation, and RA/Dec bounds.
     */
    public SkyFootprint computeFootprint() {
        double cx = (imageWidth - 1) * 0.5;
        double cy = (imageHeight - 1) * 0.5;
        SkyCoordinate center = pixelToSky(cx, cy);

        double[][] samplePts = {
                {0.0, 0.0},
                {imageWidth - 1.0, 0.0},
                {0.0, imageHeight - 1.0},
                {imageWidth - 1.0, imageHeight - 1.0},
                {cx, 0.0},
                {cx, imageHeight - 1.0},
                {0.0, cy},
                {imageWidth - 1.0, cy}
        };

        double maxRadiusDeg = 0.0;
        double minDec = center.decDeg();
        double maxDec = center.decDeg();
        double minOffsetRa = 0.0;
        double maxOffsetRa = 0.0;

        for (double[] pt : samplePts) {
            SkyCoordinate sc = pixelToSky(pt[0], pt[1]);
            double sepDeg = angularSeparationArcsec(center.raDeg(), center.decDeg(), sc.raDeg(), sc.decDeg()) / 3600.0;
            if (sepDeg > maxRadiusDeg) {
                maxRadiusDeg = sepDeg;
            }
            minDec = Math.min(minDec, sc.decDeg());
            maxDec = Math.max(maxDec, sc.decDeg());

            // Signed shortest RA offset in [-180, 180]
            double dRa = ((sc.raDeg() - center.raDeg() + 540.0) % 360.0) - 180.0;
            minOffsetRa = Math.min(minOffsetRa, dRa);
            maxOffsetRa = Math.max(maxOffsetRa, dRa);
        }

        double rawMinRa = center.raDeg() + minOffsetRa;
        double rawMaxRa = center.raDeg() + maxOffsetRa;
        boolean crossesRaZero = rawMinRa < 0.0 || rawMaxRa >= 360.0;
        double normMinRa = SkyCoordinate.normalizeRa(rawMinRa);
        double normMaxRa = SkyCoordinate.normalizeRa(rawMaxRa);

        double scaleXArcsec = Math.hypot(cd11, cd21) * 3600.0;
        double scaleYArcsec = Math.hypot(cd12, cd22) * 3600.0;
        double meanScaleArcsec = 0.5 * (scaleXArcsec + scaleYArcsec);

        double fovWidthDeg = angularSeparationArcsec(
                pixelToSky(0.0, cy).raDeg(), pixelToSky(0.0, cy).decDeg(),
                pixelToSky(imageWidth - 1.0, cy).raDeg(), pixelToSky(imageWidth - 1.0, cy).decDeg()) / 3600.0;
        double fovHeightDeg = angularSeparationArcsec(
                pixelToSky(cx, 0.0).raDeg(), pixelToSky(cx, 0.0).decDeg(),
                pixelToSky(cx, imageHeight - 1.0).raDeg(), pixelToSky(cx, imageHeight - 1.0).decDeg()) / 3600.0;

        // Position angle of +Y axis East of North
        double orientationDeg = Math.toDegrees(Math.atan2(cd12, cd22));
        if (orientationDeg < 0) {
            orientationDeg += 360.0;
        }

        return new SkyFootprint(
                center.raDeg(),
                center.decDeg(),
                maxRadiusDeg,
                fovWidthDeg,
                fovHeightDeg,
                meanScaleArcsec,
                orientationDeg,
                normMinRa,
                normMaxRa,
                minDec,
                maxDec,
                crossesRaZero
        );
    }

    /**
     * Exact spherical angular separation in arcseconds using the numerically stable Vincenty formula.
     */
    public static double angularSeparationArcsec(double ra1Deg, double dec1Deg, double ra2Deg, double dec2Deg) {
        double a1 = Math.toRadians(ra1Deg);
        double d1 = Math.toRadians(dec1Deg);
        double a2 = Math.toRadians(ra2Deg);
        double d2 = Math.toRadians(dec2Deg);
        double da = a2 - a1;

        double y = Math.hypot(
                Math.cos(d2) * Math.sin(da),
                Math.cos(d1) * Math.sin(d2) - Math.sin(d1) * Math.cos(d2) * Math.cos(da)
        );
        double x = Math.sin(d1) * Math.sin(d2) + Math.cos(d1) * Math.cos(d2) * Math.cos(da);
        return Math.toDegrees(Math.atan2(y, x)) * 3600.0;
    }

    private static double clamp(double val, double min, double max) {
        return Math.max(min, Math.min(max, val));
    }
}
