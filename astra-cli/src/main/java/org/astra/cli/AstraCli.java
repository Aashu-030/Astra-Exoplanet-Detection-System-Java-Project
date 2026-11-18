package org.astra.cli;

import org.astra.astronomy.catalog.NasaExoplanetTapClient;
import org.astra.astronomy.csv.CsvLightCurveReader;
import org.astra.astronomy.fits.FitsLightCurveReader;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.model.ObservationMetadata;
import org.astra.core.bls.*;
import org.astra.core.characterization.*;
import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.*;
import org.astra.core.transit.*;
import org.astra.validation.vetting.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.DoubleSummaryStatistics;
import java.util.List;
import java.util.Locale;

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

        if ("preprocess-fits".equalsIgnoreCase(args[0])) {
            if (args.length < 2) {
                System.err.println("Error: preprocess-fits requires a FITS file path.");
                System.err.println("Usage: astra-cli preprocess-fits <path-to-fits-file> [export-csv-path]");
                return;
            }
            String exportPath = (args.length >= 3) ? args[2] : null;
            executePreprocessFits(args[1], exportPath);
            return;
        }

        if ("detect-transits".equalsIgnoreCase(args[0])) {
            if (args.length < 2) {
                System.err.println("Error: detect-transits requires a FITS or CSV file path.");
                System.err.println("Usage: astra-cli detect-transits <path> [--min-period=0.3] [--max-period=4.0] [--min-dur=0.8] [--max-dur=5.0] [--out-candidates=path.json] [--out-periodogram=path.csv]");
                return;
            }
            executeDetectTransits(args);
            return;
        }

        if ("characterize-fits".equalsIgnoreCase(args[0]) || "characterize-planet".equalsIgnoreCase(args[0])) {
            if (args.length < 2) {
                System.err.println("Error: " + args[0] + " requires a FITS file path.");
                System.err.println("Usage: astra-cli characterize-fits <path> [--rank=1] [--albedo=0.0] [--redistribution=0.25] [--mc-samples=20000] [--seed=20260401] [--out-json=path.json] [--out-csv=path.csv]");
                return;
            }
            executeCharacterizeFits(args);
            return;
        }

        if ("model-and-vet".equalsIgnoreCase(args[0]) || "vet-fits".equalsIgnoreCase(args[0])) {
            if (args.length < 2) {
                System.err.println("Error: " + args[0] + " requires a FITS file path.");
                System.err.println("Usage: astra-cli model-and-vet <path> [--rank=1] [--supersample=11] [--out-json=path.json] [--out-csv=path.csv]");
                return;
            }
            executeModelAndVetFits(args);
            return;
        }

        System.err.println("Unknown command: " + args[0]);
        printHelp();
    }

    private static void printHelp() {
        System.out.println("Usage: astra-cli [command] [options]");
        System.out.println("Commands:");
        System.out.println("  load-fits <path>                Load and summarize an astronomical FITS light curve");
        System.out.println("  preprocess-fits <path> [outCsv] Run transit-preserving preprocessing on a FITS file");
        System.out.println("  detect-transits <path> [opts]   Run Box Least Squares (BLS) periodic transit search on FITS/CSV");
        System.out.println("  characterize-fits <path> [opts] Run BLS detection + NASA TAP stellar lookup + Planetary Characterization");
        System.out.println("  model-and-vet <path> [opts]     Run Limb-Darkened Physical Transit Fit + False-Positive Vetting (Phase 4B)");
        System.out.println("  load-csv <path> [target]        Load and summarize a CSV light curve");
        System.out.println("  demo                            Run a baseline synthetic light-curve demonstration");
        System.out.println("  --version                       Print version information");
        System.out.println("  --help                          Display this help dialog");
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
            System.out.println("RA / Dec (deg):         " + String.format(Locale.US, "%.5f, %.5f", meta.raDegrees(), meta.decDegrees()));
            System.out.println("Apparent Magnitude:     " + String.format(Locale.US, "%.2f", meta.keplerOrTessMag()));
            System.out.println("Extracted Flux Type:    " + meta.fluxType() + " (" + meta.fluxUnit() + ")");
            System.out.println("Timing Standard:        " + meta.timeStandard() + " (" + meta.timeSys() + ", unit=" + meta.timeUnit() + ")");
            System.out.println("BJD Reference Offset:   " + String.format(Locale.US, "%.1f + %.6f", meta.bjdRefI(), meta.bjdRefF()));
            System.out.println("Total Recorded Frames:  " + meta.totalFrames());
            System.out.println("Valid Filtered Epochs:  " + lc.size());
            System.out.println("Observation Start:      " + String.format(Locale.US, "%.6f %s", meta.startTimeBjd(), meta.timeStandard()));
            System.out.println("Observation End:        " + String.format(Locale.US, "%.6f %s", meta.endTimeBjd(), meta.timeStandard()));
            System.out.println("Observation Baseline:   " + String.format(Locale.US, "%.4f days", meta.endTimeBjd() - meta.startTimeBjd()));

            DoubleSummaryStatistics stats = new DoubleSummaryStatistics();
            for (int i = 0; i < lc.size(); i++) {
                stats.accept(lc.getFluxAt(i));
            }
            System.out.println("Flux Mean:              " + String.format(Locale.US, "%.4f %s", stats.getAverage(), meta.fluxUnit()));
            System.out.println("Flux Min / Max:         " + String.format(Locale.US, "%.4f / %.4f %s", stats.getMin(), stats.getMax(), meta.fluxUnit()));
            System.out.println("============================================\n");
        } catch (Exception ex) {
            log.error("Failed to load FITS file: {}", ex.getMessage(), ex);
            System.err.println("FITS Ingestion Error: " + ex.getMessage());
        }
    }

    private static void executePreprocessFits(String pathStr, String exportCsvStr) {
        try {
            Path path = Paths.get(pathStr);
            FitsLightCurveReader reader = new FitsLightCurveReader();
            AstronomicalDataSet dataset = reader.read(path);
            ObservationMetadata meta = dataset.getMetadata();

            LightCurvePreprocessor preprocessor = new LightCurvePreprocessor();
            PreprocessingConfig config = PreprocessingConfig.defaultTransitPreserving();
            PreprocessedLightCurve result = preprocessor.process(dataset.getLightCurve(), config);
            PreprocessingStatistics stats = result.getStatistics();

            System.out.println("\n=== ASTRA Phase 3A Scientific Preprocessing Report ===");
            System.out.println("Data Provenance:        REAL ASTRONOMICAL OBSERVATION (" + meta.mission().getDisplayName() + ")");
            System.out.println("Target Identifier:      " + meta.targetId());
            System.out.println("Timing Reference:       " + meta.timeStandard() + " (" + meta.timeSys() + ", BJDREFI=" + String.format(Locale.US, "%.1f", meta.bjdRefI()) + ")");
            System.out.println("Pipeline Config:        upperSigma=" + config.upperSigmaClip() + ", lowerSigma=" + config.lowerSigmaClip()
                    + ", protectDips=" + config.protectConsecutiveDips() + ", gapDays=" + config.gapThresholdDays()
                    + ", detrendWinDays=" + config.detrendWindowDays());
            System.out.println("Input Quality-Filtered: " + stats.inputEpochCount() + " epochs (from " + meta.totalFrames() + " raw FITS frames)");
            System.out.println("Valid Clean Epochs:     " + stats.validEpochCount() + " epochs");
            System.out.println("Rejected Outliers:      " + stats.rejectedOutlierCount() + " epochs");
            System.out.println("Contiguous Segments:    " + stats.segmentCount());
            System.out.println("Median Cadence:         " + String.format(Locale.US, "%.6f days (%.2f min)", stats.medianCadenceDays(), stats.medianCadenceDays() * 1440.0));
            System.out.println("Raw Median Flux:        " + String.format(Locale.US, "%.4f %s", stats.rawMedianFlux(), meta.fluxUnit()));
            System.out.println("Raw MAD / Robust Sigma: " + String.format(Locale.US, "%.4f / %.4f %s", stats.rawMadFlux(), stats.rawRobustSigmaFlux(), meta.fluxUnit()));
            System.out.println("Normalized Median:      " + String.format(Locale.US, "%.6f (relative flux)", stats.normalizedMedianFlux()));
            System.out.println("Normalized Robust Sig:  " + String.format(Locale.US, "%.6f (%.1f ppm)", stats.normalizedRobustSigma(), stats.normalizedRobustSigma() * 1e6));
            System.out.println("Detrended Median:       " + String.format(Locale.US, "%.6f (relative flux)", stats.detrendedMedianFlux()));
            System.out.println("Detrended MAD / Sigma:  " + String.format(Locale.US, "%.6f / %.6f (%.1f ppm)", stats.detrendedMadFlux(), stats.detrendedRobustSigma(), stats.detrendedRobustSigma() * 1e6));
            System.out.println("Point-to-Point Scatter: " + String.format(Locale.US, "%.2f ppm", stats.pointToPointSigmaPpm()));

            boolean[] mask = result.getOutlierMask();
            double[] times = result.getFullTimestamps();
            double[] norm = result.getFullNormalizedFlux();
            double[] base = result.getFullTrendBaseline();
            if (stats.rejectedOutlierCount() > 0) {
                System.out.println("\n--- Rejected Outlier Sample Report ---");
                for (int i = 0; i < mask.length; i++) {
                    if (mask[i]) {
                        double residPpm = (norm[i] - base[i]) * 1e6;
                        System.out.println(String.format(Locale.US, "  Index %4d | BJD %.6f | NormFlux %.6f | Trend %.6f | Residual %+.1f ppm",
                                i, times[i], norm[i], base[i], residPpm));
                    }
                }
            } else {
                System.out.println("\n--- Rejected Outlier Sample Report: 0 post-quality-mask outliers rejected ---");
            }

            List<ObservationSegment> segs = result.getSegments();
            System.out.println("\n--- Contiguous Segment Breakdown ---");
            for (ObservationSegment seg : segs) {
                System.out.println(String.format(Locale.US, "  Segment %d: indices [%d..%d] (%d pts), BJD [%.6f .. %.6f] (%.4f d), gapBefore=%.4f d",
                        seg.segmentIndex(), seg.startIndex(), seg.endIndex(), seg.pointCount(),
                        seg.startTimeBjd(), seg.endTimeBjd(), seg.durationDays(), seg.gapBeforeDays()));
            }
            System.out.println("======================================================\n");

            if (exportCsvStr != null && !exportCsvStr.isBlank()) {
                Path outPath = Paths.get(exportCsvStr);
                PreprocessedLightCurveExporter.exportFullTableCsv(result, outPath);
                System.out.println("Exported preprocessed numerical table to: " + outPath.toAbsolutePath());
            }
        } catch (Exception ex) {
            log.error("Failed to preprocess FITS file: {}", ex.getMessage(), ex);
            System.err.println("FITS Preprocessing Error: " + ex.getMessage());
        }
    }

    private static void executeDetectTransits(String[] args) {
        try {
            Path inputPath = Paths.get(args[1]);
            String fileName = inputPath.getFileName().toString().toLowerCase(Locale.ROOT);

            BlsConfig defBls = BlsConfig.defaultShortPeriodSearch();
            PreprocessingConfig defPrep = PreprocessingConfig.defaultTransitPreserving();

            double minP = defBls.minPeriodDays();
            double maxP = defBls.maxPeriodDays();
            double minDur = defBls.minDurationHours();
            double maxDur = defBls.maxDurationHours();
            int minTransits = defBls.minObservedTransits();
            int phaseBins = defBls.phaseBins();
            double detrendWin = defPrep.detrendWindowDays();
            String outCandidatesJson = null;
            String outPeriodogramCsv = null;

            for (int i = 2; i < args.length; i++) {
                String arg = args[i];
                if (arg.startsWith("--min-period=")) {
                    minP = Double.parseDouble(arg.substring("--min-period=".length()));
                } else if (arg.startsWith("--max-period=")) {
                    maxP = Double.parseDouble(arg.substring("--max-period=".length()));
                } else if (arg.startsWith("--min-dur=")) {
                    minDur = Double.parseDouble(arg.substring("--min-dur=".length()));
                } else if (arg.startsWith("--max-dur=")) {
                    maxDur = Double.parseDouble(arg.substring("--max-dur=".length()));
                } else if (arg.startsWith("--min-transits=")) {
                    minTransits = Integer.parseInt(arg.substring("--min-transits=".length()));
                } else if (arg.startsWith("--phase-bins=")) {
                    phaseBins = Integer.parseInt(arg.substring("--phase-bins=".length()));
                } else if (arg.startsWith("--detrend-window=")) {
                    detrendWin = Double.parseDouble(arg.substring("--detrend-window=".length()));
                } else if (arg.startsWith("--out-candidates=")) {
                    outCandidatesJson = arg.substring("--out-candidates=".length());
                } else if (arg.startsWith("--out-periodogram=")) {
                    outPeriodogramCsv = arg.substring("--out-periodogram=".length());
                }
            }

            AstronomicalDataSet dataset;
            if (fileName.endsWith(".fits") || fileName.endsWith(".fits.gz")) {
                dataset = new FitsLightCurveReader().read(inputPath);
            } else {
                dataset = new CsvLightCurveReader().read(inputPath, inputPath.getFileName().toString());
            }

            PreprocessingConfig prepCfg = new PreprocessingConfig(
                    defPrep.upperSigmaClip(), defPrep.lowerSigmaClip(), defPrep.protectConsecutiveDips(),
                    defPrep.gapThresholdDays(), detrendWin, true);
            PreprocessedLightCurve prep = new LightCurvePreprocessor().process(dataset.getLightCurve(), prepCfg);

            BlsConfig blsCfg = new BlsConfig(
                    minP, maxP, minDur, maxDur,
                    defBls.durationGridSteps(), phaseBins, defBls.oversamplingFactor(),
                    defBls.maxTrialPeriods(), minTransits, defBls.minInTransitPoints(),
                    defBls.topCandidatesCount(), defBls.workerThreads());

            BoxLeastSquaresAnalyzer analyzer = new BoxLeastSquaresAnalyzer();
            BlsPeriodogram pgram = analyzer.analyze(prep.getDetrendedLightCurve(), blsCfg, null, null);

            System.out.println("\n=== ASTRA Phase 3B Box Least Squares (BLS) Transit Detection Report ===");
            System.out.println("Target Identifier:      " + pgram.getTargetId() + " (" + dataset.getMetadata().mission().getDisplayName() + ")");
            System.out.println("Observation Baseline:   " + String.format(Locale.US, "%.4f days (%d clean epochs)", pgram.getObservationBaselineDays(), prep.getDetrendedLightCurve().size()));
            System.out.println("Period Search Range:    [" + String.format(Locale.US, "%.4f, %.4f] days (%d trial periods)", minP, maxP, pgram.getEvaluatedPeriodsCount()));
            System.out.println("Duration Search Range:  [" + String.format(Locale.US, "%.2f, %.2f] hours", minDur, maxDur));
            System.out.println("Computation Time:       " + pgram.getExecutionTimeMs() + " ms");
            System.out.println("\n--- Ranked Candidate Periodic Signals ---");
            for (BlsCandidate c : pgram.getCandidates()) {
                System.out.println(String.format(Locale.US,
                        "  Rank #%2d | P = %9.6f d | T0 = %14.6f BJD | Dur = %5.2f h | Depth = %7.1f +/- %4.1f ppm (SNR=%6.2f) | SDE = %6.2f | Transits = %3d (pts=%3d) | %s | Warnings=%s",
                        c.rank(), c.periodDays(), c.transitEpochBjd(), c.durationHours(),
                        c.transitDepthPpm(), c.transitDepthUncertaintyPpm(), c.depthSnr(),
                        c.sde(), c.observedTransitCount(), c.inTransitPointCount(),
                        c.harmonicRelation(), c.warningFlags()));
            }
            System.out.println("=======================================================================\n");

            if (outCandidatesJson != null && !outCandidatesJson.isBlank()) {
                Path outJ = Paths.get(outCandidatesJson);
                BlsResultExporter.exportCandidatesJson(pgram, outJ);
                System.out.println("Exported ranked BLS candidates JSON to: " + outJ.toAbsolutePath());
            }
            if (outPeriodogramCsv != null && !outPeriodogramCsv.isBlank()) {
                Path outP = Paths.get(outPeriodogramCsv);
                BlsResultExporter.exportPeriodogramCsv(pgram, outP);
                System.out.println("Exported BLS periodogram CSV to: " + outP.toAbsolutePath());
            }
        } catch (Exception ex) {
            log.error("Failed to execute BLS transit search: {}", ex.getMessage(), ex);
            System.err.println("BLS Detection Error: " + ex.getMessage());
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
            System.out.println("Time Span:              " + String.format(Locale.US, "%.6f -> %.6f %s", meta.startTimeBjd(), meta.endTimeBjd(), meta.timeStandard()));

            DoubleSummaryStatistics stats = new DoubleSummaryStatistics();
            for (int i = 0; i < lc.size(); i++) {
                stats.accept(lc.getFluxAt(i));
            }
            System.out.println("Flux Mean:              " + String.format(Locale.US, "%.6f", stats.getAverage()));
            System.out.println("Flux Min / Max:         " + String.format(Locale.US, "%.6f / %.6f", stats.getMin(), stats.getMax()));
            System.out.println("=====================================\n");
        } catch (Exception ex) {
            log.error("Failed to load CSV file: {}", ex.getMessage(), ex);
            System.err.println("CSV Ingestion Error: " + ex.getMessage());
        }
    }

    private static void executeCharacterizeFits(String[] args) {
        try {
            Path inputPath = Paths.get(args[1]);
            int candidateRank = 1;
            double bondAlbedo = 0.0;
            double redistribution = CharacterizationAssumptions.REDISTRIBUTION_FULL_UNIFORM;
            int mcSamples = 20_000;
            long seed = 20260401L;
            boolean preferIndividual = true;
            String outJson = null;
            String outCsv = null;

            for (int i = 2; i < args.length; i++) {
                String arg = args[i];
                if (arg.startsWith("--rank=")) {
                    candidateRank = Integer.parseInt(arg.substring("--rank=".length()));
                } else if (arg.startsWith("--albedo=")) {
                    bondAlbedo = Double.parseDouble(arg.substring("--albedo=".length()));
                } else if (arg.startsWith("--redistribution=")) {
                    redistribution = Double.parseDouble(arg.substring("--redistribution=".length()));
                } else if (arg.startsWith("--mc-samples=")) {
                    mcSamples = Integer.parseInt(arg.substring("--mc-samples=".length()));
                } else if (arg.startsWith("--seed=")) {
                    seed = Long.parseLong(arg.substring("--seed=".length()));
                } else if ("--composite-catalog".equalsIgnoreCase(arg)) {
                    preferIndividual = false;
                } else if (arg.startsWith("--out-json=")) {
                    outJson = arg.substring("--out-json=".length());
                } else if (arg.startsWith("--out-csv=")) {
                    outCsv = arg.substring("--out-csv=".length());
                }
            }

            AstronomicalDataSet dataset = new FitsLightCurveReader().read(inputPath);
            PreprocessedLightCurve prep = new LightCurvePreprocessor().process(dataset.getLightCurve());
            BlsPeriodogram pgram = new BoxLeastSquaresAnalyzer().analyze(
                    prep.getDetrendedLightCurve(), BlsConfig.defaultShortPeriodSearch(), null, null);

            List<BlsCandidate> cands = pgram.getCandidates();
            if (cands.isEmpty()) {
                System.err.println("No periodic transit candidates detected by BLS.");
                return;
            }
            int idx = Math.max(0, Math.min(cands.size() - 1, candidateRank - 1));
            BlsCandidate candidate = cands.get(idx);

            NasaExoplanetTapClient tapClient = new NasaExoplanetTapClient();
            NasaExoplanetTapClient.CatalogLookupResult lookup =
                    tapClient.lookupByObservationMetadata(dataset.getMetadata(), preferIndividual);
            StellarParameters star = lookup.stellarParameters();
            CatalogPlanetReference matchedPlanet =
                    NasaExoplanetTapClient.matchPlanetByPeriod(lookup.systemPlanets(), candidate.periodDays());

            String regimeLabel = String.format(Locale.US, "Configured Heat Redistribution (f = %.4f, A_B = %.2f)",
                    redistribution, bondAlbedo);
            CharacterizationAssumptions assumptions = new CharacterizationAssumptions(
                    bondAlbedo, redistribution, regimeLabel, true, mcSamples, seed);

            PlanetaryCharacterizationResult res = new PlanetaryCharacterizationEngine().characterize(
                    dataset.getMetadata().targetId(), candidate, star, assumptions, matchedPlanet);

            System.out.println("\n=== ASTRA Phase 4A Planetary Physical Characterization Report ===");
            System.out.println("Target FITS Identifier: " + res.targetId());
            System.out.println("Matched Host Star:      " + star.matchedHostname() + " (" + star.ticId() + " | " + star.gaiaDr3Id() + ")");
            System.out.println("Coordinate Match:       RA=" + String.format(Locale.US, "%.5f", star.raDegrees())
                    + ", Dec=" + String.format(Locale.US, "%.5f", star.decDegrees())
                    + " (sep=" + String.format(Locale.US, "%.2f arcsec", star.angularSeparationArcsec()) + ")");
            System.out.println("Catalog Source:         " + star.catalogTableName() + " [" + star.sourceType().getDisplayName() + "]");

            System.out.println("\n--- [1. OBSERVED & CATALOG STELLAR PROPERTIES] ---");
            System.out.println("  Stellar Radius (R_*): " + star.radiusSolar().formatWithUncertainty("%.3f") + " [" + star.radiusSolar().provenanceReference() + "]");
            System.out.println("  Stellar Mass (M_*):   " + star.massSolar().formatWithUncertainty("%.3f") + " [" + star.massSolar().provenanceReference() + "]");
            System.out.println("  Effective Temp (Teff):" + star.effectiveTempKelvin().formatWithUncertainty("%.0f") + " [" + star.effectiveTempKelvin().provenanceReference() + "]");
            System.out.println("  Surface Gravity logg: " + star.surfaceGravityLogG().formatWithUncertainty("%.3f"));
            System.out.println("  Metallicity [Fe/H]:   " + star.metallicityFeH().formatWithUncertainty("%.3f"));

            System.out.println("\n--- [2. FITTED & OBSERVED TRANSIT PARAMETERS (ASTRA BLS Rank #" + candidate.rank() + ")] ---");
            System.out.println("  Orbital Period (P):   " + res.orbitalPeriodDays().formatWithUncertainty("%.6f"));
            System.out.println("  Transit Epoch (T0):   " + res.transitEpochBjd().formatWithUncertainty("%.6f"));
            System.out.println("  Transit Duration:     " + res.transitDurationHours().formatWithUncertainty("%.3f"));
            System.out.println("  Observed Depth:       " + res.observedTransitDepth().formatWithUncertainty("%.1f"));

            System.out.println("\n--- [3. ASSUMED PHYSICAL MODEL PARAMETERS] ---");
            System.out.println("  Bond Albedo (A_B):    " + String.format(Locale.US, "%.3f", assumptions.bondAlbedo()));
            System.out.println("  Heat Factor (f):      " + String.format(Locale.US, "%.4f (%s)", assumptions.heatRedistributionFactor(), assumptions.heatRedistributionRegime()));
            System.out.println("  Orbit Eccentricity:   e = 0 (circular assumed)");
            System.out.println("  Monte Carlo Samples:  " + assumptions.monteCarloSamples() + " (seed=" + assumptions.randomSeed() + ")");

            System.out.println("\n--- [4. DERIVED PLANETARY QUANTITIES] ---");
            System.out.println("  Radius Ratio Rp/R* (Analytical): " + res.radiusRatioAnalytical().formatWithUncertainty("%.5f"));
            System.out.println("  Radius Ratio Rp/R* (MonteCarlo): " + res.radiusRatioMonteCarlo().formatWithUncertainty("%.5f"));
            System.out.println("  Planet Radius Rp (Analytical):   " + res.planetRadiusEarthAnalytical().formatWithUncertainty("%.3f"));
            System.out.println("  Planet Radius Rp (MonteCarlo):   " + res.planetRadiusEarthMonteCarlo().formatWithUncertainty("%.3f")
                    + " | " + res.planetRadiusJupiterMonteCarlo().formatWithUncertainty("%.3f")
                    + " | " + res.planetRadiusKmMonteCarlo().formatWithUncertainty("%.0f"));
            System.out.println("  Semi-Major Axis a (Analytical):  " + res.semiMajorAxisAuAnalytical().formatWithUncertainty("%.5f"));
            System.out.println("  Semi-Major Axis a (MonteCarlo):  " + res.semiMajorAxisAuMonteCarlo().formatWithUncertainty("%.5f")
                    + " | a/R* = " + res.scaledSemiMajorAxisArMonteCarlo().formatWithUncertainty("%.2f"));
            System.out.println("  Equilibrium Temp Teq (Analytic): " + res.equilibriumTempKelvinAnalytical().formatWithUncertainty("%.0f") + " [MODEL-DEPENDENT]");
            System.out.println("  Equilibrium Temp Teq (MC):       " + res.equilibriumTempKelvinMonteCarlo().formatWithUncertainty("%.0f") + " [MODEL-DEPENDENT]");
            System.out.println("  Central Chord Duration (b=0):    " + res.theoreticalCentralDurationHours().formatWithUncertainty("%.3f"));
            System.out.println("  Impact Parameter (b):            " + res.impactParameterStatus().provenanceReference());
            System.out.println("  Orbital Inclination (i):         " + res.orbitalInclinationStatus().provenanceReference());

            if (res.catalogReference() != null) {
                CatalogPlanetReference cat = res.catalogReference();
                System.out.println("\n--- [5. PUBLISHED CATALOG REFERENCE COMPARISON (" + cat.planetName() + ")] ---");
                System.out.println("  Catalog Period:       " + cat.orbitalPeriodDays().formatWithUncertainty("%.6f"));
                System.out.println("  Catalog Depth:        " + cat.transitDepthPercent().formatWithUncertainty("%.4f"));
                System.out.println("  Catalog Planet Radius:" + cat.radiusEarth().formatWithUncertainty("%.3f")
                        + " (" + cat.radiusJupiter().formatWithUncertainty("%.3f") + ")");
                System.out.println("  Catalog Semi-Major a: " + cat.semiMajorAxisAu().formatWithUncertainty("%.5f"));
                System.out.println("  Catalog Eq. Temp Teq: " + cat.equilibriumTempKelvin().formatWithUncertainty("%.0f"));
            }

            System.out.println("\n--- [6. DIAGNOSTIC WARNINGS & MODEL LIMITATIONS] ---");
            System.out.println("  Warnings: " + res.warningFlags());
            for (String lim : res.modelLimitations()) {
                System.out.println("  * " + lim);
            }
            System.out.println("=================================================================\n");

            if (outJson != null && !outJson.isBlank()) {
                Path p = Paths.get(outJson);
                CharacterizationResultExporter.exportJson(res, p);
                System.out.println("Exported characterization JSON to: " + p.toAbsolutePath());
            }
            if (outCsv != null && !outCsv.isBlank()) {
                Path p = Paths.get(outCsv);
                CharacterizationResultExporter.exportCsv(res, p);
                System.out.println("Exported characterization CSV to: " + p.toAbsolutePath());
            }
        } catch (Exception ex) {
            log.error("Failed to characterize FITS candidate: {}", ex.getMessage(), ex);
            System.err.println("Planetary Characterization Error: " + ex.getMessage());
        }
    }

    private static void executeModelAndVetFits(String[] args) {
        try {
            Path inputPath = Paths.get(args[1]);
            int candidateRank = 1;
            int supersampleNodes = 11;
            String outJson = null;
            String outCsv = null;

            for (int i = 2; i < args.length; i++) {
                String arg = args[i];
                if (arg.startsWith("--rank=")) {
                    candidateRank = Integer.parseInt(arg.substring("--rank=".length()));
                } else if (arg.startsWith("--supersample=")) {
                    supersampleNodes = Integer.parseInt(arg.substring("--supersample=".length()));
                } else if (arg.startsWith("--out-json=")) {
                    outJson = arg.substring("--out-json=".length());
                } else if (arg.startsWith("--out-csv=")) {
                    outCsv = arg.substring("--out-csv=".length());
                }
            }

            AstronomicalDataSet dataset = new FitsLightCurveReader().read(inputPath);
            ObservationMetadata meta = dataset.getMetadata();
            PreprocessedLightCurve prep = new LightCurvePreprocessor().process(dataset.getLightCurve());
            BlsPeriodogram pgram = new BoxLeastSquaresAnalyzer().analyze(
                    prep.getDetrendedLightCurve(), BlsConfig.defaultShortPeriodSearch(), null, null);

            List<BlsCandidate> cands = pgram.getCandidates();
            if (cands.isEmpty()) {
                System.err.println("No periodic transit candidates detected by BLS.");
                return;
            }
            int idx = Math.max(0, Math.min(cands.size() - 1, candidateRank - 1));
            BlsCandidate candidate = cands.get(idx);

            NasaExoplanetTapClient tapClient = new NasaExoplanetTapClient();
            NasaExoplanetTapClient.CatalogLookupResult lookup =
                    tapClient.lookupByObservationMetadata(meta, true);
            StellarParameters star = lookup.stellarParameters();
            CatalogPlanetReference matchedPlanet =
                    NasaExoplanetTapClient.matchPlanetByPeriod(lookup.systemPlanets(), candidate.periodDays());

            PlanetaryCharacterizationEngine charEngine = new PlanetaryCharacterizationEngine();
            CharacterizationAssumptions assumptions = CharacterizationAssumptions.standardZeroAlbedoFullRedistribution();
            PlanetaryCharacterizationResult boxChar =
                    charEngine.characterize(meta.targetId(), candidate, star, assumptions, matchedPlanet);

            double teff = star.effectiveTempKelvin().isAvailable() ? star.effectiveTempKelvin().value() : 5772.0;
            double[] ld = TransitModelParameters.estimateKeplerQuadraticLimbDarkening(teff);
            double arPrior = boxChar.scaledSemiMajorAxisArMonteCarlo().isAvailable()
                    ? boxChar.scaledSemiMajorAxisArMonteCarlo().value() : Double.NaN;
            double arSig = boxChar.scaledSemiMajorAxisArMonteCarlo().isAvailable()
                    ? Math.max(0.15, boxChar.scaledSemiMajorAxisArMonteCarlo().symmetricSigma()) : Double.NaN;

            ExposureIntegrationConfig expCfg = new ExposureIntegrationConfig(
                    meta.exposureDurationSeconds(), supersampleNodes, true, 0.5);
            TransitFitConfig fitCfg = new TransitFitConfig(
                    expCfg,
                    TransitFitConfig.LimbDarkeningFitMode.CONSTRAINED_GAUSSIAN_PRIOR,
                    ld[0], ld[1], 0.08, arPrior, arSig,
                    meta.estimatedThirdLightDilution(),
                    true, 800, 1e-6, 3.5);

            TransitFitResult fit = new PhysicalTransitFitter().fit(
                    prep.getDetrendedLightCurve(), candidate, fitCfg, null, null);
            PlanetaryCharacterizationResult physChar =
                    charEngine.characterizeFromPhysicalFit(meta.targetId(), fit, star, assumptions, matchedPlanet);
            TransitVettingReport vetting = new TransitVettingEngine().vetCandidate(
                    prep.getDetrendedLightCurve(), meta, candidate, fit, physChar);

            System.out.println("\n=== ASTRA Phase 4B Realistic Transit Modeling & False-Positive Vetting Report ===");
            System.out.println("Target FITS Identifier : " + meta.targetId() + " | Host Star: " + star.matchedHostname());
            System.out.println("Exposure Metadata      : active=" + String.format(Locale.US, "%.2f s (%.2f min)", meta.exposureDurationSeconds(), meta.exposureDurationMinutes())
                    + " | cadence=" + String.format(Locale.US, "%.2f s (%.2f min)", meta.medianCadenceSpacingSeconds(), meta.medianCadenceSpacingMinutes())
                    + " | CROWDSAP=" + String.format(Locale.US, "%.4f", meta.crowdingFraction()));

            System.out.println("\n--- [1. LIMB-DARKENED PHYSICAL TRANSIT FIT] ---");
            System.out.println("  Orbital Period (P)   : " + fit.fittedPeriodDays().formatWithUncertainty("%.6f"));
            System.out.println("  Mid-Transit Epoch T0 : " + fit.fittedEpochBjd().formatWithUncertainty("%.6f"));
            System.out.println("  Radius Ratio Rp/R*   : " + fit.fittedRadiusRatioRpOverRs().formatWithUncertainty("%.5f"));
            System.out.println("  Scaled Separation a/R*: " + fit.fittedScaledSemiMajorAxisAr().formatWithUncertainty("%.2f"));
            System.out.println("  Impact Parameter (b) : " + fit.fittedImpactParameterB().formatWithUncertainty("%.3f")
                    + " (corr with Rp/R* = " + String.format(Locale.US, "%+.3f", fit.correlationRpRsWithImpactB()) + ")");
            System.out.println("  Orbital Inclination i: " + fit.derivedOrbitalInclinationDeg().formatWithUncertainty("%.2f"));
            System.out.println("  Chord Durations      : T14 = " + fit.derivedTotalDurationT14Hours().formatWithUncertainty("%.2f")
                    + " | T23 = " + fit.derivedFullDurationT23Hours().formatWithUncertainty("%.2f"));
            System.out.println("  Limb Darkening (u1,u2): u1 = " + String.format(Locale.US, "%.3f", fit.limbDarkeningU1().value())
                    + ", u2 = " + String.format(Locale.US, "%.3f", fit.limbDarkeningU2().value()));
            System.out.println("  Fit Statistics       : chi2_red = " + String.format(Locale.US, "%.3f", fit.reducedChiSquaredPhysicalModel())
                    + " | Delta-BIC vs Flat = " + String.format(Locale.US, "%+.1f", fit.deltaBicVsFlat())
                    + " | Delta-BIC vs Box = " + String.format(Locale.US, "%+.1f", fit.deltaBicVsBlsBox())
                    + " | Residual RMS = " + String.format(Locale.US, "%.1f ppm", fit.residualRmsPpm()));

            System.out.println("\n--- [2. PLANETARY RADIUS CHARACTERIZATION COMPARISON] ---");
            System.out.println("  1. BLS Box Model Rp  : " + boxChar.planetRadiusEarthAnalytical().formatWithUncertainty("%.3f"));
            System.out.println("  2. Physical Model Rp : " + physChar.planetRadiusEarthAnalytical().formatWithUncertainty("%.3f")
                    + " (" + physChar.planetRadiusJupiterMonteCarlo().formatWithUncertainty("%.3f") + ")");
            if (matchedPlanet != null) {
                System.out.println("  3. Published Catalog : " + matchedPlanet.planetRadiusEarth().formatWithUncertainty("%.3f")
                        + " (" + matchedPlanet.planetRadiusJupiter().formatWithUncertainty("%.3f") + ") [" + matchedPlanet.planetName() + "]");
            }

            System.out.println("\n--- [3. FALSE-POSITIVE VETTING & CANDIDATE ASSESSMENT] ---");
            System.out.println("  Assessment Category  : [" + vetting.assessmentCategory().getDisplayName() + "]");
            System.out.println("  Assessment Summary   : " + vetting.assessmentSummary());
            System.out.println("  Odd-Even Consistency : Odd = " + vetting.oddTransitDepthPpm().formatWithUncertainty("%.1f")
                    + " (" + vetting.oddTransitCount() + ") vs Even = " + vetting.evenTransitDepthPpm().formatWithUncertainty("%.1f")
                    + " (" + vetting.evenTransitCount() + ") -> " + String.format(Locale.US, "%.2f sigma (pass=%b)", vetting.oddEvenSignificanceSigma(), vetting.oddEvenConsistent()));
            System.out.println("  Secondary Eclipse    : Phase 0.50 = " + vetting.phase05SecondaryDepthPpm().formatWithUncertainty("%.1f")
                    + " (SNR=" + String.format(Locale.US, "%.2f", vetting.phase05SecondarySnr()) + ") | Max Phase "
                    + String.format(Locale.US, "%.2f = %s (SNR=%.2f)", vetting.maxSecondaryPhase(), vetting.maxSecondaryDepthPpm().formatWithUncertainty("%.1f"), vetting.maxSecondarySnr()));
            System.out.println("  Morphology           : " + vetting.morphologyClassification());
            System.out.println("  Centroid Status      : " + vetting.centroidVettingStatus());
            System.out.println("  Catalog Provenance   : " + vetting.externalCatalogStatus());
            System.out.println("  Warning Flags        : " + vetting.warningFlags());
            System.out.println("===================================================================================\n");

            if (outJson != null && !outJson.isBlank()) {
                Path p = Paths.get(outJson);
                TransitVettingExporter.exportJson(fit, boxChar, physChar, vetting, p);
                System.out.println("Exported Phase 4B Vetting JSON to: " + p.toAbsolutePath());
            }
            if (outCsv != null && !outCsv.isBlank()) {
                Path p = Paths.get(outCsv);
                TransitVettingExporter.exportPhaseWindowCsv(fit, p);
                System.out.println("Exported Phase 4B Phase-Window Residuals CSV to: " + p.toAbsolutePath());
            }
        } catch (Exception ex) {
            log.error("Failed to model and vet FITS candidate: {}", ex.getMessage(), ex);
            System.err.println("Phase 4B Modeling/Vetting Error: " + ex.getMessage());
        }
    }
}
