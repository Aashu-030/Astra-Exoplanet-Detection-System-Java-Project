package org.astra.core.characterization;

import java.util.Objects;

/**
 * Physical quantity with value, asymmetric 1-sigma uncertainties (+upper, -lower),
 * explicit physical unit, and provenance/citation metadata.
 *
 * <p>Uses {@link Double#NaN} when a measurement or uncertainty is unavailable in the source catalog,
 * never fabricating missing values.
 */
public record MeasuredParameter(
        double value,
        double upperUncertainty,
        double lowerUncertainty,
        String unit,
        String provenanceReference
) {
    public MeasuredParameter {
        Objects.requireNonNull(unit, "unit must not be null");
        Objects.requireNonNull(provenanceReference, "provenanceReference must not be null");
    }

    public static MeasuredParameter unavailable(String unit) {
        return new MeasuredParameter(Double.NaN, Double.NaN, Double.NaN, unit, "UNAVAILABLE");
    }

    public static MeasuredParameter ofSymmetric(double value, double sigma, String unit, String reference) {
        return new MeasuredParameter(value, Math.abs(sigma), Math.abs(sigma), unit, reference);
    }

    public boolean isAvailable() {
        return Double.isFinite(value);
    }

    public boolean hasUncertainty() {
        return Double.isFinite(upperUncertainty) && upperUncertainty > 0.0
                && Double.isFinite(lowerUncertainty) && lowerUncertainty > 0.0;
    }

    public double symmetricSigma() {
        if (!hasUncertainty()) {
            return 0.0;
        }
        return 0.5 * (Math.abs(upperUncertainty) + Math.abs(lowerUncertainty));
    }

    public String formatWithUncertainty(String numFormat) {
        if (!isAvailable()) {
            return "UNAVAILABLE (" + unit + ")";
        }
        String valStr = String.format(java.util.Locale.US, numFormat, value);
        if (!hasUncertainty()) {
            return valStr + " " + unit + " [uncertainty unquoted]";
        }
        if (Math.abs(upperUncertainty - lowerUncertainty) <= 1e-6 * Math.max(1.0, Math.abs(value))) {
            return String.format(java.util.Locale.US, "%s +/- " + numFormat + " %s", valStr, upperUncertainty, unit);
        }
        return String.format(java.util.Locale.US, "%s (+%s / -%s) %s",
                valStr,
                String.format(java.util.Locale.US, numFormat, upperUncertainty),
                String.format(java.util.Locale.US, numFormat, Math.abs(lowerUncertainty)),
                unit);
    }
}
