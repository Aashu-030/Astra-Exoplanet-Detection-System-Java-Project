package org.astra.desktop.views;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.model.ObservationMetadata;
import org.astra.core.bls.PhaseFolder;
import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.ObservationSegment;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.astra.desktop.state.AstraState;
import org.astra.desktop.ui.AstraComponents;

import java.util.List;
import java.util.Locale;

/**
 * Workspace 2: Light Curve Explorer.
 * Interactive time-series charts (Raw, Normalized + Trend + Outliers, Detrended)
 * with zoom/pan controls and observation metadata panel.
 */
public class DataExplorerView extends VBox {

    private final AstraState state;

    private final NumberAxis rawX = new NumberAxis(), rawY = new NumberAxis();
    private final NumberAxis normX = new NumberAxis(), normY = new NumberAxis();
    private final NumberAxis detX = new NumberAxis(), detY = new NumberAxis();

    private final LineChart<Number, Number> rawChart;
    private final LineChart<Number, Number> normChart;
    private final LineChart<Number, Number> detChart;
    private final TabPane chartTabs = new TabPane();

    private final TextField minBjdField = new TextField();
    private final TextField maxBjdField = new TextField();

    private final Label metaTarget = new Label("—");
    private final Label metaCoords = new Label("—");
    private final Label metaTimeSys = new Label("—");
    private final Label metaExposure = new Label("—");
    private final Label metaCadence = new Label("—");
    private final Label metaCrowdsap = new Label("—");

    public DataExplorerView(AstraState state, Runnable onNextStage) {
        this.state = state;
        setSpacing(12);
        setPadding(new Insets(16));

        // Top Zoom & Pan Toolbar
        FlowPane toolbar = new FlowPane(8, 8);
        toolbar.getStyleClass().add("card-subtle");
        toolbar.setAlignment(Pos.CENTER_LEFT);

        Label rangeLbl = new Label("BJD Range:");
        rangeLbl.setMinWidth(Region.USE_PREF_SIZE);

        minBjdField.setPrefWidth(120);
        minBjdField.setPromptText("Min BJD");
        maxBjdField.setPrefWidth(120);
        maxBjdField.setPromptText("Max BJD");

        Button applyBtn = new Button("Apply BJD Range");
        applyBtn.getStyleClass().add("btn-secondary");
        applyBtn.setMinWidth(Region.USE_PREF_SIZE);
        applyBtn.setOnAction(e -> applyCustomRange());

        Button zoomInBtn = new Button("Zoom In (+)");
        zoomInBtn.getStyleClass().add("btn-secondary");
        zoomInBtn.setMinWidth(Region.USE_PREF_SIZE);
        zoomInBtn.setOnAction(e -> scaleTimeRange(0.5));

        Button zoomOutBtn = new Button("Zoom Out (-)");
        zoomOutBtn.getStyleClass().add("btn-secondary");
        zoomOutBtn.setMinWidth(Region.USE_PREF_SIZE);
        zoomOutBtn.setOnAction(e -> scaleTimeRange(2.0));

        Button panLeftBtn = new Button("◀ Pan Left");
        panLeftBtn.getStyleClass().add("btn-secondary");
        panLeftBtn.setMinWidth(Region.USE_PREF_SIZE);
        panLeftBtn.setOnAction(e -> shiftTimeRange(-0.25));

        Button panRightBtn = new Button("Pan Right ▶");
        panRightBtn.getStyleClass().add("btn-secondary");
        panRightBtn.setMinWidth(Region.USE_PREF_SIZE);
        panRightBtn.setOnAction(e -> shiftTimeRange(0.25));

        Button resetBtn = new Button("Full Baseline");
        resetBtn.getStyleClass().add("btn-primary");
        resetBtn.setMinWidth(Region.USE_PREF_SIZE);
        resetBtn.setOnAction(e -> resetFullTimeRange());

        Button nextBtn = new Button("Signal Processing →");
        nextBtn.getStyleClass().add("btn-secondary");
        nextBtn.setMinWidth(Region.USE_PREF_SIZE);
        nextBtn.setOnAction(e -> onNextStage.run());

        toolbar.getChildren().addAll(
                rangeLbl, minBjdField, maxBjdField, applyBtn,
                zoomInBtn, zoomOutBtn, panLeftBtn, panRightBtn, resetBtn, nextBtn
        );

        // Charts
        detChart = AstraComponents.createScientificChart(
                "Detrended Transit-Preserving Light Curve (Peak-Preserving Display)",
                "Time (BJD)", "Relative Flux", detX, detY, this::scaleTimeRange);
        normChart = AstraComponents.createScientificChart(
                "Normalized Flux, Stellar Trend Baseline & Masked Outliers",
                "Time (BJD)", "Normalized Flux", normX, normY, this::scaleTimeRange);
        rawChart = AstraComponents.createScientificChart(
                "Original Calibrated Stellar Flux",
                "Time (BJD)", "Flux (e-/s)", rawX, rawY, this::scaleTimeRange);

        chartTabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        chartTabs.getTabs().addAll(
                new Tab("Detrended Light Curve", detChart),
                new Tab("Normalized + Trend + Outliers", normChart),
                new Tab("Raw Calibrated Flux", rawChart)
        );
        HBox.setHgrow(chartTabs, Priority.ALWAYS);

        VBox metaCard = AstraComponents.sectionCard(
                "Dataset Metadata",
                AstraComponents.keyValueRow("Target", metaTarget),
                AstraComponents.keyValueRow("J2000 (RA, Dec)", metaCoords),
                AstraComponents.keyValueRow("Time Standard", metaTimeSys),
                AstraComponents.keyValueRow("Active Exposure", metaExposure),
                AstraComponents.keyValueRow("Cadence Spacing", metaCadence),
                AstraComponents.keyValueRow("Crowding (CROWDSAP)", metaCrowdsap)
        );
        metaCard.setMinWidth(270);
        metaCard.setPrefWidth(300);

        HBox body = new HBox(12, chartTabs, metaCard);
        VBox.setVgrow(body, Priority.ALWAYS);

        getChildren().addAll(toolbar, body);
        state.addListener(this::refresh);
    }

