package org.astra.core.preprocessing;

import org.astra.core.model.LightCurve;
import org.astra.core.security.SecurePathValidator;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Exports processed numerical light-curve data and provenance metadata to CSV.
 */
public final class PreprocessedLightCurveExporter {

    private PreprocessedLightCurveExporter() {
    }

    /**
     * Writes the full aligned preprocessing table (including raw, normalized, trend, detrended, and outlier status)
     * alongside a header comment block recording the exact configuration and statistics.
     */
    public static void exportFullTableCsv(PreprocessedLightCurve result, Path outputPath) throws IOException {
        Objects.requireNonNull(result, "result must not be null");
        Objects.requireNonNull(outputPath, "outputPath must not be null");

        SecurePathValidator.validateFileName(outputPath.getFileName().toString(), Set.of("csv", "txt"));
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }

        LightCurve raw = result.getRawLightCurve();
        double[] time = result.getFullTimestamps();
        double[] rawFlux = raw.getFlux();
        double[] rawErr = raw.getFluxError();
        double[] normFlux = result.getFullNormalizedFlux();
        double[] trend = result.getFullTrendBaseline();
        boolean[] mask = result.getOutlierMask();

        PreprocessingConfig cfg = result.getConfig();
        PreprocessingStatistics stats = result.getStatistics();

        try (BufferedWriter writer = Files.newBufferedWriter(outputPath)) {
            writer.write("# ASTRA Preprocessed Light Curve Export\n");
            writer.write(String.format(Locale.US, "# Target ID: %s\n", raw.getTargetId()));
            writer.write(String.format(Locale.US, "# Config: upperSigma=%.2f, lowerSigma=%.2f, protectConsecutiveDips=%b, gapThresholdDays=%.4f, detrendWindowDays=%.4f, detrendEnabled=%b\n",
                    cfg.upperSigmaClip(), cfg.lowerSigmaClip(), cfg.protectConsecutiveDips(),
                    cfg.gapThresholdDays(), cfg.detrendWindowDays(), cfg.detrendEnabled()));
            writer.write(String.format(Locale.US, "# Epochs: total=%d, valid=%d, rejectedOutliers=%d, segments=%d\n",
                    stats.inputEpochCount(), stats.validEpochCount(), stats.rejectedOutlierCount(), stats.segmentCount()));
            writer.write(String.format(Locale.US, "# Statistics: rawMedian=%.4f, detrendedMedian=%.6f, detrendedRobustSigma=%.6f, pointToPointScatterPpm=%.2f\n",
                    stats.rawMedianFlux(), stats.detrendedMedianFlux(), stats.detrendedRobustSigma(), stats.pointToPointSigmaPpm()));
            writer.write("time,raw_flux,raw_flux_err,normalized_flux,trend_baseline,detrended_flux,outlier_rejected\n");

            for (int i = 0; i < time.length; i++) {
                double b = (trend[i] > 1e-9) ? trend[i] : 1.0;
                double det = normFlux[i] / b;
                writer.write(String.format(Locale.US, "%.8f,%.6f,%.6f,%.8f,%.8f,%.8f,%b\n",
                        time[i], rawFlux[i], rawErr[i], normFlux[i], trend[i], det, mask[i]));
            }
        }
    }
}
