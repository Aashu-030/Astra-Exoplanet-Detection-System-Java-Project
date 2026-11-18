package org.astra.core.characterization;

import java.util.Objects;

/**
 * Externally published catalog reference parameters for a known exoplanet (used strictly for
 * post-characterization comparison and never injected into ASTRA's derivation engine).
 */
public record CatalogPlanetReference(
        String planetName,
        String hostName,
        String solutionType,
        MeasuredParameter orbitalPeriodDays,
        MeasuredParameter transitDepthPercent,
        MeasuredParameter transitDurationHours,
        MeasuredParameter radiusEarth,
        MeasuredParameter radiusJupiter,
        MeasuredParameter radiusRatioRpRs,
        MeasuredParameter semiMajorAxisAu,
        MeasuredParameter scaledSemiMajorAxisAr,
        MeasuredParameter orbitalInclinationDeg,
        MeasuredParameter equilibriumTempKelvin
) {
    public CatalogPlanetReference {
        Objects.requireNonNull(planetName, "planetName must not be null");
        Objects.requireNonNull(hostName, "hostName must not be null");
    }

    public MeasuredParameter planetRadiusEarth() {
        return radiusEarth;
    }

    public MeasuredParameter planetRadiusJupiter() {
        return radiusJupiter;
    }

    public MeasuredParameter radiusRatioRpOverRstar() {
        return radiusRatioRpRs;
    }

    public MeasuredParameter scaledSemiMajorAxisAOverRstar() {
        return scaledSemiMajorAxisAr;
    }
}
