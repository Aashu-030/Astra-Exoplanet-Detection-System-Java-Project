package org.astra.desktop;

import javafx.animation.FadeTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.*;
import javafx.scene.text.Font;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.BlsConfig;
import org.astra.core.preprocessing.PreprocessingConfig;
import org.astra.desktop.brand.ElysianBrand;
import org.astra.desktop.observatory.ObservatoryWorkspaceView;
import org.astra.desktop.orbital.OrbitalPlanetModel;
import org.astra.desktop.orbital.OrbitalWorkspaceView;
import org.astra.desktop.service.AstraPersistenceBridge;
import org.astra.desktop.spectra.SpectraWorkspaceView;
import org.astra.desktop.ui.CosmicBackgroundPane;
import org.astra.desktop.service.ScientificAnalysisService;
import org.astra.desktop.state.AstraState;
import org.astra.desktop.ui.AstraComponents;
import org.astra.desktop.ui.PrecisionIntelligenceView;
import org.astra.desktop.views.*;
import org.astra.storage.PersistenceModels;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * ASTRA Astronomical Research Workstation (Phase 4E Professional UI/UX Architecture).
 *
 * <p>Clean modular shell featuring a collapsible navigation sidebar, top contextual header,
 * 7-stage scientific workflow stepper, and 8 specialized dark-theme workspaces backed by
 * {@link AstraState} and {@link ScientificAnalysisService}.
 */
public class AstraDesktopApp extends Application {

    public static final String TITLE = AstraVersion.WINDOW_TITLE;

    private static final int IDX_NEXUS = 0;
    private static final int IDX_DASHBOARD = 1;
    private static final int IDX_DATA_EXPLORER = 2;
    private static final int IDX_SIGNAL = 3;
    private static final int IDX_TRANSIT = 4;
    private static final int IDX_CHAR = 5;
    private static final int IDX_VETTING = 6;
    private static final int IDX_EXPORT = 7;
    private static final int IDX_PLANET_EXPLORER = 8;
    private static final int IDX_SKY_VISION = 9;
    private static final int IDX_ORBITAL = 10;
    private static final int IDX_OBSERVATORY = 11;
    private static final int IDX_SPECTRA = 12;
    private static final int IDX_HORIZON = 13;
    private static final int IDX_SURVEY = 14;
    private static final int IDX_ARCHIVE = 15;
    private static final int IDX_SETTINGS = 16;

    private final AstraState state = new AstraState();
    private final ScientificAnalysisService service = new ScientificAnalysisService(state);

    private Stage primaryStage;
    private VBox sidebar;
    private boolean sidebarCollapsed = false;
    private final List<Button> navButtons = new ArrayList<>();
    private final List<String> navLabels = List.of(
            "NEXUS Home",
            "Analysis Dashboard",
            "Data Explorer",
            "Signal Processing",
            "Transit Detection",
            "Planet Characterization",
            "Modeling & Vetting",
            "Results & Export",
            "Planet Explorer",
            "Sky Vision",
            "ASTRA ORBITAL",
            "ASTRA OBSERVATORY",
            "ASTRA SPECTRA",
            "ASTRA HORIZON",
            "Survey Intelligence",
            "Research Archive",
            "Settings"
    );

    private Label headerWorkspaceTitle;
    private Label headerDivisionTagline;
    private HBox headerBrandSlot;
    private HBox transitActionBox;
    private HBox stepperBar;
    private Label headerTargetBadge;
    private Label headerStatusBadge;
    private Label bottomStatusLabel;
    private int activeWorkspaceIndex = 0;
    private final Map<AstraState.PipelineStep, Label> stepperBadges = new EnumMap<>(AstraState.PipelineStep.class);

    private final StackPane contentHost = new StackPane();
    private final List<Node> views = new ArrayList<>();

    private NexusHomeView nexusHomeView;
    private DashboardView dashboardView;
    private DataExplorerView dataExplorerView;
    private SignalProcessingView signalProcessingView;
    private TransitDetectionView transitDetectionView;
    private PlanetCharacterizationView planetCharacterizationView;
    private TransitModelingVettingView modelingVettingView;
    private ResultsExportView resultsExportView;
    private final AstraPersistenceBridge persistenceBridge = new AstraPersistenceBridge();
    private SkyVisionView skyVisionView;
    private PlanetExplorerView planetExplorerView;
    private SurveyIntelligenceView surveyIntelligenceView;
    private ResearchArchiveView researchArchiveView;
    private PrecisionIntelligenceView precisionIntelligenceView;
    private OrbitalWorkspaceView orbitalWorkspaceView;
    private ObservatoryWorkspaceView observatoryWorkspaceView;
    private SpectraWorkspaceView spectraWorkspaceView;
    private SettingsView settingsView;
    private final CosmicBackgroundPane cosmicBackground = new CosmicBackgroundPane();
    private final org.astra.desktop.runtime.AdaptivePerformanceController performanceController =
            new org.astra.desktop.runtime.AdaptivePerformanceController();
    private org.astra.desktop.runtime.UiResponsivenessWatchdog uiWatchdog;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;
        stage.setTitle(TITLE);
        stage.setMinWidth(1024);
        stage.setMinHeight(600);

        loadNexusFonts();
        uiWatchdog = new org.astra.desktop.runtime.UiResponsivenessWatchdog(
                () -> (activeWorkspaceIndex >= 0 && activeWorkspaceIndex < navLabels.size())
                        ? navLabels.get(activeWorkspaceIndex) : "NEXUS Home");
        initViews();

        BorderPane root = new BorderPane();
        root.setLeft(buildSidebar());
        root.setCenter(buildMainShell());

