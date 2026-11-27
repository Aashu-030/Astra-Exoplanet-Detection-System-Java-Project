package org.astra.desktop.views;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.*;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.model.ObservationMetadata;
import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.PhaseFolder;
import org.astra.core.characterization.PlanetaryCharacterizationResult;
import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.astra.core.preprocessing.PreprocessingStatistics;
import org.astra.desktop.state.AstraState;
import org.astra.desktop.ui.AstraComponents;
import org.astra.validation.vetting.TransitVettingReport;

import java.util.Locale;

/**
 * Workspace 1: Scientific Dashboard &amp; Target Overview.
 * Displays real-time KPI cards, prominent central primary light curve, quick-load NASA targets,
 * and contextual pipeline navigation. Never fabricates data in empty state.
 */
public class DashboardView extends VBox {

    private final AstraState state;

    private final Label kpiTargetVal = new Label("No Target Loaded");
    private final Label kpiTargetSub = new Label("Import a NASA Kepler/TESS FITS or CSV file");

    private final Label kpiObsVal = new Label("—");
    private final Label kpiObsSub = new Label("Awaiting photometric time series");

    private final Label kpiBlsVal = new Label("—");
    private final Label kpiBlsSub = new Label("Run BLS Transit Search");

    private final Label kpiPlanetVal = new Label("—");
    private final Label kpiPlanetSub = new Label("Run Physical Fit & Vetting");

    private final NumberAxis xAxis = new NumberAxis();
    private final NumberAxis yAxis = new NumberAxis();
    private final LineChart<Number, Number> primaryChart;
    private final StackPane chartHolder = new StackPane();
    private final VBox emptyStateOverlay = new VBox(12);

    private final Label provenanceVal = new Label("—");
    private final Label exposureVal = new Label("—");
    private final Label crowdingVal = new Label("—");
    private final Label qualityVal = new Label("—");
    private final Button nextStageBtn = new Button("Continue to Data Explorer →");

