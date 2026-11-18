package org.astra.desktop.views;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.PhaseFolder;
import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.astra.core.transit.LimbDarkenedTransitModel;
import org.astra.core.transit.TransitFitConfig;
import org.astra.core.transit.TransitFitResult;
import org.astra.desktop.state.AstraState;
import org.astra.desktop.ui.AstraComponents;
import org.astra.validation.vetting.TransitVettingReport;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Workspace 6: Physical Transit Modeling &amp; False-Positive Vetting.
 * Displays phase-folded physical model overlay, residuals, fitting controls,
 * odd-even consistency, secondary eclipse diagnostics, and evidence-based assessment.
 */
public class TransitModelingVettingView extends VBox {

    private final AstraState state;

    private final TextField u1Field = new TextField("0.40");
    private final TextField u2Field = new TextField("0.26");
    private final TextField supersampleField = new TextField("11");
    private final ComboBox<String> ldModeBox = new ComboBox<>();
    private final ProgressBar fitProgress = new ProgressBar(0.0);

    private final NumberAxis phaseX = new NumberAxis(), phaseY = new NumberAxis();
    private final LineChart<Number, Number> phaseChart;
    private final NumberAxis resX = new NumberAxis(), resY = new NumberAxis();
    private final LineChart<Number, Number> residualChart;

    private final Label assessmentBadge = AstraComponents.badge("Awaiting Fit & Vetting", "badge-neutral");
    private final Label rpRsVal = new Label("—");
    private final Label impactBVal = new Label("—");
    private final Label incVal = new Label("—");
    private final Label bicVal = new Label("—");
    private final Label oddEvenVal = new Label("—");
    private final Label secEclipseVal = new Label("—");
    private final Label morphologyVal = new Label("—");
    private final Label centroidVal = new Label("—");
    private final TextArea evidenceArea = new TextArea();

    public TransitModelingVettingView(
            AstraState state,
            Runnable onRunFitAndVet,
            Runnable onNavigateToExport
    ) {
        this.state = state;
        setSpacing(12);
        setPadding(new Insets(16));

        u1Field.setPrefWidth(65);
        u2Field.setPrefWidth(65);
        supersampleField.setPrefWidth(55);
        ldModeBox.getItems().addAll(
                "Constrained Gaussian Prior (sigma=0.08)",
                "Fixed Stellar Prior (u1, u2)",
                "Free Kipping-Bounded Fit"
        );
        ldModeBox.getSelectionModel().select(0);
        fitProgress.setPrefWidth(140);

        // Top Fitting Controls Bar
        FlowPane controlsBar = new FlowPane(10, 8);
        controlsBar.getStyleClass().add("card-subtle");
        controlsBar.setAlignment(Pos.CENTER_LEFT);

        Label u1Label = new Label("u1:");
        u1Label.setMinWidth(Region.USE_PREF_SIZE);
        Label u2Label = new Label("u2:");
        u2Label.setMinWidth(Region.USE_PREF_SIZE);
        Label nodesLabel = new Label("Nodes:");
        nodesLabel.setMinWidth(Region.USE_PREF_SIZE);

        Button runBtn = new Button("Fit Physical Model & Vet");
        runBtn.getStyleClass().add("btn-primary");
        runBtn.setMinWidth(Region.USE_PREF_SIZE);
        runBtn.setOnAction(e -> onRunFitAndVet.run());

        Button cancelBtn = new Button("Cancel");
        cancelBtn.getStyleClass().add("btn-danger");
        cancelBtn.setMinWidth(Region.USE_PREF_SIZE);
        cancelBtn.setOnAction(e -> state.fitCancelFlag.set(true));

        Button exportBtn = new Button("Results & Export →");
        exportBtn.getStyleClass().add("btn-accent-violet");
        exportBtn.setMinWidth(Region.USE_PREF_SIZE);
        exportBtn.setOnAction(e -> onNavigateToExport.run());

        controlsBar.getChildren().addAll(
                u1Label, u1Field,
                u2Label, u2Field,
                nodesLabel, supersampleField,
                ldModeBox, runBtn, cancelBtn, fitProgress, exportBtn
        );

        // Left Column: Phase-Folded Overlay + Residuals
        phaseChart = AstraComponents.createScientificChart(
                "Phase-Folded Transit: BLS Box vs. Limb-Darkened Physical Model",
                "Phase Time from T0 (hours)", "Relative Flux", phaseX, phaseY, null);
        residualChart = AstraComponents.createScientificChart(
                "Physical Model Residuals (Observed - Model, ppm)",
                "Phase Time from T0 (hours)", "Residual (ppm)", resX, resY, null);
        VBox.setVgrow(phaseChart, Priority.ALWAYS);
        VBox.setVgrow(residualChart, Priority.ALWAYS);
        VBox chartsCol = new VBox(10, phaseChart, residualChart);
        HBox.setHgrow(chartsCol, Priority.ALWAYS);

        // Right Column: Fit Parameters & Vetting Diagnostics
        HBox badgeRow = new HBox(8, new Label("Candidate Assessment:"), assessmentBadge);
        badgeRow.setAlignment(Pos.CENTER_LEFT);

        VBox fitCard = AstraComponents.sectionCard(
                "Fitted Geometry [FORMAL / NOT CALIBRATED]",
                AstraComponents.keyValueRow("Radius Ratio Rp/R*", rpRsVal),
                AstraComponents.keyValueRow("Impact Parameter b", impactBVal),
                AstraComponents.keyValueRow("Orbital Inclination i", incVal),
                AstraComponents.keyValueRow("Fit Quality (chi2 / dBIC)", bicVal)
        );

        VBox vetCard = AstraComponents.sectionCard(
                "False-Positive Vetting Diagnostics",
                badgeRow,
                AstraComponents.keyValueRow("Odd-Even Consistency", oddEvenVal),
                AstraComponents.keyValueRow("Secondary Eclipse (0.50)", secEclipseVal),
                AstraComponents.keyValueRow("Transit Morphology", morphologyVal),
                AstraComponents.keyValueRow("Pixel Centroid Check", centroidVal)
        );

        evidenceArea.setEditable(false);
        evidenceArea.setWrapText(true);
        VBox evCard = AstraComponents.sectionCard("Underlying Evidence, Warnings & Calibration Notice", evidenceArea);
        VBox.setVgrow(evCard, Priority.ALWAYS);

        VBox rightCol = new VBox(10, fitCard, vetCard, evCard);
        rightCol.setMinWidth(420);
        rightCol.setPrefWidth(470);
        rightCol.setMaxWidth(540);

        HBox body = new HBox(12, chartsCol, rightCol);
        VBox.setVgrow(body, Priority.ALWAYS);

        getChildren().addAll(controlsBar, body);
        state.addListener(this::refresh);
    }

