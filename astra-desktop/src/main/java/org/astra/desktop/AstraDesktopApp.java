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

    public static final String TITLE = "ASTRA — Astronomical Signal & Transit Research Analyzer (Phase 4A Planetary Characterization Workbench)";

    private AstronomicalDataSet currentDataset;
    private PreprocessedLightCurve currentResult;
    private BlsPeriodogram currentPeriodogram;
    private PlanetaryCharacterizationResult currentCharacterization;
    private final NasaExoplanetTapClient tapClient = new NasaExoplanetTapClient();
    private final AtomicBoolean blsCancelFlag = new AtomicBoolean(false);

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

    // Planetary Characterization Controls (Phase 4A)
    private TextField bondAlbedoField;
    private ComboBox<String> heatRedistributionSelector;
    private CheckBox preferIndividualCatalogCheck;

    // Text Reports
    private TextArea reportArea;
    private TextArea blsDiagnosticsArea;
    private TextArea characterizationReportArea;
    private Label statusBanner;
    private TabPane centerTabs;

    @Override
    public void start(Stage primaryStage) {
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
                    Thread.sleep(7000);
                    Platform.runLater(() -> {
                        scaleTimeRange(0.5);
                        shiftTimeRange(0.1);
                        resetFullTimeRange();
                        BlsCandidate top = (currentPeriodogram != null) ? currentPeriodogram.getTopCandidate() : null;
                        PlanetaryCharacterizationResult ch = currentCharacterization;
                        System.out.println("JAVAFX_WORKBENCH_VERIFIED: rawSeries=" + rawChart.getData().size()
                                + ", normSeries=" + normChart.getData().size()
                                + ", detSeries=" + detChart.getData().size()
                                + ", blsSeries=" + blsPeriodogramChart.getData().size()
                                + ", phaseSeries=" + phaseFoldedChart.getData().size()
                                + ", topCandidatePeriod=" + (top != null ? String.format(Locale.US, "%.6f", top.periodDays()) : "NONE")
                                + ", topCandidateSde=" + (top != null ? String.format(Locale.US, "%.2f", top.sde()) : "0.0")
                                + ", characterizedPlanetRadiusEarth=" + (ch != null ? String.format(Locale.US, "%.3f", ch.planetRadiusEarthMonteCarlo().value()) : "NONE"));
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

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label runtimeInfo = new Label("Java " + System.getProperty("java.version") + " | Peak-Preserving Display");
        runtimeInfo.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");

        bar.getChildren().addAll(title, loadFitsBtn, loadCsvBtn, exportPreprocessedBtn, exportBlsJsonBtn, exportPgramCsvBtn, exportCharJsonBtn, spacer, runtimeInfo);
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

        // Section 3: Planetary Characterization Engine (Phase 4A)
        Label charTitle = new Label("3. Planetary Characterization (Phase 4A)");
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

        preferIndividualCatalogCheck = new CheckBox("Prefer Published Solution (ps default_flag=1)");
        preferIndividualCatalogCheck.setSelected(true);
        preferIndividualCatalogCheck.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 11px;");

        Button runCharBtn = new Button("Characterize Selected Candidate");
        runCharBtn.setMaxWidth(Double.MAX_VALUE);
        runCharBtn.setStyle("-fx-background-color: #d97706; -fx-text-fill: white; -fx-font-weight: bold;");
        runCharBtn.setOnAction(e -> runPlanetaryCharacterizationAsync());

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
                labeledControl("Assumed Bond Albedo A_B [0.0, 1.0):", bondAlbedoField),
                labeledControl("Assumed Heat Redistribution f:", heatRedistributionSelector),
                preferIndividualCatalogCheck,
                runCharBtn,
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

        // Phase-Folded Light Curve + Box Model Chart
        phaseXAxis = new NumberAxis();
        phaseXAxis.setLabel("Orbital Phase Time from Mid-Transit T0 (hours)");
        phaseXAxis.setForceZeroInRange(false);
        phaseYAxis = new NumberAxis();
        phaseYAxis.setLabel("Detrended Relative Flux");
        phaseYAxis.setForceZeroInRange(false);
        phaseFoldedChart = createStyledChart("Phase-Folded Light Curve & Best-Fit Box Transit Model", phaseXAxis, phaseYAxis);

        // Reports
        reportArea = new TextArea();
        reportArea.setEditable(false);
        reportArea.setStyle("-fx-control-inner-background: #0f172a; -fx-text-fill: #38bdf8; -fx-font-family: Consolas; -fx-font-size: 12px;");

        blsDiagnosticsArea = new TextArea();
        blsDiagnosticsArea.setEditable(false);
        blsDiagnosticsArea.setStyle("-fx-control-inner-background: #0f172a; -fx-text-fill: #e879f9; -fx-font-family: Consolas; -fx-font-size: 12px;");

        characterizationReportArea = new TextArea();
        characterizationReportArea.setEditable(false);
        characterizationReportArea.setStyle("-fx-control-inner-background: #0f172a; -fx-text-fill: #fbbf24; -fx-font-family: Consolas; -fx-font-size: 12px;");

        Tab tabBlsPgram = new Tab("1. BLS Periodogram", blsPeriodogramChart);
        Tab tabPhaseFold = new Tab("2. Phase-Folded Transit & Model", phaseFoldedChart);
        Tab tabBlsReport = new Tab("3. BLS Candidates & Transit Events", blsDiagnosticsArea);
        Tab tabCharReport = new Tab("4. Planetary Characterization (Phase 4A)", characterizationReportArea);
        Tab tabNorm = new Tab("5. Normalized + Trend", normChart);
        Tab tabDet = new Tab("6. Detrended Light Curve", detChart);
        Tab tabRaw = new Tab("7. Raw Flux", rawChart);
        Tab tabPrepReport = new Tab("8. Preprocessing Report", reportArea);

        tabs.getTabs().addAll(tabBlsPgram, tabPhaseFold, tabBlsReport, tabCharReport, tabNorm, tabDet, tabRaw, tabPrepReport);
        return tabs;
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

    private void loadFitsFileAsync(Path fitsPath, boolean autoRunBls) {
        statusBanner.setText("Loading FITS observation in background: " + fitsPath.getFileName() + " ...");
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
    }

    private void runBlsSearchAsync() {
        if (currentResult == null) {
            statusBanner.setText("Load and preprocess a light curve first.");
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
            centerTabs.getSelectionModel().select(5); // Switch to Detrended Light Curve tab zoomed on transit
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
            statusBanner.setText("Run BLS Transit Search first before characterizing a candidate.");
            return;
        }
        int idx = Math.max(0, candidateSelector.getSelectionModel().getSelectedIndex());
        BlsCandidate cand = currentPeriodogram.getCandidates().get(idx);
        ObservationMetadata meta = currentDataset.getMetadata();

        final double albedo;
        final double heatFactor;
        final String heatRegime;
        final boolean preferIndividual = preferIndividualCatalogCheck.isSelected();
        try {
            albedo = Double.parseDouble(bondAlbedoField.getText().trim());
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
            statusBanner.setText("Invalid Bond Albedo parameter: " + ex.getMessage());
            return;
        }

        statusBanner.setText("Querying NASA Exoplanet Archive TAP & propagating planetary uncertainties (20,000 MC samples)...");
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
                PlanetaryCharacterizationResult res = new PlanetaryCharacterizationEngine().characterize(
                        meta.targetId(), cand, star, assumptions, matchedPlanet);

                Platform.runLater(() -> {
                    currentCharacterization = res;
                    populateCharacterizationReport(res, cand);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("Planetary Characterization Error: " + ex.getMessage()));
            }
        }, "astra-characterization-worker").start();
    }

    private void populateCharacterizationReport(PlanetaryCharacterizationResult res, BlsCandidate cand) {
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
        sb.append("  Impact Parameter (b)            : ").append(res.impactParameterStatus().provenanceReference()).append("\n");
        sb.append("  Orbital Inclination (i)         : ").append(res.orbitalInclinationStatus().provenanceReference()).append("\n\n");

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
        PlanetaryCharacterizationResult ch = currentCharacterization;
        if (ch == null) return;
        new Thread(() -> {
            try {
                CharacterizationResultExporter.exportJson(ch, outPath);
                Platform.runLater(() -> statusBanner.setText("Exported planetary characterization JSON: " + outPath.toAbsolutePath()));
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("Export Error: " + ex.getMessage()));
            }
        }, "astra-char-json-exporter").start();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
