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
import org.astra.astronomy.csv.CsvLightCurveReader;
import org.astra.astronomy.fits.FitsLightCurveReader;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.model.ObservationMetadata;
import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.*;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * ASTRA Interactive Scientific Workbench (Phase 3A).
 * Provides multi-stage light-curve visualization, configurable transit-preserving preprocessing,
 * interactive zooming/panning/time-range selection, and numerical CSV export.
 */
public class AstraDesktopApp extends Application {

    public static final String TITLE = "ASTRA — Astronomical Signal & Transit Research Analyzer (Phase 3A Workbench)";

    private AstronomicalDataSet currentDataset;
    private PreprocessedLightCurve currentResult;

    // Charts
    private NumberAxis rawXAxis, rawYAxis;
    private LineChart<Number, Number> rawChart;

    private NumberAxis normXAxis, normYAxis;
    private LineChart<Number, Number> normChart;

    private NumberAxis detXAxis, detYAxis;
    private LineChart<Number, Number> detChart;

    // Controls
    private TextField upperSigmaField;
    private TextField lowerSigmaField;
    private CheckBox protectDipsCheck;
    private TextField gapDaysField;
    private TextField detrendWinField;
    private CheckBox detrendEnabledCheck;

    private TextField minBjdField;
    private TextField maxBjdField;

    private TextArea reportArea;
    private Label statusBanner;

    @Override
    public void start(Stage primaryStage) {
        primaryStage.setTitle(TITLE);

        BorderPane root = new BorderPane();
        root.setStyle("-fx-background-color: #0f172a;");

        // Top Header Bar
        HBox topBar = buildTopBar(primaryStage);
        root.setTop(topBar);

        // Left Control & Configuration Panel
        VBox leftPanel = buildLeftControlPanel(primaryStage);
        root.setLeft(leftPanel);

        // Center TabPane with 3 Interactive Charts + Numerical Report Tab
        TabPane centerTabs = buildCenterChartTabs();
        root.setCenter(centerTabs);

        // Bottom Status Bar
        HBox bottomBar = new HBox(10);
        bottomBar.setPadding(new Insets(6, 15, 6, 15));
        bottomBar.setStyle("-fx-background-color: #1e293b; -fx-border-color: #334155; -fx-border-width: 1 0 0 0;");
        statusBanner = new Label("Ready. Load a NASA Kepler/TESS FITS or CSV observation to begin preprocessing.");
        statusBanner.setStyle("-fx-text-fill: #34d399; -fx-font-size: 12px;");
        bottomBar.getChildren().add(statusBanner);
        root.setBottom(bottomBar);

        Scene scene = new Scene(root, 1220, 780);
        primaryStage.setScene(scene);
        primaryStage.show();

        // Automatically load Kepler-10 Q0 FITS if passed via CLI argument or if available in test resources
        List<String> params = getParameters().getRaw();
        boolean verifyMode = params.contains("--verify-and-exit");
        Path defaultKepler = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr010666592-2009131105131_llc.fits");
        if (Files.exists(defaultKepler)) {
            loadFitsFileAsync(defaultKepler);
        }
        if (verifyMode) {
            new Thread(() -> {
                try {
                    Thread.sleep(2500);
                    Platform.runLater(() -> {
                        scaleTimeRange(0.5); // test zoom in
                        shiftTimeRange(0.1); // test pan
                        resetFullTimeRange(); // test reset
                        System.out.println("JAVAFX_WORKBENCH_VERIFIED: rawSeries=" + rawChart.getData().size()
                                + ", normSeries=" + normChart.getData().size()
                                + ", detSeries=" + detChart.getData().size()
                                + ", detPoints=" + (detChart.getData().isEmpty() ? 0 : detChart.getData().get(0).getData().size()));
                        primaryStage.close();
                        Platform.exit();
                    });
                } catch (InterruptedException ignored) {
                }
            }, "javafx-verifier").start();
        }
    }

