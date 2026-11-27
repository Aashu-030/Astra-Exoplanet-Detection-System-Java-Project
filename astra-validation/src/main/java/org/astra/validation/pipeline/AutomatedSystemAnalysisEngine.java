package org.astra.validation.pipeline;

import org.astra.astronomy.catalog.NasaExoplanetTapClient;
import org.astra.astronomy.fits.FitsLightCurveReader;
import org.astra.astronomy.mast.MastObservationFinder;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.model.ObservationMetadata;
import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.BlsConfig;
import org.astra.core.characterization.CatalogPlanetReference;
import org.astra.core.characterization.CharacterizationAssumptions;
import org.astra.core.characterization.PlanetaryCharacterizationEngine;
import org.astra.core.characterization.PlanetaryCharacterizationResult;
import org.astra.core.characterization.StellarParameters;
import org.astra.core.model.LightCurve;
import org.astra.core.pipeline.MultiObservationCombiner;
import org.astra.core.pipeline.MultiPlanetSearchEngine;
import org.astra.core.preprocessing.LightCurvePreprocessor;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.astra.core.preprocessing.PreprocessingConfig;
import org.astra.core.skyvision.CatalogExoplanet;
import org.astra.core.transit.ExposureIntegrationConfig;
import org.astra.core.transit.PhysicalTransitFitter;
import org.astra.core.transit.TransitFitConfig;
import org.astra.core.transit.TransitFitResult;
import org.astra.validation.vetting.TransitVettingEngine;
import org.astra.validation.vetting.TransitVettingReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;

/**
 * Automated 12-stage end-to-end astronomical target analysis engine.
 *
 * <p>Resolves target identity, discovers and downloads NASA MAST FITS light curves,
 * preprocesses and combines multi-quarter/sector observations, performs blind iterative
 * multi-planet BLS search, runs limb-darkened physical transit fitting, characterizes
 * planetary properties, evaluates false-positive vetting diagnostics, and performs
 * post-hoc comparison against published catalog values.
 */
public class AutomatedSystemAnalysisEngine {

    private static final Logger log = LoggerFactory.getLogger(AutomatedSystemAnalysisEngine.class);

    public record AnalyzedCandidateReport(
            int candidateIndex,
            BlsCandidate blsCandidate,
            TransitFitResult physicalFit,
            PlanetaryCharacterizationResult characterization,
            TransitVettingReport vettingReport,
            String catalogComparisonNote
    ) {
    }

    public record SystemAnalysisResult(
            String hostName,
            double raDeg,
            double decDeg,
            int observationsDiscovered,
            int observationsAnalyzed,
            double combinedBaselineDays,
            int totalCleanEpochs,
            MultiPlanetSearchEngine.MultiPlanetSearchResult multiPlanetSearch,
            List<AnalyzedCandidateReport> candidateReports,
            List<CatalogExoplanet> knownCatalogPlanets,
            List<String> warnings,
            String summaryText
    ) {
    }

    private final MastObservationFinder mastFinder = new MastObservationFinder();
    private final FitsLightCurveReader fitsReader = new FitsLightCurveReader();
    private final NasaExoplanetTapClient tapClient = new NasaExoplanetTapClient();
    private final Path downloadCacheDir;

    public AutomatedSystemAnalysisEngine() {
        this(Path.of(System.getProperty("user.home", "."), ".astra", "downloads"));
    }

    public AutomatedSystemAnalysisEngine(Path downloadCacheDir) {
        this.downloadCacheDir = Objects.requireNonNull(downloadCacheDir);
    }

