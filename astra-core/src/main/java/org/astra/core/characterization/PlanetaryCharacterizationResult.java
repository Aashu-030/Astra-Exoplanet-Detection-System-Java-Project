package org.astra.core.characterization;

import java.util.List;
import java.util.Objects;

/**
 * Complete, provenance-tagged planetary characterization result separating:
 * <ul>
 *   <li><b>OBSERVED</b>: Raw measurements extracted from telescope observations.</li>
 *   <li><b>FITTED</b>: Box-model parameters estimated from the BLS transit search.</li>
 *   <li><b>DERIVED</b>: Physical quantities calculated from fitted parameters and host-star properties
 *       (with both analytical first-order error propagation and Monte Carlo 16th/50th/84th percentile intervals).</li>
 *   <li><b>ASSUMED</b>: Explicit physical model assumptions (albedo, heat redistribution, $e=0$).</li>
 *   <li><b>CATALOG</b>: Externally published reference values for post-characterization comparison.</li>
 * </ul>
 */
public record PlanetaryCharacterizationResult(
        String targetId,
        StellarParameters stellarParameters,
        CharacterizationAssumptions assumptions,

        // OBSERVED & FITTED (from BLS transit fit)
        MeasuredParameter orbitalPeriodDays,
        MeasuredParameter transitEpochBjd,
        MeasuredParameter transitDurationHours,
        MeasuredParameter observedTransitDepth,

        // DERIVED: Planet-to-Star Radius Ratio Rp/Rs ≈ sqrt(depth)
        MeasuredParameter radiusRatioAnalytical,
        MeasuredParameter radiusRatioMonteCarlo,

        // DERIVED: Planetary Radius (Earth radii, Jupiter radii, kilometers)
        MeasuredParameter planetRadiusEarthAnalytical,
        MeasuredParameter planetRadiusEarthMonteCarlo,
        MeasuredParameter planetRadiusJupiterMonteCarlo,
        MeasuredParameter planetRadiusKmMonteCarlo,

        // DERIVED: Orbital Semi-Major Axis (AU, kilometers, scaled a/R*)
        MeasuredParameter semiMajorAxisAuAnalytical,
        MeasuredParameter semiMajorAxisAuMonteCarlo,
        MeasuredParameter semiMajorAxisKmMonteCarlo,
        MeasuredParameter scaledSemiMajorAxisArMonteCarlo,

        // DERIVED: Model-Dependent Equilibrium Temperature (Kelvin)
        MeasuredParameter equilibriumTempKelvinAnalytical,
        MeasuredParameter equilibriumTempKelvinMonteCarlo,

        // DERIVED / DEGENERATE: Transit Geometry Diagnostics
        MeasuredParameter theoreticalCentralDurationHours,
        MeasuredParameter impactParameterStatus,
        MeasuredParameter orbitalInclinationStatus,

        // CATALOG: External Reference Comparison (nullable if unknown/unmatched)
        CatalogPlanetReference catalogReference,

        // Warnings & Limitations
        List<String> warningFlags,
        List<String> modelLimitations
) {
    public PlanetaryCharacterizationResult {
        Objects.requireNonNull(targetId, "targetId must not be null");
        Objects.requireNonNull(stellarParameters, "stellarParameters must not be null");
        Objects.requireNonNull(assumptions, "assumptions must not be null");
        warningFlags = List.copyOf(Objects.requireNonNull(warningFlags));
        modelLimitations = List.copyOf(Objects.requireNonNull(modelLimitations));
    }

    public MeasuredParameter fittedPeriodDays() {
        return orbitalPeriodDays;
    }

    public MeasuredParameter fittedTransitDepthPpm() {
        return observedTransitDepth;
    }

    public MeasuredParameter fittedTransitDurationHours() {
        return transitDurationHours;
    }

    public MeasuredParameter radiusRatioRpOverRstar() {
        return radiusRatioAnalytical;
    }

    public MeasuredParameter planetRadiusEarth() {
        return planetRadiusEarthAnalytical;
    }

    public MeasuredParameter planetRadiusJupiter() {
        return planetRadiusJupiterMonteCarlo;
    }

    public MeasuredParameter planetRadiusKm() {
        return planetRadiusKmMonteCarlo;
    }

    public MeasuredParameter semiMajorAxisAu() {
        return semiMajorAxisAuAnalytical;
    }

    public MeasuredParameter semiMajorAxisKm() {
        return semiMajorAxisKmMonteCarlo;
    }

    public MeasuredParameter scaledSemiMajorAxisAOverRstar() {
        return scaledSemiMajorAxisArMonteCarlo;
    }

    public MeasuredParameter equilibriumTempKelvin() {
        return equilibriumTempKelvinAnalytical;
    }

    public CatalogPlanetReference catalogPlanetReference() {
        return catalogReference;
    }
}
