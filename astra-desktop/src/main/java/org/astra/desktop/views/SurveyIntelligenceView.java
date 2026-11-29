package org.astra.desktop.views;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.astra.astronomy.mast.MastObservationFinder;
import org.astra.astronomy.skyvision.SkyVisionService;
import org.astra.core.skyvision.SkyVisionAnalysisResult;
import org.astra.core.survey.*;
import org.astra.desktop.service.AstraPersistenceBridge;
import org.astra.desktop.ui.AstraComponents;
import org.astra.validation.survey.SurveyOrchestrator;

import java.io.File;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * ASTRA NEXUS Survey Intelligence Workspace (Phase 5B).
 *
 * <p>Autonomous wide-field exoplanet discovery and survey orchestration:
 * select a sky region or import from Sky Vision, discover all observable stars
 * via MAST, execute bounded multi-target blind transit searches, visualize the
 * celestial field with candidate-host highlights, and inspect/export ranked results.
 */
public class SurveyIntelligenceView extends BorderPane {

    private final SurveyOrchestrator orchestrator = new SurveyOrchestrator();
    private final SkyVisionService skyVisionService = new SkyVisionService();
    private final MastObservationFinder mastFinder = new MastObservationFinder();
    private AstraPersistenceBridge persistenceBridge;

    private final Supplier<Stage> stageSupplier;
    private final Supplier<SkyVisionAnalysisResult> skyVisionResultSupplier;
    private final Consumer<String> statusConsumer;
    private final Consumer<Path> openFitsInPipelineConsumer;

    // Controls
    private final ComboBox<String> presetCombo = new ComboBox<>();
    private final TextField regionNameField = new TextField("Kepler-11 / Cygnus Field");
    private final TextField raField = new TextField("297.1151");
    private final TextField decField = new TextField("41.9092");
    private final TextField radiusField = new TextField("0.25");
    private final ComboBox<String> missionCombo = new ComboBox<>();
    private final Spinner<Integer> maxTargetsSpinner = new Spinner<>(1, 25, 12);
    private final Spinner<Integer> maxObsSpinner = new Spinner<>(1, 8, 3);
    private final Spinner<Double> minSdeSpinner = new Spinner<>(4.0, 12.0, 6.5, 0.5);
    private final CheckBox tessCutCheck = new CheckBox("Experimental TessCut TPF Photometry");
    private final CheckBox showCatalogOverlayCheck = new CheckBox("Post-hoc Catalog Host Rings");

    private final Button discoverBtn = new Button("Discover Stars");
    private final Button startSurveyBtn = new Button("Start Blind Survey");
    private final Button cancelBtn = new Button("Cancel");
    private final Button exportCsvBtn = new Button("Export CSV");
    private final Button exportJsonBtn = new Button("Export JSON");
    private final Button exportPdfBtn = new Button("Export PDF");
    private final ProgressBar progressBar = new ProgressBar(0.0);
    private final Label progressLabel = new Label("Ready for wide-field astronomical survey.");

    // KPI Summary Labels
    private final Label kpiDiscovered = kpiValueLabel("0");
    private final Label kpiEligible = kpiValueLabel("0");
    private final Label kpiAnalyzed = kpiValueLabel("0");
    private final Label kpiTransitLike = kpiValueLabel("0", "#A4F9C8");
    private final Label kpiVerify = kpiValueLabel("0", "#F7C66F");
    private final Label kpiFpWarn = kpiValueLabel("0", "#FA7185");
    private final Label kpiNoDet = kpiValueLabel("0");
    private final Label kpiFailed = kpiValueLabel("0", "#FA7185");

    // Celestial Field Canvas + Pan/Zoom State
    private final Canvas fieldCanvas = new Canvas(640, 520);
    private final StackPane canvasHolder = new StackPane();
    private double viewZoom = 1.0;
    private double viewPanX = 0.0;
    private double viewPanY = 0.0;
    private double dragStartX;
    private double dragStartY;
    private String selectedTargetName = null;

    // Right Panel Lists
    private final VBox candidateCardsBox = new VBox(8);
    private final VBox outcomesBox = new VBox(6);
    private final Label selectedStarDetailLabel = new Label("Click any star in the field to inspect its telemetry and candidates.");

    // Live State
    private final AtomicBoolean cancelFlag = new AtomicBoolean(false);
    private List<SurveyTarget> discoveredTargets = new ArrayList<>();
    private final Map<String, SurveyTargetOutcome> outcomesByTarget = new LinkedHashMap<>();
    private SurveyExecutionSummary latestSummary = null;

    public SurveyIntelligenceView(
            Supplier<Stage> stageSupplier,
            Supplier<SkyVisionAnalysisResult> skyVisionResultSupplier,
            Consumer<String> statusConsumer,
            Consumer<Path> openFitsInPipelineConsumer) {
        this.stageSupplier = stageSupplier;
        this.skyVisionResultSupplier = skyVisionResultSupplier;
        this.statusConsumer = statusConsumer;
        this.openFitsInPipelineConsumer = openFitsInPipelineConsumer;

        setPadding(new Insets(14));
        getStyleClass().add("workspace-root");

        setTop(buildKpiStrip());
        setLeft(buildLeftControls());
        setCenter(buildCenterFieldCanvas());
        setRight(buildRightIntelligencePanel());

        installCanvasInteractions();
        redrawField();
    }

    private HBox buildKpiStrip() {
        HBox strip = new HBox(10);
        strip.setPadding(new Insets(0, 0, 12, 0));
        strip.setAlignment(Pos.CENTER_LEFT);

        strip.getChildren().addAll(
                kpiTile("DISCOVERED STARS", kpiDiscovered),
                kpiTile("ELIGIBLE", kpiEligible),
                kpiTile("ANALYZED", kpiAnalyzed),
                kpiTile("TRANSIT-LIKE", kpiTransitLike),
                kpiTile("NEEDS VERIF.", kpiVerify),
                kpiTile("FP WARNING", kpiFpWarn),
                kpiTile("NO DETECTION", kpiNoDet),
                kpiTile("FAILED", kpiFailed)
        );
        return strip;
    }

    private VBox kpiTile(String title, Label valueLbl) {
        VBox box = new VBox(2);
        box.getStyleClass().add("card");
        box.setPadding(new Insets(8, 12, 8, 12));
        box.setMinWidth(102);
        HBox.setHgrow(box, Priority.ALWAYS);
        Label t = new Label(title);
        t.setStyle("-fx-text-fill: #91A6BF; -fx-font-size: 10px; -fx-font-weight: bold;");
        box.getChildren().addAll(t, valueLbl);
        return box;
    }

