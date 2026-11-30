package org.astra.desktop.views;

import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.astra.core.bls.BlsResultExporter;
import org.astra.core.characterization.CharacterizationResultExporter;
import org.astra.core.characterization.PlanetaryCharacterizationResult;
import org.astra.core.preprocessing.PreprocessedLightCurveExporter;
import org.astra.desktop.service.ScientificAnalysisService;
import org.astra.desktop.state.AstraState;
import org.astra.desktop.ui.AstraComponents;
import org.astra.validation.vetting.TransitVettingExporter;

import java.io.File;
import java.nio.file.Path;
import java.time.Instant;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Workspace 7: Scientific Results Summary &amp; Provenance-Tagged Export Hub.
 */
public class ResultsExportView extends VBox {

    private final AstraState state;
    private final Label summaryLbl = new Label("Complete an analysis pipeline to enable all scientific exports.");
    private final TextArea exportLogArea = new TextArea("Ready for provenance-tagged CSV/JSON export.\n");

    public ResultsExportView(
            AstraState state,
            ScientificAnalysisService service,
            Supplier<Stage> stageSupplier,
            Consumer<String> statusUpdater
    ) {
        this.state = state;
        setSpacing(14);
        setPadding(new Insets(16));

        summaryLbl.setStyle("-fx-text-fill: #9CAFC5; -fx-font-size: 13px;");
        summaryLbl.setWrapText(true);

        Button expPrepCsv = new Button("Export Preprocessed Light Curve (CSV)");
        expPrepCsv.getStyleClass().add("btn-secondary");
        expPrepCsv.setOnAction(e -> {
            if (state.getPreprocessed() == null) { statusUpdater.accept("Preprocess data first."); return; }
            chooseAndExport(stageSupplier.get(), "astra_preprocessed.csv", path ->
                    service.exportAsync("Exported Preprocessed CSV: " + path.getFileName(),
                            () -> PreprocessedLightCurveExporter.exportFullTableCsv(state.getPreprocessed(), path),
                            this::appendLog, statusUpdater));
        });

        Button expBlsJson = new Button("Export BLS Candidates (JSON)");
        expBlsJson.getStyleClass().add("btn-secondary");
        expBlsJson.setOnAction(e -> {
            if (state.getPeriodogram() == null) { statusUpdater.accept("Run BLS search first."); return; }
            chooseAndExport(stageSupplier.get(), "astra_bls_candidates.json", path ->
                    service.exportAsync("Exported BLS Candidates JSON: " + path.getFileName(),
                            () -> BlsResultExporter.exportCandidatesJson(state.getPeriodogram(), path),
                            this::appendLog, statusUpdater));
        });

        Button expBlsCsv = new Button("Export BLS Periodogram (CSV)");
        expBlsCsv.getStyleClass().add("btn-secondary");
        expBlsCsv.setOnAction(e -> {
            if (state.getPeriodogram() == null) { statusUpdater.accept("Run BLS search first."); return; }
            chooseAndExport(stageSupplier.get(), "astra_bls_periodogram.csv", path ->
                    service.exportAsync("Exported BLS Periodogram CSV: " + path.getFileName(),
                            () -> BlsResultExporter.exportPeriodogramCsv(state.getPeriodogram(), path),
                            this::appendLog, statusUpdater));
        });

        Button expCharJson = new Button("Export Planetary Characterization (JSON)");
        expCharJson.getStyleClass().add("btn-primary");
        expCharJson.setOnAction(e -> {
            PlanetaryCharacterizationResult ch = state.getPhysicalCharacterization() != null
                    ? state.getPhysicalCharacterization() : state.getBoxCharacterization();
            if (ch == null) { statusUpdater.accept("Run characterization first."); return; }
            chooseAndExport(stageSupplier.get(), "astra_planetary_characterization.json", path ->
                    service.exportAsync("Exported Characterization JSON: " + path.getFileName(),
                            () -> CharacterizationResultExporter.exportJson(ch, path),
                            this::appendLog, statusUpdater));
        });

        Button expCharCsv = new Button("Export Planetary Characterization (CSV)");
        expCharCsv.getStyleClass().add("btn-secondary");
        expCharCsv.setOnAction(e -> {
            PlanetaryCharacterizationResult ch = state.getPhysicalCharacterization() != null
                    ? state.getPhysicalCharacterization() : state.getBoxCharacterization();
            if (ch == null) { statusUpdater.accept("Run characterization first."); return; }
            chooseAndExport(stageSupplier.get(), "astra_planetary_characterization.csv", path ->
                    service.exportAsync("Exported Characterization CSV: " + path.getFileName(),
                            () -> CharacterizationResultExporter.exportCsv(ch, path),
                            this::appendLog, statusUpdater));
        });

        Button expVetJson = new Button("Export Phase 4B Modeling & Vetting (JSON)");
        expVetJson.getStyleClass().add("btn-accent-violet");
        expVetJson.setOnAction(e -> {
            if (state.getPhysicalFit() == null || state.getVettingReport() == null) {
                statusUpdater.accept("Run Physical Fit & Vetting first."); return;
            }
            chooseAndExport(stageSupplier.get(), "astra_phase4b_vetting.json", path ->
                    service.exportAsync("Exported Phase 4B Vetting JSON: " + path.getFileName(),
                            () -> TransitVettingExporter.exportJson(
                                    state.getPhysicalFit(), state.getBoxCharacterization(),
                                    state.getPhysicalCharacterization(), state.getVettingReport(), path),
                            this::appendLog, statusUpdater));
        });

        Button expResCsv = new Button("Export Phase-Window Residuals (CSV)");
        expResCsv.getStyleClass().add("btn-secondary");
        expResCsv.setOnAction(e -> {
            if (state.getPhysicalFit() == null) { statusUpdater.accept("Run Physical Fit first."); return; }
            chooseAndExport(stageSupplier.get(), "astra_phase4b_residuals.csv", path ->
                    service.exportAsync("Exported Phase-Window Residuals CSV: " + path.getFileName(),
                            () -> TransitVettingExporter.exportPhaseWindowCsv(state.getPhysicalFit(), path),
                            this::appendLog, statusUpdater));
        });

        Button expPdf = new Button("Export Scientific PDF Report");
        expPdf.getStyleClass().add("btn-primary");
        expPdf.setOnAction(e -> {
            if (state.getDataset() == null) { statusUpdater.accept("Load an observation first."); return; }
            chooseAndExport(stageSupplier.get(), "astra_scientific_report.pdf", path ->
                    service.exportAsync("Exported Scientific PDF Report: " + path.getFileName(),
                            () -> org.astra.desktop.export.AstraPdfReportGenerator.exportIndividualAnalysisPdf(state, path),
                            this::appendLog, statusUpdater));
        });

        FlowPane btnFlow = new FlowPane(10, 10,
                expPdf, expPrepCsv, expBlsJson, expBlsCsv, expCharJson, expCharCsv, expVetJson, expResCsv);

        VBox summaryCard = AstraComponents.featuredCard("Scientific Analysis Summary & Provenance", summaryLbl);
        VBox exportCard = AstraComponents.sectionCard("Export Formats (CSV, JSON & Branded Scientific PDF)", btnFlow);

        exportLogArea.setEditable(false);
        exportLogArea.setPrefRowCount(6);
        TitledPane logPane = new TitledPane("Export Audit Log (Click to Expand)", exportLogArea);
        logPane.setExpanded(false);

        getChildren().addAll(summaryCard, exportCard, logPane);
        state.addListener(this::refresh);
    }

    private void chooseAndExport(Stage stage, String defaultName, Consumer<Path> onSelected) {
        FileChooser fc = new FileChooser();
        fc.setInitialFileName(defaultName);
        File f = fc.showSaveDialog(stage);
        if (f != null) onSelected.accept(f.toPath());
    }

    private void appendLog(String msg) {
        exportLogArea.appendText("[" + Instant.now() + "] " + msg + "\n");
    }

    public void refresh() {
        if (state.getDataset() == null) {
            summaryLbl.setText("No dataset loaded yet.");
            return;
        }
        StringBuilder sb = new StringBuilder("Target: " + state.getDataset().getMetadata().targetId());
        if (state.getSelectedCandidate() != null) {
            sb.append(" | BLS Period: ").append(String.format("%.6f d", state.getSelectedCandidate().periodDays()));
        }
        if (state.getVettingReport() != null) {
            sb.append(" | Assessment: ").append(state.getVettingReport().assessmentCategory().getDisplayName());
        }
        summaryLbl.setText(sb.toString());
    }
}
