package org.astra.astronomy.skyvision;

import nom.tam.fits.Header;
import org.astra.core.skyvision.SipDistortion;
import org.astra.core.skyvision.WcsSolution;

import java.util.Locale;
import java.util.Optional;

/**
 * Extracts and validates FITS World Coordinate System (WCS) headers into a {@link WcsSolution}.
 * Supports {@code CD} matrix, {@code CDELT + CROTA2}, {@code PC + CDELT}, and {@code SIP} distortion polynomials.
 */
public final class FitsWcsExtractor {

    public record ExtractionOutcome(
            Optional<WcsSolution> wcsSolution,
            String status,
            String message
    ) {
    }

    private FitsWcsExtractor() {
    }

    public static ExtractionOutcome extract(Header header, int width, int height) {
        if (header == null) {
            return new ExtractionOutcome(Optional.empty(), "MISSING", "FITS header is null.");
        }
        if (width <= 0 || height <= 0) {
            return new ExtractionOutcome(Optional.empty(), "INVALID", "Image dimensions must be positive.");
        }

        String ctype1 = header.getStringValue("CTYPE1");
        String ctype2 = header.getStringValue("CTYPE2");
        if (ctype1 == null || ctype2 == null) {
            return new ExtractionOutcome(Optional.empty(), "MISSING",
                    "FITS header lacks CTYPE1/CTYPE2 WCS projection keywords. Plate solving required.");
        }

        String c1Upper = ctype1.trim().toUpperCase(Locale.ROOT);
        String c2Upper = ctype2.trim().toUpperCase(Locale.ROOT);
        if (!c1Upper.startsWith("RA") || !c2Upper.startsWith("DEC")) {
            return new ExtractionOutcome(Optional.empty(), "UNSUPPORTED",
                    "Unsupported WCS coordinate axes (" + ctype1.trim() + ", " + ctype2.trim() + "). Expected Equatorial RA/DEC.");
        }
        if (!c1Upper.contains("-TAN") && !c1Upper.contains("-SIN") && !c1Upper.contains("-ARC")) {
            return new ExtractionOutcome(Optional.empty(), "UNSUPPORTED",
                    "Unsupported WCS spherical projection '" + ctype1.trim() + "'. Supported: TAN, TAN-SIP, SIN, ARC.");
        }

        if (!header.containsKey("CRVAL1") || !header.containsKey("CRVAL2")
                || !header.containsKey("CRPIX1") || !header.containsKey("CRPIX2")) {
            return new ExtractionOutcome(Optional.empty(), "MISSING",
                    "FITS header is missing required CRVAL1/CRVAL2 or CRPIX1/CRPIX2 keywords.");
        }

        double crval1 = header.getDoubleValue("CRVAL1", Double.NaN);
        double crval2 = header.getDoubleValue("CRVAL2", Double.NaN);
        double crpix1 = header.getDoubleValue("CRPIX1", Double.NaN);
        double crpix2 = header.getDoubleValue("CRPIX2", Double.NaN);

        if (!Double.isFinite(crval1) || !Double.isFinite(crval2) || crval2 < -90.0 || crval2 > 90.0) {
            return new ExtractionOutcome(Optional.empty(), "INVALID",
                    "Invalid CRVAL1/CRVAL2 values in FITS header: (" + crval1 + ", " + crval2 + ")");
        }
        if (!Double.isFinite(crpix1) || !Double.isFinite(crpix2)) {
            return new ExtractionOutcome(Optional.empty(), "INVALID",
                    "Invalid CRPIX1/CRPIX2 values in FITS header.");
        }

        double cd11;
        double cd12;
        double cd21;
        double cd22;

        if (header.containsKey("CD1_1") && header.containsKey("CD2_2")) {
            cd11 = header.getDoubleValue("CD1_1", Double.NaN);
            cd12 = header.getDoubleValue("CD1_2", 0.0);
            cd21 = header.getDoubleValue("CD2_1", 0.0);
            cd22 = header.getDoubleValue("CD2_2", Double.NaN);
        } else if (header.containsKey("CDELT1") && header.containsKey("CDELT2")) {
            double cdelt1 = header.getDoubleValue("CDELT1", Double.NaN);
            double cdelt2 = header.getDoubleValue("CDELT2", Double.NaN);
            if (header.containsKey("PC1_1") || header.containsKey("PC1_2")
                    || header.containsKey("PC2_1") || header.containsKey("PC2_2")) {
                double pc11 = header.getDoubleValue("PC1_1", 1.0);
                double pc12 = header.getDoubleValue("PC1_2", 0.0);
                double pc21 = header.getDoubleValue("PC2_1", 0.0);
                double pc22 = header.getDoubleValue("PC2_2", 1.0);
                cd11 = cdelt1 * pc11;
                cd12 = cdelt1 * pc12;
                cd21 = cdelt2 * pc21;
                cd22 = cdelt2 * pc22;
            } else {
                double crota2Deg = header.getDoubleValue("CROTA2", header.getDoubleValue("CROTA1", 0.0));
                double rad = Math.toRadians(crota2Deg);
                double cosR = Math.cos(rad);
                double sinR = Math.sin(rad);
                cd11 = cdelt1 * cosR;
                cd12 = -cdelt2 * sinR;
                cd21 = cdelt1 * sinR;
                cd22 = cdelt2 * cosR;
            }
        } else {
            return new ExtractionOutcome(Optional.empty(), "MISSING",
                    "FITS header lacks both CDi_j matrix and CDELT1/CDELT2 scale keywords.");
        }

        double det = cd11 * cd22 - cd12 * cd21;
        if (!Double.isFinite(det) || Math.abs(det) < 1e-24) {
            return new ExtractionOutcome(Optional.empty(), "INVALID",
                    "Singular or non-finite WCS transformation matrix (det=" + det + ").");
        }

        double equinox = header.getDoubleValue("EQUINOX", 2000.0);
        SipDistortion sip = extractSip(header, c1Upper);

        double scaleArcsec = 0.5 * (Math.hypot(cd11, cd21) + Math.hypot(cd12, cd22)) * 3600.0;
        String quality = String.format(Locale.US, "Valid %s | %dx%d px | %.3f\"/px | Equinox %.1f",
                c1Upper, width, height, scaleArcsec, equinox);

        WcsSolution solution = new WcsSolution(
                crval1, crval2, crpix1, crpix2,
                cd11, cd12, cd21, cd22,
                ctype1.trim(), ctype2.trim(),
                width, height, equinox,
                sip,
                "FITS_WCS_HEADER",
                quality
        );
        return new ExtractionOutcome(Optional.of(solution), "VALID", quality);
    }