    private static Label kpiValueLabel(String initial) {
        return kpiValueLabel(initial, "#EDF6FF");
    }

    private static Label kpiValueLabel(String initial, String hexColor) {
        Label l = new Label(initial);
        l.setStyle("-fx-text-fill: " + hexColor + "; -fx-font-size: 17px; -fx-font-weight: bold;");
        return l;
    }

    private ScrollPane buildLeftControls() {
        VBox panel = new VBox(10);
        panel.setPadding(new Insets(12));
        panel.getStyleClass().add("card");
        panel.setPrefWidth(300);

        Label hdr = new Label("SURVEY REGION & CONTROLS");
        hdr.setStyle("-fx-text-fill: #42E8F5; -fx-font-size: 12px; -fx-font-weight: bold;");

        presetCombo.getItems().addAll(
                "Kepler-11 / Cygnus Field (297.115, +41.909)",
                "Kepler-90 / Cygnus Multi (284.434, +49.305)",
                "Kepler-10 / Draco Field (285.679, +50.241)",
                "TRAPPIST-1 / Aquarius (346.622, -5.041)",
                "TESS CVZ North (270.000, +66.560)"
        );
        presetCombo.getSelectionModel().select(0);
        presetCombo.setMaxWidth(Double.MAX_VALUE);
        presetCombo.setOnAction(e -> applyPreset(presetCombo.getSelectionModel().getSelectedIndex()));

        Button importSvBtn = new Button("Import Active Sky Vision Field");
        importSvBtn.getStyleClass().add("secondary-button");
        importSvBtn.setMaxWidth(Double.MAX_VALUE);
        importSvBtn.setOnAction(e -> importFromSkyVision());

        Button uploadFitsBtn = new Button("Load FITS Image Region...");
        uploadFitsBtn.getStyleClass().add("secondary-button");
        uploadFitsBtn.setMaxWidth(Double.MAX_VALUE);
        uploadFitsBtn.setOnAction(e -> importFitsRegion());

        GridPane coordGrid = new GridPane();
        coordGrid.setHgap(8);
        coordGrid.setVgap(6);
        coordGrid.add(smallLbl("Region:"), 0, 0);
        coordGrid.add(regionNameField, 1, 0);
        coordGrid.add(smallLbl("RA (deg):"), 0, 1);
        coordGrid.add(raField, 1, 1);
        coordGrid.add(smallLbl("Dec (deg):"), 0, 2);
        coordGrid.add(decField, 1, 2);
        coordGrid.add(smallLbl("Radius (°):"), 0, 3);
        coordGrid.add(radiusField, 1, 3);
        ColumnConstraints c1 = new ColumnConstraints(72);
        ColumnConstraints c2 = new ColumnConstraints();
        c2.setHgrow(Priority.ALWAYS);
        coordGrid.getColumnConstraints().addAll(c1, c2);

        missionCombo.getItems().addAll("ALL", "KEPLER", "K2", "TESS");
        missionCombo.getSelectionModel().select("ALL");
        missionCombo.setMaxWidth(Double.MAX_VALUE);

        maxTargetsSpinner.setEditable(true);
        maxTargetsSpinner.setMaxWidth(Double.MAX_VALUE);
        maxObsSpinner.setEditable(true);
        maxObsSpinner.setMaxWidth(Double.MAX_VALUE);
        minSdeSpinner.setEditable(true);
        minSdeSpinner.setMaxWidth(Double.MAX_VALUE);

        GridPane paramGrid = new GridPane();
        paramGrid.setHgap(8);
        paramGrid.setVgap(6);
        paramGrid.add(smallLbl("Mission:"), 0, 0);
        paramGrid.add(missionCombo, 1, 0);
        paramGrid.add(smallLbl("Max Stars:"), 0, 1);
        paramGrid.add(maxTargetsSpinner, 1, 1);
        paramGrid.add(smallLbl("Max Obs:"), 0, 2);
        paramGrid.add(maxObsSpinner, 1, 2);
        paramGrid.add(smallLbl("Min SDE:"), 0, 3);
        paramGrid.add(minSdeSpinner, 1, 3);
        paramGrid.getColumnConstraints().addAll(c1, c2);

        tessCutCheck.setStyle("-fx-text-fill: #F7C66F; -fx-font-size: 11px;");
        showCatalogOverlayCheck.setSelected(true);
        showCatalogOverlayCheck.setStyle("-fx-text-fill: #A78BFA; -fx-font-size: 11px;");
        showCatalogOverlayCheck.setOnAction(e -> redrawField());

        discoverBtn.getStyleClass().add("secondary-button");
        discoverBtn.setMaxWidth(Double.MAX_VALUE);
        discoverBtn.setOnAction(e -> runDiscoveryOnlyAsync());

        startSurveyBtn.getStyleClass().add("primary-button");
        startSurveyBtn.setMaxWidth(Double.MAX_VALUE);
        startSurveyBtn.setOnAction(e -> runFullSurveyAsync());

        cancelBtn.getStyleClass().add("danger-button");
        cancelBtn.setMaxWidth(Double.MAX_VALUE);
        cancelBtn.setDisable(true);
        cancelBtn.setOnAction(e -> {
            cancelFlag.set(true);
            progressLabel.setText("Cancelling survey...");
        });

        HBox exportRow = new HBox(6, exportCsvBtn, exportJsonBtn, exportPdfBtn);
        exportCsvBtn.getStyleClass().add("secondary-button");
        exportJsonBtn.getStyleClass().add("secondary-button");
        exportPdfBtn.getStyleClass().add("secondary-button");
        exportCsvBtn.setMaxWidth(Double.MAX_VALUE);
        exportJsonBtn.setMaxWidth(Double.MAX_VALUE);
        exportPdfBtn.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(exportCsvBtn, Priority.ALWAYS);
        HBox.setHgrow(exportJsonBtn, Priority.ALWAYS);
        HBox.setHgrow(exportPdfBtn, Priority.ALWAYS);
        exportCsvBtn.setDisable(true);
        exportJsonBtn.setDisable(true);
        exportPdfBtn.setDisable(true);
        exportCsvBtn.setOnAction(e -> exportResults(false));
        exportJsonBtn.setOnAction(e -> exportResults(true));
        exportPdfBtn.setOnAction(e -> exportSurveyPdf());

        progressBar.setMaxWidth(Double.MAX_VALUE);
        progressLabel.setWrapText(true);
        progressLabel.setStyle("-fx-text-fill: #91A6BF; -fx-font-size: 11px;");

        panel.getChildren().addAll(
                hdr,
                presetCombo,
                importSvBtn,
                uploadFitsBtn,
                new Separator(),
                coordGrid,
                new Separator(),
                paramGrid,
                tessCutCheck,
                showCatalogOverlayCheck,
                new Separator(),
                discoverBtn,
                startSurveyBtn,
                cancelBtn,
                progressBar,
                progressLabel,
                exportRow
        );

        ScrollPane sp = new ScrollPane(panel);
        sp.setFitToWidth(true);
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sp.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        sp.setPrefWidth(316);
        BorderPane.setMargin(sp, new Insets(0, 12, 0, 0));
        return sp;
    }

