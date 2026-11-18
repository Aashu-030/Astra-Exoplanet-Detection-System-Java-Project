package org.astra.core.characterization;

import org.astra.core.security.SecurePathValidator;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Exports provenance-tagged planetary characterization reports to structured JSON and CSV.
 */
public final class CharacterizationResultExporter {

    private CharacterizationResultExporter() {
    }

    /**
     * Exports a complete PlanetaryCharacterizationResult to JSON with explicit separation of
     * OBSERVED, FITTED, DERIVED, ASSUMED, and CATALOG quantities.
     */
    public static void exportJson(PlanetaryCharacterizationResult res, Path outputPath) throws IOException {
        Objects.requireNonNull(res, "res must not be null");
        Objects.requireNonNull(outputPath, "outputPath must not be null");

        SecurePathValidator.validateFileName(outputPath.getFileName().toString(), Set.of("json", "txt"));
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }

        StellarParameters star = res.stellarParameters();
        CharacterizationAssumptions a = res.assumptions();

        try (BufferedWriter w = Files.newBufferedWriter(outputPath)) {
            w.write("{\n");
            w.write(String.format(Locale.US, "  \"targetId\": \"%s\",\n", esc(res.targetId())));
            w.write("  \"STELLAR_CATALOG_PROVENANCE\": {\n");
            w.write(String.format(Locale.US, "    \"queryIdentifier\": \"%s\",\n", esc(star.queryIdentifier())));
            w.write(String.format(Locale.US, "    \"matchedHostname\": \"%s\",\n", esc(star.matchedHostname())));
            w.write(String.format(Locale.US, "    \"ticId\": \"%s\",\n", esc(star.ticId())));
            w.write(String.format(Locale.US, "    \"gaiaDr3Id\": \"%s\",\n", esc(star.gaiaDr3Id())));
            w.write(String.format(Locale.US, "    \"raDegrees\": %.6f,\n", star.raDegrees()));
            w.write(String.format(Locale.US, "    \"decDegrees\": %.6f,\n", star.decDegrees()));
            w.write(String.format(Locale.US, "    \"angularSeparationArcsec\": %.4f,\n", star.angularSeparationArcsec()));
            w.write(String.format(Locale.US, "    \"sourceType\": \"%s\",\n", esc(star.sourceType().getDisplayName())));
            w.write(String.format(Locale.US, "    \"catalogTableName\": \"%s\",\n", esc(star.catalogTableName())));
            w.write(String.format(Locale.US, "    \"retrievalTimestampIso\": \"%s\",\n", esc(star.retrievalTimestampIso())));
            writeParamJson(w, "    ", "radiusSolar", star.radiusSolar(), true);
            writeParamJson(w, "    ", "massSolar", star.massSolar(), true);
            writeParamJson(w, "    ", "effectiveTempKelvin", star.effectiveTempKelvin(), true);
            writeParamJson(w, "    ", "luminosityLogSolar", star.luminosityLogSolar(), true);
            writeParamJson(w, "    ", "surfaceGravityLogG", star.surfaceGravityLogG(), true);
            writeParamJson(w, "    ", "metallicityFeH", star.metallicityFeH(), false);
            w.write("  },\n");

            w.write("  \"OBSERVED_AND_FITTED\": {\n");
            writeParamJson(w, "    ", "orbitalPeriodDays", res.orbitalPeriodDays(), true);
            writeParamJson(w, "    ", "transitEpochBjd", res.transitEpochBjd(), true);
            writeParamJson(w, "    ", "transitDurationHours", res.transitDurationHours(), true);
            writeParamJson(w, "    ", "observedTransitDepthPpm", res.observedTransitDepth(), false);
            w.write("  },\n");

            w.write("  \"ASSUMED_MODEL_PARAMETERS\": {\n");
            w.write(String.format(Locale.US, "    \"bondAlbedo\": %.4f,\n", a.bondAlbedo()));
            w.write(String.format(Locale.US, "    \"heatRedistributionFactor\": %.4f,\n", a.heatRedistributionFactor()));
            w.write(String.format(Locale.US, "    \"heatRedistributionRegime\": \"%s\",\n", esc(a.heatRedistributionRegime())));
            w.write(String.format(Locale.US, "    \"circularOrbitAssumed\": %b,\n", a.circularOrbitAssumed()));
            w.write(String.format(Locale.US, "    \"monteCarloSamples\": %d,\n", a.monteCarloSamples()));
            w.write(String.format(Locale.US, "    \"randomSeed\": %d\n", a.randomSeed()));
            w.write("  },\n");

            w.write("  \"DERIVED_PLANETARY_PARAMETERS\": {\n");
            writeParamJson(w, "    ", "radiusRatioAnalytical", res.radiusRatioAnalytical(), true);
            writeParamJson(w, "    ", "radiusRatioMonteCarlo", res.radiusRatioMonteCarlo(), true);
            writeParamJson(w, "    ", "planetRadiusEarthAnalytical", res.planetRadiusEarthAnalytical(), true);
            writeParamJson(w, "    ", "planetRadiusEarthMonteCarlo", res.planetRadiusEarthMonteCarlo(), true);
            writeParamJson(w, "    ", "planetRadiusJupiterMonteCarlo", res.planetRadiusJupiterMonteCarlo(), true);
            writeParamJson(w, "    ", "planetRadiusKmMonteCarlo", res.planetRadiusKmMonteCarlo(), true);
            writeParamJson(w, "    ", "semiMajorAxisAuAnalytical", res.semiMajorAxisAuAnalytical(), true);
            writeParamJson(w, "    ", "semiMajorAxisAuMonteCarlo", res.semiMajorAxisAuMonteCarlo(), true);
            writeParamJson(w, "    ", "semiMajorAxisKmMonteCarlo", res.semiMajorAxisKmMonteCarlo(), true);
            writeParamJson(w, "    ", "scaledSemiMajorAxisArMonteCarlo", res.scaledSemiMajorAxisArMonteCarlo(), true);
            writeParamJson(w, "    ", "equilibriumTempKelvinAnalytical", res.equilibriumTempKelvinAnalytical(), true);
            writeParamJson(w, "    ", "equilibriumTempKelvinMonteCarlo", res.equilibriumTempKelvinMonteCarlo(), true);
            writeParamJson(w, "    ", "theoreticalCentralDurationHours", res.theoreticalCentralDurationHours(), true);
            writeParamJson(w, "    ", "impactParameterStatus", res.impactParameterStatus(), true);
            writeParamJson(w, "    ", "orbitalInclinationStatus", res.orbitalInclinationStatus(), false);
            w.write("  },\n");

            if (res.catalogReference() != null) {
                CatalogPlanetReference c = res.catalogReference();
                w.write("  \"CATALOG_REFERENCE_COMPARISON\": {\n");
                w.write(String.format(Locale.US, "    \"planetName\": \"%s\",\n", esc(c.planetName())));
                w.write(String.format(Locale.US, "    \"hostName\": \"%s\",\n", esc(c.hostName())));
                w.write(String.format(Locale.US, "    \"solutionType\": \"%s\",\n", esc(c.solutionType())));
                writeParamJson(w, "    ", "orbitalPeriodDays", c.orbitalPeriodDays(), true);
                writeParamJson(w, "    ", "radiusEarth", c.radiusEarth(), true);
                writeParamJson(w, "    ", "radiusJupiter", c.radiusJupiter(), true);
                writeParamJson(w, "    ", "semiMajorAxisAu", c.semiMajorAxisAu(), true);
                writeParamJson(w, "    ", "equilibriumTempKelvin", c.equilibriumTempKelvin(), false);
                w.write("  },\n");
            }

            w.write("  \"warningFlags\": [\n");
            for (int i = 0; i < res.warningFlags().size(); i++) {
                w.write("    \"" + esc(res.warningFlags().get(i)) + "\"" + (i < res.warningFlags().size() - 1 ? ",\n" : "\n"));
            }
            w.write("  ],\n");

            w.write("  \"modelLimitations\": [\n");
            for (int i = 0; i < res.modelLimitations().size(); i++) {
                w.write("    \"" + esc(res.modelLimitations().get(i)) + "\"" + (i < res.modelLimitations().size() - 1 ? ",\n" : "\n"));
            }
            w.write("  ]\n");
            w.write("}\n");
        }
    }

    /**
     * Exports a flat key-value CSV table of all OBSERVED, FITTED, DERIVED, ASSUMED, and CATALOG parameters.
     */
    public static void exportCsv(PlanetaryCharacterizationResult res, Path outputPath) throws IOException {
        Objects.requireNonNull(res, "res must not be null");
        Objects.requireNonNull(outputPath, "outputPath must not be null");

        SecurePathValidator.validateFileName(outputPath.getFileName().toString(), Set.of("csv", "txt"));
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }

        StellarParameters star = res.stellarParameters();
        try (BufferedWriter w = Files.newBufferedWriter(outputPath)) {
            w.write("# ASTRA Phase 4A Planetary Characterization Export\n");
            w.write("# Target ID: " + res.targetId() + " | Host: " + star.matchedHostname() + " (" + star.sourceType().getDisplayName() + ")\n");
            w.write("category,parameter_name,value,upper_uncertainty,lower_uncertainty,unit,provenance\n");

            writeCsvRow(w, "STELLAR_CATALOG", "stellar_radius", star.radiusSolar());
            writeCsvRow(w, "STELLAR_CATALOG", "stellar_mass", star.massSolar());
            writeCsvRow(w, "STELLAR_CATALOG", "stellar_teff", star.effectiveTempKelvin());
            writeCsvRow(w, "STELLAR_CATALOG", "stellar_logg", star.surfaceGravityLogG());
            writeCsvRow(w, "STELLAR_CATALOG", "stellar_feh", star.metallicityFeH());

            writeCsvRow(w, "FITTED", "orbital_period", res.orbitalPeriodDays());
            writeCsvRow(w, "FITTED", "transit_epoch_t0", res.transitEpochBjd());
            writeCsvRow(w, "FITTED", "transit_duration", res.transitDurationHours());
            writeCsvRow(w, "OBSERVED", "transit_depth", res.observedTransitDepth());

            w.write(String.format(Locale.US, "ASSUMED,bond_albedo,%.8f,0.0,0.0,\"dimensionless\",\"Assumed Model Parameter\"\n", res.assumptions().bondAlbedo()));
            w.write(String.format(Locale.US, "ASSUMED,heat_redistribution_factor,%.8f,0.0,0.0,\"dimensionless\",\"%s\"\n",
                    res.assumptions().heatRedistributionFactor(), esc(res.assumptions().heatRedistributionRegime())));

            writeCsvRow(w, "DERIVED", "radius_ratio_rp_rs_mc", res.radiusRatioMonteCarlo());
            writeCsvRow(w, "DERIVED", "planet_radius_earth", res.planetRadiusEarthAnalytical());
            writeCsvRow(w, "DERIVED", "planet_radius_earth_mc", res.planetRadiusEarthMonteCarlo());
            writeCsvRow(w, "DERIVED", "planet_radius_jupiter_mc", res.planetRadiusJupiterMonteCarlo());
            writeCsvRow(w, "DERIVED", "planet_radius_km_mc", res.planetRadiusKmMonteCarlo());
            writeCsvRow(w, "DERIVED", "semi_major_axis_au_mc", res.semiMajorAxisAuMonteCarlo());
            writeCsvRow(w, "DERIVED", "semi_major_axis_km_mc", res.semiMajorAxisKmMonteCarlo());
            writeCsvRow(w, "DERIVED", "scaled_semi_major_axis_ar_mc", res.scaledSemiMajorAxisArMonteCarlo());
            writeCsvRow(w, "DERIVED", "equilibrium_temp_k_mc", res.equilibriumTempKelvinMonteCarlo());

            if (res.catalogReference() != null) {
                CatalogPlanetReference c = res.catalogReference();
                writeCsvRow(w, "CATALOG", "catalog_period", c.orbitalPeriodDays());
                writeCsvRow(w, "CATALOG", "catalog_planet_radius_earth", c.radiusEarth());
                writeCsvRow(w, "CATALOG", "catalog_semi_major_axis_au", c.semiMajorAxisAu());
                writeCsvRow(w, "CATALOG", "catalog_equilibrium_temp_k", c.equilibriumTempKelvin());
            }
        }
    }

    private static void writeParamJson(BufferedWriter w, String indent, String name, MeasuredParameter p, boolean comma) throws IOException {
        w.write(indent + "\"" + name + "\": { ");
        w.write("\"available\": " + p.isAvailable() + ", ");
        w.write("\"value\": " + (Double.isFinite(p.value()) ? String.format(Locale.US, "%.8f", p.value()) : "null") + ", ");
        w.write("\"upperUncertainty\": " + (Double.isFinite(p.upperUncertainty()) ? String.format(Locale.US, "%.8f", p.upperUncertainty()) : "null") + ", ");
        w.write("\"lowerUncertainty\": " + (Double.isFinite(p.lowerUncertainty()) ? String.format(Locale.US, "%.8f", p.lowerUncertainty()) : "null") + ", ");
        w.write("\"unit\": \"" + esc(p.unit()) + "\", ");
        w.write("\"provenance\": \"" + esc(p.provenanceReference()) + "\" }");
        w.write(comma ? ",\n" : "\n");
    }

    private static void writeCsvRow(BufferedWriter w, String cat, String name, MeasuredParameter p) throws IOException {
        w.write(String.format(Locale.US, "%s,%s,%s,%s,%s,\"%s\",\"%s\"\n",
                cat, name,
                Double.isFinite(p.value()) ? String.format(Locale.US, "%.8f", p.value()) : "NA",
                Double.isFinite(p.upperUncertainty()) ? String.format(Locale.US, "%.8f", p.upperUncertainty()) : "NA",
                Double.isFinite(p.lowerUncertainty()) ? String.format(Locale.US, "%.8f", p.lowerUncertainty()) : "NA",
                esc(p.unit()), esc(p.provenanceReference())));
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
