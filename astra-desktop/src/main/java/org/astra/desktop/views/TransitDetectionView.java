package org.astra.desktop.views;

import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.astra.core.bls.*;
import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.astra.desktop.service.ScientificAnalysisService;
import org.astra.desktop.state.AstraState;
import org.astra.desktop.ui.AstraComponents;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Workspace 4: Box Least Squares (BLS) Transit Detection.
 * Large interactive BLS Periodogram, Ranked Candidate TableView, Phase-Folded Box Model preview,
 * and collapsible search configuration.
 */
public class TransitDetectionView extends VBox {

    private final AstraState state;
    private final NumberAxis pgramX = new NumberAxis(), pgramY = new NumberAxis();
    private final LineChart<Number, Number> pgramChart;

    private final NumberAxis foldX = new NumberAxis(), foldY = new NumberAxis();
    private final LineChart<Number, Number> foldChart;

    private final TableView<BlsCandidate> candidateTable = new TableView<>();
    private final ComboBox<String> transitEventSelector = new ComboBox<>();
    private final ProgressBar blsProgress = new ProgressBar(0.0);

    private final TextField minPField = new TextField();
    private final TextField maxPField = new TextField();
    private final TextField minDurField = new TextField();
    private final TextField maxDurField = new TextField();
    private final TextField minTrField = new TextField();
    private boolean updatingSelection = false;
    private Consumer<org.astra.desktop.orbital.OrbitalPlanetModel> onExploreOrbital;

    public void setOnExploreOrbital(Consumer<org.astra.desktop.orbital.OrbitalPlanetModel> onExploreOrbital) {
        this.onExploreOrbital = onExploreOrbital;
    }

