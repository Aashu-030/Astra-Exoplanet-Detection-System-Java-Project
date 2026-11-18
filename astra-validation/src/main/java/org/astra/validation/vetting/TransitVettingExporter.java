package org.astra.validation.vetting;

import org.astra.core.characterization.MeasuredParameter;
import org.astra.core.characterization.PlanetaryCharacterizationResult;
import org.astra.core.security.SecurePathValidator;
import org.astra.core.transit.TransitFitResult;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Exports Phase 4B Physical Transit Fit, Planetary Characterization Comparison, and False-Positive Vetting
 * reports to structured JSON and CSV files.
 */
public final class TransitVettingExporter {

    private TransitVettingExporter() {
    }

    public static void exportJson(
            TransitFitResult fit,
            PlanetaryCharacterizationResult boxCharacterization,
            PlanetaryCharacterizationResult physicalCharacterization,
            TransitVettingReport vetting,
            Path outputPath
    ) throws IOException {
        Objects.requireNonNull(fit, "fit must not be null");
        Objects.requireNonNull(vetting, "vetting must not be null");
        Objects.requireNonNull(outputPath, "outputPath must not be null");

        SecurePathValidator.validateFileName(outputPath.getFileName().toString(), Set.of("json", "txt"));
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }

        try (BufferedWriter w = Files.newBufferedWriter(outputPath)) {
            w.write("{\n");
            w.write("  \"algorithmVersion\": \"ASTRA-Phase-4B-LimbDarkened-Vetting-1.0\",\n");
            w.write(String.format(Locale.US, "  \"targetId\": \"%s\",\n", esc(fit.targetId())));

            w.write("  \"PHYSICAL_TRANSIT_FIT\": {\n");
            w.write(String.format(Locale.US, "    \"converged\": %b,\n", fit.converged()));
            w.write(String.format(Locale.US, "    \"objectiveEvaluations\": %d,\n", fit.totalObjectiveEvaluations()));
            w.write(String.format(Locale.US, "    \"executionTimeMs\": %d,\n", fit.executionTimeMs()));
            w.write(String.format(Locale.US, "    \"exposureDurationSeconds\": %.4f,\n", fit.exposureConfig().exposureDurationSeconds()));
            w.write(String.format(Locale.US, "    \"supersampleNodes\": %d,\n", fit.exposureConfig().supersampleNodes()));
            writeParamJson(w, "    ", "fittedPeriodDays", fit.fittedPeriodDays(), true);
            writeParamJson(w, "    ", "fittedEpochBjd", fit.fittedEpochBjd(), true);
            writeParamJson(w, "    ", "fittedRadiusRatioRpOverRs", fit.fittedRadiusRatioRpOverRs(), true);
            writeParamJson(w, "    ", "fittedScaledSemiMajorAxisAr", fit.fittedScaledSemiMajorAxisAr(), true);
            writeParamJson(w, "    ", "fittedImpactParameterB", fit.fittedImpactParameterB(), true);
            writeParamJson(w, "    ", "derivedOrbitalInclinationDeg", fit.derivedOrbitalInclinationDeg(), true);
            writeParamJson(w, "    ", "derivedTotalDurationT14Hours", fit.derivedTotalDurationT14Hours(), true);
            writeParamJson(w, "    ", "derivedFullDurationT23Hours", fit.derivedFullDurationT23Hours(), true);
            writeParamJson(w, "    ", "derivedModelPeakDepthPpm", fit.derivedModelPeakDepthPpm(), true);
            writeParamJson(w, "    ", "limbDarkeningU1", fit.limbDarkeningU1(), true);
            writeParamJson(w, "    ", "limbDarkeningU2", fit.limbDarkeningU2(), true);
            w.write(String.format(Locale.US, "    \"correlationRpRsWithImpactB\": %.4f,\n", fit.correlationRpRsWithImpactB()));
            w.write(String.format(Locale.US, "    \"correlationArWithImpactB\": %.4f,\n", fit.correlationArWithImpactB()));
            w.write(String.format(Locale.US, "    \"reducedChiSquared\": %.4f,\n", fit.reducedChiSquaredPhysicalModel()));
            w.write(String.format(Locale.US, "    \"deltaBicVsFlat\": %.2f,\n", fit.deltaBicVsFlat()));
            w.write(String.format(Locale.US, "    \"deltaBicVsBlsBox\": %.2f,\n", fit.deltaBicVsBlsBox()));
            w.write(String.format(Locale.US, "    \"residualRmsPpm\": %.2f,\n", fit.residualRmsPpm()));
            w.write(String.format(Locale.US, "    \"residualLag1Autocorrelation\": %.4f\n", fit.residualLag1Autocorrelation()));
            w.write("  },\n");

            if (boxCharacterization != null && physicalCharacterization != null) {
                w.write("  \"RADIUS_CHARACTERIZATION_COMPARISON\": {\n");
                writeParamJson(w, "    ", "blsBoxPlanetRadiusEarth", boxCharacterization.planetRadiusEarthAnalytical(), true);
                writeParamJson(w, "    ", "physicalModelPlanetRadiusEarth", physicalCharacterization.planetRadiusEarthAnalytical(), true);
                writeParamJson(w, "    ", "physicalModelPlanetRadiusJupiter", physicalCharacterization.planetRadiusJupiterMonteCarlo(),
                        physicalCharacterization.catalogPlanetReference() != null);
                if (physicalCharacterization.catalogPlanetReference() != null) {
                    writeParamJson(w, "    ", "publishedCatalogPlanetRadiusEarth",
                            physicalCharacterization.catalogPlanetReference().planetRadiusEarth(), false);
                }
                w.write("  },\n");
            }

            w.write("  \"FALSE_POSITIVE_VETTING\": {\n");
            w.write(String.format(Locale.US, "    \"assessmentCategory\": \"%s\",\n", vetting.assessmentCategory().name()));
            w.write(String.format(Locale.US, "    \"assessmentDisplayName\": \"%s\",\n", esc(vetting.assessmentCategory().getDisplayName())));
            w.write(String.format(Locale.US, "    \"assessmentSummary\": \"%s\",\n", esc(vetting.assessmentSummary())));
            w.write(String.format(Locale.US, "    \"oddTransitCount\": %d,\n", vetting.oddTransitCount()));
            w.write(String.format(Locale.US, "    \"evenTransitCount\": %d,\n", vetting.evenTransitCount()));
            writeParamJson(w, "    ", "oddTransitDepthPpm", vetting.oddTransitDepthPpm(), true);
            writeParamJson(w, "    ", "evenTransitDepthPpm", vetting.evenTransitDepthPpm(), true);
            w.write(String.format(Locale.US, "    \"oddEvenSignificanceSigma\": %.3f,\n", vetting.oddEvenSignificanceSigma()));
            w.write(String.format(Locale.US, "    \"oddEvenConsistent\": %b,\n", vetting.oddEvenConsistent()));
            writeParamJson(w, "    ", "phase05SecondaryDepthPpm", vetting.phase05SecondaryDepthPpm(), true);
            w.write(String.format(Locale.US, "    \"phase05SecondarySnr\": %.3f,\n", vetting.phase05SecondarySnr()));
            w.write(String.format(Locale.US, "    \"maxSecondaryPhase\": %.3f,\n", vetting.maxSecondaryPhase()));
            writeParamJson(w, "    ", "maxSecondaryDepthPpm", vetting.maxSecondaryDepthPpm(), true);
            w.write(String.format(Locale.US, "    \"maxSecondarySnr\": %.3f,\n", vetting.maxSecondarySnr()));
            w.write(String.format(Locale.US, "    \"significantSecondaryEclipseDetected\": %b,\n", vetting.significantSecondaryEclipseDetected()));
            w.write(String.format(Locale.US, "    \"durationRatioT23OverT14\": %.4f,\n", vetting.durationRatioT23OverT14()));
            w.write(String.format(Locale.US, "    \"morphologyClassification\": \"%s\",\n", esc(vetting.morphologyClassification())));
            w.write(String.format(Locale.US, "    \"centroidVettingStatus\": \"%s\",\n", esc(vetting.centroidVettingStatus())));
            w.write(String.format(Locale.US, "    \"externalCatalogStatus\": \"%s\",\n", esc(vetting.externalCatalogStatus())));

            w.write("    \"supportingEvidence\": [\n");
            for (int i = 0; i < vetting.supportingEvidence().size(); i++) {
                w.write("      \"" + esc(vetting.supportingEvidence().get(i)) + "\""
                        + (i < vetting.supportingEvidence().size() - 1 ? ",\n" : "\n"));
            }
            w.write("    ],\n");

            w.write("    \"warningFlags\": [\n");
            for (int i = 0; i < vetting.warningFlags().size(); i++) {
                w.write("      \"" + esc(vetting.warningFlags().get(i)) + "\""
                        + (i < vetting.warningFlags().size() - 1 ? ",\n" : "\n"));
            }
            w.write("    ]\n");
            w.write("  }\n");
            w.write("}\n");
        }
    }

    public static void exportPhaseWindowCsv(TransitFitResult fit, Path outputPath) throws IOException {
        Objects.requireNonNull(fit, "fit must not be null");
        Objects.requireNonNull(outputPath, "outputPath must not be null");

        SecurePathValidator.validateFileName(outputPath.getFileName().toString(), Set.of("csv", "txt"));
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }

        double[] t = fit.windowTimestampsBjd();
        double[] ph = fit.windowPhaseHours();
        double[] obs = fit.windowObservedFlux();
        double[] phys = fit.windowPhysicalModelFlux();
        double[] box = fit.windowBlsBoxModelFlux();
        double[] res = fit.windowResidualsPpm();

        try (BufferedWriter w = Files.newBufferedWriter(outputPath)) {
            w.write("# ASTRA Phase 4B Phase-Folded Physical Transit Model & Residuals Table\n");
            w.write("time_bjd,phase_hours,observed_relative_flux,physical_model_flux,bls_box_model_flux,residual_ppm\n");
            for (int i = 0; i < t.length; i++) {
                w.write(String.format(Locale.US, "%.8f,%.6f,%.8f,%.8f,%.8f,%.3f\n",
                        t[i], ph[i], obs[i], phys[i], box[i], res[i]));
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

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
