package org.astra.desktop.views;

import javafx.geometry.Insets;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.astra.core.bls.PhaseFolder;
import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.*;
import org.astra.desktop.service.ScientificAnalysisService;
import org.astra.desktop.state.AstraState;
import org.astra.desktop.ui.AstraComponents;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * Workspace 3: Scientific Signal Processing.
 * Before/after normalization &amp; detrending comparison charts alongside transit-preserving controls.
 */
public class SignalProcessingView extends HBox {

    private final AstraState state;

    private final TextField upperSigmaField;
    private final TextField lowerSigmaField;
    private final CheckBox protectDipsCheck;
    private final TextField gapDaysField;
    private final TextField detrendWinField;
    private final CheckBox detrendEnabledCheck;

    private final Label statEpochs = new Label("—");
    private final Label statOutliers = new Label("—");
    private final Label statSegments = new Label("—");
    private final Label statCadence = new Label("—");
    private final Label statP2p = new Label("—");
    private final Label statMad = new Label("—");

    private final NumberAxis beforeX = new NumberAxis(), beforeY = new NumberAxis();
    private final NumberAxis afterX = new NumberAxis(), afterY = new NumberAxis();
    private final LineChart<Number, Number> beforeChart;
    private final LineChart<Number, Number> afterChart;

    public SignalProcessingView(
            AstraState state,
            ScientificAnalysisService service,
            Consumer<String> statusUpdater,
            Runnable onNextStage
    ) {
        this.state = state;
        setSpacing(14);
        setPadding(new Insets(16));

        PreprocessingConfig def = PreprocessingConfig.defaultTransitPreserving();
        upperSigmaField = new TextField(String.valueOf(def.upperSigmaClip()));
        lowerSigmaField = new TextField(String.valueOf(def.lowerSigmaClip()));
        protectDipsCheck = new CheckBox("Protect Consecutive Transit Dips");
        protectDipsCheck.setSelected(def.protectConsecutiveDips());
        gapDaysField = new TextField(String.valueOf(def.gapThresholdDays()));
        detrendWinField = new TextField(String.valueOf(def.detrendWindowDays()));
        detrendEnabledCheck = new CheckBox("Enable Segment-Bounded Median Detrending");
        detrendEnabledCheck.setSelected(def.detrendEnabled());

        Button runBtn = new Button("Re-Run Preprocessing");
        runBtn.getStyleClass().add("btn-primary");
        runBtn.setMaxWidth(Double.MAX_VALUE);
        runBtn.setOnAction(e -> {
            try {
                service.rerunPreprocessingAsync(buildConfig(), statusUpdater);
            } catch (Exception ex) {
                statusUpdater.accept("Invalid preprocessing parameter: " + ex.getMessage());
            }
        });

        Button resetBtn = new Button("Reset Defaults");
        resetBtn.getStyleClass().add("btn-secondary");
        resetBtn.setMaxWidth(Double.MAX_VALUE);
        resetBtn.setOnAction(e -> {
            PreprocessingConfig d = PreprocessingConfig.defaultTransitPreserving();
            upperSigmaField.setText(String.valueOf(d.upperSigmaClip()));
            lowerSigmaField.setText(String.valueOf(d.lowerSigmaClip()));
            protectDipsCheck.setSelected(d.protectConsecutiveDips());
            gapDaysField.setText(String.valueOf(d.gapThresholdDays()));
            detrendWinField.setText(String.valueOf(d.detrendWindowDays()));
            detrendEnabledCheck.setSelected(d.detrendEnabled());
        });

        Button nextBtn = new Button("Continue to Transit Detection →");
        nextBtn.getStyleClass().add("btn-accent-violet");
        nextBtn.setMaxWidth(Double.MAX_VALUE);
        nextBtn.setOnAction(e -> onNextStage.run());

        VBox controlsCard = AstraComponents.sectionCard(
                "Transit-Preserving Controls",
                AstraComponents.labeledField("Upper / Lower Sigma Clipping:", new HBox(8, upperSigmaField, lowerSigmaField)),
                protectDipsCheck,
                AstraComponents.labeledField("Gap Split / Detrend Window (days):", new HBox(8, gapDaysField, detrendWinField)),
                detrendEnabledCheck,
                new HBox(8, runBtn, resetBtn)
        );
        HBox.setHgrow(runBtn, Priority.ALWAYS);
        HBox.setHgrow(resetBtn, Priority.ALWAYS);

        VBox statsCard = AstraComponents.sectionCard(
                "Signal Diagnostics",
                AstraComponents.keyValueRow("Clean / Input Epochs", statEpochs),
                AstraComponents.keyValueRow("Outliers Masked", statOutliers),
                AstraComponents.keyValueRow("Contiguous Segments", statSegments),
                AstraComponents.keyValueRow("Median Cadence", statCadence),
                AstraComponents.keyValueRow("Point-to-Point Sigma", statP2p),
                AstraComponents.keyValueRow("Detrended MAD Sigma", statMad),
                nextBtn
        );

        VBox leftCol = new VBox(12, controlsCard, statsCard);
        leftCol.setMinWidth(310);
        leftCol.setPrefWidth(340);

        beforeChart = AstraComponents.createScientificChart(
                "Before Detrending: Normalized Flux & Stellar Trend Baseline",
                "Time (BJD)", "Normalized Flux", beforeX, beforeY, null);
        afterChart = AstraComponents.createScientificChart(
                "After Detrending: Transit-Preserving Relative Flux",
                "Time (BJD)", "Detrended Flux", afterX, afterY, null);

        VBox.setVgrow(beforeChart, Priority.ALWAYS);
        VBox.setVgrow(afterChart, Priority.ALWAYS);
        VBox chartsCol = new VBox(12, beforeChart, afterChart);
        HBox.setHgrow(chartsCol, Priority.ALWAYS);

        getChildren().addAll(leftCol, chartsCol);
        state.addListener(this::refresh);
    }

