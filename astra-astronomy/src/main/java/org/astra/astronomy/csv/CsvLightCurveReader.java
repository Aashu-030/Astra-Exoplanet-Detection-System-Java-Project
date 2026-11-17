package org.astra.astronomy.csv;

import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.model.Mission;
import org.astra.astronomy.model.ObservationMetadata;
import org.astra.core.model.LightCurve;
import org.astra.core.security.NumericalBoundsValidator;
import org.astra.core.security.SecurePathValidator;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Hardened CSV Light-Curve Ingestion Engine.
 * Supports standard astronomical time-series CSVs with headers (time, flux, error/flux_err).
 */
public class CsvLightCurveReader {

    private static final long MAX_SAFE_CSV_BYTES = 50_000_000L; // 50 MB max
    private static final int MAX_CSV_LINES = 1_000_000;

    /**
     * Reads a comma-delimited CSV containing astronomical light curve measurements.
     * Expects header containing 'time', 'flux', and optionally 'error' or 'flux_err'.
     *
     * @param csvPath  path to the CSV file
     * @param targetId user-provided target identifier
     * @return AstronomicalDataSet
     * @throws IOException if parsing or file read fails
     */
    public AstronomicalDataSet read(Path csvPath, String targetId) throws IOException {
        Objects.requireNonNull(csvPath, "csvPath must not be null");
        Objects.requireNonNull(targetId, "targetId must not be null");

        SecurePathValidator.validateFileName(csvPath.getFileName().toString(), Set.of("csv", "txt"));
        SecurePathValidator.validateInputFile(csvPath, MAX_SAFE_CSV_BYTES);

        List<Double> times = new ArrayList<>();
        List<Double> fluxes = new ArrayList<>();
        List<Double> errors = new ArrayList<>();

        int timeIdx = -1;
        int fluxIdx = -1;
        int errIdx = -1;

        try (BufferedReader reader = Files.newBufferedReader(csvPath)) {
            String headerLine = reader.readLine();
            if (headerLine == null || headerLine.isBlank()) {
                throw new IOException("CSV file is empty or missing header");
            }

            String[] headers = headerLine.split(",");
            for (int i = 0; i < headers.length; i++) {
                String h = headers[i].trim().toLowerCase().replaceAll("[\"']", "");
                if (h.equals("time") || h.equals("bjd") || h.equals("bkjd") || h.equals("btjd")) {
                    timeIdx = i;
                } else if (h.equals("flux") || h.equals("pdcsap_flux") || h.equals("sap_flux") || h.equals("rel_flux")) {
                    fluxIdx = i;
                } else if (h.equals("error") || h.equals("flux_err") || h.equals("flux_error") || h.equals("pdcsap_flux_err")) {
                    errIdx = i;
                }
            }

            if (timeIdx == -1 || fluxIdx == -1) {
                throw new IOException("CSV header must contain at least 'time' and 'flux' columns. Found: " + headerLine);
            }

            String line;
            int lineCount = 1;
            while ((line = reader.readLine()) != null) {
                lineCount++;
                if (lineCount > MAX_CSV_LINES) {
                    throw new SecurityException("CSV line count exceeds safe maximum of " + MAX_CSV_LINES);
                }

                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }

                String[] parts = line.split(",");
                if (parts.length <= Math.max(timeIdx, fluxIdx)) {
                    continue; // Skip malformed rows
                }

                try {
                    double t = Double.parseDouble(parts[timeIdx].trim());
                    double f = Double.parseDouble(parts[fluxIdx].trim());
                    double e = (errIdx >= 0 && parts.length > errIdx) ?
                            Double.parseDouble(parts[errIdx].trim()) : 0.001;

                    if (Double.isNaN(t) || Double.isInfinite(t) ||
                        Double.isNaN(f) || Double.isInfinite(f) ||
                        Double.isNaN(e) || Double.isInfinite(e)) {
                        continue;
                    }

                    times.add(t);
                    fluxes.add(f);
                    errors.add(e > 0.0 ? e : 0.0001);
                } catch (NumberFormatException ignored) {
                    // Skip invalid numerical formats
                }
            }
        }

        if (times.isEmpty()) {
            throw new IOException("Zero valid rows extracted from CSV: " + csvPath.getFileName());
        }

        double[] timeArr = times.stream().mapToDouble(Double::doubleValue).toArray();
        double[] fluxArr = fluxes.stream().mapToDouble(Double::doubleValue).toArray();
        double[] errorArr = errors.stream().mapToDouble(Double::doubleValue).toArray();

        LightCurve lightCurve = new LightCurve(targetId, timeArr, fluxArr, errorArr);
        NumericalBoundsValidator.validateLightCurve(lightCurve);

        ObservationMetadata metadata = new ObservationMetadata(
                targetId,
                Mission.GENERIC,
                targetId,
                0.0, 0.0, 0.0,
                "NORMALIZED",
                "relative",
                "BJD",
                timeArr[0],
                timeArr[timeArr.length - 1],
                timeArr.length,
                timeArr.length
        );

        return new AstronomicalDataSet(lightCurve, metadata, csvPath.toAbsolutePath().toString());
    }
}