        List<String> rawArgs = new ArrayList<>();
        for (String a : getParameters().getRaw()) {
            for (String part : a.split(",")) {
                if (!part.isBlank()) {
                    rawArgs.add(part.trim());
                }
            }
        }
        double[] dims = parseSizeArgs(rawArgs, 1440, 880);
        double sceneW = dims[0];
        double sceneH = dims[1];
        StackPane shellRoot = new StackPane(cosmicBackground, root);
        Scene scene = new Scene(shellRoot, sceneW, sceneH);
        var cssUrl = getClass().getResource("/css/astra-dark.css");
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
        boolean quietLaunch = (rawArgs.contains("--verify-and-exit")
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-")))
                && rawArgs.stream().noneMatch(a -> a.startsWith("--capture-startup="));
        if (!quietLaunch && !state.isReducedMotion()) {
            showCinematicStartupOverlay(shellRoot, rawArgs.stream().anyMatch(a -> a.startsWith("--capture-startup=")));
        }
        stage.setScene(scene);
        stage.setWidth(sceneW);
        stage.setHeight(sceneH);
        stage.iconifiedProperty().addListener((o, wasMin, isMin) -> {
            if (isMin) {
                cosmicBackground.onPause();
                if (activeWorkspaceIndex >= 0 && activeWorkspaceIndex < views.size()
                        && views.get(activeWorkspaceIndex) instanceof org.astra.desktop.runtime.WorkspaceLifecycle wl) {
                    wl.onPause();
                }
            } else {
                cosmicBackground.onResume();
                if (activeWorkspaceIndex >= 0 && activeWorkspaceIndex < views.size()
                        && views.get(activeWorkspaceIndex) instanceof org.astra.desktop.runtime.WorkspaceLifecycle wl) {
                    wl.onResume();
                }
            }
        });
        for (String a : rawArgs) {
            if (a.startsWith("--bg-mode=")) {
                try {
                    cosmicBackground.setMode(CosmicBackgroundPane.BackgroundMode.valueOf(
                            a.substring("--bg-mode=".length()).trim().toUpperCase(Locale.ROOT)));
                } catch (Exception ignored) {
                }
            }
        }
        uiWatchdog.start();
        performanceController.addListener(level -> Platform.runLater(() -> {
            if (level >= 1 && cosmicBackground.getMode() == CosmicBackgroundPane.BackgroundMode.CINEMATIC_SKY) {
                cosmicBackground.setMode(CosmicBackgroundPane.BackgroundMode.DEPTH_SKY);
            }
            if (level >= 2) {
                cosmicBackground.setDensityScale(0.65);
            }
        }));
        stage.show();

        state.addListener(this::refreshHeaderAndStepper);
        skyVisionView.addFieldListener(this::refreshHeaderAndStepper);
        boolean openSkyVision = rawArgs.contains("--sky-vision")
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-skyvision="));
        boolean openPlanetExplorer = rawArgs.contains("--planet-explorer")
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-planetexplorer="));
        boolean openSurveyIntelligence = rawArgs.contains("--survey-intelligence")
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-survey="));
        boolean openResearchArchive = rawArgs.contains("--research-archive")
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-archive="));
        boolean openPrecisionIntelligence = rawArgs.contains("--precision-intelligence")
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-precision="));
        boolean openOrbital = rawArgs.contains("--orbital")
                || rawArgs.contains("--orbital-system")
                || rawArgs.contains("--orbital-transit")
                || rawArgs.contains("--orbital-compare")
                || rawArgs.contains("--orbital-atlas")
                || rawArgs.contains("--orbital-atmosphere")
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-orbital"));
        boolean openObservatory = rawArgs.contains("--observatory")
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-observatory="));
        boolean openSpectra = rawArgs.contains("--spectra")
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-spectra="));
        boolean openTransitDetection = rawArgs.contains("--transit-detection")
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-transit-detection="));
        boolean openAnalysisDashboard = rawArgs.contains("--analysis-dashboard")
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-analysis-dashboard="));
        boolean openSettings = rawArgs.contains("--settings")
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-settings="));
        boolean openBrandFamily = rawArgs.stream().anyMatch(a -> a.startsWith("--capture-brand-family="));
        selectWorkspace(openSpectra ? IDX_SPECTRA
                : (openObservatory ? IDX_OBSERVATORY
                : (openOrbital ? IDX_ORBITAL
                : (openPrecisionIntelligence ? IDX_HORIZON
                : (openResearchArchive ? IDX_ARCHIVE
                : (openSurveyIntelligence ? IDX_SURVEY
                : (openPlanetExplorer ? IDX_PLANET_EXPLORER
                : (openSkyVision ? IDX_SKY_VISION
                : (openTransitDetection ? IDX_TRANSIT
                : (openAnalysisDashboard ? IDX_DASHBOARD
                : (openSettings ? IDX_SETTINGS : IDX_NEXUS)))))))))));
        if (openOrbital) {
            if (rawArgs.contains("--orbital-system") || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-orbital-system="))) {
                orbitalWorkspaceView.selectSubTab(1);
            } else if (rawArgs.contains("--orbital-transit") || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-orbital-transit="))) {
                orbitalWorkspaceView.selectSubTab(2);
            } else if (rawArgs.contains("--orbital-compare") || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-orbital-compare="))) {
                orbitalWorkspaceView.selectSubTab(3);
            } else if (rawArgs.contains("--orbital-atlas") || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-orbital-atlas="))) {
                orbitalWorkspaceView.selectSubTab(4);
            } else if (rawArgs.contains("--orbital-atmosphere") || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-orbital-atmosphere="))) {
                orbitalWorkspaceView.selectSubTab(5);
            }
            for (String a : rawArgs) {
                if (a.startsWith("--orbital-quality=")) {
                    try {
                        orbitalWorkspaceView.setGraphicsPreset(
                                org.astra.desktop.orbital.ProceduralPlanetRenderer.GraphicsPreset.valueOf(
                                        a.substring("--orbital-quality=".length()).trim().toUpperCase(Locale.ROOT)));
                    } catch (Exception ignored) {
                    }
                } else if (a.startsWith("--orbital-target=")) {
                    String target = a.substring("--orbital-target=".length()).trim().replace('_', ' ');
                    Platform.runLater(() -> orbitalWorkspaceView.selectPlanetByName(target));
                }
            }
        }
        if (openSurveyIntelligence) {
            surveyIntelligenceView.triggerInitialDiscoveryAsync();
        }
        if (openResearchArchive) {
            researchArchiveView.refreshArchiveAsync();
            final java.util.concurrent.atomic.AtomicBoolean initialSaved = new java.util.concurrent.atomic.AtomicBoolean(false);
            state.addListener(() -> {
                if (state.getVettingReport() != null && initialSaved.compareAndSet(false, true)) {
                    new Thread(() -> {
                        try {
                            var repo = persistenceBridge.getRepository();
                            if (repo.checkHealthAndMigrate().connected()
                                    && repo.listAnalysisSessions("", "ALL", 1).isEmpty()) {
                                persistenceBridge.saveCurrentAnalysis(state, "Kepler-10 Q2 Baseline (KIC 11904151)");
                                repo.setFavoriteTarget("Kepler-10", 285.6794, 50.2413, "KEPLER", 10.96, true, "Primary benchmark transiting super-Earth host");
                                Platform.runLater(() -> researchArchiveView.refreshArchiveAsync());
                            }
                        } catch (Exception ignored) {
                        }
                    }, "astra-initial-archive-seed").start();
                }
            });
        }

        // Lazy startup (Phase 7): load Kepler-10 benchmark automatically ONLY when opening transit/demo workflows
        if (openTransitDetection || openAnalysisDashboard || rawArgs.contains("--offline-demo") || rawArgs.contains("--verify-and-exit")) {
            Path kepler10Q2 = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits");
            if (Files.exists(kepler10Q2)) {
                loadFits(kepler10Q2, true);
            }
        }
        // Sky Vision sample loads lazily inside SkyVisionView.onActivate() when opened

        if (rawArgs.contains("--offline-demo")) {
            activateOfflineDemoMode();
        }
        if (openTransitDetection) {
            runFullPipelineOnCurrentTarget();
        }
        if (openBrandFamily) {
            shellRoot.getChildren().add(buildBrandFamilyShowcaseOverlay());
        }
        boolean verifyAndExit = rawArgs.contains("--verify-and-exit")
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-and-exit="))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-skyvision="))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-planetexplorer="))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-survey="))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-archive="))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-precision="))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-transit-detection="))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-analysis-dashboard="))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-settings="))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-brand-family="))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-orbital"))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-observatory="))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-spectra="))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-dashboard="))
                || rawArgs.stream().anyMatch(a -> a.startsWith("--capture-startup="));
        String screenshotDirArg = rawArgs.stream()
                .filter(a -> a.startsWith("--capture-screenshots=") || a.startsWith("--capture-and-exit=")
                        || a.startsWith("--capture-skyvision=") || a.startsWith("--capture-planetexplorer=")
                        || a.startsWith("--capture-survey=") || a.startsWith("--capture-archive=")
                        || a.startsWith("--capture-precision=")
                        || a.startsWith("--capture-transit-detection=")
                        || a.startsWith("--capture-analysis-dashboard=")
                        || a.startsWith("--capture-settings=")
                        || a.startsWith("--capture-brand-family=")
                        || a.startsWith("--capture-orbital")
                        || a.startsWith("--capture-observatory=")
                        || a.startsWith("--capture-spectra=")
                        || a.startsWith("--capture-dashboard=")
                        || a.startsWith("--capture-startup="))
                .findFirst().orElse(null);

        if (verifyAndExit || screenshotDirArg != null) {
            if (rawArgs.stream().anyMatch(a -> a.startsWith("--capture-skyvision=")
                    || a.startsWith("--capture-planetexplorer=")
                    || a.startsWith("--capture-survey=")
                    || a.startsWith("--capture-archive=")
                    || a.startsWith("--capture-precision=")
                    || a.startsWith("--capture-transit-detection=")
                    || a.startsWith("--capture-analysis-dashboard=")
                    || a.startsWith("--capture-settings=")
                    || a.startsWith("--capture-brand-family=")
                    || a.startsWith("--capture-orbital")
                    || a.startsWith("--capture-observatory=")
                    || a.startsWith("--capture-spectra=")
                    || a.startsWith("--capture-dashboard=")
                    || a.startsWith("--capture-startup="))) {
                String outFile = rawArgs.stream()
                        .filter(a -> a.startsWith("--capture-skyvision=")
                                || a.startsWith("--capture-planetexplorer=")
                                || a.startsWith("--capture-survey=")
                                || a.startsWith("--capture-archive=")
                                || a.startsWith("--capture-precision=")
                                || a.startsWith("--capture-transit-detection=")
                                || a.startsWith("--capture-analysis-dashboard=")
                                || a.startsWith("--capture-settings=")
                                || a.startsWith("--capture-brand-family=")
                                || a.startsWith("--capture-orbital")
                                || a.startsWith("--capture-observatory=")
                                || a.startsWith("--capture-spectra=")
                                || a.startsWith("--capture-dashboard=")
                                || a.startsWith("--capture-startup="))
                        .findFirst().orElse("");
                outFile = outFile.substring(outFile.indexOf('=') + 1);
                final String finalOutFile = outFile;
                new Thread(() -> {
                    try {
                        Thread.sleep(6000);
                        Platform.runLater(() -> {
                            try {
                                WritableImage snap = scene.snapshot(null);
                                int w = (int) snap.getWidth();
                                int h = (int) snap.getHeight();
                                BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                                PixelReader pr = snap.getPixelReader();
                                for (int y = 0; y < h; y++) {
                                    for (int x = 0; x < w; x++) {
                                        bi.setRGB(x, y, pr.getArgb(x, y));
                                    }
                                }
                                Path p = Path.of(finalOutFile);
                                Files.createDirectories(p.getParent());
                                ImageIO.write(bi, "png", p.toFile());
                                System.out.println("SKY_VISION_SCREENSHOT_SAVED: " + p
                                        + " | STAGE_SIZE=" + (int) stage.getWidth() + "x" + (int) stage.getHeight()
                                        + " | SCENE_SIZE=" + w + "x" + h);
                            } catch (Exception ex) {
                                ex.printStackTrace();
                            } finally {
                                Platform.exit();
                            }
                        });
                    } catch (InterruptedException ignored) {
                    }
                }, "astra-skyvision-snap").start();
            } else {
                runAutomatedVerification(scene, verifyAndExit, screenshotDirArg);
            }
        }
    }

    private void initViews() {
        nexusHomeView = new NexusHomeView();
        nexusHomeView.setOnNavigateWorkspace(key -> {
            switch (key) {
                case "orbital" -> selectWorkspace(IDX_ORBITAL);
                case "observatory" -> selectWorkspace(IDX_OBSERVATORY);
                case "spectra" -> selectWorkspace(IDX_SPECTRA);
                case "horizon" -> selectWorkspace(IDX_HORIZON);
                case "precision" -> selectWorkspace(IDX_DASHBOARD);
                case "skyvision" -> selectWorkspace(IDX_SKY_VISION);
                case "survey" -> selectWorkspace(IDX_SURVEY);
                case "archive" -> selectWorkspace(IDX_ARCHIVE);
                default -> selectWorkspace(IDX_NEXUS);
            }
        });
        nexusHomeView.setOnOpenPlanetInOrbital(model -> {
            orbitalWorkspaceView.explorePlanet(model);
            selectWorkspace(IDX_ORBITAL);
        });
        nexusHomeView.setOnSearchObservatory(q -> {
            observatoryWorkspaceView.searchTarget(q);
            selectWorkspace(IDX_OBSERVATORY);
        });
        nexusHomeView.setOnSearchSpectra(q -> {
            spectraWorkspaceView.selectTargetByName(q);
            selectWorkspace(IDX_SPECTRA);
        });
        nexusHomeView.setOnRandomWorld(() -> {
            orbitalWorkspaceView.triggerRandomWorld();
            selectWorkspace(IDX_ORBITAL);
        });

        dashboardView = new DashboardView(
                state,
                this::openFitsDialog,
                this::openCsvDialog,
                () -> loadFits(Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits"), true),
                () -> loadFits(Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr010666592-2009131105131_llc.fits"), true),
                () -> loadFits(Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011446443-2009131105131_llc.fits"), true),
                this::runFullPipelineOnCurrentTarget,
                () -> selectWorkspace(IDX_DATA_EXPLORER)
        );
        dataExplorerView = new DataExplorerView(state, () -> selectWorkspace(IDX_SIGNAL));
        signalProcessingView = new SignalProcessingView(state, service, this::setStatus, () -> selectWorkspace(IDX_TRANSIT));
        transitDetectionView = new TransitDetectionView(
                state, service, this::setStatus,
                midBjd -> {
                    dataExplorerView.zoomToTimestamp(midBjd);
                    selectWorkspace(IDX_DATA_EXPLORER);
                },
                () -> {
                    runModelingAndVetting();
                    selectWorkspace(IDX_VETTING);
                }
        );
        planetCharacterizationView = new PlanetCharacterizationView(state, this::runModelingAndVetting, () -> selectWorkspace(IDX_VETTING));
        modelingVettingView = new TransitModelingVettingView(state, this::runModelingAndVetting, () -> selectWorkspace(IDX_EXPORT));
        resultsExportView = new ResultsExportView(state, service, () -> primaryStage, this::setStatus);
        skyVisionView = new SkyVisionView(
                state,
                () -> primaryStage,
                this::setStatus,
                fitsPath -> {
                    loadFits(fitsPath, true);
                    selectWorkspace(IDX_DATA_EXPLORER);
                }
        );
        skyVisionView.setPersistenceBridge(persistenceBridge);
        planetExplorerView = new PlanetExplorerView(
                () -> primaryStage,
                this::setStatus,
                fitsPath -> {
                    loadFits(fitsPath, true);
                    selectWorkspace(IDX_DATA_EXPLORER);
                }
        );
        surveyIntelligenceView = new SurveyIntelligenceView(
                () -> primaryStage,
                () -> skyVisionView != null ? skyVisionView.getCurrentResult() : null,
                this::setStatus,
                fitsPath -> {
                    loadFits(fitsPath, true);
                    selectWorkspace(IDX_DATA_EXPLORER);
                }
        );
        surveyIntelligenceView.setPersistenceBridge(persistenceBridge);
        researchArchiveView = new ResearchArchiveView(
                persistenceBridge,
                state,
                () -> primaryStage,
                this::setStatus,
                this::reopenSavedAnalysis,
                this::reopenSavedSkyField,
                this::reopenSavedSurvey
        );
        precisionIntelligenceView = new PrecisionIntelligenceView(
                org.astra.storage.DbConfig.fromEnvironment(),
                new org.astra.storage.StorageQuotaManager());
        orbitalWorkspaceView = new OrbitalWorkspaceView(state, () -> primaryStage);
        observatoryWorkspaceView = new ObservatoryWorkspaceView();
        spectraWorkspaceView = new SpectraWorkspaceView();

        dashboardView.setOnCosmosAction(act -> {
            switch (act) {
                case "ORBITAL" -> selectWorkspace(IDX_ORBITAL);
                case "RANDOM_WORLD" -> {
                    orbitalWorkspaceView.triggerRandomWorld();
                    selectWorkspace(IDX_ORBITAL);
                }
                case "OBSERVATORY" -> selectWorkspace(IDX_OBSERVATORY);
                case "SPECTRA" -> selectWorkspace(IDX_SPECTRA);
                case "STAR_ATLAS" -> {
                    orbitalWorkspaceView.selectSubTab(4);
                    selectWorkspace(IDX_ORBITAL);
                }
                case "SKY_VISION" -> selectWorkspace(IDX_SKY_VISION);
                case "ARCHIVE" -> selectWorkspace(IDX_ARCHIVE);
            }
        });

        observatoryWorkspaceView.setOnCompareInOrbital(m -> {
            orbitalWorkspaceView.explorePlanet(m);
            selectWorkspace(IDX_ORBITAL);
        });
        observatoryWorkspaceView.setOnOpenInSpectra(t -> {
            spectraWorkspaceView.selectTargetByName(t);
            selectWorkspace(IDX_SPECTRA);
        });
        spectraWorkspaceView.setOnOpenInOrbital(m -> {
            orbitalWorkspaceView.explorePlanet(m);
            selectWorkspace(IDX_ORBITAL);
        });
        orbitalWorkspaceView.setOnOpenSpectra(t -> {
            spectraWorkspaceView.selectTargetByName(t);
            selectWorkspace(IDX_SPECTRA);
        });
        orbitalWorkspaceView.setOnOpenObservatory(t -> {
            observatoryWorkspaceView.searchTarget(t);
            selectWorkspace(IDX_OBSERVATORY);
        });

        refreshCosmosDashboardTelemetryAsync();
        planetExplorerView.setOnExploreOrbital(model -> {
            orbitalWorkspaceView.explorePlanet(model);
            selectWorkspace(IDX_ORBITAL);
        });
        skyVisionView.setOnExploreOrbital(model -> {
            orbitalWorkspaceView.explorePlanet(model);
            selectWorkspace(IDX_ORBITAL);
        });
        transitDetectionView.setOnExploreOrbital(model -> {
            orbitalWorkspaceView.explorePlanet(model);
            selectWorkspace(IDX_ORBITAL);
        });
        surveyIntelligenceView.setOnExploreOrbital(model -> {
            orbitalWorkspaceView.explorePlanet(model);
            selectWorkspace(IDX_ORBITAL);
        });
        researchArchiveView.setOnExploreOrbital(model -> {
            orbitalWorkspaceView.explorePlanet(model);
            selectWorkspace(IDX_ORBITAL);
        });
        settingsView = new SettingsView(
                state,
                cosmicBackground,
                performanceController,
                uiWatchdog,
                () -> (activeWorkspaceIndex >= 0 && activeWorkspaceIndex < navLabels.size())
                        ? navLabels.get(activeWorkspaceIndex) : "NEXUS Home");

        views.addAll(List.of(
                nexusHomeView,
                dashboardView, dataExplorerView, signalProcessingView, transitDetectionView,
                planetCharacterizationView, modelingVettingView, resultsExportView,
                planetExplorerView, skyVisionView, orbitalWorkspaceView, observatoryWorkspaceView,
                spectraWorkspaceView, precisionIntelligenceView, surveyIntelligenceView,
                researchArchiveView, settingsView
        ));
        contentHost.getChildren().addAll(views);
    }

    private VBox buildSidebar() {
        sidebar = new VBox(4);
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(248);
        sidebar.setMinWidth(68);
        sidebar.setPadding(new Insets(14, 12, 14, 12));

        // Brand Header + Collapse Toggle (AETHER larger, clearer ELYSIAN wordmark)
        HBox brandRow = new HBox(8);
        brandRow.setAlignment(Pos.CENTER_LEFT);
        brandRow.setPadding(new Insets(2, 4, 12, 4));

        Node compactLogo = ElysianBrand.createCompactIcon(ElysianBrand.Division.GENERAL, 26);
        compactLogo.setVisible(false);
        compactLogo.setManaged(false);
        Node fullWordmark = ElysianBrand.createWordmark(ElysianBrand.Division.GENERAL, 162);
        Label brandSub = new Label(ElysianBrand.Division.GENERAL.tagline());
        brandSub.getStyleClass().add("brand-subtitle");
        brandSub.setStyle("-fx-font-size: 9.5px; -fx-letter-spacing: 1.6px; -fx-text-fill: #C4B5FD;");
        VBox brandText = new VBox(3, fullWordmark, brandSub);
        brandText.setStyle("-fx-cursor: hand;");
        brandText.setOnMouseClicked(e -> selectWorkspace(IDX_NEXUS));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        List<Label> groupLabels = new ArrayList<>();
        Button collapseBtn = new Button("◀");
        collapseBtn.getStyleClass().add("btn-tertiary");
        collapseBtn.setMinWidth(Region.USE_PREF_SIZE);
        collapseBtn.setPadding(new Insets(4, 7, 4, 7));
        collapseBtn.setOnAction(e -> {
            sidebarCollapsed = !sidebarCollapsed;
            sidebar.setPrefWidth(sidebarCollapsed ? 68 : 248);
            brandText.setVisible(!sidebarCollapsed);
            brandText.setManaged(!sidebarCollapsed);
            compactLogo.setVisible(sidebarCollapsed);
            compactLogo.setManaged(sidebarCollapsed);
            collapseBtn.setText(sidebarCollapsed ? "▶" : "◀");
            for (Label gl : groupLabels) {
                gl.setVisible(!sidebarCollapsed);
                gl.setManaged(!sidebarCollapsed);
            }
            for (int i = 0; i < navButtons.size(); i++) {
                navButtons.get(i).setText(sidebarCollapsed ? "" : navLabels.get(i));
            }
        });

        brandRow.getChildren().addAll(compactLogo, brandText, spacer, collapseBtn);
        sidebar.getChildren().add(brandRow);

        String[] icons = {
                AstraComponents.ICON_DASHBOARD,    // 0: NEXUS Home
                AstraComponents.ICON_DASHBOARD,    // 1: Analysis Dashboard
                AstraComponents.ICON_EXPLORER,     // 2: Data Explorer
                AstraComponents.ICON_PREPROCESS,   // 3: Signal Processing
                AstraComponents.ICON_DETECTION,    // 4: Transit Detection
                AstraComponents.ICON_CHARACTERIZE, // 5: Planet Characterization
                AstraComponents.ICON_VETTING,      // 6: Modeling & Vetting
                AstraComponents.ICON_EXPORT,       // 7: Results & Export
                AstraComponents.ICON_CHARACTERIZE, // 8: Planet Explorer
                AstraComponents.ICON_SKY_VISION,   // 9: Sky Vision
                AstraComponents.ICON_SKY_VISION,   // 10: ASTRA ORBITAL
                AstraComponents.ICON_EXPLORER,     // 11: ASTRA OBSERVATORY
                AstraComponents.ICON_PREPROCESS,   // 12: ASTRA SPECTRA
                AstraComponents.ICON_DETECTION,    // 13: ASTRA HORIZON
                AstraComponents.ICON_VETTING,      // 14: Survey Intelligence
                AstraComponents.ICON_EXPORT,       // 15: Research Archive
                AstraComponents.ICON_SETTINGS      // 16: Settings
        };
        String[] iconColors = {
                "#C4B5FD", "#34D399", "#34D399", "#34D399", "#34D399", "#34D399", "#34D399", "#34D399",
                "#A78BFA", "#6366F1", "#A78BFA", "#FB923C", "#22D3EE",
                "#D97706", "#14B8A6", "#D4AF77", "#94A3B8"
        };

        VBox navList = new VBox(3);
        for (int i = 0; i < navLabels.size(); i++) {
            String grp = switch (i) {
                case IDX_NEXUS -> "HOME";
                case IDX_DASHBOARD -> "SCIENTIFIC ANALYSIS";
                case IDX_PLANET_EXPLORER -> "ASTRONOMICAL EXPLORATION";
                case IDX_HORIZON -> "RESEARCH INFRASTRUCTURE";
                case IDX_SETTINGS -> "SYSTEM";
                default -> null;
            };
            if (grp != null) {
                Label grpLbl = new Label(grp);
                grpLbl.getStyleClass().add("nav-group-label");
                grpLbl.setPadding(new Insets(i == 0 ? 2 : 8, 6, 2, 6));
                groupLabels.add(grpLbl);
                navList.getChildren().add(grpLbl);
            }
            final int idx = i;
            Button btn = new Button(navLabels.get(i), AstraComponents.svgIcon(icons[i], 15, iconColors[i]));
            btn.setGraphicTextGap(10);
            btn.setMaxWidth(Double.MAX_VALUE);
            btn.setPadding(new Insets(6, 10, 6, 10));
            btn.getStyleClass().add("nav-button");
            btn.setTooltip(new Tooltip(navLabels.get(i)));
            btn.setOnAction(e -> selectWorkspace(idx));
            navButtons.add(btn);
            navList.getChildren().add(btn);
        }

        ScrollPane navScroll = new ScrollPane(navList);
        navScroll.setFitToWidth(true);
        navScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        navScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        VBox.setVgrow(navScroll, Priority.ALWAYS);

        Label verLbl = new Label(AstraVersion.SIDEBAR_VERSION_BADGE);
        verLbl.getStyleClass().add("brand-subtitle");
        verLbl.setPadding(new Insets(8, 6, 0, 6));
        sidebar.getChildren().addAll(navScroll, verLbl);
        return sidebar;
    }

    private BorderPane buildMainShell() {
        BorderPane shell = new BorderPane();

        // Context-Aware Top Header
        HBox header = new HBox(12);
        header.getStyleClass().add("top-header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(10, 18, 10, 18));

        headerBrandSlot = new HBox();
        headerBrandSlot.setAlignment(Pos.CENTER_LEFT);

        headerWorkspaceTitle = new Label("NEXUS Home");
        headerWorkspaceTitle.getStyleClass().add("workspace-title");

        headerDivisionTagline = new Label("YOUR GATEWAY TO THE UNIVERSE");
        headerDivisionTagline.setStyle("-fx-font-size: 10.5px; -fx-text-fill: #8E9BAE; -fx-letter-spacing: 1.2px;");

        VBox titleCol = new VBox(1, headerWorkspaceTitle, headerDivisionTagline);
        titleCol.setAlignment(Pos.CENTER_LEFT);

        headerTargetBadge = AstraComponents.badge("No Target", "badge-neutral");
        headerStatusBadge = AstraComponents.badge("Idle", "badge-info");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button importBtn = new Button("Import FITS");
        importBtn.getStyleClass().add("btn-secondary");
        importBtn.setMinWidth(Region.USE_PREF_SIZE);
        importBtn.setOnAction(e -> openFitsDialog());

        Button demoBtn = new Button("Offline Demo");
        demoBtn.getStyleClass().add("btn-tertiary");
        demoBtn.setMinWidth(Region.USE_PREF_SIZE);
        demoBtn.setTooltip(new Tooltip("Load verified cached Kepler-10, Kepler-90 Sky Vision & Kepler-11 Survey offline"));
        demoBtn.setOnAction(e -> activateOfflineDemoMode());

        Button saveBtn = new Button("Save Session");
        saveBtn.getStyleClass().add("btn-secondary");
        saveBtn.setMinWidth(Region.USE_PREF_SIZE);
        saveBtn.setOnAction(e -> saveCurrentSessionAsync());

        Button runBtn = new Button("Run Full Analysis");
        runBtn.getStyleClass().add("btn-primary");
        runBtn.setMinWidth(Region.USE_PREF_SIZE);
        runBtn.setOnAction(e -> runFullPipelineOnCurrentTarget());

        transitActionBox = new HBox(8, demoBtn, importBtn, saveBtn, runBtn);
        transitActionBox.setAlignment(Pos.CENTER_RIGHT);

        header.getChildren().addAll(headerBrandSlot, titleCol, headerTargetBadge, headerStatusBadge, spacer, transitActionBox);

        // Workflow Stepper Bar (shown ONLY inside Scientific Analysis workflow indices 1..7)
        stepperBar = new HBox(8);
        stepperBar.getStyleClass().add("stepper-bar");
        stepperBar.setAlignment(Pos.CENTER_LEFT);
        stepperBar.setPadding(new Insets(7, 18, 7, 18));
        AstraState.PipelineStep[] steps = AstraState.PipelineStep.values();
        for (int i = 0; i < steps.length; i++) {
            AstraState.PipelineStep step = steps[i];
            Label pill = AstraComponents.badge(step.getLabel(), "badge-neutral");
            stepperBadges.put(step, pill);
            stepperBar.getChildren().add(pill);
            if (i < steps.length - 1) {
                Label arrow = new Label("→");
                arrow.setStyle("-fx-text-fill: #475569; -fx-font-weight: bold;");
                stepperBar.getChildren().add(arrow);
            }
        }

        VBox topStack = new VBox(header, stepperBar);
        shell.setTop(topStack);
        contentHost.setMinSize(0, 0);
        shell.setCenter(contentHost);

        // Bottom Status Bar
        HBox statusBar = new HBox(10);
        statusBar.getStyleClass().add("status-bar");
        statusBar.setPadding(new Insets(5, 18, 5, 18));
        bottomStatusLabel = new Label("Ready. Explore ASTRA NEXUS or import a NASA Kepler/TESS FITS or CSV light curve.");
        bottomStatusLabel.setStyle("-fx-text-fill: #34D399; -fx-font-size: 11.5px;");
        statusBar.getChildren().add(bottomStatusLabel);
        shell.setBottom(statusBar);

        return shell;
    }

    @Override
    public void stop() {
        if (uiWatchdog != null) uiWatchdog.stop();
        cosmicBackground.dispose();
        if (orbitalWorkspaceView != null) orbitalWorkspaceView.dispose();
        org.astra.desktop.runtime.AstraTaskManager.getInstance().shutdown();
    }

    private void selectWorkspace(int index) {
        this.activeWorkspaceIndex = index;
        for (int i = 0; i < views.size(); i++) {
            boolean active = (i == index);
            Node view = views.get(i);
            boolean wasVisible = view.isVisible();
            view.setVisible(active);
            view.setManaged(active);
            if (view instanceof org.astra.desktop.runtime.WorkspaceLifecycle wl) {
                if (active) wl.onActivate();
                else if (wasVisible) wl.onDeactivate();
            }
            navButtons.get(i).getStyleClass().remove("nav-button-active");
            if (active) {
                navButtons.get(i).getStyleClass().add("nav-button-active");
                headerWorkspaceTitle.setText(navLabels.get(i));
                if (view == settingsView) {
                    settingsView.refreshDiagnostics();
                }
                if (!state.isReducedMotion()) {
                    view.setOpacity(0.0);
                    FadeTransition ft = new FadeTransition(Duration.millis(140), view);
                    ft.setFromValue(0.0);
                    ft.setToValue(1.0);
                    ft.play();
                } else {
                    view.setOpacity(1.0);
                }
            }
        }
        cosmicBackground.nudgeWorkspaceParallax(index);
        updateBackgroundPaletteForWorkspace(index);
        refreshHeaderAndStepper();
    }

    private void updateBackgroundPaletteForWorkspace(int idx) {
        ElysianBrand.Division div = switch (idx) {
            case IDX_NEXUS -> ElysianBrand.Division.NEXUS;
            case IDX_DASHBOARD, IDX_DATA_EXPLORER, IDX_SIGNAL, IDX_TRANSIT, IDX_CHAR, IDX_VETTING, IDX_EXPORT -> ElysianBrand.Division.PRECISION;
            case IDX_SKY_VISION -> ElysianBrand.Division.SKY_VISION;
            case IDX_ORBITAL, IDX_PLANET_EXPLORER -> ElysianBrand.Division.ORBITAL;
            case IDX_OBSERVATORY -> ElysianBrand.Division.OBSERVATORY;
            case IDX_SPECTRA -> ElysianBrand.Division.SPECTRA;
            case IDX_HORIZON -> ElysianBrand.Division.HORIZON;
            case IDX_SURVEY -> ElysianBrand.Division.SURVEY_INTELLIGENCE;
            case IDX_ARCHIVE -> ElysianBrand.Division.RESEARCH_ARCHIVE;
            default -> ElysianBrand.Division.GENERAL;
        };
        boolean isTransitWorkflow = (idx >= IDX_DASHBOARD && idx <= IDX_EXPORT);
        if (stepperBar != null) {
            stepperBar.setVisible(isTransitWorkflow);
            stepperBar.setManaged(isTransitWorkflow);
        }
        if (transitActionBox != null) {
            transitActionBox.setVisible(isTransitWorkflow);
            transitActionBox.setManaged(isTransitWorkflow);
        }
        if (headerBrandSlot != null) {
            headerBrandSlot.getChildren().setAll(ElysianBrand.createWordmark(div, 94));
        }
        if (headerWorkspaceTitle != null) {
            headerWorkspaceTitle.setText(navLabels.get(idx));
            headerWorkspaceTitle.setStyle("-fx-text-fill: " + div.stop0() + ";");
            headerWorkspaceTitle.setTooltip(new Tooltip(div.title() + " — " + div.tagline()));
        }
        if (headerDivisionTagline != null) {
            headerDivisionTagline.setText(div.title() + "  •  " + div.tagline());
        }
        cosmicBackground.setWorkspacePalette(
                javafx.scene.paint.Color.web(div.stop0()),
                javafx.scene.paint.Color.web(div.stop100()),
                javafx.scene.paint.Color.web(div.stop48())
        );
    }

    private void refreshCosmosDashboardTelemetryAsync() {
        new Thread(() -> {
            long stars = 0L;
            int savedSessions = 0;
            int candidates = 0;
            boolean dbOk = false;
            List<String> recentItems = new ArrayList<>();
            try {
                var cfg = org.astra.storage.DbConfig.fromEnvironment();
                if (cfg.isConfigured()) {
                    try (var conn = cfg.openConnection()) {
                        conn.setReadOnly(true);
                        try (var ps = conn.prepareStatement(
                                "SELECT CASE WHEN reltuples > 0 THEN reltuples::bigint ELSE (SELECT COUNT(*) FROM stellar_sources) END FROM pg_class WHERE relname = 'stellar_sources'")) {
                            ps.setQueryTimeout(4);
                            try (var rs = ps.executeQuery()) {
                                if (rs.next()) {
                                    stars = rs.getLong(1);
                                    dbOk = true;
                                }
                            }
                        }
                        try (var ps = conn.prepareStatement("SELECT COUNT(*) FROM analysis_sessions");
                             var rs = ps.executeQuery()) {
                            if (rs.next()) savedSessions = rs.getInt(1);
                        } catch (Exception ignored) {
                        }
                        try (var ps = conn.prepareStatement("SELECT COUNT(*) FROM transit_candidates");
                             var rs = ps.executeQuery()) {
                            if (rs.next()) candidates = rs.getInt(1);
                        } catch (Exception ignored) {
                        }
                        try (var ps = conn.prepareStatement(
                                "SELECT session_name, target_id, mission, stage, updated_at FROM analysis_sessions ORDER BY updated_at DESC LIMIT 5");
                             var rs = ps.executeQuery()) {
                            while (rs.next()) {
                                recentItems.add(String.format(Locale.US, "Session: %s  |  Target: %s (%s)  |  Stage: %s",
                                        rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)));
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            String freeStr = "—";
            try {
                double freeGb = java.nio.file.Files.getFileStore(java.nio.file.Path.of("C:\\")).getUsableSpace()
                        / (1024.0 * 1024.0 * 1024.0);
                freeStr = String.format(Locale.US, "%.2f GB Free", freeGb);
            } catch (Exception ignored) {
            }
            final long finalStars = stars;
            final int finalSessions = savedSessions;
            final int finalCandidates = candidates;
            final boolean finalDb = dbOk;
            final String finalFree = freeStr;
            final List<String> finalRecent = recentItems;
            Platform.runLater(() -> {
                dashboardView.updateLiveCosmosTelemetry(finalStars, 6470, finalFree + " (25 GiB Ceiling)", finalDb);
                if (nexusHomeView != null) {
                    nexusHomeView.updateLiveTelemetry(finalStars, 6470, finalSessions, finalCandidates, finalFree, finalDb, finalRecent);
                }
            });
        }, "astra-nexus-telemetry").start();
    }

    private void showCinematicStartupOverlay(StackPane centerHost, boolean holdForCapture) {
        if (centerHost == null) {
            return;
        }
        VBox splash = new VBox(18);
        splash.setAlignment(Pos.CENTER);
        splash.setStyle("-fx-background-color: #05070D;");
        VBox banner = ElysianBrand.createBrandBanner(ElysianBrand.Division.GENERAL, 320, true);
        Label initLbl = new Label("Initializing verified scientific pipelines & PostgreSQL catalog...");
        initLbl.setStyle("-fx-text-fill: #778397; -fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11px;");
        Button skipBtn = new Button("Skip Intro");
        skipBtn.getStyleClass().add("btn-secondary");
        splash.getChildren().addAll(banner, initLbl, skipBtn);
        centerHost.getChildren().add(splash);

        if (holdForCapture) {
            skipBtn.setOnAction(e -> centerHost.getChildren().remove(splash));
            return;
        }

        banner.setOpacity(0.0);
        FadeTransition fadeIn = new FadeTransition(Duration.millis(650), banner);
        fadeIn.setFromValue(0.0);
        fadeIn.setToValue(1.0);
        fadeIn.play();

        FadeTransition fadeOut = new FadeTransition(Duration.millis(500), splash);
        fadeOut.setDelay(Duration.millis(1450));
        fadeOut.setFromValue(1.0);
        fadeOut.setToValue(0.0);
        fadeOut.setOnFinished(e -> centerHost.getChildren().remove(splash));
        fadeOut.play();

        skipBtn.setOnAction(e -> {
            fadeIn.stop();
            fadeOut.stop();
            centerHost.getChildren().remove(splash);
        });
        splash.setOnMouseClicked(e -> skipBtn.fire());
    }

    private javafx.scene.Node buildBrandFamilyShowcaseOverlay() {
        VBox page = new VBox(20);
        page.setAlignment(Pos.CENTER);
        page.setPadding(new Insets(28, 36, 28, 36));
        page.setStyle("-fx-background-color: #05070D;");

        Label header = new Label("ASTRA ELYSIAN — OFFICIAL BRAND FAMILY & 10-DIVISION ARCHITECTURE");
        header.setStyle("-fx-font-size: 16px; -fx-font-weight: 700; -fx-text-fill: #F5F7FA; -fx-letter-spacing: 2.2px;");
        Label sub = new Label("ASTRONOMICAL SIGNAL & TRANSIT RESEARCH ANALYZER  •  MIDNIGHT BLACK DESIGN SYSTEM (#05070D)");
        sub.setStyle("-fx-font-size: 11px; -fx-text-fill: #8E9BAE; -fx-letter-spacing: 1.4px;");

        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(16);
        grid.setVgap(16);
        grid.setAlignment(Pos.CENTER);

        ElysianBrand.Division[] divs = ElysianBrand.Division.values();
        for (int i = 0; i < divs.length; i++) {
            ElysianBrand.Division div = divs[i];
            VBox card = new VBox(10);
            card.setAlignment(Pos.CENTER);
            card.setPadding(new Insets(18, 16, 18, 16));
            card.setPrefWidth(250);
            card.setPrefHeight(175);
            card.setStyle("-fx-background-color: #090B12; -fx-background-radius: 12; "
                    + "-fx-border-color: " + div.stop0() + "55; -fx-border-radius: 12; -fx-border-width: 1;");
            VBox banner = ElysianBrand.createBrandBanner(div, 185, div == ElysianBrand.Division.GENERAL);
            Label stops = new Label(div.stop0() + " → " + div.stop100());
            stops.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 10px; -fx-text-fill: #6D7A8E;");
            card.getChildren().addAll(banner, stops);
            grid.add(card, i % 5, i / 5);
        }

        page.getChildren().addAll(header, sub, grid);
        return page;
    }

    private void loadNexusFonts() {
        String[] fontFiles = {"/fonts/SpaceGrotesk.ttf", "/fonts/Inter.ttf", "/fonts/JetBrainsMono.ttf"};
        for (String path : fontFiles) {
            try (var is = getClass().getResourceAsStream(path)) {
                if (is != null) {
                    Font.loadFont(is, 14);
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static double[] parseSizeArgs(List<String> args, double defW, double defH) {
        for (String a : args) {
            if (a.startsWith("--size=")) {
                String[] parts = a.substring("--size=".length()).toLowerCase(Locale.ROOT).split("x");
                if (parts.length == 2) {
                    try {
                        return new double[]{Double.parseDouble(parts[0]), Double.parseDouble(parts[1])};
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return new double[]{parseArgDouble(args, "--width=", defW), parseArgDouble(args, "--height=", defH)};
    }

    private static double parseArgDouble(List<String> args, String prefix, double def) {
        String propName = "astra." + prefix.replace("--", "").replace("=", "");
        String propVal = System.getProperty(propName);
        if (propVal != null && !propVal.isBlank()) {
            try {
                return Double.parseDouble(propVal.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        for (String a : args) {
            if (a.startsWith(prefix)) {
                try {
                    return Double.parseDouble(a.substring(prefix.length()));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return def;
    }

    private void openFitsDialog() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Open Kepler/TESS FITS Light Curve");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("FITS Files", "*.fits", "*.fits.gz"));
        File f = fc.showOpenDialog(primaryStage);
        if (f != null) loadFits(f.toPath(), false);
    }

    private void openCsvDialog() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Open CSV Light Curve");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv", "*.txt"));
        File f = fc.showOpenDialog(primaryStage);
        if (f != null) {
            service.loadCsvAsync(f.toPath(), signalProcessingView.buildConfig(), this::setStatus, null);
        }
    }

    private void loadFits(Path path, boolean autoRunFullPipeline) {
        state.setSourceFilePath(path);
        service.loadFitsAsync(path, signalProcessingView.buildConfig(), autoRunFullPipeline,
                transitDetectionView.buildConfig(), this::setStatus, null);
    }

    private void activateOfflineDemoMode() {
        Path kepler10Q2 = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits");
        if (Files.exists(kepler10Q2)) {
            loadFits(kepler10Q2, true);
        }
        Path k90 = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler90_field_dss2_red.fits");
        if (Files.exists(k90)) {
            skyVisionView.loadAndAnalyzePath(k90);
        }
        if (surveyIntelligenceView != null) {
            surveyIntelligenceView.loadOfflineDemoSurvey();
        }
        if (researchArchiveView != null) {
            researchArchiveView.refreshArchiveAsync();
        }
        setStatus("OFFLINE DEMO MODE ACTIVE: Loaded cached Kepler-10, Kepler-90 Sky Vision & Kepler-11 Survey.");
    }

    private void saveCurrentSessionAsync() {
        if (state.getDataset() == null) {
            setStatus("Import an observation before saving an analysis session.");
            return;
        }
        setStatus("Saving analysis session to PostgreSQL...");
        Thread t = new Thread(() -> {
            try {
                String id = persistenceBridge.saveCurrentAnalysis(state, null);
                Platform.runLater(() -> {
                    setStatus("Saved analysis session to PostgreSQL (ID=" + id.substring(0, 8) + ")");
                    if (researchArchiveView != null) researchArchiveView.refreshArchiveAsync();
                });
            } catch (Exception ex) {
                Platform.runLater(() -> setStatus("Save failed (DB unavailable?): " + ex.getMessage()));
            }
        }, "astra-save-session");
        t.setDaemon(true);
        t.start();
    }

    private void reopenSavedAnalysis(PersistenceModels.SavedAnalysisSession session) {
        if (session.cachedFilePath() != null && Files.isRegularFile(Path.of(session.cachedFilePath()))) {
            loadFits(Path.of(session.cachedFilePath()), true);
            selectWorkspace(0);
            setStatus("Reopened saved session '" + session.sessionName() + "' (SHA-256 verified cached FITS)");
        } else {
            selectWorkspace(10);
            setStatus("Saved session '" + session.sessionName() + "' restored in inspector (external FITS not in cache)");
        }
    }

    private void reopenSavedSkyField(PersistenceModels.SavedSkyField field) {
        if (field.cachedFilePath() != null && Files.isRegularFile(Path.of(field.cachedFilePath()))) {
            skyVisionView.loadAndAnalyzePath(Path.of(field.cachedFilePath()));
            selectWorkspace(7);
            setStatus("Reopened saved Sky Vision field '" + field.imageName() + "'");
        } else {
            setStatus("Cached image file unavailable for '" + field.imageName() + "'");
        }
    }

    private void reopenSavedSurvey(PersistenceModels.SavedSurveyRecord survey) {
        surveyIntelligenceView.loadSavedSurveyCoordinates(
                survey.regionName(), survey.centerRaDeg(), survey.centerDecDeg(),
                survey.radiusDeg(), survey.missionFilter());
        selectWorkspace(9);
        setStatus("Reopened survey '" + survey.regionName() + "' in Survey Intelligence");
    }

    private void runFullPipelineOnCurrentTarget() {
        if (state.getPreprocessed() == null) {
            setStatus("Import a FITS or CSV dataset first.");
            return;
        }
        service.runBlsSearchAsync(transitDetectionView.buildConfig(), this::setStatus, p -> {},
                this::runModelingAndVetting);
    }

    private void runModelingAndVetting() {
        try {
            service.runModelingAndVettingAsync(
                    planetCharacterizationView.getBondAlbedo(),
                    planetCharacterizationView.getHeatRedistributionFactor(),
                    planetCharacterizationView.getHeatRedistributionRegime(),
                    modelingVettingView.getU1Prior(),
                    modelingVettingView.getU2Prior(),
                    modelingVettingView.getLimbDarkeningMode(),
                    modelingVettingView.getSupersampleNodes(),
                    planetCharacterizationView.isPreferIndividualCatalog(),
                    this::setStatus,
                    p -> modelingVettingView.getFitProgressBar().setProgress(p)
            );
        } catch (Exception ex) {
            setStatus("Invalid modeling/characterization parameter: " + ex.getMessage());
        }
    }

    private void refreshHeaderAndStepper() {
        if (headerTargetBadge == null || headerStatusBadge == null) return;
        if (activeWorkspaceIndex == 7 && skyVisionView != null) {
            headerTargetBadge.setText("SKY FIELD: " + skyVisionView.getActiveFieldBadgeText());
            headerTargetBadge.getStyleClass().setAll(skyVisionView.hasValidWcsLoaded() ? "badge-info" : "badge-neutral");
            headerStatusBadge.setText(skyVisionView.hasValidWcsLoaded() ? "WCS Verified" : "Awaiting WCS");
            headerStatusBadge.getStyleClass().setAll(skyVisionView.hasValidWcsLoaded() ? "badge-success" : "badge-warning");
        } else {
            AstronomicalDataSet ds = state.getDataset();
            if (ds != null) {
                headerTargetBadge.setText("TRANSIT: " + ds.getMetadata().targetId() + " (" + ds.getMetadata().mission().name() + ")");
                headerTargetBadge.getStyleClass().setAll("badge-info");
            } else {
                headerTargetBadge.setText("No Transit Target");
                headerTargetBadge.getStyleClass().setAll("badge-neutral");
            }

            if (state.getLastError() != null) {
                headerStatusBadge.setText("Error");
                headerStatusBadge.getStyleClass().setAll("badge-error");
            } else if (state.getVettingReport() != null) {
                headerStatusBadge.setText("Pipeline Complete");
                headerStatusBadge.getStyleClass().setAll("badge-success");
            } else if (state.getDataset() != null) {
                headerStatusBadge.setText("Loaded");
                headerStatusBadge.getStyleClass().setAll("badge-violet");
            }
        }

        for (AstraState.PipelineStep step : AstraState.PipelineStep.values()) {
            Label pill = stepperBadges.get(step);
            if (state.isStepCompleted(step)) {
                pill.getStyleClass().setAll("badge-success");
            } else {
                pill.getStyleClass().setAll("badge-neutral");
            }
        }
    }

    private void setStatus(String msg) {
        if (bottomStatusLabel != null) {
            bottomStatusLabel.setText(msg);
        }
    }

    private void runAutomatedVerification(Scene scene, boolean verifyAndExit, String screenshotDirArg) {
        new Thread(() -> {
            try {
                // Wait for auto-loaded Kepler-10 full pipeline to finish (up to 45s)
                for (int i = 0; i < 90 && state.getVettingReport() == null; i++) {
                    Thread.sleep(500);
                }
                Thread.sleep(1000);

                if (screenshotDirArg != null) {
                    Platform.runLater(() -> state.setReducedMotion(true));
                    Thread.sleep(100);
                    String dirStr = screenshotDirArg.substring(screenshotDirArg.indexOf('=') + 1);
                    Path outDir = Path.of(dirStr);
                    Files.createDirectories(outDir);
                    String[] names = {"01_dashboard", "02_explorer", "03_preprocessing", "04_bls_detection",
                            "05_characterization", "06_modeling_vetting", "07_export", "09_sky_vision", "08_settings"};
                    for (int i = 0; i < names.length; i++) {
                        final int idx = i;
                        Platform.runLater(() -> {
                            selectWorkspace(idx);
                            views.get(idx).setOpacity(1.0);
                        });
                        Thread.sleep(650);
                        Platform.runLater(() -> {
                            views.get(idx).setOpacity(1.0);
                            saveSnapshot(scene, outDir.resolve(names[idx] + ".png"));
                        });
                        Thread.sleep(300);
                    }
                }

                Platform.runLater(() -> {
                    BlsCandidate top = state.getSelectedCandidate();
                    System.out.println("JAVAFX_PHASE4E_VERIFIED: target="
                            + (state.getDataset() != null ? state.getDataset().getMetadata().targetId() : "NONE")
                            + ", topPeriod=" + (top != null ? String.format(Locale.US, "%.6f", top.periodDays()) : "NONE")
                            + ", vetting=" + (state.getVettingReport() != null ? state.getVettingReport().assessmentCategory().name() : "NONE"));
                    if (verifyAndExit) {
                        primaryStage.close();
                        Platform.exit();
                    }
                });
            } catch (Exception ignored) {
            }
        }, "javafx-phase4e-verifier").start();
    }

    private static void saveSnapshot(Scene scene, Path outPng) {
        try {
            WritableImage img = scene.snapshot(null);
            int w = (int) img.getWidth();
            int h = (int) img.getHeight();
            BufferedImage bImg = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            PixelReader pr = img.getPixelReader();
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    bImg.setRGB(x, y, pr.getArgb(x, y));
                }
            }
            ImageIO.write(bImg, "png", outPng.toFile());
        } catch (Exception ignored) {
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