    public TransitDetectionView(
            AstraState state,
            ScientificAnalysisService service,
            Consumer<String> statusUpdater,
            Consumer<Double> onInspectTransitTimestamp,
            Runnable onRunModelingAndVetting
    ) {
        this.state = state;
        setSpacing(12);
        setPadding(new Insets(16));

        BlsConfig def = BlsConfig.defaultShortPeriodSearch();
        minPField.setText(String.valueOf(def.minPeriodDays()));
        maxPField.setText(String.valueOf(def.maxPeriodDays()));
        minDurField.setText(String.valueOf(def.minDurationHours()));
        maxDurField.setText(String.valueOf(def.maxDurationHours()));
        minTrField.setText(String.valueOf(def.minObservedTransits()));

        // Top Action & Progress Row
        HBox actionRow = new HBox(10);
        actionRow.getStyleClass().add("card-subtle");
        actionRow.setAlignment(Pos.CENTER_LEFT);

        Button runBlsBtn = new Button("Run BLS Search");
        runBlsBtn.getStyleClass().add("btn-primary");
        runBlsBtn.setOnAction(e -> {
            try {
                BlsConfig cfg = buildConfig();
                service.runBlsSearchAsync(cfg, statusUpdater, blsProgress::setProgress, null);
            } catch (Exception ex) {
                statusUpdater.accept("Invalid BLS parameter: " + ex.getMessage());
            }
        });

        Button cancelBtn = new Button("Cancel");
        cancelBtn.getStyleClass().add("btn-danger");
        cancelBtn.setOnAction(e -> state.blsCancelFlag.set(true));

        blsProgress.setPrefWidth(180);

        transitEventSelector.setPromptText("Jump to Individual Transit Event...");
        transitEventSelector.setPrefWidth(260);
        transitEventSelector.setOnAction(e -> {
            String sel = transitEventSelector.getSelectionModel().getSelectedItem();
            if (sel != null && sel.contains("@ BJD ")) {
                try {
                    int s = sel.indexOf("@ BJD ") + 6;
                    int en = sel.indexOf(" (", s);
                    onInspectTransitTimestamp.accept(Double.parseDouble(sel.substring(s, en).trim()));
                } catch (Exception ignored) {
                }
            }
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button nextBtn = new Button("Fit Physical Model & Vet →");
        nextBtn.getStyleClass().add("btn-accent-violet");
        nextBtn.setOnAction(e -> onRunModelingAndVetting.run());

        Button orbitalBtn = new Button("Explore in ORBITAL");
        orbitalBtn.getStyleClass().add("btn-secondary");
        orbitalBtn.setOnAction(e -> {
            if (onExploreOrbital != null) {
                BlsCandidate c = state.getSelectedCandidate();
                String target = state.getDataset() != null ? state.getDataset().getMetadata().targetId() : "Detected Target";
                double rp = state.getPhysicalCharacterization() != null
                        ? state.getPhysicalCharacterization().planetRadiusEarthMonteCarlo().value()
                        : (c != null ? Math.sqrt(Math.max(0.0, c.transitDepth())) * 109.076 : 1.0);
                double p = c != null ? c.periodDays() : 3.5;
                double a = state.getPhysicalCharacterization() != null
                        ? state.getPhysicalCharacterization().semiMajorAxisAuMonteCarlo().value() : Double.NaN;
                double teq = state.getPhysicalCharacterization() != null
                        ? state.getPhysicalCharacterization().equilibriumTempKelvinMonteCarlo().value() : Double.NaN;
                onExploreOrbital.accept(org.astra.desktop.orbital.OrbitalPlanetModel.fromDetectedCandidate(
                        target + " b", target, rp, p, a, teq, 1.0, 1.0, 5772.0, "Fitted"));
            }
        });

        actionRow.getChildren().addAll(runBlsBtn, cancelBtn, blsProgress, transitEventSelector, spacer, orbitalBtn, nextBtn);

        // Collapsible Advanced BLS Config
        GridPane cfgGrid = new GridPane();
        cfgGrid.setHgap(10);
        cfgGrid.setVgap(8);
        cfgGrid.addRow(0,
                AstraComponents.labeledField("Min Period (d)", minPField),
                AstraComponents.labeledField("Max Period (d)", maxPField),
                AstraComponents.labeledField("Min Duration (h)", minDurField),
                AstraComponents.labeledField("Max Duration (h)", maxDurField),
                AstraComponents.labeledField("Min Transits", minTrField)
        );
        TitledPane advancedPane = new TitledPane("Search Grid & Transit Count Parameters (Click to Expand)", cfgGrid);
        advancedPane.setExpanded(false);

        // Charts & Table
        pgramChart = AstraComponents.createScientificChart(
                "Box Least Squares (BLS) Periodogram Spectrum",
                "Trial Orbital Period P (days)", "BLS SDE",
                pgramX, pgramY, null);
        pgramChart.setPrefHeight(280);

        foldChart = AstraComponents.createScientificChart(
                "Phase-Folded Light Curve & BLS Box Fit",
                "Phase Time from Mid-Transit T0 (hours)", "Relative Flux",
                foldX, foldY, null);

        setupCandidateTable();
        HBox bottomRow = new HBox(12, foldChart, candidateTable);
        HBox.setHgrow(foldChart, Priority.ALWAYS);
        HBox.setHgrow(candidateTable, Priority.ALWAYS);
        candidateTable.setPrefWidth(480);

        VBox.setVgrow(pgramChart, Priority.ALWAYS);
        VBox.setVgrow(bottomRow, Priority.ALWAYS);

        getChildren().addAll(actionRow, advancedPane, pgramChart, bottomRow);
        state.addListener(this::refresh);
    }

    private void setupCandidateTable() {
        TableColumn<BlsCandidate, String> colRank = new TableColumn<>("#");
        colRank.setCellValueFactory(c -> new SimpleStringProperty(String.valueOf(c.getValue().rank())));
        colRank.setPrefWidth(35);

        TableColumn<BlsCandidate, String> colP = new TableColumn<>("Period (d)");
        colP.setCellValueFactory(c -> new SimpleStringProperty(String.format(Locale.US, "%.6f", c.getValue().periodDays())));
        colP.setPrefWidth(95);

        TableColumn<BlsCandidate, String> colDur = new TableColumn<>("Dur (h)");
        colDur.setCellValueFactory(c -> new SimpleStringProperty(String.format(Locale.US, "%.2f", c.getValue().durationHours())));
        colDur.setPrefWidth(65);

        TableColumn<BlsCandidate, String> colDepth = new TableColumn<>("Depth (ppm)");
        colDepth.setCellValueFactory(c -> new SimpleStringProperty(String.format(Locale.US, "%.1f", c.getValue().transitDepthPpm())));
        colDepth.setPrefWidth(95);

        TableColumn<BlsCandidate, String> colSde = new TableColumn<>("SDE");
        colSde.setCellValueFactory(c -> new SimpleStringProperty(String.format(Locale.US, "%.2f", c.getValue().sde())));
        colSde.setPrefWidth(65);

        TableColumn<BlsCandidate, String> colRel = new TableColumn<>("Harmonic / Status");
        colRel.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().harmonicRelation()));
        colRel.setPrefWidth(185);

        candidateTable.getColumns().addAll(colRank, colP, colDur, colDepth, colSde, colRel);
        candidateTable.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
            if (!updatingSelection && newV != null && newV != state.getSelectedCandidate()) {
                state.setSelectedCandidate(newV);
            }
        });
    }

    public BlsConfig buildConfig() {
        BlsConfig d = BlsConfig.defaultShortPeriodSearch();
        return new BlsConfig(
                Double.parseDouble(minPField.getText().trim()),
                Double.parseDouble(maxPField.getText().trim()),
                Double.parseDouble(minDurField.getText().trim()),
                Double.parseDouble(maxDurField.getText().trim()),
                d.durationGridSteps(), d.phaseBins(), d.oversamplingFactor(), d.maxTrialPeriods(),
                Integer.parseInt(minTrField.getText().trim()),
                d.minInTransitPoints(), d.topCandidatesCount(), d.workerThreads()
        );
    }

    public void refresh() {
        BlsPeriodogram pgram = state.getPeriodogram();
        PreprocessedLightCurve prep = state.getPreprocessed();
        if (pgram == null || prep == null) {
            pgramChart.getData().clear();
            foldChart.getData().clear();
            candidateTable.getItems().clear();
            transitEventSelector.getItems().clear();
            return;
        }

        double[] periods = pgram.getTrialPeriodsDays();
        double[] sde = pgram.getSdeSpectrum();
        double[][] down = PhaseFolder.downsamplePeakPreserving(periods, sde, 3000);
        XYChart.Series<Number, Number> s = new XYChart.Series<>();
        s.setName("BLS SDE Spectrum");
        for (int i = 0; i < down[0].length; i++) s.getData().add(new XYChart.Data<>(down[0][i], down[1][i]));

        XYChart.Series<Number, Number> peaks = new XYChart.Series<>();
        peaks.setName("Discrete Candidate Peaks");
        for (BlsCandidate c : pgram.getCandidates()) {
            XYChart.Data<Number, Number> d = new XYChart.Data<>(c.periodDays(), c.sde());
            javafx.scene.shape.Circle marker = new javafx.scene.shape.Circle(5.0,
                    c.rank() == 1 ? javafx.scene.paint.Color.web("#F5C76B") : javafx.scene.paint.Color.web("#FB923C"));
            marker.setStroke(javafx.scene.paint.Color.web("#05070D"));
            marker.setStrokeWidth(1.4);
            Tooltip.install(marker, new Tooltip(String.format(Locale.US,
                    "Rank #%d | P=%.5f d | SDE=%.2f | Depth=%.1f ppm | %s",
                    c.rank(), c.periodDays(), c.sde(), c.transitDepthPpm(), c.harmonicRelation())));
            d.setNode(marker);
            peaks.getData().add(d);
        }
        pgramChart.setCreateSymbols(false);
        pgramChart.getData().setAll(s, peaks);
        javafx.application.Platform.runLater(() -> {
            if (peaks.getNode() != null) {
                peaks.getNode().setStyle("-fx-stroke: transparent;");
            }
        });

        updatingSelection = true;
        candidateTable.getItems().setAll(pgram.getCandidates());
        BlsCandidate cand = state.getSelectedCandidate();
        if (cand != null) {
            candidateTable.getSelectionModel().select(cand);
        }
        updatingSelection = false;

        if (cand != null) {
            LightCurve detLc = prep.getDetrendedLightCurve();
            List<PhaseFolder.FoldedPoint> folded = PhaseFolder.foldCentered(detLc, cand.periodDays(), cand.transitEpochBjd());
            double halfDurH = 0.5 * cand.durationHours();
            double maxPh = Math.min(10.0, Math.max(3.5 * cand.durationHours(), 0.5 * cand.periodDays() * 24.0));

            // Scatter series for individual phase-folded observations (NO zigzag connecting lines!)
            XYChart.Series<Number, Number> obsS = new XYChart.Series<>();
            obsS.setName(String.format(Locale.US, "Phase-Folded Observations (P=%.5f d)", cand.periodDays()));
            int step = Math.max(1, folded.size() / 900);
            for (int i = 0; i < folded.size(); i += step) {
                double phH = folded.get(i).phaseDays() * 24.0;
                if (phH >= -maxPh && phH <= maxPh) {
                    XYChart.Data<Number, Number> pt = new XYChart.Data<>(phH, folded.get(i).flux());
                    javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(2.0,
                            javafx.scene.paint.Color.rgb(66, 232, 245, 0.55));
                    pt.setNode(dot);
                    obsS.getData().add(pt);
                }
            }

            // Phase-binned averages (32 bins across [-maxPh, +maxPh])
            int numBins = 32;
            double[] binSum = new double[numBins];
            int[] binCnt = new int[numBins];
            double binW = (2.0 * maxPh) / numBins;
            for (PhaseFolder.FoldedPoint fp : folded) {
                double phH = fp.phaseDays() * 24.0;
                if (phH >= -maxPh && phH < maxPh) {
                    int bi = Math.min(numBins - 1, Math.max(0, (int) ((phH + maxPh) / binW)));
                    binSum[bi] += fp.flux();
                    binCnt[bi]++;
                }
            }
            XYChart.Series<Number, Number> binnedS = new XYChart.Series<>();
            binnedS.setName("Phase-Binned Mean");
            for (int bi = 0; bi < numBins; bi++) {
                if (binCnt[bi] > 0) {
                    double cx = -maxPh + (bi + 0.5) * binW;
                    double cy = binSum[bi] / binCnt[bi];
                    XYChart.Data<Number, Number> bpt = new XYChart.Data<>(cx, cy);
                    javafx.scene.shape.Circle bdot = new javafx.scene.shape.Circle(3.6,
                            javafx.scene.paint.Color.web("#F5F7FA"));
                    bdot.setStroke(javafx.scene.paint.Color.web("#05070D"));
                    bpt.setNode(bdot);
                    binnedS.getData().add(bpt);
                }
            }

            double h = cand.highLevelFlux(), l = cand.lowLevelFlux();
            XYChart.Series<Number, Number> boxS = new XYChart.Series<>();
            boxS.setName("BLS Box Model");
            boxS.getData().addAll(
                    new XYChart.Data<>(-maxPh, h), new XYChart.Data<>(-halfDurH - 0.001, h),
                    new XYChart.Data<>(-halfDurH, l), new XYChart.Data<>(+halfDurH, l),
                    new XYChart.Data<>(+halfDurH + 0.001, h), new XYChart.Data<>(+maxPh, h)
            );
            foldX.setAutoRanging(false);
            foldX.setLowerBound(-maxPh);
            foldX.setUpperBound(+maxPh);
            foldX.setTickUnit(Math.max(0.5, maxPh / 5.0));
            foldChart.setCreateSymbols(false);
            foldChart.getData().setAll(obsS, boxS, binnedS);
            javafx.application.Platform.runLater(() -> {
                if (obsS.getNode() != null) obsS.getNode().setStyle("-fx-stroke: transparent;");
                if (binnedS.getNode() != null) binnedS.getNode().setStyle("-fx-stroke: transparent;");
            });

            List<PhaseFolder.PredictedTransitEvent> events = PhaseFolder.inspectTransitEvents(
                    detLc, cand.periodDays(), cand.transitEpochBjd(), cand.durationHours(), h);
            transitEventSelector.getItems().clear();
            for (PhaseFolder.PredictedTransitEvent ev : events) {
                if (ev.observed()) {
                    transitEventSelector.getItems().add(String.format(Locale.US,
                            "Transit #%d @ BJD %.5f (%d pts, %.0f ppm)",
                            ev.transitIndex(), ev.midTransitBjd(), ev.inTransitPoints(), ev.measuredDepthPpm()));
                }
            }
        }
    }
}
