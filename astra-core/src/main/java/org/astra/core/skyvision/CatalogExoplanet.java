package org.astra.core.skyvision;

import java.time.Instant;
import java.util.Objects;

/**
 * Verified cataloged exoplanet record retrieved from the NASA Exoplanet Archive TAP service
 * ({@code pscomppars} / {@code ps}). Missing fields are explicitly represented as {@code Double.NaN}
 * or {@code null} and are never fabricated.
 */
public record CatalogExoplanet(
        String planetName,
        String hostName,
        double raDeg,
        double decDeg,
        double planetRadiusEarth,
        double planetRadiusErr,
        double planetMassEarth,
        double planetMassErr,
        double orbitalPeriodDays,
        double orbitalPeriodErr,
        double semiMajorAxisAu,
        double semiMajorAxisErr,
        double equilibriumTempK,
        String discoveryMethod,
        Integer discoveryYear,
        String confirmationStatus,
        String reference,
        String catalogTable,
        Instant retrievedAt
) {
    public CatalogExoplanet {
        Objects.requireNonNull(planetName, "planetName must not be null");
        Objects.requireNonNull(hostName, "hostName must not be null");
        raDeg = SkyCoordinate.normalizeRa(raDeg);
        retrievedAt = retrievedAt != null ? retrievedAt : Instant.now();
    }
}