    public void zoomToTimestamp(double midBjd) {
        setXAxisBounds(midBjd - 0.35, midBjd + 0.35);
        chartTabs.getSelectionModel().select(0);
    }

    private void applyCustomRange() {
        try {
            double minT = Double.parseDouble(minBjdField.getText().trim());
            double maxT = Double.parseDouble(maxBjdField.getText().trim());
            if (maxT > minT) setXAxisBounds(minT, maxT);
        } catch (NumberFormatException ignored) {
        }
    }

    private void scaleTimeRange(double factor) {
        if (state.getPreprocessed() == null) return;
        double lower = detX.getLowerBound();
        double upper = detX.getUpperBound();
        double center = 0.5 * (lower + upper);
        double half = 0.5 * (upper - lower) * factor;
        setXAxisBounds(center - half, center + half);
    }

    private void shiftTimeRange(double fraction) {
        if (state.getPreprocessed() == null) return;
        double lower = detX.getLowerBound();
        double upper = detX.getUpperBound();
        double shift = (upper - lower) * fraction;
        setXAxisBounds(lower + shift, upper + shift);
    }

    private void resetFullTimeRange() {
        PreprocessedLightCurve res = state.getPreprocessed();
        if (res == null) return;
        double[] t = res.getFullTimestamps();
        double pad = Math.max(0.05, (t[t.length - 1] - t[0]) * 0.02);
        rawY.setAutoRanging(true);
        normY.setAutoRanging(true);
        detY.setAutoRanging(true);
        setXAxisBounds(t[0] - pad, t[t.length - 1] + pad);
    }

    private void setXAxisBounds(double lower, double upper) {
        double tick = Math.max(0.01, (upper - lower) / 10.0);
        for (NumberAxis ax : List.of(rawX, normX, detX)) {
            ax.setAutoRanging(false);
            ax.setLowerBound(lower);
            ax.setUpperBound(upper);
            ax.setTickUnit(tick);
        }
        minBjdField.setText(String.format(Locale.US, "%.5f", lower));
        maxBjdField.setText(String.format(Locale.US, "%.5f", upper));
    }