    private HBox buildTopBar(Stage stage) {
        HBox bar = new HBox(15);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(12, 20, 12, 20));
        bar.setStyle("-fx-background-color: #1e293b; -fx-border-color: #334155; -fx-border-width: 0 0 1 0;");

        Label title = new Label("ASTRA Scientific Workbench");
        title.setStyle("-fx-text-fill: #f8fafc; -fx-font-size: 18px; -fx-font-weight: bold;");

        Button loadFitsBtn = new Button("Load FITS Observation");
        loadFitsBtn.setStyle("-fx-background-color: #2563eb; -fx-text-fill: white; -fx-font-weight: bold;");
        loadFitsBtn.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Open Kepler/TESS FITS Light Curve");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("FITS Files", "*.fits", "*.fits.gz"));
            File f = chooser.showOpenDialog(stage);
            if (f != null) {
                loadFitsFileAsync(f.toPath());
            }
        });

        Button loadCsvBtn = new Button("Load CSV Light Curve");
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

        Button exportCsvBtn = new Button("Export Processed CSV");
        exportCsvBtn.setStyle("-fx-background-color: #7c3aed; -fx-text-fill: white; -fx-font-weight: bold;");
        exportCsvBtn.setOnAction(e -> {
            if (currentResult == null) {
                statusBanner.setText("No processed light curve available to export.");
                return;
            }
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Export Preprocessed Light Curve CSV");
            chooser.setInitialFileName("astra_preprocessed.csv");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
            File f = chooser.showSaveDialog(stage);
            if (f != null) {
                exportProcessedAsync(f.toPath());
            }
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label runtimeInfo = new Label("Java " + System.getProperty("java.version") + " | Headless-Decoupled Core");
        runtimeInfo.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 12px;");

        bar.getChildren().addAll(title, loadFitsBtn, loadCsvBtn, exportCsvBtn, spacer, runtimeInfo);
        return bar;
    }

    private VBox buildLeftControlPanel(Stage stage) {
        VBox box = new VBox(10);
        box.setPrefWidth(290);
        box.setPadding(new Insets(15));
        box.setStyle("-fx-background-color: #1e293b; -fx-border-color: #334155; -fx-border-width: 0 1 0 0;");

        Label cfgTitle = new Label("Preprocessing Configuration");
        cfgTitle.setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 14px; -fx-font-weight: bold;");

        PreprocessingConfig def = PreprocessingConfig.defaultTransitPreserving();

        upperSigmaField = new TextField(String.valueOf(def.upperSigmaClip()));
        lowerSigmaField = new TextField(String.valueOf(def.lowerSigmaClip()));
        protectDipsCheck = new CheckBox("Protect Consecutive Transit Dips");
        protectDipsCheck.setSelected(def.protectConsecutiveDips());
        protectDipsCheck.setStyle("-fx-text-fill: #cbd5e1;");

        gapDaysField = new TextField(String.valueOf(def.gapThresholdDays()));
        detrendWinField = new TextField(String.valueOf(def.detrendWindowDays()));
        detrendEnabledCheck = new CheckBox("Enable Sliding Median Detrending");
        detrendEnabledCheck.setSelected(def.detrendEnabled());
        detrendEnabledCheck.setStyle("-fx-text-fill: #cbd5e1;");

        Button runBtn = new Button("Re-Run Preprocessing");
        runBtn.setMaxWidth(Double.MAX_VALUE);
        runBtn.setStyle("-fx-background-color: #3b82f6; -fx-text-fill: white; -fx-font-weight: bold;");
        runBtn.setOnAction(e -> rerunPreprocessingAsync());

        Button resetCfgBtn = new Button("Reset Default Parameters");
        resetCfgBtn.setMaxWidth(Double.MAX_VALUE);
        resetCfgBtn.setStyle("-fx-background-color: #475569; -fx-text-fill: white;");
        resetCfgBtn.setOnAction(e -> {
            PreprocessingConfig d = PreprocessingConfig.defaultTransitPreserving();
            upperSigmaField.setText(String.valueOf(d.upperSigmaClip()));
            lowerSigmaField.setText(String.valueOf(d.lowerSigmaClip()));
            protectDipsCheck.setSelected(d.protectConsecutiveDips());
            gapDaysField.setText(String.valueOf(d.gapThresholdDays()));
            detrendWinField.setText(String.valueOf(d.detrendWindowDays()));
            detrendEnabledCheck.setSelected(d.detrendEnabled());
            rerunPreprocessingAsync();
        });

        Separator sep = new Separator();

        Label navTitle = new Label("Time-Range Zoom & Pan (BJD)");
        navTitle.setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 14px; -fx-font-weight: bold;");

        minBjdField = new TextField();
        minBjdField.setPromptText("Start BJD");
        maxBjdField = new TextField();
        maxBjdField.setPromptText("End BJD");

        Button applyRangeBtn = new Button("Apply Time Range");
        applyRangeBtn.setMaxWidth(Double.MAX_VALUE);
        applyRangeBtn.setStyle("-fx-background-color: #0ea5e9; -fx-text-fill: white; -fx-font-weight: bold;");
        applyRangeBtn.setOnAction(e -> applyCustomTimeRange());

        HBox zoomPanRow = new HBox(6);
        Button zoomInBtn = new Button("Zoom In");
        Button zoomOutBtn = new Button("Zoom Out");
        Button panLeftBtn = new Button("◀ Pan");
        Button panRightBtn = new Button("Pan ▶");
        zoomInBtn.setOnAction(e -> scaleTimeRange(0.5));
        zoomOutBtn.setOnAction(e -> scaleTimeRange(2.0));
        panLeftBtn.setOnAction(e -> shiftTimeRange(-0.25));
        panRightBtn.setOnAction(e -> shiftTimeRange(0.25));
        zoomPanRow.getChildren().addAll(zoomInBtn, zoomOutBtn, panLeftBtn, panRightBtn);

        Button resetZoomBtn = new Button("Reset Full Time View");
        resetZoomBtn.setMaxWidth(Double.MAX_VALUE);
        resetZoomBtn.setOnAction(e -> resetFullTimeRange());

        box.getChildren().addAll(
                cfgTitle,
                labeledControl("Upper Sigma Clip (+σ):", upperSigmaField),
                labeledControl("Lower Sigma Clip (-σ):", lowerSigmaField),
                protectDipsCheck,
                labeledControl("Gap Split Threshold (days):", gapDaysField),
                labeledControl("Detrend Window (days):", detrendWinField),
                detrendEnabledCheck,
                runBtn,
                resetCfgBtn,
                sep,
                navTitle,
                labeledControl("Min Time (BJD):", minBjdField),
                labeledControl("Max Time (BJD):", maxBjdField),
                applyRangeBtn,
                zoomPanRow,
                resetZoomBtn
        );
        return box;
    }

    private VBox labeledControl(String labelText, Control field) {
        Label l = new Label(labelText);
        l.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");
        VBox v = new VBox(2, l, field);
        return v;
    }

    private TabPane buildCenterChartTabs() {
        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        // 1. Raw Flux Chart
        rawXAxis = new NumberAxis();
        rawXAxis.setLabel("Time (BJD - Barycentric Julian Date)");
        rawXAxis.setForceZeroInRange(false);
        rawYAxis = new NumberAxis();
        rawYAxis.setLabel("Raw Calibrated Brightness (e-/s)");
        rawYAxis.setForceZeroInRange(false);
        rawChart = createStyledChart("Original Calibrated Stellar Brightness vs Time", rawXAxis, rawYAxis);

        // 2. Normalized + Trend + Outliers Chart
        normXAxis = new NumberAxis();
        normXAxis.setLabel("Time (BJD - Barycentric Julian Date)");
        normXAxis.setForceZeroInRange(false);
        normYAxis = new NumberAxis();
        normYAxis.setLabel("Normalized Relative Brightness (dimensionless, median=1.0)");
        normYAxis.setForceZeroInRange(false);
        normChart = createStyledChart("Normalized Brightness, Stellar Trend Baseline & Masked Outliers", normXAxis, normYAxis);

        // 3. Detrended Chart
        detXAxis = new NumberAxis();
        detXAxis.setLabel("Time (BJD - Barycentric Julian Date)");
        detXAxis.setForceZeroInRange(false);
        detYAxis = new NumberAxis();
        detYAxis.setLabel("Detrended Relative Flux (dimensionless, baseline=1.0)");
        detYAxis.setForceZeroInRange(false);
        detChart = createStyledChart("Detrended Transit-Preserving Light Curve", detXAxis, detYAxis);

        // 4. Split Overview (All 3 stacked)
        VBox stackedBox = new VBox(8);
        stackedBox.setPadding(new Insets(10));
        stackedBox.setStyle("-fx-background-color: #0f172a;");

        // 5. Statistics & Provenance Report
        reportArea = new TextArea();
        reportArea.setEditable(false);
        reportArea.setStyle("-fx-control-inner-background: #0f172a; -fx-text-fill: #38bdf8; -fx-font-family: Consolas; -fx-font-size: 13px;");

        Tab tabNorm = new Tab("1. Normalized + Trend + Outliers", normChart);
        Tab tabDet = new Tab("2. Detrended Flux", detChart);
        Tab tabRaw = new Tab("3. Original Raw Flux", rawChart);
        Tab tabReport = new Tab("4. Statistics, Gaps & Rejected Samples", reportArea);

        tabs.getTabs().addAll(tabNorm, tabDet, tabRaw, tabReport);
        return tabs;
    }

    private LineChart<Number, Number> createStyledChart(String title, NumberAxis xAxis, NumberAxis yAxis) {
        LineChart<Number, Number> chart = new LineChart<>(xAxis, yAxis);
        chart.setTitle(title);
        chart.setAnimated(false);
        chart.setCreateSymbols(true);
        chart.setStyle("-fx-background-color: #0f172a;");

        // Enable scroll-wheel zoom on chart
        chart.setOnScroll(event -> {
            event.consume();
            double factor = (event.getDeltaY() > 0) ? 0.8 : 1.25;
            scaleTimeRange(factor);
        });
        return chart;
    }

    private void loadFitsFileAsync(Path fitsPath) {
        statusBanner.setText("Loading FITS observation in background: " + fitsPath.getFileName() + " ...");
        new Thread(() -> {
            try {
                FitsLightCurveReader reader = new FitsLightCurveReader();
                AstronomicalDataSet dataset = reader.read(fitsPath);
                currentDataset = dataset;
                Platform.runLater(this::rerunPreprocessingAsync);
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
                Platform.runLater(this::rerunPreprocessingAsync);
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("CSV Load Error: " + ex.getMessage()));
            }
        }, "astra-csv-loader").start();
    }

    private void rerunPreprocessingAsync() {
        if (currentDataset == null) {
            statusBanner.setText("Load a FITS or CSV observation first.");
            return;
        }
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

        // Downsample stride if dataset > 5,000 points to keep JavaFX scene graph responsive
        int stride = Math.max(1, times.length / 4000);

        // 1. Raw Chart Series
        XYChart.Series<Number, Number> rawSeries = new XYChart.Series<>();
        rawSeries.setName(meta.targetId() + " Raw (" + meta.fluxType() + " " + meta.fluxUnit() + ")");
        for (int i = 0; i < times.length; i += stride) {
            rawSeries.getData().add(new XYChart.Data<>(times[i], rawFlux[i]));
        }
        rawChart.getData().setAll(rawSeries);

        // 2. Normalized + Trend + Rejected Outliers + Gap Boundaries Series
        XYChart.Series<Number, Number> normSeries = new XYChart.Series<>();
        normSeries.setName("Normalized Flux (Valid Samples)");

        XYChart.Series<Number, Number> trendSeries = new XYChart.Series<>();
        trendSeries.setName("Estimated Stellar Trend Baseline");

        XYChart.Series<Number, Number> outlierSeries = new XYChart.Series<>();
        outlierSeries.setName("Masked / Rejected Outliers");

        XYChart.Series<Number, Number> gapMarkers = new XYChart.Series<>();
        gapMarkers.setName("Segment Boundary Markers");

        for (int i = 0; i < times.length; i += stride) {
            if (!mask[i]) {
                normSeries.getData().add(new XYChart.Data<>(times[i], normFlux[i]));
            }
            trendSeries.getData().add(new XYChart.Data<>(times[i], trend[i]));
        }
        for (int i = 0; i < times.length; i++) {
            if (mask[i]) {
                outlierSeries.getData().add(new XYChart.Data<>(times[i], normFlux[i]));
            }
        }
        for (ObservationSegment seg : res.getSegments()) {
            if (seg.segmentIndex() > 0) {
                gapMarkers.getData().add(new XYChart.Data<>(seg.startTimeBjd(), trend[seg.startIndex()]));
            }
        }
        normChart.getData().setAll(normSeries, trendSeries, outlierSeries, gapMarkers);

        // 3. Detrended Chart Series
        LightCurve detLc = res.getDetrendedLightCurve();
        double[] detT = detLc.getTime();
        double[] detF = detLc.getFlux();
        int detStride = Math.max(1, detT.length / 4000);

        XYChart.Series<Number, Number> detSeries = new XYChart.Series<>();
        detSeries.setName("Detrended Relative Flux (baseline=1.0)");
        for (int i = 0; i < detT.length; i += detStride) {
            detSeries.getData().add(new XYChart.Data<>(detT[i], detF[i]));
        }
        detChart.getData().setAll(detSeries);

        // Set initial time bounds
        resetFullTimeRange();

        // Populate text report
        StringBuilder sb = new StringBuilder();
        sb.append("=== ASTRA PHASE 3A SCIENTIFIC PREPROCESSING REPORT ===\n");
        sb.append(String.format(Locale.US, "Target Identifier:       %s (%s)\n", meta.targetId(), meta.mission().getDisplayName()));
        sb.append(String.format(Locale.US, "Source File:             %s\n", ds.getSourceOrigin()));
        sb.append(String.format(Locale.US, "Coordinates (RA, Dec):   %.5f deg, %.5f deg | Mag: %.2f\n",
                meta.raDegrees(), meta.decDegrees(), meta.keplerOrTessMag()));
        sb.append(String.format(Locale.US, "Timing Reference:        %s (%s, unit=%s, BJDREFI=%.1f, BJDREFF=%.6f)\n",
                meta.timeStandard(), meta.timeSys(), meta.timeUnit(), meta.bjdRefI(), meta.bjdRefF()));
        sb.append(String.format(Locale.US, "Flux Type & Units:       %s (%s)\n\n", meta.fluxType(), meta.fluxUnit()));

        PreprocessingConfig c = res.getConfig();
        sb.append("--- Pipeline Configuration ---\n");
        sb.append(String.format(Locale.US, "Upper Sigma Clip:        +%.2f sigma\n", c.upperSigmaClip()));
        sb.append(String.format(Locale.US, "Lower Sigma Clip:        -%.2f sigma (Protect Consecutive Dips: %b)\n",
                c.lowerSigmaClip(), c.protectConsecutiveDips()));
        sb.append(String.format(Locale.US, "Gap Split Threshold:     %.4f days\n", c.gapThresholdDays()));
        sb.append(String.format(Locale.US, "Detrending Window:       %.4f days (Enabled: %b)\n\n",
                c.detrendWindowDays(), c.detrendEnabled()));

        sb.append("--- Signal & Noise Statistics ---\n");
        sb.append(String.format(Locale.US, "Input Epochs:            %d (from %d total FITS rows)\n", stats.inputEpochCount(), meta.totalFrames()));
        sb.append(String.format(Locale.US, "Valid Retained Epochs:   %d\n", stats.validEpochCount()));
        sb.append(String.format(Locale.US, "Rejected Outliers:       %d\n", stats.rejectedOutlierCount()));
        sb.append(String.format(Locale.US, "Observational Segments:  %d\n", stats.segmentCount()));
        sb.append(String.format(Locale.US, "Median Cadence:          %.6f days (%.2f minutes)\n", stats.medianCadenceDays(), stats.medianCadenceDays() * 1440.0));
        sb.append(String.format(Locale.US, "Raw Median Flux:         %.4f %s\n", stats.rawMedianFlux(), meta.fluxUnit()));
        sb.append(String.format(Locale.US, "Raw MAD / Robust Sigma:  %.4f / %.4f %s\n", stats.rawMadFlux(), stats.rawRobustSigmaFlux(), meta.fluxUnit()));
        sb.append(String.format(Locale.US, "Normalized Median:       %.6f\n", stats.normalizedMedianFlux()));
        sb.append(String.format(Locale.US, "Normalized Robust Sigma: %.6f (%.1f ppm)\n", stats.normalizedRobustSigma(), stats.normalizedRobustSigma() * 1e6));
        sb.append(String.format(Locale.US, "Detrended Median:        %.6f\n", stats.detrendedMedianFlux()));
        sb.append(String.format(Locale.US, "Detrended MAD / Sigma:   %.6f / %.6f (%.1f ppm)\n", stats.detrendedMadFlux(), stats.detrendedRobustSigma(), stats.detrendedRobustSigma() * 1e6));
        sb.append(String.format(Locale.US, "Point-to-Point Scatter:  %.2f ppm\n\n", stats.pointToPointSigmaPpm()));

        sb.append("--- Observational Segments & Gap Report ---\n");
        for (ObservationSegment seg : res.getSegments()) {
            sb.append(String.format(Locale.US, "  Segment %d: indices [%d..%d] (%d pts) | BJD [%.6f .. %.6f] (%.4f d) | Preceding Gap: %.4f d\n",
                    seg.segmentIndex(), seg.startIndex(), seg.endIndex(), seg.pointCount(),
                    seg.startTimeBjd(), seg.endTimeBjd(), seg.durationDays(), seg.gapBeforeDays()));
        }

        sb.append("\n--- Rejected Outlier Sample Report ---\n");
        if (stats.rejectedOutlierCount() == 0) {
            sb.append("  0 post-quality-mask samples rejected.\n");
        } else {
            for (int i = 0; i < mask.length; i++) {
                if (mask[i]) {
                    sb.append(String.format(Locale.US, "  Index %4d | BJD %.6f | NormFlux %.6f | Baseline %.6f | Residual %+.1f ppm\n",
                            i, times[i], normFlux[i], trend[i], (normFlux[i] - trend[i]) * 1e6));
                }
            }
        }

        reportArea.setText(sb.toString());
        statusBanner.setText(String.format(Locale.US,
                "Preprocessed %s: %d/%d valid epochs (%d outliers masked), %d segment(s), point-to-point noise = %.1f ppm",
                meta.targetId(), stats.validEpochCount(), stats.inputEpochCount(),
                stats.rejectedOutlierCount(), stats.segmentCount(), stats.pointToPointSigmaPpm()));
    }

    private void applyCustomTimeRange() {
        try {
            double minT = Double.parseDouble(minBjdField.getText().trim());
            double maxT = Double.parseDouble(maxBjdField.getText().trim());
            if (maxT <= minT) {
                statusBanner.setText("Max BJD must be greater than Min BJD.");
                return;
            }
            setXAxisBounds(minT, maxT);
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
        statusBanner.setText("Exporting processed table to " + outPath.getFileName() + " ...");
        new Thread(() -> {
            try {
                PreprocessedLightCurveExporter.exportFullTableCsv(res, outPath);
                Platform.runLater(() -> statusBanner.setText("Successfully exported processed CSV to: " + outPath.toAbsolutePath()));
            } catch (Exception ex) {
                Platform.runLater(() -> statusBanner.setText("Export Error: " + ex.getMessage()));
            }
        }, "astra-csv-exporter").start();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
