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

    public static final String TITLE = "ASTRA — Astronomical Signal & Transit Research Analyzer";

    private final AstraState state = new AstraState();
    private final ScientificAnalysisService service = new ScientificAnalysisService(state);

    private Stage primaryStage;
    private VBox sidebar;
    private boolean sidebarCollapsed = false;
    private final List<Button> navButtons = new ArrayList<>();
    private final List<String> navLabels = List.of(
            "Dashboard",
            "Data Explorer",
            "Signal Processing",
            "Transit Detection",
            "Planet Characterization",
            "Modeling & Vetting",
            "Results & Export",
            "Sky Vision",
            "Planet Explorer",
            "Survey Intelligence",
            "Research Archive",
            "Precision & Datasets",
            "ASTRA ORBITAL",
            "ASTRA OBSERVATORY",
            "ASTRA SPECTRA",
            "Settings"
    );

    private Label headerWorkspaceTitle;
    private Label headerTargetBadge;
    private Label headerStatusBadge;
    private Label bottomStatusLabel;
    private int activeWorkspaceIndex = 0;
    private final Map<AstraState.PipelineStep, Label> stepperBadges = new EnumMap<>(AstraState.PipelineStep.class);

    private final StackPane contentHost = new StackPane();
    private final List<Node> views = new ArrayList<>();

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

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;
        stage.setTitle(TITLE);
        stage.setMinWidth(1024);
        stage.setMinHeight(600);

        loadNexusFonts();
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
        boolean openBrandFamily = rawArgs.stream().anyMatch(a -> a.startsWith("--capture-brand-family="));
        selectWorkspace(openSpectra ? 14 : (openObservatory ? 13 : (openOrbital ? 12
                : (openPrecisionIntelligence ? 11
                : (openResearchArchive ? 10 : (openSurveyIntelligence ? 9 : (openPlanetExplorer ? 8 : (openSkyVision ? 7
                : (openTransitDetection ? 3 : 0)))))))));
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

        // Auto-load authentic Kepler-10 (KIC 11904151 Q2) observation if present
        Path kepler10Q2 = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits");
        if (Files.exists(kepler10Q2)) {
            loadFits(kepler10Q2, true);
        }

        // Pre-load verified Kepler-90 wide DSS2 field (newly tested Phase 4H field) in Sky Vision
        Path skyVisionSample = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler90_field_dss2_red.fits");
        if (!Files.exists(skyVisionSample)) {
            skyVisionSample = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler11_field_dss2_red.fits");
        }
        if (Files.exists(skyVisionSample)) {
            skyVisionView.loadAndAnalyzePath(skyVisionSample);
        }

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
        dashboardView = new DashboardView(
                state,
                this::openFitsDialog,
                this::openCsvDialog,
                () -> loadFits(Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits"), true),
                () -> loadFits(Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr010666592-2009131105131_llc.fits"), true),
                () -> loadFits(Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011446443-2009131105131_llc.fits"), true),
                this::runFullPipelineOnCurrentTarget,
                () -> selectWorkspace(1)
        );
        dataExplorerView = new DataExplorerView(state, () -> selectWorkspace(2));
        signalProcessingView = new SignalProcessingView(state, service, this::setStatus, () -> selectWorkspace(3));
        transitDetectionView = new TransitDetectionView(
                state, service, this::setStatus,
                midBjd -> {
                    dataExplorerView.zoomToTimestamp(midBjd);
                    selectWorkspace(1);
                },
                () -> {
                    runModelingAndVetting();
                    selectWorkspace(5);
                }
        );
        planetCharacterizationView = new PlanetCharacterizationView(state, this::runModelingAndVetting, () -> selectWorkspace(5));
        modelingVettingView = new TransitModelingVettingView(state, this::runModelingAndVetting, () -> selectWorkspace(6));
        resultsExportView = new ResultsExportView(state, service, () -> primaryStage, this::setStatus);
        skyVisionView = new SkyVisionView(
                state,
                () -> primaryStage,
                this::setStatus,
                fitsPath -> {
                    loadFits(fitsPath, true);
                    selectWorkspace(1);
                }
        );
        skyVisionView.setPersistenceBridge(persistenceBridge);
        planetExplorerView = new PlanetExplorerView(
                () -> primaryStage,
                this::setStatus,
                fitsPath -> {
                    loadFits(fitsPath, true);
                    selectWorkspace(1);
                }
        );
        surveyIntelligenceView = new SurveyIntelligenceView(
                () -> primaryStage,
                () -> skyVisionView != null ? skyVisionView.getCurrentResult() : null,
                this::setStatus,
                fitsPath -> {
                    loadFits(fitsPath, true);
                    selectWorkspace(1);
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
                case "ORBITAL" -> selectWorkspace(12);
                case "RANDOM_WORLD" -> {
                    orbitalWorkspaceView.triggerRandomWorld();
                    selectWorkspace(12);
                }
                case "OBSERVATORY" -> selectWorkspace(13);
                case "SPECTRA" -> selectWorkspace(14);
                case "STAR_ATLAS" -> {
                    orbitalWorkspaceView.selectSubTab(4);
                    selectWorkspace(12);
                }
                case "SKY_VISION" -> selectWorkspace(7);
                case "ARCHIVE" -> selectWorkspace(10);
            }
        });

        observatoryWorkspaceView.setOnCompareInOrbital(m -> {
            orbitalWorkspaceView.explorePlanet(m);
            selectWorkspace(12);
        });
        observatoryWorkspaceView.setOnOpenInSpectra(t -> {
            spectraWorkspaceView.selectTargetByName(t);
            selectWorkspace(14);
        });
        spectraWorkspaceView.setOnOpenInOrbital(m -> {
            orbitalWorkspaceView.explorePlanet(m);
            selectWorkspace(12);
        });
        orbitalWorkspaceView.setOnOpenSpectra(t -> {
            spectraWorkspaceView.selectTargetByName(t);
            selectWorkspace(14);
        });
        orbitalWorkspaceView.setOnOpenObservatory(t -> {
            observatoryWorkspaceView.searchTarget(t);
            selectWorkspace(13);
        });

        refreshCosmosDashboardTelemetryAsync();
        planetExplorerView.setOnExploreOrbital(model -> {
            orbitalWorkspaceView.explorePlanet(model);
            selectWorkspace(12);
        });
        skyVisionView.setOnExploreOrbital(model -> {
            orbitalWorkspaceView.explorePlanet(model);
            selectWorkspace(12);
        });
        transitDetectionView.setOnExploreOrbital(model -> {
            orbitalWorkspaceView.explorePlanet(model);
            selectWorkspace(12);
        });
        surveyIntelligenceView.setOnExploreOrbital(model -> {
            orbitalWorkspaceView.explorePlanet(model);
            selectWorkspace(12);
        });
        researchArchiveView.setOnExploreOrbital(model -> {
            orbitalWorkspaceView.explorePlanet(model);
            selectWorkspace(12);
        });
        settingsView = new SettingsView(state);

        views.addAll(List.of(
                dashboardView, dataExplorerView, signalProcessingView, transitDetectionView,
                planetCharacterizationView, modelingVettingView, resultsExportView,
                skyVisionView, planetExplorerView, surveyIntelligenceView, researchArchiveView,
                precisionIntelligenceView, orbitalWorkspaceView, observatoryWorkspaceView,
                spectraWorkspaceView, settingsView
        ));
        contentHost.getChildren().addAll(views);
    }

    private VBox buildSidebar() {
        sidebar = new VBox(6);
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(236);
        sidebar.setMinWidth(68);
        sidebar.setPadding(new Insets(16, 12, 16, 12));

        // Brand Header + Collapse Toggle
        HBox brandRow = new HBox(10);
        brandRow.setAlignment(Pos.CENTER_LEFT);
        brandRow.setPadding(new Insets(0, 4, 14, 4));

        Node compactLogo = ElysianBrand.createCompactIcon(ElysianBrand.Division.GENERAL, 24);
        compactLogo.setVisible(false);
        compactLogo.setManaged(false);
        Node fullWordmark = ElysianBrand.createWordmark(ElysianBrand.Division.GENERAL, 126);
        Label brandSub = new Label(ElysianBrand.Division.GENERAL.tagline());
        brandSub.getStyleClass().add("brand-subtitle");
        VBox brandText = new VBox(2, fullWordmark, brandSub);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        List<Label> groupLabels = new ArrayList<>();
        Button collapseBtn = new Button("◀");
        collapseBtn.getStyleClass().add("btn-secondary");
        collapseBtn.setPadding(new Insets(4, 8, 4, 8));
        collapseBtn.setOnAction(e -> {
            sidebarCollapsed = !sidebarCollapsed;
            sidebar.setPrefWidth(sidebarCollapsed ? 68 : 236);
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
                AstraComponents.ICON_DASHBOARD, AstraComponents.ICON_EXPLORER,
                AstraComponents.ICON_PREPROCESS, AstraComponents.ICON_DETECTION,
                AstraComponents.ICON_CHARACTERIZE, AstraComponents.ICON_VETTING,
                AstraComponents.ICON_EXPORT, AstraComponents.ICON_SKY_VISION,
                AstraComponents.ICON_CHARACTERIZE, AstraComponents.ICON_DETECTION,
                AstraComponents.ICON_DASHBOARD, AstraComponents.ICON_DETECTION,
                AstraComponents.ICON_SKY_VISION, AstraComponents.ICON_SKY_VISION,
                AstraComponents.ICON_PREPROCESS, AstraComponents.ICON_SETTINGS
        };

        for (int i = 0; i < navLabels.size(); i++) {
            if (i == 0 || i == 7 || i == 15) {
                String grp = (i == 0) ? "TELEMETRY & TRANSITS" : (i == 7 ? "IMAGING & CATALOG" : "SYSTEM");
                Label grpLbl = new Label(grp);
                grpLbl.getStyleClass().add("nav-group-label");
                groupLabels.add(grpLbl);
                sidebar.getChildren().add(grpLbl);
            }
            final int idx = i;
            Button btn = new Button(navLabels.get(i), AstraComponents.svgIcon(icons[i], 16, "#91A6BF"));
            btn.setGraphicTextGap(12);
            btn.setMaxWidth(Double.MAX_VALUE);
            btn.getStyleClass().add("nav-button");
            btn.setTooltip(new Tooltip(navLabels.get(i)));
            btn.setOnAction(e -> selectWorkspace(idx));
            navButtons.add(btn);
            sidebar.getChildren().add(btn);
        }

        Region vSpacer = new Region();
        VBox.setVgrow(vSpacer, Priority.ALWAYS);

        Label verLbl = new Label("v1.0.0 | NEXUS 4G");
        verLbl.getStyleClass().add("brand-subtitle");
        verLbl.setPadding(new Insets(0, 6, 0, 6));
        sidebar.getChildren().addAll(vSpacer, verLbl);
        return sidebar;
    }

    private BorderPane buildMainShell() {
        BorderPane shell = new BorderPane();

        // Top Header
        HBox header = new HBox(12);
        header.getStyleClass().add("top-header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(12, 18, 12, 18));

        headerWorkspaceTitle = new Label("Dashboard");
        headerWorkspaceTitle.getStyleClass().add("workspace-title");

        headerTargetBadge = AstraComponents.badge("No Target", "badge-neutral");
        headerStatusBadge = AstraComponents.badge("Idle", "badge-info");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button importBtn = new Button("Import FITS");
        importBtn.getStyleClass().add("btn-secondary");
        importBtn.setMinWidth(Region.USE_PREF_SIZE);
        importBtn.setOnAction(e -> openFitsDialog());

        Button demoBtn = new Button("Offline Demo");
        demoBtn.getStyleClass().add("btn-secondary");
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

        header.getChildren().addAll(headerWorkspaceTitle, headerTargetBadge, headerStatusBadge, spacer, demoBtn, importBtn, saveBtn, runBtn);

        // Workflow Stepper Bar
        HBox stepper = new HBox(8);
        stepper.getStyleClass().add("stepper-bar");
        stepper.setAlignment(Pos.CENTER_LEFT);
        stepper.setPadding(new Insets(8, 18, 8, 18));
        AstraState.PipelineStep[] steps = AstraState.PipelineStep.values();
        for (int i = 0; i < steps.length; i++) {
            AstraState.PipelineStep step = steps[i];
            Label pill = AstraComponents.badge(step.getLabel(), "badge-neutral");
            stepperBadges.put(step, pill);
            stepper.getChildren().add(pill);
            if (i < steps.length - 1) {
                Label arrow = new Label("→");
                arrow.setStyle("-fx-text-fill: #475569; -fx-font-weight: bold;");
                stepper.getChildren().add(arrow);
            }
        }

        VBox topStack = new VBox(header, stepper);
        shell.setTop(topStack);
        contentHost.setMinSize(0, 0);
        shell.setCenter(contentHost);

        // Bottom Status Bar
        HBox statusBar = new HBox(10);
        statusBar.getStyleClass().add("status-bar");
        statusBar.setPadding(new Insets(6, 18, 6, 18));
        bottomStatusLabel = new Label("Ready. Import a NASA Kepler/TESS FITS or CSV light curve.");
        bottomStatusLabel.setStyle("-fx-text-fill: #34D399; -fx-font-size: 12px;");
        statusBar.getChildren().add(bottomStatusLabel);
        shell.setBottom(statusBar);

        return shell;
    }

    private void selectWorkspace(int index) {
        this.activeWorkspaceIndex = index;
        for (int i = 0; i < views.size(); i++) {
            boolean active = (i == index);
            Node view = views.get(i);
            view.setVisible(active);
            view.setManaged(active);
            navButtons.get(i).getStyleClass().remove("nav-button-active");
            if (active) {
                navButtons.get(i).getStyleClass().add("nav-button-active");
                headerWorkspaceTitle.setText(navLabels.get(i));
                if (!state.isReducedMotion()) {
                    view.setOpacity(0.0);
                    FadeTransition ft = new FadeTransition(Duration.millis(160), view);
                    ft.setFromValue(0.0);
                    ft.setToValue(1.0);
                    ft.play();
                } else {
                    view.setOpacity(1.0);
                }
            }
        }
        updateBackgroundPaletteForWorkspace(index);
        refreshHeaderAndStepper();
    }

    private void updateBackgroundPaletteForWorkspace(int idx) {
        ElysianBrand.Division div = switch (idx) {
            case 7 -> ElysianBrand.Division.SKY_VISION;
            case 9 -> ElysianBrand.Division.SURVEY_INTELLIGENCE;
            case 10 -> ElysianBrand.Division.RESEARCH_ARCHIVE;
            case 11 -> ElysianBrand.Division.HORIZON;
            case 12 -> ElysianBrand.Division.ORBITAL;
            case 13 -> ElysianBrand.Division.OBSERVATORY;
            case 14 -> ElysianBrand.Division.SPECTRA;
            case 3, 4, 5 -> ElysianBrand.Division.PRECISION;
            default -> ElysianBrand.Division.NEXUS;
        };
        if (headerWorkspaceTitle != null) {
            headerWorkspaceTitle.setText(navLabels.get(idx));
            headerWorkspaceTitle.setStyle("-fx-text-fill: " + div.stop0() + ";");
            headerWorkspaceTitle.setTooltip(new Tooltip(div.title() + " — " + div.tagline()));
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
            boolean dbOk = false;
            try {
                var cfg = org.astra.storage.DbConfig.fromEnvironment();
                if (cfg.isConfigured()) {
                    try (var conn = cfg.openConnection();
                         var ps = conn.prepareStatement("SELECT COUNT(*) FROM stellar_sources");
                         var rs = ps.executeQuery()) {
                        if (rs.next()) {
                            stars = rs.getLong(1);
                            dbOk = true;
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            String freeStr = "—";
            try {
                double freeGb = java.nio.file.Files.getFileStore(java.nio.file.Path.of("C:\\")).getUsableSpace()
                        / (1024.0 * 1024.0 * 1024.0);
                freeStr = String.format(Locale.US, "%.2f GB Free SSD (25 GiB Ceiling)", freeGb);
            } catch (Exception ignored) {
            }
            final long finalStars = stars;
            final boolean finalDb = dbOk;
            final String finalFree = freeStr;
            Platform.runLater(() -> dashboardView.updateLiveCosmosTelemetry(finalStars, 6470, finalFree, finalDb));
        }, "cosmos-dashboard-telemetry").start();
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