    public void refresh() {
        AstronomicalDataSet ds = state.getDataset();
        PreprocessedLightCurve res = state.getPreprocessed();
        if (ds == null || res == null) {
            rawChart.getData().clear();
            normChart.getData().clear();
            detChart.getData().clear();
            return;
        }

        ObservationMetadata meta = ds.getMetadata();
        metaTarget.setText(meta.targetId());
        metaCoords.setText(String.format(Locale.US, "%.4f°, %.4f°", meta.raDegrees(), meta.decDegrees()));
        metaTimeSys.setText(meta.timeStandard() + " (" + meta.timeSys() + ")");
        metaExposure.setText(String.format(Locale.US, "%.2f s (%.2f min)", meta.exposureDurationSeconds(), meta.exposureDurationMinutes()));
        metaCadence.setText(String.format(Locale.US, "%.2f s (%.2f min)", meta.medianCadenceSpacingSeconds(), meta.medianCadenceSpacingMinutes()));
        metaCrowdsap.setText(String.format(Locale.US, "%.4f", meta.crowdingFraction()));

        rawY.setLabel("Original Flux (" + meta.fluxUnit() + ")");
        rawX.setLabel("Time (" + meta.timeStandard() + ")");
        normX.setLabel("Time (" + meta.timeStandard() + ")");
        detX.setLabel("Time (" + meta.timeStandard() + ")");

        boolean symbols = state.isShowChartSymbols();
        rawChart.setCreateSymbols(symbols);
        normChart.setCreateSymbols(symbols);
        detChart.setCreateSymbols(symbols);

        double[] times = res.getFullTimestamps();
        double[] rawFlux = res.getRawLightCurve().getFlux();
        double[] normFlux = res.getFullNormalizedFlux();
        double[] trend = res.getFullTrendBaseline();
        boolean[] mask = res.getOutlierMask();

        double[][] rawDown = PhaseFolder.downsamplePeakPreserving(times, rawFlux, 3000);
        XYChart.Series<Number, Number> rawS = new XYChart.Series<>();
        rawS.setName(meta.targetId() + " Raw (" + meta.fluxType() + ")");
        for (int i = 0; i < rawDown[0].length; i++) rawS.getData().add(new XYChart.Data<>(rawDown[0][i], rawDown[1][i]));
        rawChart.getData().setAll(rawS);

        LightCurve normLc = res.getNormalizedLightCurve();
        double[][] normDown = PhaseFolder.downsamplePeakPreserving(normLc.getTime(), normLc.getFlux(), 3000);
        XYChart.Series<Number, Number> normS = new XYChart.Series<>();
        normS.setName("Normalized Flux");
        for (int i = 0; i < normDown[0].length; i++) normS.getData().add(new XYChart.Data<>(normDown[0][i], normDown[1][i]));

        double[][] trendDown = PhaseFolder.downsamplePeakPreserving(times, trend, 1500);
        XYChart.Series<Number, Number> trendS = new XYChart.Series<>();
        trendS.setName("Sliding Median Trend");
        for (int i = 0; i < trendDown[0].length; i++) trendS.getData().add(new XYChart.Data<>(trendDown[0][i], trendDown[1][i]));

        XYChart.Series<Number, Number> outS = new XYChart.Series<>();
        outS.setName("Masked Outliers");
        for (int i = 0; i < times.length; i++) {
            if (mask[i]) outS.getData().add(new XYChart.Data<>(times[i], normFlux[i]));
        }

        XYChart.Series<Number, Number> gapS = new XYChart.Series<>();
        gapS.setName("Segment Gaps");
        for (ObservationSegment seg : res.getSegments()) {
            if (seg.segmentIndex() > 0) gapS.getData().add(new XYChart.Data<>(seg.startTimeBjd(), trend[seg.startIndex()]));
        }
        normChart.getData().setAll(normS, trendS, outS, gapS);

        LightCurve detLc = res.getDetrendedLightCurve();
        double[][] detDown = PhaseFolder.downsamplePeakPreserving(detLc.getTime(), detLc.getFlux(), 3000);
        XYChart.Series<Number, Number> detS = new XYChart.Series<>();
        detS.setName("Detrended Relative Flux");
        for (int i = 0; i < detDown[0].length; i++) detS.getData().add(new XYChart.Data<>(detDown[0][i], detDown[1][i]));
        detChart.getData().setAll(detS);

        resetFullTimeRange();
    }
}