    public DashboardView(
            AstraState state,
            Runnable onImportFits,
            Runnable onImportCsv,
            Runnable onQuickKepler10,
            Runnable onQuickHatP7,
            Runnable onQuickTres2,
            Runnable onRunFullPipeline,
            Runnable onNavigateNext
    ) {
        this.state = state;
        setSpacing(16);
        setPadding(new Insets(16));

        // 1. Top KPI Row (4 equal cards)
        HBox kpiRow = new HBox(12);
        kpiRow.getChildren().addAll(
                AstraComponents.metricCard("TARGET & MISSION", kpiTargetVal, kpiTargetSub, "#38BDF8"),
                AstraComponents.metricCard("OBSERVATIONS & NOISE", kpiObsVal, kpiObsSub, "#34D399"),
                AstraComponents.metricCard("TOP BLS CANDIDATE", kpiBlsVal, kpiBlsSub, "#818CF8"),
                AstraComponents.metricCard("CHARACTERIZATION & VETTING", kpiPlanetVal, kpiPlanetSub, "#FBBF24")
        );

        // 2. Action Bar (Quick-Load & Pipeline Actions)
        FlowPane actionBar = new FlowPane(8, 8);
        actionBar.getStyleClass().add("card-subtle");
        actionBar.setAlignment(Pos.CENTER_LEFT);

        Button importFitsBtn = new Button("Import NASA FITS");
        importFitsBtn.getStyleClass().add("btn-primary");
        importFitsBtn.setMinWidth(Region.USE_PREF_SIZE);
        importFitsBtn.setOnAction(e -> onImportFits.run());

        Button importCsvBtn = new Button("Import CSV");
        importCsvBtn.getStyleClass().add("btn-secondary");
        importCsvBtn.setMinWidth(Region.USE_PREF_SIZE);
        importCsvBtn.setOnAction(e -> onImportCsv.run());

        Label exLbl = new Label("Example Kepler Targets:");
        exLbl.getStyleClass().add("section-label");
        exLbl.setMinWidth(Region.USE_PREF_SIZE);

        Button k10Btn = new Button("Kepler-10 b (Q2)");
        k10Btn.getStyleClass().add("btn-secondary");
        k10Btn.setMinWidth(Region.USE_PREF_SIZE);
        k10Btn.setOnAction(e -> onQuickKepler10.run());

        Button hatBtn = new Button("HAT-P-7 b (Q0)");
        hatBtn.getStyleClass().add("btn-secondary");
        hatBtn.setMinWidth(Region.USE_PREF_SIZE);
        hatBtn.setOnAction(e -> onQuickHatP7.run());

        Button tresBtn = new Button("TrES-2 b (Q0)");
        tresBtn.getStyleClass().add("btn-secondary");
        tresBtn.setMinWidth(Region.USE_PREF_SIZE);
        tresBtn.setOnAction(e -> onQuickTres2.run());

        Button runAllBtn = new Button("Run Full Analysis Pipeline");
        runAllBtn.getStyleClass().add("btn-accent-violet");
        runAllBtn.setMinWidth(Region.USE_PREF_SIZE);
        runAllBtn.setOnAction(e -> onRunFullPipeline.run());

        nextStageBtn.getStyleClass().add("btn-secondary");
        nextStageBtn.setMinWidth(Region.USE_PREF_SIZE);
        nextStageBtn.setOnAction(e -> onNavigateNext.run());

        actionBar.getChildren().addAll(importFitsBtn, importCsvBtn, exLbl, k10Btn, hatBtn, tresBtn, runAllBtn, nextStageBtn);

        // 3. Central Area: Prominent Primary Light Curve + Right Observation Summary Card
        primaryChart = AstraComponents.createScientificChart(
                "Primary Stellar Brightness Time Series",
                "Time (BJD - TDB)",
                "Relative Detrended Flux",
                xAxis, yAxis, null
        );
        VBox.setVgrow(primaryChart, Priority.ALWAYS);

        emptyStateOverlay.setAlignment(Pos.CENTER);
        emptyStateOverlay.setPadding(new Insets(32));
        emptyStateOverlay.setStyle("-fx-background-color: rgba(11, 16, 32, 0.92); -fx-background-radius: 10;");
        Label emptyTitle = new Label("Import a NASA Kepler/TESS Light Curve to Begin");
        emptyTitle.setStyle("-fx-text-fill: #F3F6FC; -fx-font-size: 16px; -fx-font-weight: bold;");
        Label emptySub = new Label("ASTRA will ingest FITS binary tables, verify J2000 coordinates, preprocess trends, detect periodic transits, fit limb-darkened models, and vet false positives.");
        emptySub.setWrapText(true);
        emptySub.setMaxWidth(480);
        emptySub.setStyle("-fx-text-fill: #9CAFC5; -fx-font-size: 12.5px; -fx-text-alignment: center;");
        Button emptyCta = new Button("Import NASA Light Curve (.fits)");
        emptyCta.getStyleClass().add("btn-primary");
        emptyCta.setOnAction(e -> onImportFits.run());
        emptyStateOverlay.getChildren().addAll(
                AstraComponents.svgIcon(AstraComponents.ICON_EXPLORER, 36, "#38BDF8"),
                emptyTitle, emptySub, emptyCta
        );

        chartHolder.getChildren().addAll(primaryChart, emptyStateOverlay);
        HBox.setHgrow(chartHolder, Priority.ALWAYS);

        VBox summaryCard = AstraComponents.sectionCard(
                "Observation & Provenance",
                AstraComponents.keyValueRow("Source", provenanceVal),
                AstraComponents.keyValueRow("Active Exposure", exposureVal),
                AstraComponents.keyValueRow("Aperture Crowding", crowdingVal),
                AstraComponents.keyValueRow("Quality", qualityVal)
        );
        summaryCard.setMinWidth(320);
        summaryCard.setPrefWidth(350);
        summaryCard.setMaxWidth(380);

        HBox centerRow = new HBox(12, chartHolder, summaryCard);
        VBox.setVgrow(centerRow, Priority.ALWAYS);

        getChildren().addAll(kpiRow, actionBar, centerRow);
        state.addListener(this::refresh);
        refresh();
    }

