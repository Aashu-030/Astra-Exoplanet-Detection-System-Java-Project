package org.astra.desktop.service;

import javafx.application.Platform;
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
import org.astra.desktop.state.AstraState;
import org.astra.validation.vetting.*;

import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/**
 * Background scientific execution service keeping all heavy computations and network I/O
 * off the JavaFX Application Thread while preserving cancellation and provenance.
 */
public class ScientificAnalysisService {

    private final AstraState state;
    private final NasaExoplanetTapClient tapClient = new NasaExoplanetTapClient();

    public ScientificAnalysisService(AstraState state) {
        this.state = state;
    }

    public void loadFitsAsync(
            Path fitsPath,
            PreprocessingConfig prepCfg,
            boolean autoRunFullPipeline,
            BlsConfig defaultBlsCfg,
            Consumer<String> statusUpdater,
            Runnable onPreprocessed
    ) {
        statusUpdater.accept("Loading NASA FITS observation: " + fitsPath.getFileName() + " ...");
        new Thread(() -> {
            try {
                AstronomicalDataSet ds = new FitsLightCurveReader().read(fitsPath);
                PreprocessedLightCurve prep = new LightCurvePreprocessor().process(ds.getLightCurve(), prepCfg);
                Platform.runLater(() -> {
                    state.setDataset(ds);
                    state.setPreprocessed(prep);
                    statusUpdater.accept(String.format(Locale.US,
                            "Loaded %s (%d/%d clean epochs, p2p=%.1f ppm).",
                            ds.getMetadata().targetId(),
                            prep.getStatistics().validEpochCount(),
                            ds.getMetadata().totalFrames(),
                            prep.getStatistics().pointToPointSigmaPpm()));
                    if (onPreprocessed != null) onPreprocessed.run();
                    if (autoRunFullPipeline) {
                        runBlsSearchAsync(defaultBlsCfg, statusUpdater, p -> {}, () ->
                                runModelingAndVettingAsync(
                                        0.0,
                                        CharacterizationAssumptions.REDISTRIBUTION_FULL_UNIFORM,
                                        "Uniform Global 4pi Redistribution (f = 1/4 = 0.25)",
                                        0.40, 0.26,
                                        TransitFitConfig.LimbDarkeningFitMode.CONSTRAINED_GAUSSIAN_PRIOR,
                                        11, true, statusUpdater, p -> {}));
                    }
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    state.setLastError("FITS Load Error: " + ex.getMessage());
                    statusUpdater.accept("FITS Load Error: " + ex.getMessage());
                });
            }
        }, "astra-fits-loader").start();
    }

    public void loadCsvAsync(
            Path csvPath,
            PreprocessingConfig prepCfg,
            Consumer<String> statusUpdater,
            Runnable onPreprocessed
    ) {
        statusUpdater.accept("Loading CSV light curve: " + csvPath.getFileName() + " ...");
        new Thread(() -> {
            try {
                AstronomicalDataSet ds = new CsvLightCurveReader().read(csvPath, csvPath.getFileName().toString());
                PreprocessedLightCurve prep = new LightCurvePreprocessor().process(ds.getLightCurve(), prepCfg);
                Platform.runLater(() -> {
                    state.setDataset(ds);
                    state.setPreprocessed(prep);
                    statusUpdater.accept(String.format(Locale.US,
                            "Loaded CSV %s (%d clean epochs).",
                            ds.getMetadata().targetId(), prep.getStatistics().validEpochCount()));
                    if (onPreprocessed != null) onPreprocessed.run();
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    state.setLastError("CSV Load Error: " + ex.getMessage());
                    statusUpdater.accept("CSV Load Error: " + ex.getMessage());
                });
            }
        }, "astra-csv-loader").start();
    }