    /**
     * Executes the full 12-stage blind analysis from MAST discovery through vetting and post-hoc catalog comparison.
     */
    public SystemAnalysisResult analyzeSystem(
            String hostName,
            double raDeg,
            double decDeg,
            List<CatalogExoplanet> knownCatalogPlanets,
            int maxObservationsToCombine,
            int maxPlanetsToSearch,
            double minSdeThreshold,
            AtomicBoolean cancelFlag,
            BiConsumer<Integer, String> progressCallback
    ) throws Exception {
        report(progressCallback, 1, "Resolving astronomical identity for " + hostName + "...");
        checkCancel(cancelFlag);

        report(progressCallback, 2, "Searching NASA MAST CAOM for Kepler/K2/TESS light curves...");
        List<MastObservationFinder.MastTimeSeriesObservation> available =
                mastFinder.findTimeSeriesObservations(raDeg, decDeg, cancelFlag);
        if (available.isEmpty()) {
            throw new IllegalStateException("No compatible Kepler/K2/TESS time-series FITS observations found in MAST for " + hostName);
        }

        List<MastObservationFinder.MastTimeSeriesObservation> selected = available.stream()
                .sorted(Comparator.comparing(MastObservationFinder.MastTimeSeriesObservation::obsCollection))
                .limit(Math.max(1, Math.min(4, maxObservationsToCombine)))
                .toList();

        report(progressCallback, 3, "Downloading / retrieving " + selected.size() + " FITS observation(s)...");
        List<Path> fitsFiles = new ArrayList<>();
        for (MastObservationFinder.MastTimeSeriesObservation obs : selected) {
            checkCancel(cancelFlag);
            fitsFiles.add(mastFinder.downloadProduct(obs, downloadCacheDir, cancelFlag));
        }

        return analyzeLocalFitsFiles(
                hostName, raDeg, decDeg, available.size(), fitsFiles,
                knownCatalogPlanets, maxPlanetsToSearch, minSdeThreshold, cancelFlag, progressCallback
        );
    }

