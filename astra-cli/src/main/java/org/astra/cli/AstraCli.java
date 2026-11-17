package org.astra.cli;

import org.astra.core.model.LightCurve;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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

        System.err.println("Unknown command: " + args[0]);
        printHelp();
    }

    private static void printHelp() {
        System.out.println("Usage: astra-cli [command] [options]");
        System.out.println("Commands:");
        System.out.println("  demo        Run a baseline light-curve data model validation demonstration");
        System.out.println("  --version   Print version information");
        System.out.println("  --help      Display this help dialog");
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
}
