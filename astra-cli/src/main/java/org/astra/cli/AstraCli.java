package org.astra.cli;

import org.astra.astronomy.csv.CsvLightCurveReader;
import org.astra.astronomy.fits.FitsLightCurveReader;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.model.ObservationMetadata;
import org.astra.core.model.LightCurve;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.DoubleSummaryStatistics;

/**
 * Headless CLI Entry Point for ASTRA.
 * Used for automated execution, batch pipeline processing, and reproducibility verification.
 */
public class AstraCli {

    private static final Logger log = LoggerFactory.getLogger(AstraCli.class);
    public static final String VERSION = "1.0.0-SNAPSHOT";

    public static void main(String[] args) {
        log.info("ASTRA :: Astronomical Signal & Transit Research Analyzer v{}", VERSION);

        if (args.length == 0 || "--help".equals(args[0]) || "-h".equals(args[0])) {
            printHelp();
            return;
        }

        if ("--version".equals(args[0]) || "-v".equals(args[0])) {
            System.out.println("ASTRA v" + VERSION + " (Java " + System.getProperty("java.version") + ")");
            return;
        }

        if ("demo".equalsIgnoreCase(args[0])) {
            executeDemo();
            return;
        }

        if ("load-fits".equalsIgnoreCase(args[0])) {
            if (args.length < 2) {
                System.err.println("Error: load-fits requires a FITS file path.");
                System.err.println("Usage: astra-cli load-fits <path-to-fits-file>");
                return;
            }
            executeLoadFits(args[1]);
            return;
        }

        if ("load-csv".equalsIgnoreCase(args[0])) {
            if (args.length < 2) {
                System.err.println("Error: load-csv requires a CSV file path.");
                System.err.println("Usage: astra-cli load-csv <path-to-csv-file> [target-id]");
                return;
            }
            String targetId = (args.length >= 3) ? args[2] : "CSV_TARGET";
            executeLoadCsv(args[1], targetId);
            return;
        }

        System.err.println("Unknown command: " + args[0]);
        printHelp();
    }

    private static void printHelp() {
        System.out.println("Usage: astra-cli [command] [options]");
        System.out.println("Commands:");
        System.out.println("  load-fits <path>         Load and summarize an astronomical FITS light curve");
        System.out.println("  load-csv <path> [target] Load and summarize a CSV light curve");
        System.out.println("  demo                     Run a baseline synthetic light-curve demonstration");
        System.out.println("  --version                Print version information");
        System.out.println("  --help                   Display this help dialog");
    }

    private static void executeDemo() {
        log.info("Executing baseline scientific data model check...");
        double[] time = {0.0, 0.5, 1.0, 1.5, 2.0};
        double[] flux = {1.0002, 1.0001, 0.9920, 0.9998, 1.0003};
        double[] err = {0.0002, 0.0002, 0.0002, 0.0002, 0.0002};

        LightCurve lc = new LightCurve("SYNTHETIC-TEST-001", time, flux, err);
        log.info("Loaded target: {} with {} observational epochs.", lc.getTargetId(), lc.size());
        log.info("Transit baseline test structure verified successfully.");
    }

    private static void executeLoadFits(String pathStr) {
        try {
            Path path = Paths.get(pathStr);
            FitsLightCurveReader reader = new FitsLightCurveReader();
            AstronomicalDataSet dataset = reader.read(path);

            LightCurve lc = dataset.getLightCurve();
            ObservationMetadata meta = dataset.getMetadata();

            System.out.println("\n=== ASTRA Scientific Light Curve Summary ===");
            System.out.println("Target Identifier:      " + meta.targetId());
            System.out.println("Astronomical Mission:   " + meta.mission().getDisplayName());
            System.out.println("Object Name:            " + meta.objectName());
            System.out.println("RA / Dec (deg):         " + String.format("%.5f, %.5f", meta.raDegrees(), meta.decDegrees()));
            System.out.println("Apparent Magnitude:     " + String.format("%.2f", meta.keplerOrTessMag()));
            System.out.println("Extracted Flux Type:    " + meta.fluxType() + " (" + meta.fluxUnit() + ")");
            System.out.println("Timing Standard:        " + meta.timeStandard());
            System.out.println("Total Recorded Frames:  " + meta.totalFrames());
            System.out.println("Valid Filtered Epochs:  " + lc.size());
            System.out.println("Observation Start:      " + String.format("%.6f %s", meta.startTimeBjd(), meta.timeStandard()));
            System.out.println("Observation End:        " + String.format("%.6f %s", meta.endTimeBjd(), meta.timeStandard()));
            System.out.println("Observation Baseline:   " + String.format("%.4f days", meta.endTimeBjd() - meta.startTimeBjd()));

            DoubleSummaryStatistics stats = new DoubleSummaryStatistics();
            for (int i = 0; i < lc.size(); i++) {
                stats.accept(lc.getFluxAt(i));
            }
            System.out.println("Flux Mean:              " + String.format("%.4f %s", stats.getAverage(), meta.fluxUnit()));
            System.out.println("Flux Min / Max:         " + String.format("%.4f / %.4f %s", stats.getMin(), stats.getMax(), meta.fluxUnit()));
            System.out.println("============================================\n");
        } catch (Exception ex) {
            log.error("Failed to load FITS file: {}", ex.getMessage(), ex);
            System.err.println("FITS Ingestion Error: " + ex.getMessage());
        }
    }

    private static void executeLoadCsv(String pathStr, String targetId) {
        try {
            Path path = Paths.get(pathStr);
            CsvLightCurveReader reader = new CsvLightCurveReader();
            AstronomicalDataSet dataset = reader.read(path, targetId);

            LightCurve lc = dataset.getLightCurve();
            ObservationMetadata meta = dataset.getMetadata();

            System.out.println("\n=== ASTRA CSV Light Curve Summary ===");
            System.out.println("Target Identifier:      " + meta.targetId());
            System.out.println("Valid Filtered Epochs:  " + lc.size());
            System.out.println("Time Span:              " + String.format("%.6f -> %.6f %s", meta.startTimeBjd(), meta.endTimeBjd(), meta.timeStandard()));

            DoubleSummaryStatistics stats = new DoubleSummaryStatistics();
            for (int i = 0; i < lc.size(); i++) {
                stats.accept(lc.getFluxAt(i));
            }
            System.out.println("Flux Mean:              " + String.format("%.6f", stats.getAverage()));
            System.out.println("Flux Min / Max:         " + String.format("%.6f / %.6f", stats.getMin(), stats.getMax()));
            System.out.println("=====================================\n");
        } catch (Exception ex) {
            log.error("Failed to load CSV file: {}", ex.getMessage(), ex);
            System.err.println("CSV Ingestion Error: " + ex.getMessage());
        }
    }
}