    public PreprocessingConfig buildConfig() {
        return new PreprocessingConfig(
                Double.parseDouble(upperSigmaField.getText().trim()),
                Double.parseDouble(lowerSigmaField.getText().trim()),
                protectDipsCheck.isSelected(),
                Double.parseDouble(gapDaysField.getText().trim()),
                Double.parseDouble(detrendWinField.getText().trim()),
                detrendEnabledCheck.isSelected()
        );
    }

    public void refresh() {
        PreprocessedLightCurve res = state.getPreprocessed();
        if (res == null) {
            beforeChart.getData().clear();
            afterChart.getData().clear();
            return;
        }
        PreprocessingStatistics st = res.getStatistics();
        statEpochs.setText(st.validEpochCount() + " / " + st.inputEpochCount());
        statOutliers.setText(String.valueOf(st.rejectedOutlierCount()));
        statSegments.setText(String.valueOf(st.segmentCount()));
        statCadence.setText(String.format(Locale.US, "%.2f min", st.medianCadenceDays() * 1440.0));
        statP2p.setText(String.format(Locale.US, "%.1f ppm", st.pointToPointSigmaPpm()));
        statMad.setText(String.format(Locale.US, "%.1f ppm", st.detrendedRobustSigma() * 1e6));

        boolean symbols = state.isShowChartSymbols();
        beforeChart.setCreateSymbols(symbols);
        afterChart.setCreateSymbols(symbols);

        LightCurve norm = res.getNormalizedLightCurve();
        double[][] normDown = PhaseFolder.downsamplePeakPreserving(norm.getTime(), norm.getFlux(), 2500);
        XYChart.Series<Number, Number> normS = new XYChart.Series<>();
        normS.setName("Normalized Flux");
        for (int i = 0; i < normDown[0].length; i++) normS.getData().add(new XYChart.Data<>(normDown[0][i], normDown[1][i]));

        double[][] trendDown = PhaseFolder.downsamplePeakPreserving(res.getFullTimestamps(), res.getFullTrendBaseline(), 1200);
        XYChart.Series<Number, Number> trendS = new XYChart.Series<>();
        trendS.setName("Estimated Trend Baseline");
        for (int i = 0; i < trendDown[0].length; i++) trendS.getData().add(new XYChart.Data<>(trendDown[0][i], trendDown[1][i]));
        beforeChart.getData().setAll(normS, trendS);

        LightCurve det = res.getDetrendedLightCurve();
        double[][] detDown = PhaseFolder.downsamplePeakPreserving(det.getTime(), det.getFlux(), 2500);
        XYChart.Series<Number, Number> detS = new XYChart.Series<>();
        detS.setName("Detrended Relative Flux");
        for (int i = 0; i < detDown[0].length; i++) detS.getData().add(new XYChart.Data<>(detDown[0][i], detDown[1][i]));
        afterChart.getData().setAll(detS);
    }
}