    public double getU1Prior() { return Double.parseDouble(u1Field.getText().trim()); }
    public double getU2Prior() { return Double.parseDouble(u2Field.getText().trim()); }
    public int getSupersampleNodes() { return Integer.parseInt(supersampleField.getText().trim()); }
    public ProgressBar getFitProgressBar() { return fitProgress; }

    public TransitFitConfig.LimbDarkeningFitMode getLimbDarkeningMode() {
        int idx = ldModeBox.getSelectionModel().getSelectedIndex();
        return (idx == 1) ? TransitFitConfig.LimbDarkeningFitMode.FIXED_STELLAR_PRIOR
                : (idx == 2) ? TransitFitConfig.LimbDarkeningFitMode.FREE_KIPPING_BOUNDED
                : TransitFitConfig.LimbDarkeningFitMode.CONSTRAINED_GAUSSIAN_PRIOR;
    }

    public void refresh() {
        PreprocessedLightCurve prep = state.getPreprocessed();
        BlsCandidate cand = state.getSelectedCandidate();
        TransitFitResult fit = state.getPhysicalFit();
        TransitVettingReport vet = state.getVettingReport();

        if (prep == null || cand == null || fit == null || vet == null) {
            phaseChart.getData().clear();
            residualChart.getData().clear();
            assessmentBadge.setText("Awaiting Fit & Vetting");
            assessmentBadge.getStyleClass().setAll("badge-neutral");
            evidenceArea.setText("Select a BLS candidate and click 'Fit Physical Model & Vet' to evaluate limb-darkened geometry, finite-exposure integration, and false-positive diagnostics.");
            return;
        }

        // Update Phase-Folded Chart (Observed + BLS Box + Physical Model)
        LightCurve detLc = prep.getDetrendedLightCurve();
        List<PhaseFolder.FoldedPoint> folded = PhaseFolder.foldCentered(detLc, cand.periodDays(), cand.transitEpochBjd());
        double[] ph = new double[folded.size()];
        double[] fl = new double[folded.size()];
        for (int i = 0; i < folded.size(); i++) {
            ph[i] = folded.get(i).phaseDays() * 24.0;
            fl[i] = folded.get(i).flux();
        }
        double[][] downFold = PhaseFolder.downsamplePeakPreserving(ph, fl, 2000);
        XYChart.Series<Number, Number> obsS = new XYChart.Series<>();
        obsS.setName("Observed Flux");
        for (int i = 0; i < downFold[0].length; i++) obsS.getData().add(new XYChart.Data<>(downFold[0][i], downFold[1][i]));

        double maxPh = Math.min(10.0, Math.max(3.5 * cand.durationHours(), 0.5 * cand.periodDays() * 24.0));
        double halfDurH = 0.5 * cand.durationHours();
        double h = cand.highLevelFlux(), l = cand.lowLevelFlux();
        XYChart.Series<Number, Number> boxS = new XYChart.Series<>();
        boxS.setName("BLS Box Model");
        boxS.getData().addAll(
                new XYChart.Data<>(-maxPh, h), new XYChart.Data<>(-halfDurH - 0.001, h),
                new XYChart.Data<>(-halfDurH, l), new XYChart.Data<>(+halfDurH, l),
                new XYChart.Data<>(+halfDurH + 0.001, h), new XYChart.Data<>(+maxPh, h)
        );

        XYChart.Series<Number, Number> physS = new XYChart.Series<>();
        physS.setName(String.format(Locale.US, "Physical LD Model (b=%.2f)", fit.bestFitParameters().impactParameter()));
        double t0 = fit.bestFitParameters().transitEpochBjd();
        for (int i = 0; i <= 200; i++) {
            double pHours = -maxPh + (2.0 * maxPh * i) / 200.0;
            double fEval = LimbDarkenedTransitModel.evaluateAtTime(t0 + pHours / 24.0, fit.bestFitParameters(), fit.exposureConfig());
            physS.getData().add(new XYChart.Data<>(pHours, fEval));
        }

        phaseX.setAutoRanging(false);
        phaseX.setLowerBound(-maxPh);
        phaseX.setUpperBound(+maxPh);
        phaseX.setTickUnit(Math.max(0.5, maxPh / 5.0));
        phaseChart.setCreateSymbols(state.isShowChartSymbols());
        phaseChart.getData().setAll(obsS, boxS, physS);

        // Residual Chart
        double[] winPh = fit.windowPhaseHours();
        double[] winRes = fit.windowResidualsPpm();
        Integer[] order = new Integer[winPh.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        Arrays.sort(order, Comparator.comparingDouble(i -> winPh[i]));
        double[] sPh = new double[winPh.length];
        double[] sRes = new double[winRes.length];
        for (int i = 0; i < order.length; i++) {
            sPh[i] = winPh[order[i]];
            sRes[i] = winRes[order[i]];
        }
        double[][] downRes = PhaseFolder.downsamplePeakPreserving(sPh, sRes, 1800);
        XYChart.Series<Number, Number> resS = new XYChart.Series<>();
        resS.setName(String.format(Locale.US, "Residuals (RMS=%.1f ppm)", fit.residualRmsPpm()));
        for (int i = 0; i < downRes[0].length; i++) resS.getData().add(new XYChart.Data<>(downRes[0][i], downRes[1][i]));

        XYChart.Series<Number, Number> zeroS = new XYChart.Series<>();
        zeroS.setName("Zero Baseline");
        zeroS.getData().addAll(new XYChart.Data<>(-maxPh, 0.0), new XYChart.Data<>(+maxPh, 0.0));

        resX.setAutoRanging(false);
        resX.setLowerBound(-maxPh);
        resX.setUpperBound(+maxPh);
        resX.setTickUnit(Math.max(0.5, maxPh / 5.0));
        residualChart.setCreateSymbols(state.isShowChartSymbols());
        residualChart.getData().setAll(resS, zeroS);

        // Populate Metrics & Badges
        rpRsVal.setText(fit.fittedRadiusRatioRpOverRs().formatWithUncertainty("%.5f"));
        impactBVal.setText(fit.fittedImpactParameterB().formatWithUncertainty("%.3f")
                + String.format(Locale.US, " (corr=%+.2f)", fit.correlationRpRsWithImpactB()));
        incVal.setText(fit.derivedOrbitalInclinationDeg().formatWithUncertainty("%.2f"));
        bicVal.setText(String.format(Locale.US, "chi2=%.2f | dBIC_box=%+.1f",
                fit.reducedChiSquaredPhysicalModel(), fit.deltaBicVsBlsBox()));

        assessmentBadge.setText(vet.assessmentCategory().getDisplayName());
        String badgeCls = switch (vet.assessmentCategory()) {
            case PLANETARY_INTERPRETATION_PLAUSIBLE -> "badge-success";
            case ADDITIONAL_VERIFICATION_REQUIRED -> "badge-warning";
            case SIGNIFICANT_FALSE_POSITIVE_WARNING -> "badge-error";
            default -> "badge-info";
        };
        assessmentBadge.getStyleClass().setAll(badgeCls);

        oddEvenVal.setText(String.format(Locale.US, "%.2f sigma (%s)",
                vet.oddEvenSignificanceSigma(), vet.oddEvenConsistent() ? "PASS" : "MISMATCH"));
        secEclipseVal.setText(String.format(Locale.US, "%s (SNR=%.2f)",
                vet.phase05SecondaryDepthPpm().formatWithUncertainty("%.1f"), vet.phase05SecondarySnr()));
        morphologyVal.setText(String.format(Locale.US, "T23/T14=%.2f (%s)",
                vet.durationRatioT23OverT14(), vet.GrazingMorphology() ? "Grazing V" : "Flat U"));
        centroidVal.setText("NOT_PERFORMED (1D light curve)");

        StringBuilder ev = new StringBuilder();
        ev.append("Summary: ").append(vet.assessmentSummary()).append("\n\n");
        for (String line : vet.supportingEvidence()) ev.append("• ").append(line).append("\n");
        ev.append("\nExternal Catalog: ").append(vet.externalCatalogStatus()).append("\n");
        ev.append("Warnings: ").append(vet.warningFlags()).append("\n");
        for (String note : fit.scientificNotes()) ev.append("• ").append(note).append("\n");
        evidenceArea.setText(ev.toString());
    }
}