    public void refresh() {
        AstronomicalDataSet ds = state.getDataset();
        PreprocessedLightCurve prep = state.getPreprocessed();
        BlsCandidate cand = state.getSelectedCandidate();
        PlanetaryCharacterizationResult phys = state.getPhysicalCharacterization();
        TransitVettingReport vet = state.getVettingReport();

        if (ds == null) {
            emptyStateOverlay.setVisible(true);
            primaryChart.getData().clear();
            kpiTargetVal.setText("No Target Loaded");
            kpiTargetSub.setText("Import a NASA Kepler/TESS FITS or CSV file");
            kpiObsVal.setText("—");
            kpiObsSub.setText("Awaiting photometric time series");
            kpiBlsVal.setText("—");
            kpiBlsSub.setText("Run BLS Transit Search");
            kpiPlanetVal.setText("—");
            kpiPlanetSub.setText("Run Physical Fit & Vetting");
            provenanceVal.setText("—");
            exposureVal.setText("—");
            crowdingVal.setText("—");
            qualityVal.setText("—");
            return;
        }

        emptyStateOverlay.setVisible(false);
        ObservationMetadata meta = ds.getMetadata();
        kpiTargetVal.setText(meta.targetId());
        kpiTargetSub.setText(String.format(Locale.US, "%s | RA %.4f°, Dec %.4f° | Mag %.2f",
                meta.mission().getDisplayName(), meta.raDegrees(), meta.decDegrees(), meta.keplerOrTessMag()));

        provenanceVal.setText(meta.mission().name() + " " + meta.fluxType());
        exposureVal.setText(String.format(Locale.US, "%.1f s (%.2f min)", meta.exposureDurationSeconds(), meta.exposureDurationMinutes()));
        crowdingVal.setText(String.format(Locale.US, "CROWDSAP %.4f", meta.crowdingFraction()));

        if (prep != null) {
            PreprocessingStatistics st = prep.getStatistics();
            kpiObsVal.setText(String.format(Locale.US, "%d epochs", st.validEpochCount()));
            kpiObsSub.setText(String.format(Locale.US, "%.2f d baseline | p2p %.1f ppm",
                    meta.endTimeBjd() - meta.startTimeBjd(), st.pointToPointSigmaPpm()));
            qualityVal.setText(String.format(Locale.US, "%d / %d clean (%d masked)",
                    st.validEpochCount(), meta.totalFrames(), st.rejectedOutlierCount()));

            LightCurve det = prep.getDetrendedLightCurve();
            double[][] down = PhaseFolder.downsamplePeakPreserving(det.getTime(), det.getFlux(), 2800);
            XYChart.Series<Number, Number> s = new XYChart.Series<>();
            s.setName(meta.targetId() + " Detrended Relative Flux");
            for (int i = 0; i < down[0].length; i++) {
                s.getData().add(new XYChart.Data<>(down[0][i], down[1][i]));
            }
            primaryChart.setCreateSymbols(state.isShowChartSymbols());
            primaryChart.getData().setAll(s);
            primaryChart.setTitle("Primary Light Curve — " + meta.targetId() + " (" + meta.mission().getDisplayName() + ")");
            xAxis.setLabel("Time (" + meta.timeStandard() + " - " + meta.timeSys() + ")");
        }

        if (cand != null) {
            kpiBlsVal.setText(String.format(Locale.US, "P = %.5f d", cand.periodDays()));
            kpiBlsSub.setText(String.format(Locale.US, "Depth %.0f ppm | SDE %.2f | %d transits",
                    cand.transitDepthPpm(), cand.sde(), cand.observedTransitCount()));
        } else {
            kpiBlsVal.setText("Pending");
            kpiBlsSub.setText("Run BLS Transit Search");
        }

        if (phys != null && vet != null) {
            kpiPlanetVal.setText(phys.planetRadiusEarthAnalytical().formatWithUncertainty("%.2f"));
            kpiPlanetSub.setText(phys.stellarParameters().matchedHostname() + " | " + vet.assessmentCategory().getDisplayName());
        } else {
            kpiPlanetVal.setText("Pending");
            kpiPlanetSub.setText("Run Physical Fit & Vetting");
        }
    }
}