    /**
     * Executes stages 4–12 on a verified list of local FITS light-curve files.
     */
    public SystemAnalysisResult analyzeLocalFitsFiles(
            String hostName,
            double raDeg,
            double decDeg,
            int observationsDiscovered,
            List<Path> fitsFiles,
            List<CatalogExoplanet> knownCatalogPlanets,
            int maxPlanetsToSearch,
            double minSdeThreshold,
            AtomicBoolean cancelFlag,
            BiConsumer<Integer, String> progressCallback
    ) throws Exception {
        Objects.requireNonNull(fitsFiles, "fitsFiles must not be null");
        if (fitsFiles.isEmpty()) {
            throw new IllegalArgumentException("At least one FITS file is required.");
        }

        report(progressCallback, 4, "Validating FITS metadata and ingesting " + fitsFiles.size() + " observation(s)...");
        List<AstronomicalDataSet> datasets = new ArrayList<>();
        List<PreprocessedLightCurve> preprocessedList = new ArrayList<>();
        LightCurvePreprocessor preprocessor = new LightCurvePreprocessor();

        report(progressCallback, 5, "Preprocessing and normalizing light-curve segments...");
        for (Path p : fitsFiles) {
            checkCancel(cancelFlag);
            AstronomicalDataSet ds = fitsReader.read(p);
            datasets.add(ds);
            preprocessedList.add(preprocessor.process(ds.getLightCurve(), PreprocessingConfig.defaultTransitPreserving()));
        }

        MultiObservationCombiner.CombinationOutcome combo = MultiObservationCombiner.combine(preprocessedList);
        PreprocessedLightCurve combined = combo.combinedLightCurve();
        LightCurve detLc = combined.getDetrendedLightCurve();
        ObservationMetadata primaryMeta = datasets.get(0).getMetadata();

        report(progressCallback, 6, "Running blind iterative multi-planet BLS search...");
        double maxPeriod = Math.min(30.0, Math.max(2.0, combo.totalBaselineDays() * 0.48));
        BlsConfig blsConfig = new BlsConfig(
                0.3, maxPeriod, 0.5, 12.0, 12, 400, 4.0, 50_000, 3, 5, 5, 4);
        MultiPlanetSearchEngine.MultiPlanetSearchResult searchResult = MultiPlanetSearchEngine.search(
                combined, blsConfig, maxPlanetsToSearch, minSdeThreshold, cancelFlag);

        report(progressCallback, 7, "Resolving stellar parameters for physical characterization...");
        StellarParameters stellarParams;
        List<CatalogPlanetReference> catalogRefs = List.of();
        try {
            NasaExoplanetTapClient.CatalogLookupResult tap = tapClient.lookupByObservationMetadata(primaryMeta, true);
            stellarParams = tap.stellarParameters();
            catalogRefs = tap.systemPlanets();
        } catch (Exception ex) {
            log.warn("TAP stellar lookup failed for {}: {}; using nominal Sun fallback", hostName, ex.getMessage());
            stellarParams = StellarParameters.nominalSun();
        }

        List<AnalyzedCandidateReport> candidateReports = new ArrayList<>();
        List<BlsCandidate> detected = searchResult.detectedCandidates();
        PlanetaryCharacterizationEngine charEngine = new PlanetaryCharacterizationEngine();
        PhysicalTransitFitter fitter = new PhysicalTransitFitter();
        TransitVettingEngine vettingEngine = new TransitVettingEngine();
        CharacterizationAssumptions assumptions = new CharacterizationAssumptions(
                0.0,
                CharacterizationAssumptions.REDISTRIBUTION_FULL_UNIFORM,
                "Uniform Global 4pi Redistribution (f = 1/4 = 0.25)",
                true, 20_000, 20260401L);

        for (int i = 0; i < detected.size(); i++) {
            checkCancel(cancelFlag);
            BlsCandidate cand = detected.get(i);
            report(progressCallback, 8, "Fitting limb-darkened physical model for candidate #" + (i + 1) + "...");

            CatalogPlanetReference matchedRef = NasaExoplanetTapClient.matchPlanetByPeriod(catalogRefs, cand.periodDays());
            PlanetaryCharacterizationResult boxChar = charEngine.characterize(
                    primaryMeta.targetId(), cand, stellarParams, assumptions, matchedRef);
            double arPrior = boxChar.scaledSemiMajorAxisArMonteCarlo().isAvailable()
                    ? boxChar.scaledSemiMajorAxisArMonteCarlo().value() : Double.NaN;
            double arSig = boxChar.scaledSemiMajorAxisArMonteCarlo().isAvailable()
                    ? Math.max(0.15, boxChar.scaledSemiMajorAxisArMonteCarlo().symmetricSigma()) : Double.NaN;

            ExposureIntegrationConfig expCfg = new ExposureIntegrationConfig(
                    primaryMeta.exposureDurationSeconds(), 11, true, 0.5);
            TransitFitConfig fitCfg = new TransitFitConfig(
                    expCfg, TransitFitConfig.LimbDarkeningFitMode.CONSTRAINED_GAUSSIAN_PRIOR,
                    0.40, 0.26, 0.08, arPrior, arSig,
                    primaryMeta.estimatedThirdLightDilution(), true, 800, 1e-6, 3.5);
            TransitFitResult fit = fitter.fit(detLc, cand, fitCfg, null, cancelFlag);

            report(progressCallback, 9, "Characterizing planetary properties for candidate #" + (i + 1) + "...");
            PlanetaryCharacterizationResult charRes = charEngine.characterizeFromPhysicalFit(
                    primaryMeta.targetId(), fit, stellarParams, assumptions, matchedRef);

            report(progressCallback, 10, "Evaluating false-positive vetting diagnostics for candidate #" + (i + 1) + "...");
            TransitVettingReport vet = vettingEngine.vetCandidate(detLc, primaryMeta, cand, fit, charRes);

            String comp = buildPostHocComparison(cand, knownCatalogPlanets);
            candidateReports.add(new AnalyzedCandidateReport(i + 1, cand, fit, charRes, vet, comp));
        }

        report(progressCallback, 11, "Generating scientific results summary...");
        List<String> warnings = new ArrayList<>(combo.warnings());
        if (candidateReports.isEmpty()) {
            warnings.add("Blind BLS search found 0 candidates exceeding SDE >= " + minSdeThreshold
                    + " (" + searchResult.stoppingReason() + ").");
        }

        report(progressCallback, 12, "Completed post-hoc comparison against catalog records.");
        String summary = buildSummaryText(hostName, combo, searchResult, candidateReports);

        return new SystemAnalysisResult(
                hostName,
                raDeg,
                decDeg,
                observationsDiscovered,
                fitsFiles.size(),
                combo.totalBaselineDays(),
                detLc.size(),
                searchResult,
                candidateReports,
                knownCatalogPlanets != null ? knownCatalogPlanets : List.of(),
                warnings,
                summary
        );
    }

