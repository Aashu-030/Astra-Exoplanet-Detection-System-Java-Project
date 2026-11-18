package org.astra.desktop;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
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

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * ASTRA Interactive Scientific Workbench (Phase 3A + Phase 3B).
 * Provides multi-stage light-curve preprocessing, peak-preserving visualization,
 * Box Least Squares (BLS) periodogram search, phase-folded transit modeling,
 * individual transit event inspection, and CSV/JSON scientific export.
 */
public class AstraDesktopApp extends Application {

    public static final String TITLE = "ASTRA — Astronomical Signal & Transit Research Analyzer (Phase 4 Integrated Scientific Workbench)";

    private AstronomicalDataSet currentDataset;
    private PreprocessedLightCurve currentResult;
    private BlsPeriodogram currentPeriodogram;
    private PlanetaryCharacterizationResult currentCharacterization;
    private PlanetaryCharacterizationResult currentPhysicalCharacterization;
    private TransitFitResult currentPhysicalFit;
    private TransitVettingReport currentVettingReport;
    private final NasaExoplanetTapClient tapClient = new NasaExoplanetTapClient();
    private final AtomicBoolean blsCancelFlag = new AtomicBoolean(false);
    private final AtomicBoolean fitCancelFlag = new AtomicBoolean(false);
    private final AtomicBoolean blsRunning = new AtomicBoolean(false);
    private final AtomicBoolean fitRunning = new AtomicBoolean(false);
    private Stage primaryStageRef;

    // Preprocessing Charts
    private NumberAxis rawXAxis, rawYAxis;
    private LineChart<Number, Number> rawChart;

    private NumberAxis normXAxis, normYAxis;
    private LineChart<Number, Number> normChart;

    private NumberAxis detXAxis, detYAxis;
    private LineChart<Number, Number> detChart;

    // BLS Detection Charts
    private NumberAxis blsPeriodAxis, blsSdeAxis;
    private LineChart<Number, Number> blsPeriodogramChart;

    private NumberAxis phaseXAxis, phaseYAxis;
    private LineChart<Number, Number> phaseFoldedChart;

    private NumberAxis residualXAxis, residualYAxis;
    private LineChart<Number, Number> residualChart;

    // Preprocessing Controls
    private TextField upperSigmaField;
    private TextField lowerSigmaField;
    private CheckBox protectDipsCheck;
    private TextField gapDaysField;
    private TextField detrendWinField;
    private CheckBox detrendEnabledCheck;

    private TextField minBjdField;
    private TextField maxBjdField;

    // BLS Controls
    private TextField minPeriodField;
    private TextField maxPeriodField;
    private TextField minDurHoursField;
    private TextField maxDurHoursField;
    private TextField minTransitsField;
    private ProgressBar blsProgressBar;
    private ComboBox<String> candidateSelector;
    private ComboBox<String> transitEventSelector;

    // Planetary Characterization & Physical Transit Modeling Controls (Phase 4A & 4B)
    private TextField bondAlbedoField;
    private ComboBox<String> heatRedistributionSelector;
    private CheckBox preferIndividualCatalogCheck;
    private TextField limbDarkeningU1Field;
    private TextField limbDarkeningU2Field;
    private TextField supersampleNodesField;
    private ComboBox<String> limbDarkeningModeSelector;
    private ProgressBar fitProgressBar;

    // Text Reports
    private TextArea dashboardSummaryArea;
    private TextArea reportArea;
    private TextArea blsDiagnosticsArea;
    private TextArea characterizationReportArea;
    private TextArea vettingReportArea;
    private TextArea exportLogArea;
    private Label statusBanner;
    private TabPane centerTabs;
    private TabPane lightCurveExplorerTabs;

    @Override
    public void start(Stage primaryStage) {
        this.primaryStageRef = primaryStage;
        primaryStage.setTitle(TITLE);

        BorderPane root = new BorderPane();
        root.setStyle("-fx-background-color: #0f172a;");

        root.setTop(buildTopBar(primaryStage));
        root.setLeft(buildLeftControlPanel(primaryStage));
        centerTabs = buildCenterChartTabs();
        root.setCenter(centerTabs);

        HBox bottomBar = new HBox(10);
        bottomBar.setPadding(new Insets(6, 15, 6, 15));
        bottomBar.setStyle("-fx-background-color: #1e293b; -fx-border-color: #334155; -fx-border-width: 1 0 0 0;");
        statusBanner = new Label("Ready. Load a NASA Kepler/TESS FITS or CSV observation to begin preprocessing and transit search.");
        statusBanner.setStyle("-fx-text-fill: #34d399; -fx-font-size: 12px;");
        bottomBar.getChildren().add(statusBanner);
        root.setBottom(bottomBar);

        Scene scene = new Scene(root, 1280, 820);
        primaryStage.setScene(scene);
        primaryStage.show();

        List<String> params = getParameters().getRaw();
        boolean verifyMode = params.contains("--verify-and-exit");

        // Load true Kepler-10 (KIC 11904151) Q2 FITS by default if present, otherwise KIC 10666592 Q0
        Path kepler10Q2 = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits");
        Path kic10666592Q0 = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr010666592-2009131105131_llc.fits");
        if (Files.exists(kepler10Q2)) {
            loadFitsFileAsync(kepler10Q2, true);
        } else if (Files.exists(kic10666592Q0)) {
            loadFitsFileAsync(kic10666592Q0, true);
        }

        if (verifyMode) {
            new Thread(() -> {
                try {
                    Thread.sleep(10500);
                    Platform.runLater(() -> {
                        scaleTimeRange(0.5);
                        shiftTimeRange(0.1);
                        resetFullTimeRange();
                        BlsCandidate top = (currentPeriodogram != null) ? currentPeriodogram.getTopCandidate() : null;
                        PlanetaryCharacterizationResult ch = currentPhysicalCharacterization != null
                                ? currentPhysicalCharacterization : currentCharacterization;
                        TransitVettingReport vet = currentVettingReport;
                        System.out.println("JAVAFX_WORKBENCH_VERIFIED: rawSeries=" + rawChart.getData().size()
                                + ", normSeries=" + normChart.getData().size()
                                + ", detSeries=" + detChart.getData().size()
                                + ", blsSeries=" + blsPeriodogramChart.getData().size()
                                + ", phaseSeries=" + phaseFoldedChart.getData().size()
                                + ", residualSeries=" + residualChart.getData().size()
                                + ", topCandidatePeriod=" + (top != null ? String.format(Locale.US, "%.6f", top.periodDays()) : "NONE")
                                + ", topCandidateSde=" + (top != null ? String.format(Locale.US, "%.2f", top.sde()) : "0.0")
                                + ", characterizedPlanetRadiusEarth=" + (ch != null ? String.format(Locale.US, "%.3f", ch.planetRadiusEarthAnalytical().value()) : "NONE")
                                + ", vettingCategory=" + (vet != null ? vet.assessmentCategory().name() : "NONE"));
                        primaryStage.close();
                        Platform.exit();
                    });
                } catch (InterruptedException ignored) {
                }
            }, "javafx-verifier").start();
        }
    }

    private HBox buildTopBar(Stage stage) {
        HBox bar = new HBox(12);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(10, 18, 10, 18));
        bar.setStyle("-fx-background-color: #1e293b; -fx-border-color: #334155; -fx-border-width: 0 0 1 0;");

        Label title = new Label("ASTRA Scientific Workbench");
        title.setStyle("-fx-text-fill: #f8fafc; -fx-font-size: 17px; -fx-font-weight: bold;");

