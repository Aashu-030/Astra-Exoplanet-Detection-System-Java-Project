package org.astra.core.characterization;

import java.util.Objects;

/**
 * Verified host-star parameters and provenance retrieved from astronomical catalogs
 * (e.g., NASA Exoplanet Archive TAP `ps` individual solution or `pscomppars` composite table).
 */
public record StellarParameters(
        String queryIdentifier,
        String matchedHostname,
        String ticId,
        String gaiaDr3Id,
        double raDegrees,
        double decDegrees,
        double angularSeparationArcsec,
        CatalogSourceType sourceType,
        String catalogTableName,
        String retrievalTimestampIso,
        MeasuredParameter radiusSolar,
        MeasuredParameter massSolar,
        MeasuredParameter effectiveTempKelvin,
        MeasuredParameter luminosityLogSolar,
        MeasuredParameter surfaceGravityLogG,
        MeasuredParameter metallicityFeH
) {
    public enum CatalogSourceType {
        INDIVIDUAL_PUBLISHED_SOLUTION("Individual Published Solution (ps default_flag=1)"),
        COMPOSITE_CATALOG("Composite Catalog Parameters (pscomppars)"),
        USER_OR_SYNTHETIC("User-Supplied / Synthetic Reference");

        private final String displayName;

        CatalogSourceType(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    public double rightAscensionDeg() {
        return raDegrees;
    }

    public double declinationDeg() {
        return decDegrees;
    }

    public double coordinateSeparationArcsec() {
        return angularSeparationArcsec;
    }

    public StellarParameters {
        Objects.requireNonNull(queryIdentifier, "queryIdentifier must not be null");
        Objects.requireNonNull(matchedHostname, "matchedHostname must not be null");
        Objects.requireNonNull(sourceType, "sourceType must not be null");
        Objects.requireNonNull(catalogTableName, "catalogTableName must not be null");
        Objects.requireNonNull(retrievalTimestampIso, "retrievalTimestampIso must not be null");
        Objects.requireNonNull(radiusSolar, "radiusSolar must not be null");
        Objects.requireNonNull(massSolar, "massSolar must not be null");
        Objects.requireNonNull(effectiveTempKelvin, "effectiveTempKelvin must not be null");
        Objects.requireNonNull(luminosityLogSolar, "luminosityLogSolar must not be null");
        Objects.requireNonNull(surfaceGravityLogG, "surfaceGravityLogG must not be null");
        Objects.requireNonNull(metallicityFeH, "metallicityFeH must not be null");
    }

    /**
     * Exact IAU 2015 nominal solar reference star ($1.0\,R_\odot, 1.0\,M_\odot, 5772\,\text{K}$).
     */
    public static StellarParameters nominalSun() {
        return new StellarParameters(
                "SOLAR-REFERENCE",
                "Sun",
                "NONE",
                "NONE",
                0.0, 0.0, 0.0,
                CatalogSourceType.USER_OR_SYNTHETIC,
                "IAU 2015 Resolution B3",
                "2015-08-13T00:00:00Z",
                MeasuredParameter.ofSymmetric(1.0, 0.0, "R_sun", "IAU 2015 Resolution B3"),
                MeasuredParameter.ofSymmetric(1.0, 0.0, "M_sun", "IAU 2015 Resolution B3"),
                MeasuredParameter.ofSymmetric(5772.0, 0.0, "K", "IAU 2015 Resolution B3"),
                MeasuredParameter.ofSymmetric(0.0, 0.0, "log10(L_sun)", "IAU 2015 Resolution B3"),
                MeasuredParameter.ofSymmetric(4.438, 0.0, "log10(cm/s^2)", "IAU 2015 Resolution B3"),
                MeasuredParameter.ofSymmetric(0.0, 0.0, "dex [Fe/H]", "IAU 2015 Resolution B3")
        );
    }
}