    private static String buildPostHocComparison(BlsCandidate cand, List<CatalogExoplanet> known) {
        if (known == null || known.isEmpty()) {
            return "No catalog reference planets provided for post-hoc comparison.";
        }
        CatalogExoplanet closest = null;
        double bestRelErr = Double.POSITIVE_INFINITY;
        for (CatalogExoplanet pl : known) {
            if (Double.isFinite(pl.orbitalPeriodDays()) && pl.orbitalPeriodDays() > 0) {
                double rel = Math.abs(cand.periodDays() - pl.orbitalPeriodDays()) / pl.orbitalPeriodDays();
                if (rel < bestRelErr) {
                    bestRelErr = rel;
                    closest = pl;
                }
            }
        }
        if (closest == null) {
            return "Catalog planets lack published orbital periods for comparison.";
        }
        if (bestRelErr <= 0.02) {
            return String.format(Locale.US, "Matches catalog %s (P=%.6f d, rel diff=%.3f%%)",
                    closest.planetName(), closest.orbitalPeriodDays(), bestRelErr * 100.0);
        }
        return String.format(Locale.US, "Nearest catalog planet %s (P=%.6f d, rel diff=%.1f%% — unconfirmed/alias/noise)",
                closest.planetName(), closest.orbitalPeriodDays(), bestRelErr * 100.0);
    }

    private static String buildSummaryText(
            String hostName,
            MultiObservationCombiner.CombinationOutcome combo,
            MultiPlanetSearchEngine.MultiPlanetSearchResult search,
            List<AnalyzedCandidateReport> reports
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US,
                "Target: %s | Observations Combined: %d | Baseline: %.2f d | Clean Epochs: %d\n",
                hostName, combo.observationsCombined(), combo.totalBaselineDays(),
                combo.combinedLightCurve().getDetrendedLightCurve().size()));
        sb.append("Iterative Search Stopping Reason: ").append(search.stoppingReason()).append('\n');
        for (AnalyzedCandidateReport r : reports) {
            sb.append(String.format(Locale.US,
                    "  #%d: P=%.6f d | SDE=%.2f | Depth=%.1f ppm | Rp/R*=%.4f | Vetting=%s | %s\n",
                    r.candidateIndex(), r.blsCandidate().periodDays(), r.blsCandidate().sde(),
                    r.blsCandidate().transitDepthPpm(), r.physicalFit().fittedRadiusRatioRpOverRs().value(),
                    r.vettingReport().assessmentCategory().name(), r.catalogComparisonNote()));
        }
        return sb.toString();
    }

    private static void report(BiConsumer<Integer, String> cb, int stage, String msg) {
        if (cb != null) {
            cb.accept(stage, msg);
        }
    }

    private static void checkCancel(AtomicBoolean cancelFlag) throws InterruptedException {
        if (cancelFlag != null && cancelFlag.get()) {
            throw new InterruptedException("Automated analysis cancelled by user.");
        }
    }
}