        Button loadFitsBtn = new Button("Load FITS");
        loadFitsBtn.setStyle("-fx-background-color: #2563eb; -fx-text-fill: white; -fx-font-weight: bold;");
        loadFitsBtn.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Open Kepler/TESS FITS Light Curve");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("FITS Files", "*.fits", "*.fits.gz"));
            File f = chooser.showOpenDialog(stage);
            if (f != null) {
                loadFitsFileAsync(f.toPath(), false);
            }
        });

        Button loadCsvBtn = new Button("Load CSV");
        loadCsvBtn.setStyle("-fx-background-color: #059669; -fx-text-fill: white; -fx-font-weight: bold;");
        loadCsvBtn.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Open CSV Light Curve");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv", "*.txt"));
            File f = chooser.showOpenDialog(stage);
            if (f != null) {
                loadCsvFileAsync(f.toPath());
            }
        });

        Button exportPreprocessedBtn = new Button("Export Preprocessed CSV");
        exportPreprocessedBtn.setStyle("-fx-background-color: #475569; -fx-text-fill: white;");
        exportPreprocessedBtn.setOnAction(e -> {
            if (currentResult == null) return;
            FileChooser chooser = new FileChooser();
            chooser.setInitialFileName("astra_preprocessed.csv");
            File f = chooser.showSaveDialog(stage);
            if (f != null) exportProcessedAsync(f.toPath());
        });

        Button exportBlsJsonBtn = new Button("Export BLS Candidates JSON");
        exportBlsJsonBtn.setStyle("-fx-background-color: #7c3aed; -fx-text-fill: white; -fx-font-weight: bold;");
        exportBlsJsonBtn.setOnAction(e -> {
            if (currentPeriodogram == null) {
                statusBanner.setText("Run BLS Transit Search first before exporting candidates.");
                return;
            }
            FileChooser chooser = new FileChooser();
            chooser.setInitialFileName("astra_bls_candidates.json");
            File f = chooser.showSaveDialog(stage);
            if (f != null) exportBlsJsonAsync(f.toPath());
        });

        Button exportPgramCsvBtn = new Button("Export Periodogram CSV");
        exportPgramCsvBtn.setStyle("-fx-background-color: #0284c7; -fx-text-fill: white;");
        exportPgramCsvBtn.setOnAction(e -> {
            if (currentPeriodogram == null) return;
            FileChooser chooser = new FileChooser();
            chooser.setInitialFileName("astra_bls_periodogram.csv");
            File f = chooser.showSaveDialog(stage);
            if (f != null) exportBlsPeriodogramCsvAsync(f.toPath());
        });

        Button exportCharJsonBtn = new Button("Export Characterization JSON");
        exportCharJsonBtn.setStyle("-fx-background-color: #d97706; -fx-text-fill: white; -fx-font-weight: bold;");
        exportCharJsonBtn.setOnAction(e -> {
            if (currentCharacterization == null) {
                statusBanner.setText("Run Planetary Characterization first before exporting.");
                return;
            }
            FileChooser chooser = new FileChooser();
            chooser.setInitialFileName("astra_planetary_characterization.json");
            File f = chooser.showSaveDialog(stage);
            if (f != null) exportCharacterizationJsonAsync(f.toPath());
        });

        Button exportVetJsonBtn = new Button("Export Phase 4B Vetting JSON");
        exportVetJsonBtn.setStyle("-fx-background-color: #e11d48; -fx-text-fill: white; -fx-font-weight: bold;");
        exportVetJsonBtn.setOnAction(e -> {
            if (currentPhysicalFit == null || currentVettingReport == null) {
                statusBanner.setText("Run Physical Transit Fit & Vetting first before exporting.");
                return;
            }
            FileChooser chooser = new FileChooser();
            chooser.setInitialFileName("astra_phase4b_vetting.json");
            File f = chooser.showSaveDialog(stage);
            if (f != null) exportVettingJsonAsync(f.toPath());
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label runtimeInfo = new Label("Java " + System.getProperty("java.version") + " | Peak-Preserving Display");
        runtimeInfo.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");

        bar.getChildren().addAll(title, loadFitsBtn, loadCsvBtn, exportPreprocessedBtn, exportBlsJsonBtn, exportPgramCsvBtn, exportCharJsonBtn, exportVetJsonBtn, spacer, runtimeInfo);
        return bar;
    }

    private ScrollPane buildLeftControlPanel(Stage stage) {
        VBox box = new VBox(8);
        box.setPrefWidth(300);
        box.setPadding(new Insets(12));
        box.setStyle("-fx-background-color: #1e293b;");

        // Section 1: Preprocessing Config
        Label cfgTitle = new Label("1. Preprocessing Pipeline");
        cfgTitle.setStyle("-fx-text-fill: #38bdf8; -fx-font-size: 13px; -fx-font-weight: bold;");

        PreprocessingConfig def = PreprocessingConfig.defaultTransitPreserving();
        upperSigmaField = new TextField(String.valueOf(def.upperSigmaClip()));
        lowerSigmaField = new TextField(String.valueOf(def.lowerSigmaClip()));
        protectDipsCheck = new CheckBox("Protect Consecutive Transit Dips");
        protectDipsCheck.setSelected(def.protectConsecutiveDips());
        protectDipsCheck.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 11px;");
        gapDaysField = new TextField(String.valueOf(def.gapThresholdDays()));
        detrendWinField = new TextField(String.valueOf(def.detrendWindowDays()));
        detrendEnabledCheck = new CheckBox("Enable Robust Detrending");
        detrendEnabledCheck.setSelected(def.detrendEnabled());
        detrendEnabledCheck.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 11px;");

        HBox prepBtnRow = new HBox(6);
        Button runPrepBtn = new Button("Re-Run Preprocess");
        runPrepBtn.setStyle("-fx-background-color: #3b82f6; -fx-text-fill: white; -fx-font-weight: bold;");
        runPrepBtn.setOnAction(e -> rerunPreprocessingAsync(false));
        Button resetPrepBtn = new Button("Reset");
        resetPrepBtn.setOnAction(e -> {
            PreprocessingConfig d = PreprocessingConfig.defaultTransitPreserving();
            upperSigmaField.setText(String.valueOf(d.upperSigmaClip()));
            lowerSigmaField.setText(String.valueOf(d.lowerSigmaClip()));
            protectDipsCheck.setSelected(d.protectConsecutiveDips());
            gapDaysField.setText(String.valueOf(d.gapThresholdDays()));
            detrendWinField.setText(String.valueOf(d.detrendWindowDays()));
            detrendEnabledCheck.setSelected(d.detrendEnabled());
            rerunPreprocessingAsync(false);
        });
        prepBtnRow.getChildren().addAll(runPrepBtn, resetPrepBtn);

        // Section 2: BLS Transit Detection Workspace
        Label blsTitle = new Label("2. BLS Transit Search Engine");
        blsTitle.setStyle("-fx-text-fill: #a855f7; -fx-font-size: 13px; -fx-font-weight: bold;");

        BlsConfig defBls = BlsConfig.defaultShortPeriodSearch();
        minPeriodField = new TextField(String.valueOf(defBls.minPeriodDays()));
        maxPeriodField = new TextField(String.valueOf(defBls.maxPeriodDays()));
        minDurHoursField = new TextField(String.valueOf(defBls.minDurationHours()));
        maxDurHoursField = new TextField(String.valueOf(defBls.maxDurationHours()));
        minTransitsField = new TextField(String.valueOf(defBls.minObservedTransits()));

        HBox blsBtnRow = new HBox(6);
        Button runBlsBtn = new Button("Run BLS Search");
        runBlsBtn.setStyle("-fx-background-color: #8b5cf6; -fx-text-fill: white; -fx-font-weight: bold;");
        runBlsBtn.setOnAction(e -> runBlsSearchAsync());

        Button cancelBlsBtn = new Button("Cancel");
        cancelBlsBtn.setStyle("-fx-background-color: #ef4444; -fx-text-fill: white;");
        cancelBlsBtn.setOnAction(e -> blsCancelFlag.set(true));
        blsBtnRow.getChildren().addAll(runBlsBtn, cancelBlsBtn);

        blsProgressBar = new ProgressBar(0.0);
        blsProgressBar.setMaxWidth(Double.MAX_VALUE);

        candidateSelector = new ComboBox<>();
        candidateSelector.setMaxWidth(Double.MAX_VALUE);
        candidateSelector.setPromptText("Select Ranked Candidate...");
        candidateSelector.setOnAction(e -> {
            int idx = candidateSelector.getSelectionModel().getSelectedIndex();
            if (currentPeriodogram != null && idx >= 0 && idx < currentPeriodogram.getCandidates().size()) {
                displayCandidatePhaseFoldAndEvents(currentPeriodogram.getCandidates().get(idx));
            }
        });

        transitEventSelector = new ComboBox<>();
        transitEventSelector.setMaxWidth(Double.MAX_VALUE);
        transitEventSelector.setPromptText("Jump to Predicted Transit Window...");
        transitEventSelector.setOnAction(e -> jumpToSelectedTransitWindow());

        // Section 3: Planetary Characterization & Physical Transit Modeling (Phase 4A & 4B)
        Label charTitle = new Label("3. Physical Transit Fit & Vetting (4A/4B)");
        charTitle.setStyle("-fx-text-fill: #fbbf24; -fx-font-size: 13px; -fx-font-weight: bold;");

        bondAlbedoField = new TextField("0.00");
        heatRedistributionSelector = new ComboBox<>();
        heatRedistributionSelector.setMaxWidth(Double.MAX_VALUE);
        heatRedistributionSelector.getItems().addAll(
                "f = 0.25 (Uniform Global 4pi Redistribution)",
                "f = 0.50 (Uniform Dayside-Only Redistribution)",
                "f = 0.6667 (Instant Reradiation / Zero Circulation)"
        );
        heatRedistributionSelector.getSelectionModel().select(0);

        limbDarkeningU1Field = new TextField("0.40");
        limbDarkeningU2Field = new TextField("0.26");
        supersampleNodesField = new TextField("11");

        limbDarkeningModeSelector = new ComboBox<>();
        limbDarkeningModeSelector.setMaxWidth(Double.MAX_VALUE);
        limbDarkeningModeSelector.getItems().addAll(
                "Constrained Gaussian Prior (sigma=0.08)",
                "Fixed to Stellar Prior (u1, u2)",
                "Free Kipping-Bounded Fit"
        );
        limbDarkeningModeSelector.getSelectionModel().select(0);

        preferIndividualCatalogCheck = new CheckBox("Prefer Published Solution (ps default_flag=1)");
        preferIndividualCatalogCheck.setSelected(true);
        preferIndividualCatalogCheck.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 11px;");

        HBox fitBtnRow = new HBox(6);
        Button runCharBtn = new Button("Fit Physical Model & Vet");
        runCharBtn.setStyle("-fx-background-color: #d97706; -fx-text-fill: white; -fx-font-weight: bold;");
        runCharBtn.setOnAction(e -> runPlanetaryCharacterizationAsync());

        Button cancelFitBtn = new Button("Cancel Fit");
        cancelFitBtn.setStyle("-fx-background-color: #ef4444; -fx-text-fill: white;");
        cancelFitBtn.setOnAction(e -> fitCancelFlag.set(true));
        fitBtnRow.getChildren().addAll(runCharBtn, cancelFitBtn);

        fitProgressBar = new ProgressBar(0.0);
        fitProgressBar.setMaxWidth(Double.MAX_VALUE);

        // Section 4: Time Navigation
        Label navTitle = new Label("4. Time-Range Zoom & Pan (BJD)");
        navTitle.setStyle("-fx-text-fill: #34d399; -fx-font-size: 13px; -fx-font-weight: bold;");

        minBjdField = new TextField();
        maxBjdField = new TextField();
        Button applyRangeBtn = new Button("Apply Time Range");
        applyRangeBtn.setMaxWidth(Double.MAX_VALUE);
        applyRangeBtn.setOnAction(e -> applyCustomTimeRange());

        HBox zoomPanRow = new HBox(4);
        Button zoomInBtn = new Button("+Zoom");
        Button zoomOutBtn = new Button("-Zoom");
        Button panLeftBtn = new Button("◀");
        Button panRightBtn = new Button("▶");
        Button resetZoomBtn = new Button("Full");
        zoomInBtn.setOnAction(e -> scaleTimeRange(0.5));
        zoomOutBtn.setOnAction(e -> scaleTimeRange(2.0));
        panLeftBtn.setOnAction(e -> shiftTimeRange(-0.25));
        panRightBtn.setOnAction(e -> shiftTimeRange(0.25));
        resetZoomBtn.setOnAction(e -> resetFullTimeRange());
        zoomPanRow.getChildren().addAll(zoomInBtn, zoomOutBtn, panLeftBtn, panRightBtn, resetZoomBtn);

        box.getChildren().addAll(
                cfgTitle,
                labeledControl("Upper / Lower Sigma Clip:", new HBox(4, upperSigmaField, lowerSigmaField)),
                protectDipsCheck,
                labeledControl("Gap Split / Detrend Window (d):", new HBox(4, gapDaysField, detrendWinField)),
                detrendEnabledCheck,
                prepBtnRow,
                new Separator(),
                blsTitle,
                labeledControl("Period Range [Min, Max] (days):", new HBox(4, minPeriodField, maxPeriodField)),
                labeledControl("Duration Range [Min, Max] (hrs):", new HBox(4, minDurHoursField, maxDurHoursField)),
                labeledControl("Min Observed Transits:", minTransitsField),
                blsBtnRow,
                blsProgressBar,
                labeledControl("Inspect Ranked Candidate:", candidateSelector),
                labeledControl("Inspect Individual Transit Event:", transitEventSelector),
                new Separator(),
                charTitle,
                labeledControl("Limb Darkening [u1, u2] & Mode:", new VBox(3, new HBox(4, limbDarkeningU1Field, limbDarkeningU2Field), limbDarkeningModeSelector)),
                labeledControl("Exposure Supersample Nodes & Albedo:", new HBox(4, supersampleNodesField, bondAlbedoField)),
                labeledControl("Assumed Heat Redistribution f:", heatRedistributionSelector),
                preferIndividualCatalogCheck,
                fitBtnRow,
                fitProgressBar,
                new Separator(),
                navTitle,
                labeledControl("BJD Range [Min, Max]:", new HBox(4, minBjdField, maxBjdField)),
                applyRangeBtn,
                zoomPanRow
        );

        ScrollPane sp = new ScrollPane(box);
        sp.setFitToWidth(true);
        sp.setStyle("-fx-background: #1e293b; -fx-background-color: #1e293b;");
        return sp;
    }

    private VBox labeledControl(String labelText, javafx.scene.Node field) {
        Label l = new Label(labelText);
        l.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");
        return new VBox(2, l, field);
    }

    private TabPane buildCenterChartTabs() {
        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        // Preprocessing Charts
        rawXAxis = new NumberAxis();
        rawXAxis.setForceZeroInRange(false);
        rawYAxis = new NumberAxis();
        rawYAxis.setForceZeroInRange(false);
        rawChart = createStyledChart("Original Calibrated Stellar Brightness vs Time", rawXAxis, rawYAxis);

        normXAxis = new NumberAxis();
        normXAxis.setForceZeroInRange(false);
        normYAxis = new NumberAxis();
        normYAxis.setForceZeroInRange(false);
        normChart = createStyledChart("Normalized Brightness, Stellar Trend Baseline & Masked Outliers", normXAxis, normYAxis);

        detXAxis = new NumberAxis();
        detXAxis.setForceZeroInRange(false);
        detYAxis = new NumberAxis();
        detYAxis.setForceZeroInRange(false);
        detChart = createStyledChart("Detrended Transit-Preserving Light Curve (Peak-Preserving Display)", detXAxis, detYAxis);

        // BLS Periodogram Chart
        blsPeriodAxis = new NumberAxis();
        blsPeriodAxis.setLabel("Trial Orbital Period P (days)");
        blsPeriodAxis.setForceZeroInRange(false);
        blsSdeAxis = new NumberAxis();
        blsSdeAxis.setLabel("Signal Detection Efficiency (SDE)");
        blsSdeAxis.setForceZeroInRange(false);
        blsPeriodogramChart = createStyledChart("Box Least Squares (BLS) Periodogram Spectrum", blsPeriodAxis, blsSdeAxis);

        // Phase-Folded Light Curve + Box Model + Physical Limb-Darkened Model Chart
        phaseXAxis = new NumberAxis();
        phaseXAxis.setLabel("Orbital Phase Time from Mid-Transit T0 (hours)");
        phaseXAxis.setForceZeroInRange(false);
        phaseYAxis = new NumberAxis();
        phaseYAxis.setLabel("Detrended Relative Flux");
        phaseYAxis.setForceZeroInRange(false);
        phaseFoldedChart = createStyledChart("Phase-Folded Light Curve: BLS Box Model vs Limb-Darkened Physical Model", phaseXAxis, phaseYAxis);

        // Physical Model Residual Chart (Phase 4B)
        residualXAxis = new NumberAxis();
        residualXAxis.setLabel("Orbital Phase Time from Mid-Transit T0 (hours)");
        residualXAxis.setForceZeroInRange(false);
        residualYAxis = new NumberAxis();
        residualYAxis.setLabel("Observed - Physical Model Residual (ppm)");
        residualYAxis.setForceZeroInRange(false);
        residualChart = createStyledChart("Phase-Folded Physical Transit Model Residuals (ppm)", residualXAxis, residualYAxis);

        // SplitPane combining Phase-Folded Overlay (top) and Residual Chart (bottom)
        javafx.scene.control.SplitPane phaseAndResidualSplit = new javafx.scene.control.SplitPane(phaseFoldedChart, residualChart);
        phaseAndResidualSplit.setOrientation(javafx.geometry.Orientation.VERTICAL);
        phaseAndResidualSplit.setDividerPositions(0.66);
        phaseAndResidualSplit.setStyle("-fx-background-color: #0f172a;");

        // Reports
        dashboardSummaryArea = new TextArea("No dataset loaded yet. Use 'Load FITS', 'Load CSV', or quick-load a NASA Kepler target below.");
        dashboardSummaryArea.setEditable(false);
        dashboardSummaryArea.setStyle("-fx-control-inner-background: #0f172a; -fx-text-fill: #e2e8f0; -fx-font-family: Consolas; -fx-font-size: 12px;");

        reportArea = new TextArea();
        reportArea.setEditable(false);
        reportArea.setStyle("-fx-control-inner-background: #0f172a; -fx-text-fill: #38bdf8; -fx-font-family: Consolas; -fx-font-size: 12px;");

        blsDiagnosticsArea = new TextArea();
        blsDiagnosticsArea.setEditable(false);
        blsDiagnosticsArea.setStyle("-fx-control-inner-background: #0f172a; -fx-text-fill: #e879f9; -fx-font-family: Consolas; -fx-font-size: 12px;");

        characterizationReportArea = new TextArea();
        characterizationReportArea.setEditable(false);
        characterizationReportArea.setStyle("-fx-control-inner-background: #0f172a; -fx-text-fill: #fbbf24; -fx-font-family: Consolas; -fx-font-size: 12px;");

        vettingReportArea = new TextArea();
        vettingReportArea.setEditable(false);
        vettingReportArea.setStyle("-fx-control-inner-background: #0f172a; -fx-text-fill: #34d399; -fx-font-family: Consolas; -fx-font-size: 12px;");

        exportLogArea = new TextArea("Ready to export scientific tables and JSON provenance reports.\n");
        exportLogArea.setEditable(false);
        exportLogArea.setStyle("-fx-control-inner-background: #0f172a; -fx-text-fill: #94a3b8; -fx-font-family: Consolas; -fx-font-size: 12px;");

        // Workspace 1: Dashboard & Data Import
        VBox dashboardPane = buildDashboardWorkspace();

        // Workspace 2: Light Curve Explorer (Raw, Normalized+Trend, Detrended)
        lightCurveExplorerTabs = new TabPane();
        lightCurveExplorerTabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        lightCurveExplorerTabs.getTabs().addAll(
                new Tab("Detrended Light Curve", detChart),
                new Tab("Normalized + Trend", normChart),
                new Tab("Raw Calibrated Flux", rawChart)
        );

        // Workspace 4: Transit Detection (BLS Periodogram + Candidate Report)
        SplitPane blsSplit = new SplitPane(blsPeriodogramChart, blsDiagnosticsArea);
        blsSplit.setOrientation(javafx.geometry.Orientation.VERTICAL);
        blsSplit.setDividerPositions(0.58);
        blsSplit.setStyle("-fx-background-color: #0f172a;");

        // Workspace 6: Transit Modeling & Vetting (Phase-Folded + Residuals | Vetting Diagnostics)
        SplitPane modelingAndVettingSplit = new SplitPane(phaseAndResidualSplit, vettingReportArea);
        modelingAndVettingSplit.setOrientation(javafx.geometry.Orientation.HORIZONTAL);
        modelingAndVettingSplit.setDividerPositions(0.55);
        modelingAndVettingSplit.setStyle("-fx-background-color: #0f172a;");

        // Workspace 7: Results & Export
        VBox exportPane = buildExportWorkspace();

        Tab tabDashboard = new Tab("1. Dashboard & Import", dashboardPane);
        Tab tabExplorer = new Tab("2. Light Curve Explorer", lightCurveExplorerTabs);
        Tab tabPrep = new Tab("3. Scientific Preprocessing", reportArea);
        Tab tabBls = new Tab("4. Transit Detection (BLS)", blsSplit);
        Tab tabChar = new Tab("5. Planetary Characterization", characterizationReportArea);
        Tab tabVet = new Tab("6. Transit Modeling & Vetting", modelingAndVettingSplit);
        Tab tabExport = new Tab("7. Results & Export", exportPane);

        tabs.getTabs().addAll(tabDashboard, tabExplorer, tabPrep, tabBls, tabChar, tabVet, tabExport);
        return tabs;
    }

    private VBox buildDashboardWorkspace() {
        VBox pane = new VBox(10);
        pane.setPadding(new Insets(14));
        pane.setStyle("-fx-background-color: #0f172a;");

        Label header = new Label("ASTRA Scientific Workstation — Data Import & Pipeline Overview");
        header.setStyle("-fx-text-fill: #f8fafc; -fx-font-size: 16px; -fx-font-weight: bold;");

        HBox quickLoadBar = new HBox(8);
        quickLoadBar.setAlignment(Pos.CENTER_LEFT);
        Label qlLabel = new Label("Quick-Load NASA Kepler FITS:");
        qlLabel.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 12px;");

        Button k10Btn = new Button("Kepler-10 b (KIC 11904151 Q2)");
        k10Btn.setStyle("-fx-background-color: #1d4ed8; -fx-text-fill: white; -fx-font-weight: bold;");
        k10Btn.setOnAction(e -> loadFitsFileAsync(
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits"), true));

        Button hatp7Btn = new Button("HAT-P-7 b (KIC 10666592 Q0)");
        hatp7Btn.setStyle("-fx-background-color: #0f766e; -fx-text-fill: white; -fx-font-weight: bold;");
        hatp7Btn.setOnAction(e -> loadFitsFileAsync(
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr010666592-2009131105131_llc.fits"), true));

        Button tres2Btn = new Button("TrES-2 b (KIC 11446443 Q0)");
        tres2Btn.setStyle("-fx-background-color: #7c3aed; -fx-text-fill: white; -fx-font-weight: bold;");
        tres2Btn.setOnAction(e -> loadFitsFileAsync(
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011446443-2009131105131_llc.fits"), true));

        quickLoadBar.getChildren().addAll(qlLabel, k10Btn, hatp7Btn, tres2Btn);
        VBox.setVgrow(dashboardSummaryArea, Priority.ALWAYS);
        pane.getChildren().addAll(header, quickLoadBar, dashboardSummaryArea);
        return pane;
    }

    private VBox buildExportWorkspace() {
        VBox pane = new VBox(10);
        pane.setPadding(new Insets(14));
        pane.setStyle("-fx-background-color: #0f172a;");

        Label header = new Label("Scientific Results & Provenance-Tagged Export Hub");
        header.setStyle("-fx-text-fill: #f8fafc; -fx-font-size: 16px; -fx-font-weight: bold;");

        HBox row1 = new HBox(8);
        Button expPrep = new Button("Export Preprocessed CSV");
        expPrep.setStyle("-fx-background-color: #475569; -fx-text-fill: white;");
        expPrep.setOnAction(e -> chooseSaveAndRun("astra_preprocessed.csv", this::exportProcessedAsync));

        Button expBlsJson = new Button("Export BLS Candidates JSON");
        expBlsJson.setStyle("-fx-background-color: #7c3aed; -fx-text-fill: white;");
        expBlsJson.setOnAction(e -> chooseSaveAndRun("astra_bls_candidates.json", this::exportBlsJsonAsync));

        Button expBlsCsv = new Button("Export BLS Periodogram CSV");
        expBlsCsv.setStyle("-fx-background-color: #0284c7; -fx-text-fill: white;");
        expBlsCsv.setOnAction(e -> chooseSaveAndRun("astra_bls_periodogram.csv", this::exportBlsPeriodogramCsvAsync));
        row1.getChildren().addAll(expPrep, expBlsJson, expBlsCsv);

        HBox row2 = new HBox(8);
        Button expCharJson = new Button("Export Characterization JSON");
        expCharJson.setStyle("-fx-background-color: #d97706; -fx-text-fill: white;");
        expCharJson.setOnAction(e -> chooseSaveAndRun("astra_planetary_characterization.json", this::exportCharacterizationJsonAsync));

        Button expCharCsv = new Button("Export Characterization CSV");
        expCharCsv.setStyle("-fx-background-color: #b45309; -fx-text-fill: white;");
        expCharCsv.setOnAction(e -> chooseSaveAndRun("astra_planetary_characterization.csv", this::exportCharacterizationCsvAsync));

        Button expVetJson = new Button("Export Phase 4B Vetting JSON");
        expVetJson.setStyle("-fx-background-color: #e11d48; -fx-text-fill: white;");
        expVetJson.setOnAction(e -> chooseSaveAndRun("astra_phase4b_vetting.json", this::exportVettingJsonAsync));

        Button expResCsv = new Button("Export Phase-Window Residuals CSV");
        expResCsv.setStyle("-fx-background-color: #059669; -fx-text-fill: white;");
        expResCsv.setOnAction(e -> chooseSaveAndRun("astra_phase4b_residuals.csv", this::exportPhaseWindowCsvAsync));
        row2.getChildren().addAll(expCharJson, expCharCsv, expVetJson, expResCsv);

        VBox.setVgrow(exportLogArea, Priority.ALWAYS);
        pane.getChildren().addAll(header, row1, row2, exportLogArea);
        return pane;
    }

    private void chooseSaveAndRun(String defaultFileName, java.util.function.Consumer<Path> exporter) {
        FileChooser chooser = new FileChooser();
        chooser.setInitialFileName(defaultFileName);
        File f = chooser.showSaveDialog(primaryStageRef);
        if (f != null) {
            exporter.accept(f.toPath());
        }
    }

    private LineChart<Number, Number> createStyledChart(String title, NumberAxis xAxis, NumberAxis yAxis) {
        LineChart<Number, Number> chart = new LineChart<>(xAxis, yAxis);
        chart.setTitle(title);
        chart.setAnimated(false);
        chart.setCreateSymbols(true);
        chart.setStyle("-fx-background-color: #0f172a;");
        chart.setOnScroll(event -> {
            event.consume();
            double factor = (event.getDeltaY() > 0) ? 0.8 : 1.25;
            scaleTimeRange(factor);
        });
        return chart;
    }

    private void invalidateDownstreamResults() {
        blsCancelFlag.set(true);
        fitCancelFlag.set(true);
        currentPeriodogram = null;
        currentCharacterization = null;
        currentPhysicalCharacterization = null;
        currentPhysicalFit = null;
        currentVettingReport = null;
        blsPeriodogramChart.getData().clear();
        phaseFoldedChart.getData().clear();
        residualChart.getData().clear();
        candidateSelector.getItems().clear();
        transitEventSelector.getItems().clear();
        blsDiagnosticsArea.clear();
        characterizationReportArea.clear();
        vettingReportArea.clear();
        blsProgressBar.setProgress(0.0);
        fitProgressBar.setProgress(0.0);
    }

    private void loadFitsFileAsync(Path fitsPath, boolean autoRunBls) {
        statusBanner.setText("Loading FITS observation in background: " + fitsPath.getFileName() + " ...");
        Platform.runLater(this::invalidateDownstreamResults);
        new Thread(() -> {
            try {
                FitsLightCurveReader reader = new FitsLightCurveReader();
                AstronomicalDataSet dataset = reader.read(fitsPath);
                currentDataset = dataset;
                Platform.runLater(() -> rerunPreprocessingAsync(autoRunBls));
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("FITS Load Error: " + ex.getMessage()));
            }
        }, "astra-fits-loader").start();
    }

    private void loadCsvFileAsync(Path csvPath) {
        statusBanner.setText("Loading CSV observation in background: " + csvPath.getFileName() + " ...");
        Platform.runLater(this::invalidateDownstreamResults);
        new Thread(() -> {
            try {
                CsvLightCurveReader reader = new CsvLightCurveReader();
                AstronomicalDataSet dataset = reader.read(csvPath, csvPath.getFileName().toString());
                currentDataset = dataset;
                Platform.runLater(() -> rerunPreprocessingAsync(false));
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("CSV Load Error: " + ex.getMessage()));
            }
        }, "astra-csv-loader").start();
    }

    private void rerunPreprocessingAsync(boolean autoRunBls) {
        if (currentDataset == null) return;
        invalidateDownstreamResults();
        final PreprocessingConfig cfg;
        try {
            cfg = new PreprocessingConfig(
                    Double.parseDouble(upperSigmaField.getText().trim()),
                    Double.parseDouble(lowerSigmaField.getText().trim()),
                    protectDipsCheck.isSelected(),
                    Double.parseDouble(gapDaysField.getText().trim()),
                    Double.parseDouble(detrendWinField.getText().trim()),
                    detrendEnabledCheck.isSelected()
            );
        } catch (Exception ex) {
            statusBanner.setText("Invalid preprocessing parameter: " + ex.getMessage());
            return;
        }

        statusBanner.setText("Running scientific preprocessing pipeline on background worker thread...");
        AstronomicalDataSet ds = currentDataset;

        new Thread(() -> {
            try {
                LightCurvePreprocessor preprocessor = new LightCurvePreprocessor();
                PreprocessedLightCurve result = preprocessor.process(ds.getLightCurve(), cfg);
                Platform.runLater(() -> {
                    currentResult = result;
                    populateChartsAndReport(ds, result);
                    if (autoRunBls) {
                        runBlsSearchAsync();
                    }
                });
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("Preprocessing Error: " + ex.getMessage()));
            }
        }, "astra-preprocessor-worker").start();
    }

    private void populateChartsAndReport(AstronomicalDataSet ds, PreprocessedLightCurve res) {
        ObservationMetadata meta = ds.getMetadata();
        PreprocessingStatistics stats = res.getStatistics();

        rawYAxis.setLabel("Original Flux (" + meta.fluxUnit() + ")");
        rawXAxis.setLabel("Time (" + meta.timeStandard() + " - " + meta.timeSys() + ")");
        normXAxis.setLabel("Time (" + meta.timeStandard() + " - " + meta.timeSys() + ")");
        detXAxis.setLabel("Time (" + meta.timeStandard() + " - " + meta.timeSys() + ")");

        double[] times = res.getFullTimestamps();
        double[] rawFlux = res.getRawLightCurve().getFlux();
        double[] normFlux = res.getFullNormalizedFlux();
        double[] trend = res.getFullTrendBaseline();
        boolean[] mask = res.getOutlierMask();

        // Use Peak-Preserving Min/Max Bucket Downsampler (up to 3,000 display points) so narrow 1-2 cadence dips are NEVER hidden
        double[][] rawDown = PhaseFolder.downsamplePeakPreserving(times, rawFlux, 3000);
        XYChart.Series<Number, Number> rawSeries = new XYChart.Series<>();
        rawSeries.setName(meta.targetId() + " Raw (" + meta.fluxType() + " " + meta.fluxUnit() + ")");
        for (int i = 0; i < rawDown[0].length; i++) {
            rawSeries.getData().add(new XYChart.Data<>(rawDown[0][i], rawDown[1][i]));
        }
        rawChart.getData().setAll(rawSeries);

        // Normalized + Trend + Outliers
        LightCurve normLc = res.getNormalizedLightCurve();
        double[][] normDown = PhaseFolder.downsamplePeakPreserving(normLc.getTime(), normLc.getFlux(), 3000);
        XYChart.Series<Number, Number> normSeries = new XYChart.Series<>();
        normSeries.setName("Normalized Flux (Valid Samples)");
        for (int i = 0; i < normDown[0].length; i++) {
            normSeries.getData().add(new XYChart.Data<>(normDown[0][i], normDown[1][i]));
        }

        double[][] trendDown = PhaseFolder.downsamplePeakPreserving(times, trend, 1500);
        XYChart.Series<Number, Number> trendSeries = new XYChart.Series<>();
        trendSeries.setName("Estimated Stellar Trend Baseline");
        for (int i = 0; i < trendDown[0].length; i++) {
            trendSeries.getData().add(new XYChart.Data<>(trendDown[0][i], trendDown[1][i]));
        }

        XYChart.Series<Number, Number> outlierSeries = new XYChart.Series<>();
        outlierSeries.setName("Masked / Rejected Outliers");
        for (int i = 0; i < times.length; i++) {
            if (mask[i]) {
                outlierSeries.getData().add(new XYChart.Data<>(times[i], normFlux[i]));
            }
        }

        XYChart.Series<Number, Number> gapMarkers = new XYChart.Series<>();
        gapMarkers.setName("Segment Boundary Markers");
        for (ObservationSegment seg : res.getSegments()) {
            if (seg.segmentIndex() > 0) {
                gapMarkers.getData().add(new XYChart.Data<>(seg.startTimeBjd(), trend[seg.startIndex()]));
            }
        }
        normChart.getData().setAll(normSeries, trendSeries, outlierSeries, gapMarkers);

        // Detrended Chart with Peak-Preserving Min/Max Envelope
        LightCurve detLc = res.getDetrendedLightCurve();
        double[][] detDown = PhaseFolder.downsamplePeakPreserving(detLc.getTime(), detLc.getFlux(), 3000);
        XYChart.Series<Number, Number> detSeries = new XYChart.Series<>();
        detSeries.setName("Detrended Relative Flux (Peak-Preserving)");
        for (int i = 0; i < detDown[0].length; i++) {
            detSeries.getData().add(new XYChart.Data<>(detDown[0][i], detDown[1][i]));
        }
        detChart.getData().setAll(detSeries);

        resetFullTimeRange();

        StringBuilder sb = new StringBuilder();
        sb.append("=== ASTRA PHASE 3A SCIENTIFIC PREPROCESSING REPORT ===\n");
        sb.append(String.format(Locale.US, "Target Identifier:       %s (%s)\n", meta.targetId(), meta.mission().getDisplayName()));
        sb.append(String.format(Locale.US, "Input / Clean Epochs:    %d / %d (%d outliers masked)\n",
                stats.inputEpochCount(), stats.validEpochCount(), stats.rejectedOutlierCount()));
        sb.append(String.format(Locale.US, "Segments / Cadence:      %d segments | %.6f d (%.2f min)\n",
                stats.segmentCount(), stats.medianCadenceDays(), stats.medianCadenceDays() * 1440.0));
        sb.append(String.format(Locale.US, "Point-to-Point Scatter:  %.2f ppm\n", stats.pointToPointSigmaPpm()));
        reportArea.setText(sb.toString());

        StringBuilder dash = new StringBuilder();
        dash.append("=== ASTRA TARGET & OBSERVATION SUMMARY ===\n");
        dash.append(String.format(Locale.US, "Target Identifier    : %s (%s)\n", meta.targetId(), meta.mission().getDisplayName()));
        dash.append(String.format(Locale.US, "Source File          : %s\n", ds.getSourceOrigin()));
        dash.append(String.format(Locale.US, "J2000 Coordinates    : RA = %.5f deg, Dec = %.5f deg | Mag = %.2f\n",
                meta.raDegrees(), meta.decDegrees(), meta.keplerOrTessMag()));
        dash.append(String.format(Locale.US, "Time System          : %s (%s, BJDREFI=%.1f, BJDREFF=%.6f)\n",
                meta.timeStandard(), meta.timeSys(), meta.bjdRefI(), meta.bjdRefF()));
        dash.append(String.format(Locale.US, "Observation Span     : %.6f .. %.6f BJD (%.3f days)\n",
                meta.startTimeBjd(), meta.endTimeBjd(), meta.endTimeBjd() - meta.startTimeBjd()));
        dash.append(String.format(Locale.US, "Active Exposure Time : %.2f s (%.2f min) | Cadence Spacing = %.2f s (%.2f min)\n",
                meta.exposureDurationSeconds(), meta.exposureDurationMinutes(),
                meta.medianCadenceSpacingSeconds(), meta.medianCadenceSpacingMinutes()));
        dash.append(String.format(Locale.US, "Aperture Crowding    : CROWDSAP = %.4f (Third-light dilution L_3 = %.4f)\n",
                meta.crowdingFraction(), meta.estimatedThirdLightDilution()));
        dash.append(String.format(Locale.US, "Clean / Raw Epochs   : %d / %d valid (%d quality-filtered, %d post-mask outliers, p2p scatter = %.2f ppm)\n\n",
                stats.validEpochCount(), meta.totalFrames(), meta.totalFrames() - stats.inputEpochCount(),
                stats.rejectedOutlierCount(), stats.pointToPointSigmaPpm()));
        dash.append("Workflow Status: [1] Data Imported -> [2] Preprocessed -> [3] Ready for BLS Search & Physical Modeling/Vetting.");
        dashboardSummaryArea.setText(dash.toString());
    }

    private void runBlsSearchAsync() {
        if (currentResult == null) {
            statusBanner.setText("Load and preprocess a light curve first.");
            return;
        }
        if (!blsRunning.compareAndSet(false, true)) {
            statusBanner.setText("A BLS transit search is already running. Wait or click Cancel.");
            return;
        }

        final BlsConfig cfg;
        try {
            BlsConfig d = BlsConfig.defaultShortPeriodSearch();
            cfg = new BlsConfig(
                    Double.parseDouble(minPeriodField.getText().trim()),
                    Double.parseDouble(maxPeriodField.getText().trim()),
                    Double.parseDouble(minDurHoursField.getText().trim()),
                    Double.parseDouble(maxDurHoursField.getText().trim()),
                    d.durationGridSteps(),
                    d.phaseBins(),
                    d.oversamplingFactor(),
                    d.maxTrialPeriods(),
                    Integer.parseInt(minTransitsField.getText().trim()),
                    d.minInTransitPoints(),
                    d.topCandidatesCount(),
                    d.workerThreads()
            );
        } catch (Exception ex) {
            blsRunning.set(false);
            statusBanner.setText("Invalid BLS search parameter: " + ex.getMessage());
            return;
        }

        blsCancelFlag.set(false);
        blsProgressBar.setProgress(0.0);
        statusBanner.setText("Running Box Least Squares (BLS) periodogram search on background worker pool...");
        LightCurve detLc = currentResult.getDetrendedLightCurve();

        new Thread(() -> {
            try {
                BoxLeastSquaresAnalyzer analyzer = new BoxLeastSquaresAnalyzer();
                BlsPeriodogram pgram = analyzer.analyze(
                        detLc,
                        cfg,
                        prog -> Platform.runLater(() -> blsProgressBar.setProgress(prog)),
                        blsCancelFlag
                );
                if (blsCancelFlag.get()) {
                    Platform.runLater(() -> statusBanner.setText("BLS transit search cancelled by user."));
                    return;
                }
                Platform.runLater(() -> {
                    currentPeriodogram = pgram;
                    populateBlsWorkspace(pgram);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("BLS Search Error: " + ex.getMessage()));
            } finally {
                blsRunning.set(false);
            }
        }, "astra-bls-coordinator").start();
    }

    private void populateBlsWorkspace(BlsPeriodogram pgram) {
        // 1. Plot Periodogram Spectrum using Peak-Preserving Min/Max Downsampler so sharp narrow period peaks are never lost
        double[] periods = pgram.getTrialPeriodsDays();
        double[] sde = pgram.getSdeSpectrum();
        double[][] downPgram = PhaseFolder.downsamplePeakPreserving(periods, sde, 3000);

        XYChart.Series<Number, Number> pgramSeries = new XYChart.Series<>();
        pgramSeries.setName("BLS Signal Detection Efficiency (SDE)");
        for (int i = 0; i < downPgram[0].length; i++) {
            pgramSeries.getData().add(new XYChart.Data<>(downPgram[0][i], downPgram[1][i]));
        }

        // Overlay markers on Top Ranked Candidate Peaks
        XYChart.Series<Number, Number> peakMarkers = new XYChart.Series<>();
        peakMarkers.setName("Ranked Candidate Peaks");
        for (BlsCandidate c : pgram.getCandidates()) {
            peakMarkers.getData().add(new XYChart.Data<>(c.periodDays(), c.sde()));
        }
        blsPeriodogramChart.getData().setAll(pgramSeries, peakMarkers);

        // 2. Populate Candidate Selector
        candidateSelector.getItems().clear();
        for (BlsCandidate c : pgram.getCandidates()) {
            candidateSelector.getItems().add(String.format(Locale.US,
                    "Rank #%d: P=%.5fd | SDE=%.1f | Depth=%.0f ppm (%s)",
                    c.rank(), c.periodDays(), c.sde(), c.transitDepthPpm(), c.harmonicRelation()));
        }

        if (!pgram.getCandidates().isEmpty()) {
            candidateSelector.getSelectionModel().select(0);
            displayCandidatePhaseFoldAndEvents(pgram.getCandidates().get(0));
            runPlanetaryCharacterizationAsync();
        }

        // 3. Populate Full Diagnostics Text Report
        StringBuilder sb = new StringBuilder();
        sb.append("=== ASTRA PHASE 3B BOX LEAST SQUARES (BLS) DETECTION REPORT ===\n");
        sb.append(String.format(Locale.US, "Target Identifier:       %s\n", pgram.getTargetId()));
        sb.append(String.format(Locale.US, "Observation Baseline:    %.4f days | Evaluated Periods: %d | Compute Time: %d ms\n",
                pgram.getObservationBaselineDays(), pgram.getEvaluatedPeriodsCount(), pgram.getExecutionTimeMs()));
        sb.append("IMPORTANT SCIENTIFIC NOTE: High BLS SDE scores indicate periodic box-shaped flux dips.\n");
        sb.append("They are NOT calibrated false-alarm probabilities and do NOT alone confirm a planetary nature.\n\n");

        sb.append("--- Ranked Candidate Periodic Signals ---\n");
        for (BlsCandidate c : pgram.getCandidates()) {
            sb.append(String.format(Locale.US,
                    "Rank #%2d | P = %.6f d | T0 = %.6f BJD | Dur = %.2f h | Depth = %.1f +/- %.1f ppm (SNR=%.2f) | SDE = %.2f | Transits = %d (pts=%d) | %s | Warnings=%s\n",
                    c.rank(), c.periodDays(), c.transitEpochBjd(), c.durationHours(),
                    c.transitDepthPpm(), c.transitDepthUncertaintyPpm(), c.depthSnr(),
                    c.sde(), c.observedTransitCount(), c.inTransitPointCount(),
                    c.harmonicRelation(), c.warningFlags()));
        }

        if (pgram.getTopCandidate() != null && currentResult != null) {
            BlsCandidate top = pgram.getTopCandidate();
            List<PhaseFolder.PredictedTransitEvent> events = PhaseFolder.inspectTransitEvents(
                    currentResult.getDetrendedLightCurve(),
                    top.periodDays(), top.transitEpochBjd(), top.durationHours(), top.highLevelFlux());
            sb.append(String.format(Locale.US, "\n--- Individual Predicted Transit Windows for Rank #1 (P=%.6f d) ---\n", top.periodDays()));
            for (PhaseFolder.PredictedTransitEvent ev : events) {
                sb.append(String.format(Locale.US,
                        "  Transit #%3d | Mid-BJD: %.6f [%.5f .. %.5f] | Points: %2d | Mean Flux: %.6f | Local Depth: %+.1f ppm | Observed: %b\n",
                        ev.transitIndex(), ev.midTransitBjd(), ev.ingressBjd(), ev.egressBjd(),
                        ev.inTransitPoints(), ev.meanInTransitFlux(), ev.measuredDepthPpm(), ev.observed()));
            }
        }

        blsDiagnosticsArea.setText(sb.toString());
        BlsCandidate top = pgram.getTopCandidate();
        if (top != null) {
            statusBanner.setText(String.format(Locale.US,
                    "BLS Search Complete (%d periods in %d ms) — Top Candidate: P = %.6f d, Depth = %.1f +/- %.1f ppm, Dur = %.2f h, SDE = %.2f",
                    pgram.getEvaluatedPeriodsCount(), pgram.getExecutionTimeMs(),
                    top.periodDays(), top.transitDepthPpm(), top.transitDepthUncertaintyPpm(), top.durationHours(), top.sde()));
        }
    }

    private void displayCandidatePhaseFoldAndEvents(BlsCandidate cand) {
        if (currentResult == null || cand == null) return;
        LightCurve detLc = currentResult.getDetrendedLightCurve();

        List<PhaseFolder.FoldedPoint> folded = PhaseFolder.foldCentered(detLc, cand.periodDays(), cand.transitEpochBjd());
        double[] phaseHours = new double[folded.size()];
        double[] flux = new double[folded.size()];
        for (int i = 0; i < folded.size(); i++) {
            phaseHours[i] = folded.get(i).phaseDays() * 24.0;
            flux[i] = folded.get(i).flux();
        }

        // Peak-preserving display of phase-folded observations
        double[][] downFold = PhaseFolder.downsamplePeakPreserving(phaseHours, flux, 2500);
        XYChart.Series<Number, Number> obsSeries = new XYChart.Series<>();
        obsSeries.setName(String.format(Locale.US, "Phase-Folded Observations (P=%.5f d)", cand.periodDays()));
        for (int i = 0; i < downFold[0].length; i++) {
            obsSeries.getData().add(new XYChart.Data<>(downFold[0][i], downFold[1][i]));
        }

        // Overlay Best-Fit Box Model step function
        double halfDurH = 0.5 * cand.durationHours();
        double maxPhaseH = Math.min(12.0, Math.max(4.0 * cand.durationHours(), 0.5 * cand.periodDays() * 24.0));
        double h = cand.highLevelFlux();
        double l = cand.lowLevelFlux();

        XYChart.Series<Number, Number> boxModel = new XYChart.Series<>();
        boxModel.setName(String.format(Locale.US, "Best-Fit Box Model (Depth=%.1f ppm, Dur=%.2f h)",
                cand.transitDepthPpm(), cand.durationHours()));
        boxModel.getData().add(new XYChart.Data<>(-maxPhaseH, h));
        boxModel.getData().add(new XYChart.Data<>(-halfDurH - 0.001, h));
        boxModel.getData().add(new XYChart.Data<>(-halfDurH, l));
        boxModel.getData().add(new XYChart.Data<>(+halfDurH, l));
        boxModel.getData().add(new XYChart.Data<>(+halfDurH + 0.001, h));
        boxModel.getData().add(new XYChart.Data<>(+maxPhaseH, h));

        phaseXAxis.setAutoRanging(false);
        phaseXAxis.setLowerBound(-maxPhaseH);
        phaseXAxis.setUpperBound(+maxPhaseH);
        phaseXAxis.setTickUnit(Math.max(0.5, maxPhaseH / 5.0));
        phaseFoldedChart.getData().setAll(obsSeries, boxModel);

        // Populate individual transit event selector
        List<PhaseFolder.PredictedTransitEvent> events = PhaseFolder.inspectTransitEvents(
                detLc, cand.periodDays(), cand.transitEpochBjd(), cand.durationHours(), cand.highLevelFlux());
        transitEventSelector.getItems().clear();
        for (PhaseFolder.PredictedTransitEvent ev : events) {
            if (ev.observed()) {
                transitEventSelector.getItems().add(String.format(Locale.US,
                        "Transit #%d @ BJD %.5f (%d pts, %.0f ppm)",
                        ev.transitIndex(), ev.midTransitBjd(), ev.inTransitPoints(), ev.measuredDepthPpm()));
            }
        }
    }

    private void jumpToSelectedTransitWindow() {
        String sel = transitEventSelector.getSelectionModel().getSelectedItem();
        if (sel == null || !sel.contains("@ BJD ")) return;
        try {
            int atIdx = sel.indexOf("@ BJD ") + 6;
            int endIdx = sel.indexOf(" (", atIdx);
            double midBjd = Double.parseDouble(sel.substring(atIdx, endIdx).trim());
            setXAxisBounds(midBjd - 0.35, midBjd + 0.35);
            centerTabs.getSelectionModel().select(1); // Switch to Light Curve Explorer workspace
            lightCurveExplorerTabs.getSelectionModel().select(0); // Detrended Light Curve sub-tab
        } catch (Exception ignored) {
        }
    }

    private void applyCustomTimeRange() {
        try {
            double minT = Double.parseDouble(minBjdField.getText().trim());
            double maxT = Double.parseDouble(maxBjdField.getText().trim());
            if (maxT > minT) {
                setXAxisBounds(minT, maxT);
            }
        } catch (NumberFormatException ex) {
            statusBanner.setText("Invalid BJD time range format.");
        }
    }

    private void scaleTimeRange(double factor) {
        if (currentResult == null) return;
        double lower = detXAxis.getLowerBound();
        double upper = detXAxis.getUpperBound();
        double center = 0.5 * (lower + upper);
        double halfSpan = 0.5 * (upper - lower) * factor;
        setXAxisBounds(center - halfSpan, center + halfSpan);
    }

    private void shiftTimeRange(double fraction) {
        if (currentResult == null) return;
        double lower = detXAxis.getLowerBound();
        double upper = detXAxis.getUpperBound();
        double shift = (upper - lower) * fraction;
        setXAxisBounds(lower + shift, upper + shift);
    }

    private void resetFullTimeRange() {
        if (currentResult == null) return;
        double[] t = currentResult.getFullTimestamps();
        double minT = t[0];
        double maxT = t[t.length - 1];
        double pad = Math.max(0.05, (maxT - minT) * 0.02);
        rawYAxis.setAutoRanging(true);
        normYAxis.setAutoRanging(true);
        detYAxis.setAutoRanging(true);
        setXAxisBounds(minT - pad, maxT + pad);
    }

    private void setXAxisBounds(double lower, double upper) {
        double tick = Math.max(0.01, (upper - lower) / 10.0);
        for (NumberAxis ax : List.of(rawXAxis, normXAxis, detXAxis)) {
            ax.setAutoRanging(false);
            ax.setLowerBound(lower);
            ax.setUpperBound(upper);
            ax.setTickUnit(tick);
        }
        minBjdField.setText(String.format(Locale.US, "%.5f", lower));
        maxBjdField.setText(String.format(Locale.US, "%.5f", upper));
    }

    private void exportProcessedAsync(Path outPath) {
        PreprocessedLightCurve res = currentResult;
        if (res == null) return;
        new Thread(() -> {
            try {
                PreprocessedLightCurveExporter.exportFullTableCsv(res, outPath);
                Platform.runLater(() -> statusBanner.setText("Exported preprocessed CSV: " + outPath.toAbsolutePath()));
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("Export Error: " + ex.getMessage()));
            }
        }, "astra-csv-exporter").start();
    }

    private void exportBlsJsonAsync(Path outPath) {
        BlsPeriodogram p = currentPeriodogram;
        if (p == null) return;
        new Thread(() -> {
            try {
                BlsResultExporter.exportCandidatesJson(p, outPath);
                Platform.runLater(() -> statusBanner.setText("Exported BLS candidates JSON: " + outPath.toAbsolutePath()));
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("Export Error: " + ex.getMessage()));
            }
        }, "astra-bls-json-exporter").start();
    }

    private void exportBlsPeriodogramCsvAsync(Path outPath) {
        BlsPeriodogram p = currentPeriodogram;
        if (p == null) return;
        new Thread(() -> {
            try {
                BlsResultExporter.exportPeriodogramCsv(p, outPath);
                Platform.runLater(() -> statusBanner.setText("Exported BLS periodogram CSV: " + outPath.toAbsolutePath()));
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("Export Error: " + ex.getMessage()));
            }
        }, "astra-bls-pgram-exporter").start();
    }

    private void runPlanetaryCharacterizationAsync() {
        if (currentDataset == null || currentPeriodogram == null || currentPeriodogram.getCandidates().isEmpty()) {
            statusBanner.setText("Run BLS Transit Search first before fitting and characterizing a candidate.");
            return;
        }
        if (!fitRunning.compareAndSet(false, true)) {
            statusBanner.setText("A physical transit fit & vetting job is already running. Wait or click Cancel Fit.");
            return;
        }
        int idx = Math.max(0, candidateSelector.getSelectionModel().getSelectedIndex());
        BlsCandidate cand = currentPeriodogram.getCandidates().get(idx);
        ObservationMetadata meta = currentDataset.getMetadata();

        final double albedo;
        final double heatFactor;
        final String heatRegime;
        final double u1Prior;
        final double u2Prior;
        final int supersampleNodes;
        final TransitFitConfig.LimbDarkeningFitMode ldMode;
        final boolean preferIndividual = preferIndividualCatalogCheck.isSelected();
        try {
            albedo = Double.parseDouble(bondAlbedoField.getText().trim());
            u1Prior = Double.parseDouble(limbDarkeningU1Field.getText().trim());
            u2Prior = Double.parseDouble(limbDarkeningU2Field.getText().trim());
            supersampleNodes = Integer.parseInt(supersampleNodesField.getText().trim());
            int ldIdx = limbDarkeningModeSelector.getSelectionModel().getSelectedIndex();
            ldMode = (ldIdx == 1) ? TransitFitConfig.LimbDarkeningFitMode.FIXED_STELLAR_PRIOR
                    : (ldIdx == 2) ? TransitFitConfig.LimbDarkeningFitMode.FREE_KIPPING_BOUNDED
                    : TransitFitConfig.LimbDarkeningFitMode.CONSTRAINED_GAUSSIAN_PRIOR;
            int hIdx = heatRedistributionSelector.getSelectionModel().getSelectedIndex();
            if (hIdx == 1) {
                heatFactor = CharacterizationAssumptions.REDISTRIBUTION_DAYSIDE_UNIFORM;
                heatRegime = "Uniform Dayside-Only Redistribution (f = 1/2 = 0.50)";
            } else if (hIdx == 2) {
                heatFactor = CharacterizationAssumptions.REDISTRIBUTION_INSTANT_RERADIATION;
                heatRegime = "Instant Reradiation / Zero Circulation (f = 2/3 = 0.6667)";
            } else {
                heatFactor = CharacterizationAssumptions.REDISTRIBUTION_FULL_UNIFORM;
                heatRegime = "Uniform Global 4pi Redistribution (f = 1/4 = 0.25)";
            }
        } catch (Exception ex) {
            fitRunning.set(false);
            statusBanner.setText("Invalid physical model parameter: " + ex.getMessage());
            return;
        }

        fitCancelFlag.set(false);
        fitProgressBar.setProgress(0.0);
        statusBanner.setText("Querying NASA TAP, fitting limb-darkened physical transit model & running false-positive vetting...");
        LightCurve detLc = currentResult.getDetrendedLightCurve();

        new Thread(() -> {
            try {
                StellarParameters star;
                CatalogPlanetReference matchedPlanet = null;
                if (Double.isFinite(meta.raDegrees()) && Double.isFinite(meta.decDegrees())
                        && (meta.raDegrees() != 0.0 || meta.decDegrees() != 0.0)) {
                    NasaExoplanetTapClient.CatalogLookupResult lookup =
                            tapClient.lookupByObservationMetadata(meta, preferIndividual);
                    star = lookup.stellarParameters();
                    matchedPlanet = NasaExoplanetTapClient.matchPlanetByPeriod(lookup.systemPlanets(), cand.periodDays());
                } else {
                    star = StellarParameters.nominalSun();
                }

                CharacterizationAssumptions assumptions = new CharacterizationAssumptions(
                        albedo, heatFactor, heatRegime, true, 20_000, 20260401L);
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
                        prog -> Platform.runLater(() -> fitProgressBar.setProgress(prog)),
                        fitCancelFlag);

                if (fitCancelFlag.get()) {
                    Platform.runLater(() -> statusBanner.setText("Physical transit fit cancelled by user."));
                    return;
                }

                PlanetaryCharacterizationResult physRes = charEngine.characterizeFromPhysicalFit(
                        meta.targetId(), fitRes, star, assumptions, matchedPlanet);
                TransitVettingReport vetRes = new TransitVettingEngine().vetCandidate(
                        detLc, meta, cand, fitRes, physRes);

                Platform.runLater(() -> {
                    currentCharacterization = boxRes;
                    currentPhysicalCharacterization = physRes;
                    currentPhysicalFit = fitRes;
                    currentVettingReport = vetRes;
                    overlayPhysicalModelAndResiduals(cand, fitRes);
                    populateCharacterizationReport(boxRes, physRes, fitRes, cand);
                    populateVettingReport(meta, fitRes, boxRes, physRes, vetRes);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("Physical Modeling/Vetting Error: " + ex.getMessage()));
            } finally {
                fitRunning.set(false);
            }
        }, "astra-characterization-worker").start();
    }

    private void overlayPhysicalModelAndResiduals(BlsCandidate cand, TransitFitResult fit) {
        // Keep existing Observed and BLS Box series, and add Physical Limb-Darkened Model curve
        displayCandidatePhaseFoldAndEvents(cand);

        double maxPhaseH = phaseXAxis.getUpperBound();
        int nCurve = 240;
        XYChart.Series<Number, Number> physCurve = new XYChart.Series<>();
        physCurve.setName(String.format(Locale.US,
                "Physical Limb-Darkened Model (Rp/R*=%.4f, b=%.2f, u1=%.2f, u2=%.2f)",
                fit.bestFitParameters().radiusRatioRpOverRs(),
                fit.bestFitParameters().impactParameter(),
                fit.bestFitParameters().limbDarkeningU1(),
                fit.bestFitParameters().limbDarkeningU2()));

        double t0 = fit.bestFitParameters().transitEpochBjd();
        for (int i = 0; i <= nCurve; i++) {
            double phH = -maxPhaseH + (2.0 * maxPhaseH * i) / nCurve;
            double tEval = t0 + (phH / 24.0);
            double fEval = LimbDarkenedTransitModel.evaluateAtTime(tEval, fit.bestFitParameters(), fit.exposureConfig());
            physCurve.getData().add(new XYChart.Data<>(phH, fEval));
        }
        phaseFoldedChart.getData().add(physCurve);

        // Populate Residual Chart
        double[] winPh = fit.windowPhaseHours();
        double[] winRes = fit.windowResidualsPpm();
        // Sort by phase for LineChart
        Integer[] order = new Integer[winPh.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, java.util.Comparator.comparingDouble(i -> winPh[i]));

        double[] sortedPh = new double[winPh.length];
        double[] sortedRes = new double[winRes.length];
        for (int i = 0; i < order.length; i++) {
            sortedPh[i] = winPh[order[i]];
            sortedRes[i] = winRes[order[i]];
        }
        double[][] downRes = PhaseFolder.downsamplePeakPreserving(sortedPh, sortedRes, 2000);

        XYChart.Series<Number, Number> resSeries = new XYChart.Series<>();
        resSeries.setName(String.format(Locale.US, "Physical Model Residuals (RMS = %.1f ppm, chi2_red = %.2f)",
                fit.residualRmsPpm(), fit.reducedChiSquaredPhysicalModel()));
        for (int i = 0; i < downRes[0].length; i++) {
            resSeries.getData().add(new XYChart.Data<>(downRes[0][i], downRes[1][i]));
        }

        XYChart.Series<Number, Number> zeroLine = new XYChart.Series<>();
        zeroLine.setName("Zero Residual Baseline");
        zeroLine.getData().add(new XYChart.Data<>(-maxPhaseH, 0.0));
        zeroLine.getData().add(new XYChart.Data<>(+maxPhaseH, 0.0));

        residualXAxis.setAutoRanging(false);
        residualXAxis.setLowerBound(-maxPhaseH);
        residualXAxis.setUpperBound(+maxPhaseH);
        residualXAxis.setTickUnit(phaseXAxis.getTickUnit());
        residualChart.getData().setAll(resSeries, zeroLine);
    }

    private void populateVettingReport(
            ObservationMetadata meta,
            TransitFitResult fit,
            PlanetaryCharacterizationResult boxRes,
            PlanetaryCharacterizationResult physRes,
            TransitVettingReport vet
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("=========================================================================================\n");
        sb.append("  ASTRA PHASE 4B REALISTIC TRANSIT MODELING & FALSE-POSITIVE VETTING REPORT\n");
        sb.append("=========================================================================================\n");
        sb.append("Target Identifier      : ").append(fit.targetId()).append(" (Host: ")
                .append(physRes.stellarParameters().matchedHostname()).append(")\n");
        sb.append(String.format(Locale.US, "FITS Exposure & Cadence: Active exposure = %.2f s (%.2f min, %d supersample nodes) | Cadence spacing = %.2f s (%.2f min)\n",
                meta.exposureDurationSeconds(), meta.exposureDurationMinutes(),
                fit.exposureConfig().supersampleNodes(),
                meta.medianCadenceSpacingSeconds(), meta.medianCadenceSpacingMinutes()));
        sb.append(String.format(Locale.US, "Aperture Crowding      : CROWDSAP = %.4f (Estimated Third-Light Dilution L_3 = %.4f)\n\n",
                vet.crowdingFractionCrowdsap(), vet.estimatedThirdLightDilution()));

        sb.append("--- [1. EVIDENCE-BASED CANDIDATE CLASSIFICATION] ---\n");
        sb.append("  Assessment Category  : [").append(vet.assessmentCategory().getDisplayName()).append("]\n");
        sb.append("  Category Definition  : ").append(vet.assessmentCategory().getDefinition()).append("\n");
        sb.append("  Assessment Summary   : ").append(vet.assessmentSummary()).append("\n\n");

        sb.append("--- [2. LIMB-DARKENED PHYSICAL TRANSIT MODEL FIT] ---\n");
        sb.append("  Fitted Period (P)    : ").append(fit.fittedPeriodDays().formatWithUncertainty("%.6f")).append("\n");
        sb.append("  Fitted Epoch (T0)    : ").append(fit.fittedEpochBjd().formatWithUncertainty("%.6f")).append("\n");
        sb.append("  Fitted Rp / R_*      : ").append(fit.fittedRadiusRatioRpOverRs().formatWithUncertainty("%.5f")).append("\n");
        sb.append("  Fitted a / R_*       : ").append(fit.fittedScaledSemiMajorAxisAr().formatWithUncertainty("%.2f")).append("\n");
        sb.append("  Fitted Impact (b)    : ").append(fit.fittedImpactParameterB().formatWithUncertainty("%.3f"))
                .append(String.format(Locale.US, "  [corr(Rp/R*, b) = %+.3f, corr(a/R*, b) = %+.3f]\n",
                        fit.correlationRpRsWithImpactB(), fit.correlationArWithImpactB()));
        sb.append("  Derived Inclination i: ").append(fit.derivedOrbitalInclinationDeg().formatWithUncertainty("%.2f")).append("\n");
        sb.append("  Chord Durations      : T14 = ").append(fit.derivedTotalDurationT14Hours().formatWithUncertainty("%.2f"))
                .append("  |  T23 = ").append(fit.derivedFullDurationT23Hours().formatWithUncertainty("%.2f"))
                .append(String.format(Locale.US, "  (T23/T14 = %.2f)\n", vet.durationRatioT23OverT14()));
        sb.append("  Limb Darkening (u1,2): u1 = ").append(fit.limbDarkeningU1().formatWithUncertainty("%.3f"))
                .append("  |  u2 = ").append(fit.limbDarkeningU2().formatWithUncertainty("%.3f")).append("\n");
        sb.append(String.format(Locale.US, "  Fit Quality & BIC    : chi2_red = %.3f (dof=%d) | Delta-BIC vs Flat = %+.1f | Delta-BIC vs BLS Box = %+.1f\n",
                fit.reducedChiSquaredPhysicalModel(), fit.degreesOfFreedom(), fit.deltaBicVsFlat(), fit.deltaBicVsBlsBox()));
        sb.append(String.format(Locale.US, "  Residual Diagnostics : RMS = %.1f ppm | Lag-1 Autocorrelation = %+.3f | Converged = %b (%d evals, %d ms)\n\n",
                fit.residualRmsPpm(), fit.residualLag1Autocorrelation(), fit.converged(), fit.totalObjectiveEvaluations(), fit.executionTimeMs()));

        sb.append("--- [3. FALSE-POSITIVE VETTING DIAGNOSTICS] ---\n");
        sb.append("  A. Odd-Even Depth    : Odd = ").append(vet.oddTransitDepthPpm().formatWithUncertainty("%.1f"))
                .append(" (").append(vet.oddTransitCount()).append(" transits) vs Even = ")
                .append(vet.evenTransitDepthPpm().formatWithUncertainty("%.1f"))
                .append(" (").append(vet.evenTransitCount()).append(" transits)\n");
        sb.append(String.format(Locale.US, "     Odd-Even Z-Score  : |Odd - Even| = %.1f ppm (%.2f sigma, Consistent = %b)\n",
                vet.oddEvenDepthDifferencePpm(), vet.oddEvenSignificanceSigma(), vet.oddEvenConsistent()));
        sb.append("  B. Secondary Eclipse : Phase 0.50 = ").append(vet.phase05SecondaryDepthPpm().formatWithUncertainty("%.1f"))
                .append(String.format(Locale.US, " (SNR = %.2f) | Max Non-Primary Phase %.2f = %s (SNR = %.2f)\n",
                        vet.phase05SecondarySnr(), vet.maxSecondaryPhase(),
                        vet.maxSecondaryDepthPpm().formatWithUncertainty("%.1f"), vet.maxSecondarySnr()));
        sb.append("     Interpretation    : ").append(vet.secondaryEclipseInterpretationNote()).append("\n");
        sb.append("  C. Morphology        : ").append(vet.morphologyClassification()).append("\n");
        sb.append(String.format(Locale.US, "  D. Event Consistency : %d observed transit windows (scatter = %.1f ppm, max single dominance = %.1f%%)\n",
                vet.observedTransitEventsCount(), vet.transitToTransitDepthScatterPpm(), vet.maxSingleEventDepthDominanceRatio() * 100.0));
        sb.append("  E. Centroid Status   : ").append(vet.centroidVettingStatus()).append("\n");
        sb.append("  F. External Catalog  : ").append(vet.externalCatalogStatus()).append("\n\n");

        sb.append("--- [4. SUPPORTING EVIDENCE & WARNING FLAGS] ---\n");
        for (String ev : vet.supportingEvidence()) {
            sb.append("  * ").append(ev).append("\n");
        }
        sb.append("  Warning Flags: ").append(vet.warningFlags()).append("\n");

        vettingReportArea.setText(sb.toString());
    }

    private void populateCharacterizationReport(
            PlanetaryCharacterizationResult res,
            PlanetaryCharacterizationResult physRes,
            TransitFitResult fitRes,
            BlsCandidate cand
    ) {
        StellarParameters star = res.stellarParameters();
        CharacterizationAssumptions a = res.assumptions();

        StringBuilder sb = new StringBuilder();
        sb.append("=========================================================================================\n");
        sb.append("  ASTRA PHASE 4A RESEARCH-GRADE PLANETARY PHYSICAL CHARACTERIZATION REPORT\n");
        sb.append("=========================================================================================\n");
        sb.append("Target FITS Identifier : ").append(res.targetId()).append("\n");
        sb.append("Matched Host Star      : ").append(star.matchedHostname())
                .append(" (").append(star.ticId()).append(" | ").append(star.gaiaDr3Id()).append(")\n");
        sb.append(String.format(Locale.US, "J2000 Coordinate Match : RA=%.5f deg, Dec=%.5f deg (separation=%.2f arcsec)\n",
                star.raDegrees(), star.decDegrees(), star.angularSeparationArcsec()));
        sb.append("Catalog Provenance     : ").append(star.catalogTableName())
                .append(" [").append(star.sourceType().getDisplayName()).append("]\n");
        sb.append("Retrieval Timestamp    : ").append(star.retrievalTimestampIso()).append("\n\n");

        sb.append("--- [1. OBSERVED & CATALOG STELLAR PROPERTIES] ---\n");
        sb.append("  Stellar Radius (R_*) : ").append(star.radiusSolar().formatWithUncertainty("%.3f"))
                .append("  [").append(star.radiusSolar().provenanceReference()).append("]\n");
        sb.append("  Stellar Mass (M_*)   : ").append(star.massSolar().formatWithUncertainty("%.3f"))
                .append("  [").append(star.massSolar().provenanceReference()).append("]\n");
        sb.append("  Effective Temp (Teff): ").append(star.effectiveTempKelvin().formatWithUncertainty("%.0f"))
                .append("  [").append(star.effectiveTempKelvin().provenanceReference()).append("]\n");
        sb.append("  Luminosity log(L/Lo) : ").append(star.luminosityLogSolar().formatWithUncertainty("%.3f")).append("\n");
        sb.append("  Surface Gravity logg : ").append(star.surfaceGravityLogG().formatWithUncertainty("%.3f")).append("\n");
        sb.append("  Metallicity [Fe/H]   : ").append(star.metallicityFeH().formatWithUncertainty("%.3f")).append("\n\n");

        sb.append("--- [2. FITTED & OBSERVED TRANSIT PARAMETERS (ASTRA BLS Rank #").append(cand.rank()).append(")] ---\n");
        sb.append("  Orbital Period (P)   : ").append(res.orbitalPeriodDays().formatWithUncertainty("%.6f")).append("\n");
        sb.append("  Transit Epoch (T0)   : ").append(res.transitEpochBjd().formatWithUncertainty("%.6f")).append("\n");
        sb.append("  Transit Duration     : ").append(res.transitDurationHours().formatWithUncertainty("%.3f")).append("\n");
        sb.append("  Observed Depth       : ").append(res.observedTransitDepth().formatWithUncertainty("%.1f"))
                .append(String.format(Locale.US, " (SDE=%.2f, SNR=%.2f)\n\n", cand.sde(), cand.depthSnr()));

        sb.append("--- [3. ASSUMED PHYSICAL MODEL PARAMETERS] ---\n");
        sb.append(String.format(Locale.US, "  Bond Albedo (A_B)    : %.3f\n", a.bondAlbedo()));
        sb.append(String.format(Locale.US, "  Heat Redistribution  : f = %.4f (%s)\n", a.heatRedistributionFactor(), a.heatRedistributionRegime()));
        sb.append("  Orbital Eccentricity : e = 0.0 (circular orbit assumed)\n");
        sb.append(String.format(Locale.US, "  Monte Carlo Sampling : %d samples (deterministic seed=%d)\n\n", a.monteCarloSamples(), a.randomSeed()));

        sb.append("--- [4. DERIVED PLANETARY QUANTITIES (Analytical First-Order & Monte Carlo 16th/50th/84th Pct)] ---\n");
        sb.append("  Radius Ratio Rp/R* (Analytical) : ").append(res.radiusRatioAnalytical().formatWithUncertainty("%.5f")).append("\n");
        sb.append("  Radius Ratio Rp/R* (MonteCarlo) : ").append(res.radiusRatioMonteCarlo().formatWithUncertainty("%.5f")).append("\n");
        sb.append("  Planet Radius Rp (Analytical)   : ").append(res.planetRadiusEarthAnalytical().formatWithUncertainty("%.3f")).append("\n");
        sb.append("  Planet Radius Rp (MonteCarlo)   : ").append(res.planetRadiusEarthMonteCarlo().formatWithUncertainty("%.3f"))
                .append("  |  ").append(res.planetRadiusJupiterMonteCarlo().formatWithUncertainty("%.3f"))
                .append("  |  ").append(res.planetRadiusKmMonteCarlo().formatWithUncertainty("%.0f")).append("\n");
        sb.append("  Semi-Major Axis a (Analytical)  : ").append(res.semiMajorAxisAuAnalytical().formatWithUncertainty("%.5f")).append("\n");
        sb.append("  Semi-Major Axis a (MonteCarlo)  : ").append(res.semiMajorAxisAuMonteCarlo().formatWithUncertainty("%.5f"))
                .append("  |  ").append(res.semiMajorAxisKmMonteCarlo().formatWithUncertainty("%.0f"))
                .append("  |  a/R* = ").append(res.scaledSemiMajorAxisArMonteCarlo().formatWithUncertainty("%.2f")).append("\n");
        sb.append("  Equilibrium Temp Teq (Analytic) : ").append(res.equilibriumTempKelvinAnalytical().formatWithUncertainty("%.0f"))
                .append("  [MODEL-DEPENDENT RADIATIVE ESTIMATE, NOT MEASURED SURFACE TEMP]\n");
        sb.append("  Equilibrium Temp Teq (MC)       : ").append(res.equilibriumTempKelvinMonteCarlo().formatWithUncertainty("%.0f"))
                .append("  [MODEL-DEPENDENT RADIATIVE ESTIMATE, NOT MEASURED SURFACE TEMP]\n");
        sb.append("  Central Chord Duration (b = 0)  : ").append(res.theoreticalCentralDurationHours().formatWithUncertainty("%.3f")).append("\n");
        sb.append("  Impact Parameter (b, Box Model) : ").append(res.impactParameterStatus().provenanceReference()).append("\n");
        sb.append("  Orbital Inclination (i, Box)    : ").append(res.orbitalInclinationStatus().provenanceReference()).append("\n\n");

        if (physRes != null && fitRes != null) {
            sb.append("--- [4B. LIMB-DARKENED PHYSICAL MODEL CHARACTERIZATION COMPARISON] ---\n");
            sb.append("  1. BLS Box Model Planet Radius  : ").append(res.planetRadiusEarthAnalytical().formatWithUncertainty("%.3f")).append("\n");
            sb.append("  2. Physical Model Planet Radius : ").append(physRes.planetRadiusEarthAnalytical().formatWithUncertainty("%.3f"))
                    .append("  |  ").append(physRes.planetRadiusJupiterMonteCarlo().formatWithUncertainty("%.3f")).append("\n");
            if (res.catalogReference() != null) {
                sb.append("  3. Published Catalog Reference  : ").append(res.catalogReference().radiusEarth().formatWithUncertainty("%.3f"))
                        .append("  |  ").append(res.catalogReference().radiusJupiter().formatWithUncertainty("%.3f")).append("\n");
            }
            sb.append("  Fitted Impact Parameter (b)     : ").append(fitRes.fittedImpactParameterB().formatWithUncertainty("%.3f")).append("\n");
            sb.append("  Derived Orbital Inclination (i) : ").append(fitRes.derivedOrbitalInclinationDeg().formatWithUncertainty("%.2f")).append("\n\n");
        }

        if (res.catalogReference() != null) {
            CatalogPlanetReference cat = res.catalogReference();
            sb.append("--- [5. PUBLISHED CATALOG REFERENCE COMPARISON (").append(cat.planetName()).append(")] ---\n");
            sb.append("  Catalog Period       : ").append(cat.orbitalPeriodDays().formatWithUncertainty("%.6f")).append("\n");
            sb.append("  Catalog Depth (%)    : ").append(cat.transitDepthPercent().formatWithUncertainty("%.4f")).append("\n");
            sb.append("  Catalog Planet Radius: ").append(cat.radiusEarth().formatWithUncertainty("%.3f"))
                    .append(" (").append(cat.radiusJupiter().formatWithUncertainty("%.3f")).append(")\n");
            sb.append("  Catalog Semi-Major a : ").append(cat.semiMajorAxisAu().formatWithUncertainty("%.5f")).append("\n");
            sb.append("  Catalog Eq. Temp Teq : ").append(cat.equilibriumTempKelvin().formatWithUncertainty("%.0f")).append("\n\n");
        }

        sb.append("--- [6. DIAGNOSTIC WARNINGS & EXPLICIT MODEL LIMITATIONS] ---\n");
        sb.append("  Warning Flags: ").append(res.warningFlags()).append("\n");
        for (String lim : res.modelLimitations()) {
            sb.append("  * ").append(lim).append("\n");
        }

        characterizationReportArea.setText(sb.toString());
        statusBanner.setText(String.format(Locale.US,
                "Characterized %s (%s): Rp = %s, a = %s, Teq = %s",
                res.targetId(), star.matchedHostname(),
                res.planetRadiusEarthMonteCarlo().formatWithUncertainty("%.3f"),
                res.semiMajorAxisAuMonteCarlo().formatWithUncertainty("%.5f"),
                res.equilibriumTempKelvinMonteCarlo().formatWithUncertainty("%.0f")));
    }

    private void exportCharacterizationJsonAsync(Path outPath) {
        PlanetaryCharacterizationResult ch = currentPhysicalCharacterization != null
                ? currentPhysicalCharacterization : currentCharacterization;
        if (ch == null) return;
        new Thread(() -> {
            try {
                CharacterizationResultExporter.exportJson(ch, outPath);
                Platform.runLater(() -> logExportSuccess("Exported planetary characterization JSON: " + outPath.toAbsolutePath()));
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("Export Error: " + ex.getMessage()));
            }
        }, "astra-char-json-exporter").start();
    }

    private void exportCharacterizationCsvAsync(Path outPath) {
        PlanetaryCharacterizationResult ch = currentPhysicalCharacterization != null
                ? currentPhysicalCharacterization : currentCharacterization;
        if (ch == null) return;
        new Thread(() -> {
            try {
                CharacterizationResultExporter.exportCsv(ch, outPath);
                Platform.runLater(() -> logExportSuccess("Exported planetary characterization CSV: " + outPath.toAbsolutePath()));
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("Export Error: " + ex.getMessage()));
            }
        }, "astra-char-csv-exporter").start();
    }

    private void exportVettingJsonAsync(Path outPath) {
        TransitFitResult fit = currentPhysicalFit;
        PlanetaryCharacterizationResult box = currentCharacterization;
        PlanetaryCharacterizationResult phys = currentPhysicalCharacterization;
        TransitVettingReport vet = currentVettingReport;
        if (fit == null || vet == null) return;
        new Thread(() -> {
            try {
                TransitVettingExporter.exportJson(fit, box, phys, vet, outPath);
                Platform.runLater(() -> logExportSuccess("Exported Phase 4B Vetting JSON: " + outPath.toAbsolutePath()));
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("Export Error: " + ex.getMessage()));
            }
        }, "astra-vetting-json-exporter").start();
    }

    private void exportPhaseWindowCsvAsync(Path outPath) {
        TransitFitResult fit = currentPhysicalFit;
        if (fit == null) return;
        new Thread(() -> {
            try {
                TransitVettingExporter.exportPhaseWindowCsv(fit, outPath);
                Platform.runLater(() -> logExportSuccess("Exported Phase 4B Phase-Window Residuals CSV: " + outPath.toAbsolutePath()));
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("Export Error: " + ex.getMessage()));
            }
        }, "astra-residuals-csv-exporter").start();
    }

    private void logExportSuccess(String message) {
        statusBanner.setText(message);
        if (exportLogArea != null) {
            exportLogArea.appendText("[" + java.time.Instant.now() + "] " + message + "\n");
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