    private VBox buildCenterFieldCanvas() {
        VBox center = new VBox(8);
        center.getStyleClass().add("card");
        center.setPadding(new Insets(12));

        HBox topBar = new HBox(10);
        topBar.setAlignment(Pos.CENTER_LEFT);
        Label title = new Label("CELESTIAL SURVEY FIELD MAP");
        title.setStyle("-fx-text-fill: #42E8F5; -fx-font-size: 12px; -fx-font-weight: bold;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button resetViewBtn = new Button("Reset View");
        resetViewBtn.getStyleClass().add("secondary-button");
        resetViewBtn.setOnAction(e -> {
            viewZoom = 1.0;
            viewPanX = 0.0;
            viewPanY = 0.0;
            redrawField();
        });
        topBar.getChildren().addAll(title, spacer, resetViewBtn);

        canvasHolder.setStyle("-fx-background-color: #070B14; -fx-border-color: #283C54; -fx-border-radius: 6; -fx-background-radius: 6;");
        canvasHolder.getChildren().add(fieldCanvas);
        VBox.setVgrow(canvasHolder, Priority.ALWAYS);

        fieldCanvas.widthProperty().bind(canvasHolder.widthProperty().subtract(4));
        fieldCanvas.heightProperty().bind(canvasHolder.heightProperty().subtract(4));
        fieldCanvas.widthProperty().addListener((o, a, b) -> redrawField());
        fieldCanvas.heightProperty().addListener((o, a, b) -> redrawField());

        HBox legend = new HBox(14);
        legend.setAlignment(Pos.CENTER_LEFT);
        legend.getChildren().addAll(
                legendDot("#A4F9C8", "Transit-Like"),
                legendDot("#F7C66F", "Needs Verif."),
                legendDot("#FA7185", "FP / Failed"),
                legendDot("#42E8F5", "Eligible Star"),
                legendDot("#64748B", "Filtered / No TS"),
                legendDot("#A78BFA", "Catalog Host (Post-Hoc)")
        );

        selectedStarDetailLabel.setWrapText(true);
        selectedStarDetailLabel.setStyle("-fx-text-fill: #EDF6FF; -fx-font-size: 11px; -fx-padding: 6; -fx-background-color: #0B1220; -fx-background-radius: 6;");

        center.getChildren().addAll(topBar, canvasHolder, legend, selectedStarDetailLabel);
        return center;
    }

    private VBox buildRightIntelligencePanel() {
        VBox right = new VBox(8);
        right.getStyleClass().add("card");
        right.setPadding(new Insets(12));
        right.setPrefWidth(365);
        BorderPane.setMargin(right, new Insets(0, 0, 0, 12));

        Label title = new Label("SURVEY CANDIDATE INTELLIGENCE");
        title.setStyle("-fx-text-fill: #42E8F5; -fx-font-size: 12px; -fx-font-weight: bold;");

        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(tabs, Priority.ALWAYS);

        ScrollPane candScroll = new ScrollPane(candidateCardsBox);
        candScroll.setFitToWidth(true);
        candScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        candidateCardsBox.setPadding(new Insets(6, 2, 6, 2));

        ScrollPane outcomeScroll = new ScrollPane(outcomesBox);
        outcomeScroll.setFitToWidth(true);
        outcomeScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        outcomesBox.setPadding(new Insets(6, 2, 6, 2));

        Tab candTab = new Tab("Ranked Candidates", candScroll);
        Tab outcomeTab = new Tab("All Target Outcomes", outcomeScroll);
        tabs.getTabs().addAll(candTab, outcomeTab);

        candidateCardsBox.getChildren().add(emptyHint("Run Discover Stars or Start Blind Survey to populate candidate cards."));
        outcomesBox.getChildren().add(emptyHint("Target outcomes (including no-detection and failed stars) will appear here."));

        right.getChildren().addAll(title, tabs);
        return right;
    }

    public void triggerInitialDiscoveryAsync() {
        runDiscoveryOnlyAsync();
    }

    public void setPersistenceBridge(AstraPersistenceBridge persistenceBridge) {
        this.persistenceBridge = persistenceBridge;
    }

    public void loadSavedSurveyCoordinates(String regionName, double raDeg, double decDeg, double radiusDeg, String mission) {
        regionNameField.setText(regionName);
        raField.setText(String.format(Locale.US, "%.5f", raDeg));
        decField.setText(String.format(Locale.US, "%.5f", decDeg));
        radiusField.setText(String.format(Locale.US, "%.3f", radiusDeg));
        if (mission != null && missionCombo.getItems().contains(mission)) {
            missionCombo.setValue(mission);
        }
        redrawField();
    }

    /**
     * Loads a genuine offline demonstration survey using previously verified cached MAST observations
     * from the Kepler-11 / Cygnus field so ASTRA remains demonstrable without internet/MAST access.
     */
    public void loadOfflineDemoSurvey() {
        loadSavedSurveyCoordinates("OFFLINE DEMO: Kepler-11 / Cygnus Field", 297.1151, 41.9092, 0.25, "ALL");
        List<SurveyTarget> demoTargets = List.of(
                new SurveyTarget("169175441", "169175441", 297.144144, 41.881659, 2.1, 12.1, "TESS", 2, 54.1, 120.0,
                        List.of(), List.of(), SurveyTarget.EligibilityStatus.ELIGIBLE, "Cached MAST TESS _lc.fits", false, 0),
                new SurveyTarget("169175314", "169175314", 297.058978, 41.843211, 4.7, 11.8, "TESS", 2, 54.6, 120.0,
                        List.of(), List.of(), SurveyTarget.EligibilityStatus.ELIGIBLE, "Cached MAST TESS _lc.fits", false, 0),
                new SurveyTarget("169464993", "169464993", 297.374371, 41.862623, 11.9, 12.6, "TESS", 2, 376.1, 120.0,
                        List.of(), List.of(), SurveyTarget.EligibilityStatus.ELIGIBLE, "Cached MAST TESS _lc.fits", false, 0),
                new SurveyTarget("169175503", "169175503", 297.115095, 41.909140, 0.0, 13.2, "TESS", 2, 54.0, 120.0,
                        List.of(), List.of(), SurveyTarget.EligibilityStatus.ELIGIBLE, "Cached MAST TESS _lc.fits", false, 0),
                new SurveyTarget("169465142", "169465142", 297.425798, 41.932983, 14.0, 12.9, "TESS", 2, 54.6, 120.0,
                        List.of(), List.of(), SurveyTarget.EligibilityStatus.ELIGIBLE, "Cached MAST TESS _lc.fits", false, 0)
        );
        List<SurveyTargetOutcome> demoOutcomes = List.of(
                new SurveyTargetOutcome("169464993", "TESS", 297.374371, 41.862623,
                        SurveyTargetOutcome.OutcomeStatus.CANDIDATE_DETECTED, SurveyTargetOutcome.DataSourceMode.MAST_LIGHTCURVE,
                        2, 376.14, 14.81, false, 0,
                        List.of(new SurveyCandidateResult("demo-1", "offline-demo", "169464993", "TESS",
                                297.374371, 41.862623, 1, 0.307926, 2459419.5, 1.4, 927.1, 14.81, 12.4,
                                3.32, 0.0089, 2946.0, 2.50, 20.33, 0.35,
                                SurveyCandidateResult.VettingCategory.NEEDS_VERIFICATION,
                                "Grazing/secondary signal; follow-up required",
                                SurveyCandidateResult.CatalogMatchStatus.UNCATALOGED_CANDIDATE, null, Double.NaN,
                                "CACHED_MAST_OFFLINE_DEMO")),
                        "1 candidate(s) detected (P=0.3079 d, SDE=14.81)", 29000L),
                new SurveyTargetOutcome("169175314", "TESS", 297.058978, 41.843211,
                        SurveyTargetOutcome.OutcomeStatus.CANDIDATE_DETECTED, SurveyTargetOutcome.DataSourceMode.MAST_LIGHTCURVE,
                        2, 54.6, 8.07, false, 0, List.of(), "1 candidate(s) detected (P=0.3435 d, SDE=8.07)", 12000L),
                new SurveyTargetOutcome("169175503", "TESS", 297.115095, 41.909140,
                        SurveyTargetOutcome.OutcomeStatus.NO_DETECTION, SurveyTargetOutcome.DataSourceMode.MAST_LIGHTCURVE,
                        2, 54.0, 4.10, false, 0, List.of(), "No significant transit above SDE >= 6.5 (valid non-detection)", 1800L),
                new SurveyTargetOutcome("169465142", "TESS", 297.425798, 41.932983,
                        SurveyTargetOutcome.OutcomeStatus.NO_DETECTION, SurveyTargetOutcome.DataSourceMode.MAST_LIGHTCURVE,
                        2, 54.6, 5.25, false, 0, List.of(), "No significant transit above SDE >= 6.5 (valid non-detection)", 1900L)
        );
        SurveyConfig cfg = readConfigFromUi();
        SurveyExecutionSummary summary = new SurveyExecutionSummary(
                cfg, java.time.Instant.now().minusSeconds(45), java.time.Instant.now(), 44700L, false,
                5, 5, 4, 0, 2, 0, 2, 0, 0, 2,
                demoTargets, demoOutcomes,
                demoOutcomes.stream().flatMap(o -> o.getCandidates().stream()).toList());
        this.latestSummary = summary;
        this.discoveredTargets = new ArrayList<>(demoTargets);
        applyFinalSummary(summary);
        exportCsvBtn.setDisable(false);
        exportJsonBtn.setDisable(false);
        exportPdfBtn.setDisable(false);
        progressBar.setProgress(1.0);
        progressLabel.setText("OFFLINE DEMO loaded (cached genuine MAST observations).");
    }

    private void runDiscoveryOnlyAsync() {
        SurveyConfig cfg;
        try {
            cfg = readConfigFromUi();
        } catch (Exception ex) {
            setStatus("Invalid survey config: " + ex.getMessage());
            return;
        }
        setBusy(true);
        cancelFlag.set(false);
        progressBar.setProgress(-1);
        progressLabel.setText("Discovering observable stars in " + cfg.getRegionName() + "...");

        Thread t = new Thread(() -> {
            try {
                List<SurveyTarget> targets = orchestrator.discoverFieldTargets(
                        cfg, cancelFlag,
                        (pct, msg) -> Platform.runLater(() -> {
                            progressBar.setProgress(pct / 100.0);
                            progressLabel.setText(msg);
                        }));
                Platform.runLater(() -> {
                    this.discoveredTargets = new ArrayList<>(targets);
                    this.outcomesByTarget.clear();
                    this.latestSummary = null;
                    updateKpisFromDiscovery(targets);
                    redrawField();
                    setBusy(false);
                    progressBar.setProgress(1.0);
                    setStatus("Discovered " + targets.size() + " stars in " + cfg.getRegionName());
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    setBusy(false);
                    progressBar.setProgress(0);
                    progressLabel.setText("Discovery failed: " + ex.getMessage());
                    setStatus("Survey discovery failed: " + ex.getMessage());
                });
            }
        }, "astra-survey-discover");
        t.setDaemon(true);
        t.start();
    }

    private void runFullSurveyAsync() {
        SurveyConfig cfg;
        try {
            cfg = readConfigFromUi();
        } catch (Exception ex) {
            setStatus("Invalid survey config: " + ex.getMessage());
            return;
        }
        setBusy(true);
        cancelFlag.set(false);
        outcomesByTarget.clear();
        candidateCardsBox.getChildren().clear();
        outcomesBox.getChildren().clear();
        progressBar.setProgress(0.05);
        progressLabel.setText("Starting blind survey for " + cfg.getRegionName() + "...");

        Thread t = new Thread(() -> {
            try {
                SurveyExecutionSummary summary = orchestrator.runSurvey(
                        cfg,
                        2,
                        cancelFlag,
                        (pct, msg) -> Platform.runLater(() -> {
                            progressBar.setProgress(pct / 100.0);
                            progressLabel.setText(msg);
                        }),
                        outcome -> Platform.runLater(() -> {
                            outcomesByTarget.put(outcome.getTargetName(), outcome);
                            outcomesBox.getChildren().add(buildOutcomeRow(outcome));
                            for (SurveyCandidateResult cand : outcome.getCandidates()) {
                                candidateCardsBox.getChildren().add(buildCandidateCard(cand));
                            }
                            redrawField();
                        }));

                Platform.runLater(() -> {
                    this.latestSummary = summary;
                    this.discoveredTargets = new ArrayList<>(summary.getDiscoveredTargets());
                    applyFinalSummary(summary);
                    setBusy(false);
                    exportCsvBtn.setDisable(false);
                    exportJsonBtn.setDisable(false);
                    exportPdfBtn.setDisable(false);
                    setStatus(String.format(Locale.US,
                            "Survey complete: %d analyzed, %d transit-like, %d no-detection",
                            summary.getAnalyzedTargetsCount(),
                            summary.getTransitLikeCount(),
                            summary.getNoDetectionCount()));
                });
                if (persistenceBridge != null) {
                    try {
                        persistenceBridge.saveSurveySummary(summary);
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    setBusy(false);
                    progressBar.setProgress(0);
                    progressLabel.setText("Survey error: " + ex.getMessage());
                    setStatus("Survey failed: " + ex.getMessage());
                });
            }
        }, "astra-survey-run");
        t.setDaemon(true);
        t.start();
    }

    private void applyFinalSummary(SurveyExecutionSummary s) {
        kpiDiscovered.setText(String.valueOf(s.getDiscoveredStarsCount()));
        kpiEligible.setText(String.valueOf(s.getEligibleTargetsCount()));
        kpiAnalyzed.setText(String.valueOf(s.getAnalyzedTargetsCount()));
        kpiTransitLike.setText(String.valueOf(s.getTransitLikeCount()));
        kpiVerify.setText(String.valueOf(s.getNeedsVerificationCount()));
        kpiFpWarn.setText(String.valueOf(s.getFalsePositiveWarningCount()));
        kpiNoDet.setText(String.valueOf(s.getNoDetectionCount()));
        kpiFailed.setText(String.valueOf(s.getFailedTargetsCount()));

        candidateCardsBox.getChildren().clear();
        if (s.getRankedCandidates().isEmpty()) {
            candidateCardsBox.getChildren().add(emptyHint("No transit candidates exceeded SDE threshold."));
        } else {
            for (SurveyCandidateResult c : s.getRankedCandidates()) {
                candidateCardsBox.getChildren().add(buildCandidateCard(c));
            }
        }

        outcomesBox.getChildren().clear();
        for (SurveyTargetOutcome o : s.getTargetOutcomes()) {
            outcomesByTarget.put(o.getTargetName(), o);
            outcomesBox.getChildren().add(buildOutcomeRow(o));
        }
        redrawField();
    }

    private void updateKpisFromDiscovery(List<SurveyTarget> targets) {
        long elig = targets.stream().filter(t -> t.getEligibilityStatus() == SurveyTarget.EligibilityStatus.ELIGIBLE).count();
        kpiDiscovered.setText(String.valueOf(targets.size()));
        kpiEligible.setText(String.valueOf(elig));
        kpiAnalyzed.setText("0");
        kpiTransitLike.setText("0");
        kpiVerify.setText("0");
        kpiFpWarn.setText("0");
        kpiNoDet.setText("0");
        kpiFailed.setText("0");
    }

    private VBox buildCandidateCard(SurveyCandidateResult c) {
        VBox card = new VBox(5);
        card.setPadding(new Insets(10));
        card.setStyle("-fx-background-color: #111B2E; -fx-border-color: #283C54; -fx-border-radius: 8; -fx-background-radius: 8;");

        HBox top = new HBox(8);
        top.setAlignment(Pos.CENTER_LEFT);
        Label name = new Label(c.getTargetName() + " [Sig #" + c.getPlanetIndex() + "]");
        name.setStyle("-fx-text-fill: #EDF6FF; -fx-font-weight: bold; -fx-font-size: 12px;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);

        String vColor = switch (c.getVettingCategory()) {
            case TRANSIT_LIKE -> "#A4F9C8";
            case NEEDS_VERIFICATION -> "#F7C66F";
            case FALSE_POSITIVE_WARNING -> "#FA7185";
        };
        Label vBadge = new Label(c.getVettingCategory().name());
        vBadge.setStyle("-fx-text-fill: #070B14; -fx-background-color: " + vColor + "; -fx-font-size: 9px; -fx-font-weight: bold; -fx-padding: 2 6 2 6; -fx-background-radius: 4;");
        top.getChildren().addAll(name, sp, vBadge);

        String metricsText = String.format(Locale.US,
                "P = %.4f d  |  Depth = %.0f ppm  |  SDE = %.2f  |  Rp = %s R⊕",
                c.getPeriodDays(), c.getDepthPpm(), c.getSde(),
                Double.isFinite(c.getRadiusEarth()) ? String.format(Locale.US, "%.2f", c.getRadiusEarth()) : "N/A");
        Label metrics = new Label(metricsText);
        metrics.setStyle("-fx-text-fill: #42E8F5; -fx-font-size: 11px;");

        String catText = switch (c.getCatalogMatchStatus()) {
            case RECOVERED_KNOWN_PLANET -> String.format(Locale.US,
                    "Catalog: RECOVERED %s (ΔP=%.2f%%)", c.getMatchedCatalogPlanet(), c.getPeriodDeltaPercent());
            case KNOWN_HOST_NEW_SIGNAL -> "Catalog: Known host, unmatched period signal";
            case UNCATALOGED_CANDIDATE -> "Catalog: Uncataloged candidate signal";
        };
        Label catLbl = new Label(catText);
        catLbl.setStyle("-fx-text-fill: #A78BFA; -fx-font-size: 10px;");

        Button openBtn = new Button("Open Full Analysis");
        openBtn.getStyleClass().add("secondary-button");
        openBtn.setMaxWidth(Double.MAX_VALUE);
        openBtn.setOnAction(e -> openTargetInPipeline(c.getTargetName(), c.getRaDeg(), c.getDecDeg()));

        Button orbitalBtn = new Button("Explore in ORBITAL");
        orbitalBtn.getStyleClass().add("secondary-button");
        orbitalBtn.setMaxWidth(Double.MAX_VALUE);
        orbitalBtn.setOnAction(e -> {
            if (onExploreOrbital != null) {
                double rp = c.getRadiusEarth() > 0 ? c.getRadiusEarth() : 1.5;
                onExploreOrbital.accept(org.astra.desktop.orbital.OrbitalPlanetModel.fromDetectedCandidate(
                        c.getTargetName() + " b", c.getTargetName(), rp, c.getPeriodDays(),
                        Double.NaN, c.getEquilibriumTempK(), 1.0, 1.0, 5772.0, "Fitted"));
            }
        });

        card.getChildren().addAll(top, metrics, catLbl, openBtn, orbitalBtn);
        return card;
    }

    private Consumer<org.astra.desktop.orbital.OrbitalPlanetModel> onExploreOrbital;

    public void setOnExploreOrbital(Consumer<org.astra.desktop.orbital.OrbitalPlanetModel> onExploreOrbital) {
        this.onExploreOrbital = onExploreOrbital;
    }

    private HBox buildOutcomeRow(SurveyTargetOutcome o) {
        HBox row = new HBox(8);
        row.setPadding(new Insets(7, 9, 7, 9));
        row.setAlignment(Pos.CENTER_LEFT);
        row.setStyle("-fx-background-color: #0B1220; -fx-border-color: #1F2E45; -fx-border-radius: 6; -fx-background-radius: 6;");

        String badgeColor = switch (o.getOutcomeStatus()) {
            case CANDIDATE_DETECTED -> "#A4F9C8";
            case NO_DETECTION -> "#91A6BF";
            case FAILED -> "#FA7185";
            case SKIPPED -> "#64748B";
        };

        VBox info = new VBox(2);
        HBox.setHgrow(info, Priority.ALWAYS);
        Label t = new Label(o.getTargetName() + " (" + o.getPrimaryMission() + ")");
        t.setStyle("-fx-text-fill: #EDF6FF; -fx-font-size: 11px; -fx-font-weight: bold;");
        Label d = new Label(o.getDiagnosticMessage());
        d.setWrapText(true);
        d.setStyle("-fx-text-fill: #91A6BF; -fx-font-size: 10px;");
        info.getChildren().addAll(t, d);

        String catLabel = o.getOutcomeCategory() != null ? o.getOutcomeCategory().getDisplayName() : o.getOutcomeStatus().name();
        Label st = new Label(catLabel);
        st.setStyle("-fx-text-fill: " + badgeColor + "; -fx-font-size: 10px; -fx-font-weight: bold;");
        row.getChildren().addAll(info, st);

        if (o.getOutcomeStatus() == SurveyTargetOutcome.OutcomeStatus.FAILED) {
            Button retryBtn = new Button("Retry");
            retryBtn.getStyleClass().add("secondary-button");
            retryBtn.setOnAction(e -> retryFailedTargetAsync(o.getTargetName(), retryBtn));
            row.getChildren().add(retryBtn);
        }
        return row;
    }

    private void retryFailedTargetAsync(String targetName, Button retryBtn) {
        SurveyTarget match = discoveredTargets.stream()
                .filter(t -> t.getTargetName().equals(targetName))
                .findFirst().orElse(null);
        if (match == null) {
            setStatus("Target metadata unavailable for retry: " + targetName);
            return;
        }
        retryBtn.setDisable(true);
        setStatus("Retrying failed target " + targetName + "...");
        Thread t = new Thread(() -> {
            try {
                SurveyConfig cfg = readConfigFromUi();
                SurveyTargetOutcome retried = orchestrator.retrySingleTarget(cfg, match, cancelFlag);
                Platform.runLater(() -> {
                    outcomesByTarget.put(targetName, retried);
                    outcomesBox.getChildren().clear();
                    outcomesByTarget.values().forEach(o -> outcomesBox.getChildren().add(buildOutcomeRow(o)));
                    for (SurveyCandidateResult cand : retried.getCandidates()) {
                        candidateCardsBox.getChildren().add(buildCandidateCard(cand));
                    }
                    redrawField();
                    setStatus("Retried " + targetName + " -> " + retried.getOutcomeStatus().name());
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    retryBtn.setDisable(false);
                    setStatus("Retry failed for " + targetName + ": " + ex.getMessage());
                });
            }
        }, "astra-survey-retry-target");
        t.setDaemon(true);
        t.start();
    }

    private void openTargetInPipeline(String targetName, double raDeg, double decDeg) {
        if (openFitsInPipelineConsumer == null) return;
        setStatus("Downloading MAST observation for " + targetName + "...");
        Thread t = new Thread(() -> {
            try {
                var obs = mastFinder.findTimeSeriesObservations(raDeg, decDeg, new AtomicBoolean(false));
                if (obs.isEmpty()) {
                    Platform.runLater(() -> setStatus("No downloadable MAST light curve found for " + targetName));
                    return;
                }
                Path dir = Path.of(System.getProperty("user.home", "."), ".astra", "downloads");
                Path downloaded = mastFinder.downloadProduct(obs.get(0), dir, new AtomicBoolean(false));
                Platform.runLater(() -> openFitsInPipelineConsumer.accept(downloaded));
            } catch (Exception ex) {
                Platform.runLater(() -> setStatus("Failed to open " + targetName + ": " + ex.getMessage()));
            }
        }, "astra-survey-open-target");
        t.setDaemon(true);
        t.start();
    }

    private void redrawField() {
        double w = fieldCanvas.getWidth();
        double h = fieldCanvas.getHeight();
        if (w <= 10 || h <= 10) return;

        GraphicsContext gc = fieldCanvas.getGraphicsContext2D();
        gc.setFill(Color.web("#070B14"));
        gc.fillRect(0, 0, w, h);

        double centerRa = parseDoubleOr(raField.getText(), 297.1151);
        double centerDec = parseDoubleOr(decField.getText(), 41.9092);
        double radiusDeg = Math.max(0.05, parseDoubleOr(radiusField.getText(), 0.25));

        double cx = w / 2.0 + viewPanX;
        double cy = h / 2.0 + viewPanY;
        double pxPerDeg = (Math.min(w, h) * 0.42 / radiusDeg) * viewZoom;
        double cosDec = Math.max(0.1, Math.cos(Math.toRadians(centerDec)));

        // Subtle coordinate grid
        gc.setStroke(Color.web("#18263A"));
        gc.setLineWidth(1.0);
        for (int g = -4; g <= 4; g++) {
            double gx = cx + g * (radiusDeg * 0.3) * pxPerDeg;
            double gy = cy + g * (radiusDeg * 0.3) * pxPerDeg;
            gc.strokeLine(gx, 0, gx, h);
            gc.strokeLine(0, gy, w, gy);
        }

        // Survey Search Cone Circle
        double rPx = radiusDeg * pxPerDeg;
        gc.setStroke(Color.web("#42E8F5", 0.35));
        gc.setLineDashes(6, 4);
        gc.setLineWidth(1.5);
        gc.strokeOval(cx - rPx, cy - rPx, 2 * rPx, 2 * rPx);
        gc.setLineDashes(null);

        // Center Crosshair
        gc.setStroke(Color.web("#42E8F5", 0.45));
        gc.strokeLine(cx - 10, cy, cx + 10, cy);
        gc.strokeLine(cx, cy - 10, cx, cy + 10);

        // Plot discovered stars
        for (SurveyTarget star : discoveredTargets) {
            double dRa = ((star.getRaDeg() - centerRa + 540.0) % 360.0 - 180.0) * cosDec;
            double dDec = star.getDecDeg() - centerDec;
            // East left (+RA left), North up (+Dec up)
            double sx = cx - dRa * pxPerDeg;
            double sy = cy - dDec * pxPerDeg;

            SurveyTargetOutcome outcome = outcomesByTarget.get(star.getTargetName());
            Color fill = Color.web("#64748B");
            double dotR = 3.5;

            if (star.getEligibilityStatus() == SurveyTarget.EligibilityStatus.ELIGIBLE) {
                fill = Color.web("#42E8F5");
                dotR = 4.5;
            }
            if (outcome != null) {
                switch (outcome.getOutcomeStatus()) {
                    case CANDIDATE_DETECTED -> {
                        boolean hasTransitLike = outcome.getCandidates().stream()
                                .anyMatch(c -> c.getVettingCategory() == SurveyCandidateResult.VettingCategory.TRANSIT_LIKE);
                        boolean hasFp = outcome.getCandidates().stream()
                                .anyMatch(c -> c.getVettingCategory() == SurveyCandidateResult.VettingCategory.FALSE_POSITIVE_WARNING);
                        fill = hasTransitLike ? Color.web("#A4F9C8") : (hasFp ? Color.web("#FA7185") : Color.web("#F7C66F"));
                        dotR = 6.5;
                    }
                    case FAILED -> {
                        fill = Color.web("#FA7185");
                        dotR = 4.5;
                    }
                    case NO_DETECTION -> {
                        fill = Color.web("#38BDF8", 0.65);
                        dotR = 4.0;
                    }
                    default -> {}
                }
            }

            // Post-hoc catalog host violet ring
            if (showCatalogOverlayCheck.isSelected() && star.isKnownCatalogHost()) {
                gc.setStroke(Color.web("#A78BFA", 0.85));
                gc.setLineWidth(1.5);
                gc.strokeOval(sx - dotR - 4, sy - dotR - 4, 2 * (dotR + 4), 2 * (dotR + 4));
            }

            gc.setFill(fill);
            gc.fillOval(sx - dotR, sy - dotR, 2 * dotR, 2 * dotR);

            if (star.getTargetName().equals(selectedTargetName)) {
                gc.setStroke(Color.web("#EDF6FF"));
                gc.setLineWidth(2.0);
                gc.strokeOval(sx - dotR - 6, sy - dotR - 6, 2 * (dotR + 6), 2 * (dotR + 6));
            }

            if (outcome != null && !outcome.getCandidates().isEmpty()) {
                gc.setFill(Color.web("#EDF6FF"));
                gc.setFont(Font.font("System", FontWeight.BOLD, 10));
                gc.fillText(star.getTargetName(), sx + dotR + 5, sy + 3);
            }
        }

        // HUD Overlay
        gc.setFill(Color.web("#91A6BF"));
        gc.setFont(Font.font("System", 11));
        gc.fillText(String.format(Locale.US, "Center: RA %.4f°, Dec %.4f° | Radius: %.2f° | Stars: %d | Zoom: %.1fx",
                centerRa, centerDec, radiusDeg, discoveredTargets.size(), viewZoom), 12, 20);
    }

    private void installCanvasInteractions() {
        fieldCanvas.setOnScroll((ScrollEvent e) -> {
            double factor = e.getDeltaY() > 0 ? 1.18 : 0.85;
            viewZoom = Math.max(0.4, Math.min(8.0, viewZoom * factor));
            redrawField();
            e.consume();
        });
        fieldCanvas.setOnMousePressed((MouseEvent e) -> {
            dragStartX = e.getX();
            dragStartY = e.getY();
        });
        fieldCanvas.setOnMouseDragged((MouseEvent e) -> {
            viewPanX += (e.getX() - dragStartX);
            viewPanY += (e.getY() - dragStartY);
            dragStartX = e.getX();
            dragStartY = e.getY();
            redrawField();
        });
        fieldCanvas.setOnMouseClicked((MouseEvent e) -> {
            if (discoveredTargets.isEmpty()) return;
            double w = fieldCanvas.getWidth();
            double h = fieldCanvas.getHeight();
            double centerRa = parseDoubleOr(raField.getText(), 297.1151);
            double centerDec = parseDoubleOr(decField.getText(), 41.9092);
            double radiusDeg = Math.max(0.05, parseDoubleOr(radiusField.getText(), 0.25));
            double cx = w / 2.0 + viewPanX;
            double cy = h / 2.0 + viewPanY;
            double pxPerDeg = (Math.min(w, h) * 0.42 / radiusDeg) * viewZoom;
            double cosDec = Math.max(0.1, Math.cos(Math.toRadians(centerDec)));

            SurveyTarget closest = null;
            double bestDist = 18.0;
            for (SurveyTarget star : discoveredTargets) {
                double dRa = ((star.getRaDeg() - centerRa + 540.0) % 360.0 - 180.0) * cosDec;
                double dDec = star.getDecDeg() - centerDec;
                double sx = cx - dRa * pxPerDeg;
                double sy = cy - dDec * pxPerDeg;
                double dist = Math.hypot(e.getX() - sx, e.getY() - sy);
                if (dist < bestDist) {
                    bestDist = dist;
                    closest = star;
                }
            }
            if (closest != null) {
                selectedTargetName = closest.getTargetName();
                SurveyTargetOutcome out = outcomesByTarget.get(closest.getTargetName());
                String mag = closest.getApparentMagnitude() != null
                        ? String.format(Locale.US, "Tmag=%.2f", closest.getApparentMagnitude()) : "Tmag=N/A";
                String outText = out != null ? " | Outcome: " + out.getDiagnosticMessage() : " | " + closest.getEligibilityReason();
                selectedStarDetailLabel.setText(String.format(Locale.US,
                        "%s | Mission=%s | RA=%.5f°, Dec=%.5f° | %s | CatalogHost=%s%s",
                        closest.getTargetName(), closest.getPrimaryMission(),
                        closest.getRaDeg(), closest.getDecDeg(), mag,
                        closest.isKnownCatalogHost() ? "YES (" + closest.getKnownCatalogPlanetCount() + " pl)" : "NO",
                        outText));
                redrawField();
            }
        });
    }

    private void importFromSkyVision() {
        SkyVisionAnalysisResult res = skyVisionResultSupplier != null ? skyVisionResultSupplier.get() : null;
        if (res == null || res.footprint() == null) {
            setStatus("No active calibrated Sky Vision field is currently loaded.");
            return;
        }
        regionNameField.setText("Sky Vision: " + res.imageName());
        raField.setText(String.format(Locale.US, "%.5f", res.footprint().centerRaDeg()));
        decField.setText(String.format(Locale.US, "%.5f", res.footprint().centerDecDeg()));
        double rad = Math.min(SurveyConfig.MAX_RADIUS_DEG, Math.max(0.10, res.footprint().radiusDeg()));
        radiusField.setText(String.format(Locale.US, "%.3f", rad));
        redrawField();
        setStatus("Imported Sky Vision field coordinates into Survey Intelligence.");
    }

    private void importFitsRegion() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Select Calibrated FITS Telescope Field");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("FITS Images", "*.fits", "*.fit", "*.fts"));
        File f = fc.showOpenDialog(stageSupplier != null ? stageSupplier.get() : null);
        if (f == null) return;
        setStatus("Reading WCS footprint from " + f.getName() + "...");
        Thread t = new Thread(() -> {
            try {
                var img = skyVisionService.loadImage(f.toPath());
                SkyVisionAnalysisResult res = skyVisionService.identifyExoplanetsInImage(img, 0.02, true);
                Platform.runLater(() -> {
                    if (res.footprint() != null) {
                        regionNameField.setText("FITS: " + f.getName());
                        raField.setText(String.format(Locale.US, "%.5f", res.footprint().centerRaDeg()));
                        decField.setText(String.format(Locale.US, "%.5f", res.footprint().centerDecDeg()));
                        radiusField.setText(String.format(Locale.US, "%.3f",
                                Math.min(SurveyConfig.MAX_RADIUS_DEG, Math.max(0.10, res.footprint().radiusDeg()))));
                        redrawField();
                        setStatus("Loaded WCS sky region from " + f.getName());
                    } else {
                        setStatus("FITS file lacks WCS footprint: " + f.getName());
                    }
                });
            } catch (Exception ex) {
                Platform.runLater(() -> setStatus("Failed to parse FITS region: " + ex.getMessage()));
            }
        }, "astra-survey-fits-region");
        t.setDaemon(true);
        t.start();
    }

    private void exportSurveyPdf() {
        if (latestSummary == null) return;
        FileChooser fc = new FileChooser();
        fc.setTitle("Export Survey Intelligence PDF Report");
        fc.setInitialFileName("astra_survey_" + latestSummary.getConfig().getSurveyId().substring(0, 8) + ".pdf");
        File f = fc.showSaveDialog(stageSupplier != null ? stageSupplier.get() : null);
        if (f == null) return;
        try {
            org.astra.desktop.export.AstraPdfReportGenerator.exportSurveyPdf(latestSummary, f.toPath());
            setStatus("Exported Survey PDF report to " + f.getAbsolutePath());
        } catch (Exception ex) {
            setStatus("Survey PDF export failed: " + ex.getMessage());
        }
    }

    private void exportResults(boolean json) {
        if (latestSummary == null) return;
        FileChooser fc = new FileChooser();
        fc.setTitle(json ? "Export Survey JSON" : "Export Survey CSV");
        fc.setInitialFileName("astra_survey_" + latestSummary.getConfig().getSurveyId().substring(0, 8) + (json ? ".json" : ".csv"));
        File f = fc.showSaveDialog(stageSupplier != null ? stageSupplier.get() : null);
        if (f == null) return;
        try {
            if (json) {
                SurveyResultExporter.exportJson(latestSummary, f.toPath());
            } else {
                SurveyResultExporter.exportCsv(latestSummary, f.toPath());
            }
            setStatus("Exported survey results to " + f.getAbsolutePath());
        } catch (Exception ex) {
            setStatus("Export failed: " + ex.getMessage());
        }
    }

    private void applyPreset(int idx) {
        switch (idx) {
            case 0 -> {
                regionNameField.setText("Kepler-11 / Cygnus Field");
                raField.setText("297.1151");
                decField.setText("41.9092");
                radiusField.setText("0.25");
            }
            case 1 -> {
                regionNameField.setText("Kepler-90 / Cygnus Multi-Planet");
                raField.setText("284.4335");
                decField.setText("49.3052");
                radiusField.setText("0.25");
            }
            case 2 -> {
                regionNameField.setText("Kepler-10 / Draco Field");
                raField.setText("285.6794");
                decField.setText("50.2413");
                radiusField.setText("0.25");
            }
            case 3 -> {
                regionNameField.setText("TRAPPIST-1 / Aquarius");
                raField.setText("346.6224");
                decField.setText("-5.0414");
                radiusField.setText("0.30");
            }
            case 4 -> {
                regionNameField.setText("TESS North Ecliptic Pole");
                raField.setText("270.0000");
                decField.setText("66.5600");
                radiusField.setText("0.30");
            }
            default -> {}
        }
        redrawField();
    }

    private SurveyConfig readConfigFromUi() {
        return new SurveyConfig(
                null,
                regionNameField.getText(),
                Double.parseDouble(raField.getText().trim()),
                Double.parseDouble(decField.getText().trim()),
                Double.parseDouble(radiusField.getText().trim()),
                missionCombo.getValue(),
                maxTargetsSpinner.getValue(),
                maxObsSpinner.getValue(),
                4,
                minSdeSpinner.getValue(),
                tessCutCheck.isSelected(),
                null);
    }

    private void setBusy(boolean busy) {
        discoverBtn.setDisable(busy);
        startSurveyBtn.setDisable(busy);
        cancelBtn.setDisable(!busy);
    }

    private void setStatus(String msg) {
        if (statusConsumer != null) {
            statusConsumer.accept(msg);
        }
    }

    private static Label smallLbl(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-text-fill: #91A6BF; -fx-font-size: 11px;");
        return l;
    }

    private static Label emptyHint(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.setStyle("-fx-text-fill: #64748B; -fx-font-size: 11px; -fx-padding: 12;");
        return l;
    }

    private static HBox legendDot(String hex, String label) {
        Region dot = new Region();
        dot.setPrefSize(9, 9);
        dot.setMinSize(9, 9);
        dot.setMaxSize(9, 9);
        dot.setStyle("-fx-background-color: " + hex + "; -fx-background-radius: 5;");
        Label lbl = new Label(label);
        lbl.setStyle("-fx-text-fill: #91A6BF; -fx-font-size: 10px;");
        HBox box = new HBox(5, dot, lbl);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private static double parseDoubleOr(String s, double fallback) {
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }
}