    private static SipDistortion extractSip(Header header, String ctype1Upper) {
        if (!ctype1Upper.contains("-SIP") && !header.containsKey("A_ORDER")) {
            return null;
        }
        int aOrder = header.getIntValue("A_ORDER", 0);
        int bOrder = header.getIntValue("B_ORDER", 0);
        int apOrder = header.getIntValue("AP_ORDER", 0);
        int bpOrder = header.getIntValue("BP_ORDER", 0);
        if (aOrder <= 0 || bOrder <= 0 || aOrder > 9 || bOrder > 9) {
            return null;
        }
        double[][] a = readSipMatrix(header, "A", aOrder);
        double[][] b = readSipMatrix(header, "B", bOrder);
        double[][] ap = apOrder > 0 && apOrder <= 9 ? readSipMatrix(header, "AP", apOrder) : null;
        double[][] bp = bpOrder > 0 && bpOrder <= 9 ? readSipMatrix(header, "BP", bpOrder) : null;
        return new SipDistortion(aOrder, a, bOrder, b, apOrder, ap, bpOrder, bp);
    }

    private static double[][] readSipMatrix(Header header, String prefix, int order) {
        double[][] mat = new double[order + 1][order + 1];
        for (int p = 0; p <= order; p++) {
            for (int q = 0; q <= order - p; q++) {
                String key = prefix + "_" + p + "_" + q;
                if (header.containsKey(key)) {
                    mat[p][q] = header.getDoubleValue(key, 0.0);
                }
            }
        }
        return mat;
    }
}
