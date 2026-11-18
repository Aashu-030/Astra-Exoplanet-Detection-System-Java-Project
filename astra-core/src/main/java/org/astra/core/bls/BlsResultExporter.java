package org.astra.core.bls;

import org.astra.core.security.SecurePathValidator;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Exports Box Least Squares (BLS) periodogram spectra and ranked candidate reports to CSV and JSON.
 */
public final class BlsResultExporter {

    private BlsResultExporter() {
    }

    /**
     * Exports the full BLS periodogram spectrum (period, frequency, SR power, SDE, best duration, best depth) to CSV.
     */
    public static void exportPeriodogramCsv(BlsPeriodogram periodogram, Path outputPath) throws IOException {
        Objects.requireNonNull(periodogram, "periodogram must not be null");
        Objects.requireNonNull(outputPath, "outputPath must not be null");

        SecurePathValidator.validateFileName(outputPath.getFileName().toString(), Set.of("csv", "txt"));
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }

        double[] periods = periodogram.getTrialPeriodsDays();
        double[] sr = periodogram.getSrPowerSpectrum();
        double[] sde = periodogram.getSdeSpectrum();
        double[] dur = periodogram.getBestDurationsHours();
        double[] depth = periodogram.getBestDepths();
        BlsConfig cfg = periodogram.getConfig();

        try (BufferedWriter writer = Files.newBufferedWriter(outputPath)) {
            writer.write("# ASTRA Box Least Squares (BLS) Periodogram Export\n");
            writer.write(String.format(Locale.US, "# Target ID: %s | Baseline: %.6f days | Evaluated Periods: %d | Execution Time: %d ms\n",
                    periodogram.getTargetId(), periodogram.getObservationBaselineDays(),
                    periodogram.getEvaluatedPeriodsCount(), periodogram.getExecutionTimeMs()));
            writer.write(String.format(Locale.US, "# Config: periodRange=[%.4f, %.4f] d, durationRange=[%.2f, %.2f] h, phaseBins=%d, minObservedTransits=%d\n",
                    cfg.minPeriodDays(), cfg.maxPeriodDays(), cfg.minDurationHours(), cfg.maxDurationHours(),
                    cfg.phaseBins(), cfg.minObservedTransits()));
            writer.write("period_days,frequency_cpd,sr_power,sde,best_duration_hours,best_depth_ppm\n");

            for (int i = 0; i < periods.length; i++) {
                writer.write(String.format(Locale.US, "%.8f,%.8f,%.8f,%.4f,%.4f,%.2f\n",
                        periods[i], 1.0 / periods[i], sr[i], sde[i], dur[i], depth[i] * 1_000_000.0));
            }
        }
    }

    /**
     * Exports ranked BLS candidates and full search metadata to structured JSON.
     */
    public static void exportCandidatesJson(BlsPeriodogram periodogram, Path outputPath) throws IOException {
        Objects.requireNonNull(periodogram, "periodogram must not be null");
        Objects.requireNonNull(outputPath, "outputPath must not be null");

        SecurePathValidator.validateFileName(outputPath.getFileName().toString(), Set.of("json", "txt"));
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }

        BlsConfig cfg = periodogram.getConfig();
        List<BlsCandidate> candidates = periodogram.getCandidates();

        try (BufferedWriter w = Files.newBufferedWriter(outputPath)) {
            w.write("{\n");
            w.write(String.format(Locale.US, "  \"targetId\": \"%s\",\n", escapeJson(periodogram.getTargetId())));
            w.write(String.format(Locale.US, "  \"observationBaselineDays\": %.6f,\n", periodogram.getObservationBaselineDays()));
            w.write(String.format(Locale.US, "  \"evaluatedPeriodsCount\": %d,\n", periodogram.getEvaluatedPeriodsCount()));
            w.write(String.format(Locale.US, "  \"executionTimeMs\": %d,\n", periodogram.getExecutionTimeMs()));
            w.write("  \"config\": {\n");
            w.write(String.format(Locale.US, "    \"minPeriodDays\": %.6f,\n", cfg.minPeriodDays()));
            w.write(String.format(Locale.US, "    \"maxPeriodDays\": %.6f,\n", cfg.maxPeriodDays()));
            w.write(String.format(Locale.US, "    \"minDurationHours\": %.4f,\n", cfg.minDurationHours()));
            w.write(String.format(Locale.US, "    \"maxDurationHours\": %.4f,\n", cfg.maxDurationHours()));
            w.write(String.format(Locale.US, "    \"phaseBins\": %d,\n", cfg.phaseBins()));
            w.write(String.format(Locale.US, "    \"minObservedTransits\": %d,\n", cfg.minObservedTransits()));
            w.write(String.format(Locale.US, "    \"minInTransitPoints\": %d\n", cfg.minInTransitPoints()));
            w.write("  },\n");
            w.write("  \"candidates\": [\n");
            for (int i = 0; i < candidates.size(); i++) {
                BlsCandidate c = candidates.get(i);
                w.write("    {\n");
                w.write(String.format(Locale.US, "      \"rank\": %d,\n", c.rank()));
                w.write(String.format(Locale.US, "      \"periodDays\": %.8f,\n", c.periodDays()));
                w.write(String.format(Locale.US, "      \"transitEpochBjd\": %.8f,\n", c.transitEpochBjd()));
                w.write(String.format(Locale.US, "      \"durationHours\": %.4f,\n", c.durationHours()));
                w.write(String.format(Locale.US, "      \"durationFractionQ\": %.6f,\n", c.durationFractionQ()));
                w.write(String.format(Locale.US, "      \"transitDepthPpm\": %.2f,\n", c.transitDepthPpm()));
                w.write(String.format(Locale.US, "      \"transitDepthUncertaintyPpm\": %.2f,\n", c.transitDepthUncertaintyPpm()));
                w.write(String.format(Locale.US, "      \"depthSnr\": %.3f,\n", c.depthSnr()));
                w.write(String.format(Locale.US, "      \"blsPowerSr\": %.8f,\n", c.blsPowerSr()));
                w.write(String.format(Locale.US, "      \"sde\": %.4f,\n", c.sde()));
                w.write(String.format(Locale.US, "      \"observedTransitCount\": %d,\n", c.observedTransitCount()));
                w.write(String.format(Locale.US, "      \"inTransitPointCount\": %d,\n", c.inTransitPointCount()));
                w.write(String.format(Locale.US, "      \"chiSquaredReduction\": %.4f,\n", c.chiSquaredReduction()));
                w.write(String.format(Locale.US, "      \"harmonicRelation\": \"%s\",\n", escapeJson(c.harmonicRelation())));
                w.write("      \"warningFlags\": [");
                for (int k = 0; k < c.warningFlags().size(); k++) {
                    w.write("\"" + escapeJson(c.warningFlags().get(k)) + "\"");
                    if (k < c.warningFlags().size() - 1) w.write(", ");
                }
                w.write("]\n");
                w.write(i < candidates.size() - 1 ? "    },\n" : "    }\n");
            }
            w.write("  ]\n");
            w.write("}\n");
        }
    }

    private static String escapeJson(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