    public void rerunPreprocessingAsync(PreprocessingConfig cfg, Consumer<String> statusUpdater) {
        AstronomicalDataSet ds = state.getDataset();
        if (ds == null) {
            statusUpdater.accept("Load a FITS or CSV observation first.");
            return;
        }
        statusUpdater.accept("Running transit-preserving preprocessing...");
        new Thread(() -> {
            try {
                PreprocessedLightCurve prep = new LightCurvePreprocessor().process(ds.getLightCurve(), cfg);
                Platform.runLater(() -> {
                    state.setPreprocessed(prep);
                    statusUpdater.accept(String.format(Locale.US,
                            "Preprocessing complete: %d clean epochs (%d outliers masked, p2p=%.1f ppm).",
                            prep.getStatistics().validEpochCount(),
                            prep.getStatistics().rejectedOutlierCount(),
                            prep.getStatistics().pointToPointSigmaPpm()));
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    state.setLastError("Preprocessing Error: " + ex.getMessage());
                    statusUpdater.accept("Preprocessing Error: " + ex.getMessage());
                });
            }
        }, "astra-preprocessor-worker").start();
    }

    public void runBlsSearchAsync(
            BlsConfig cfg,
            Consumer<String> statusUpdater,
            DoubleConsumer progressUpdater,
            Runnable onComplete
    ) {
        PreprocessedLightCurve prep = state.getPreprocessed();
        if (prep == null) {
            statusUpdater.accept("Preprocess a light curve before running BLS detection.");
            return;
        }
        if (!state.blsRunning.compareAndSet(false, true)) {
            statusUpdater.accept("A BLS search is already running. Please wait or click Cancel.");
            return;
        }
        state.blsCancelFlag.set(false);
        Platform.runLater(() -> progressUpdater.accept(0.0));
        statusUpdater.accept("Running Box Least Squares (BLS) periodogram search...");
        LightCurve detLc = prep.getDetrendedLightCurve();

        new Thread(() -> {
            try {
                BlsPeriodogram pgram = new BoxLeastSquaresAnalyzer().analyze(
                        detLc,
                        cfg,
                        p -> Platform.runLater(() -> progressUpdater.accept(p)),
                        state.blsCancelFlag
                );
                if (state.blsCancelFlag.get()) {
                    Platform.runLater(() -> statusUpdater.accept("BLS search cancelled by user."));
                    return;
                }
                Platform.runLater(() -> {
                    state.setPeriodogram(pgram);
                    BlsCandidate top = pgram.getTopCandidate();
                    if (top != null) {
                        statusUpdater.accept(String.format(Locale.US,
                                "BLS complete (%d periods in %d ms): Top P = %.6f d, Depth = %.1f ppm, SDE = %.2f",
                                pgram.getEvaluatedPeriodsCount(), pgram.getExecutionTimeMs(),
                                top.periodDays(), top.transitDepthPpm(), top.sde()));
                    } else {
                        statusUpdater.accept("BLS search complete: no candidates above threshold.");
                    }
                    if (onComplete != null) onComplete.run();
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    state.setLastError("BLS Search Error: " + ex.getMessage());
                    statusUpdater.accept("BLS Search Error: " + ex.getMessage());
                });
            } finally {
                state.blsRunning.set(false);
            }
        }, "astra-bls-coordinator").start();
    }

    public void runModelingAndVettingAsync(
            double bondAlbedo,
            double heatFactor,
            String heatRegime,
            double u1Prior,
            double u2Prior,
            TransitFitConfig.LimbDarkeningFitMode ldMode,
            int supersampleNodes,
            boolean preferIndividualCatalog,
            Consumer<String> statusUpdater,
            DoubleConsumer progressUpdater
    ) {
        AstronomicalDataSet ds = state.getDataset();
        PreprocessedLightCurve prep = state.getPreprocessed();
        BlsCandidate cand = state.getSelectedCandidate();
        if (ds == null || prep == null || cand == null) {
            statusUpdater.accept("Run BLS transit detection and select a candidate first.");
            return;
        }
        if (!state.fitRunning.compareAndSet(false, true)) {
            statusUpdater.accept("Physical transit fit & vetting already running. Wait or click Cancel.");
            return;
        }
        state.fitCancelFlag.set(false);
        Platform.runLater(() -> progressUpdater.accept(0.0));
        statusUpdater.accept("Querying NASA Exoplanet Archive TAP, fitting limb-darkened transit model & vetting...");

        ObservationMetadata meta = ds.getMetadata();
        LightCurve detLc = prep.getDetrendedLightCurve();

        new Thread(() -> {
            try {
                StellarParameters star;
                CatalogPlanetReference matchedPlanet = null;
                if (Double.isFinite(meta.raDegrees()) && Double.isFinite(meta.decDegrees())
                        && (meta.raDegrees() != 0.0 || meta.decDegrees() != 0.0)) {
                    NasaExoplanetTapClient.CatalogLookupResult lookup =
                            tapClient.lookupByObservationMetadata(meta, preferIndividualCatalog);
                    star = lookup.stellarParameters();
                    matchedPlanet = NasaExoplanetTapClient.matchPlanetByPeriod(lookup.systemPlanets(), cand.periodDays());
                } else {
                    star = StellarParameters.nominalSun();
                }

                CharacterizationAssumptions assumptions = new CharacterizationAssumptions(
                        bondAlbedo, heatFactor, heatRegime, true, 20_000, 20260401L);
                PlanetaryCharacterizationEngine charEngine = new PlanetaryCharacterizationEngine();
                PlanetaryCharacterizationResult boxRes = charEngine.characterize(
                        meta.targetId(), cand, star, assumptions, matchedPlanet);

                double arPrior = boxRes.scaledSemiMajorAxisArMonteCarlo().isAvailable()
                        ? boxRes.scaledSemiMajorAxisArMonteCarlo().value() : Double.NaN;
                double arSig = boxRes.scaledSemiMajorAxisArMonteCarlo().isAvailable()
                        ? Math.max(0.15, boxRes.scaledSemiMajorAxisArMonteCarlo().symmetricSigma()) : Double.NaN;

                ExposureIntegrationConfig expCfg = new ExposureIntegrationConfig(
                        meta.exposureDurationSeconds(), supersampleNodes, true, 0.5);
                TransitFitConfig fitCfg = new TransitFitConfig(
                        expCfg, ldMode, u1Prior, u2Prior, 0.08, arPrior, arSig,
                        meta.estimatedThirdLightDilution(), true, 800, 1e-6, 3.5);

                TransitFitResult fitRes = new PhysicalTransitFitter().fit(
                        detLc, cand, fitCfg,
                        p -> Platform.runLater(() -> progressUpdater.accept(p)),
                        state.fitCancelFlag);

                if (state.fitCancelFlag.get()) {
                    Platform.runLater(() -> statusUpdater.accept("Physical transit fit cancelled by user."));
                    return;
                }

                PlanetaryCharacterizationResult physRes = charEngine.characterizeFromPhysicalFit(
                        meta.targetId(), fitRes, star, assumptions, matchedPlanet);
                TransitVettingReport vetRes = new TransitVettingEngine().vetCandidate(
                        detLc, meta, cand, fitRes, physRes);

                Platform.runLater(() -> {
                    state.setModelingAndVettingResults(fitRes, boxRes, physRes, vetRes);
                    statusUpdater.accept(String.format(Locale.US,
                            "Modeling & Vetting complete for %s (%s): Rp = %s | Assessment = %s",
                            meta.targetId(), star.matchedHostname(),
                            physRes.planetRadiusEarthAnalytical().formatWithUncertainty("%.2f"),
                            vetRes.assessmentCategory().getDisplayName()));
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    state.setLastError("Modeling/Vetting Error: " + ex.getMessage());
                    statusUpdater.accept("Modeling/Vetting Error: " + ex.getMessage());
                });
            } finally {
                state.fitRunning.set(false);
            }
        }, "astra-modeling-vetting-worker").start();
    }

    public void exportAsync(String label, ThrowingRunnable exportAction, Consumer<String> onSuccess, Consumer<String> statusUpdater) {
        new Thread(() -> {
            try {
                exportAction.run();
                Platform.runLater(() -> {
                    statusUpdater.accept(label);
                    onSuccess.accept(label);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> statusUpdater.accept("Export Error: " + ex.getMessage()));
            }
        }, "astra-exporter").start();
    }

    @FunctionalInterface
    public interface ThrowingRunnable {
        void run() throws Exception;
    }
}
