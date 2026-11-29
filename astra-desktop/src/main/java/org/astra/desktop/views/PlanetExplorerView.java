package org.astra.desktop.views;

import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.astra.astronomy.mast.MastObservationFinder;
import org.astra.astronomy.skyvision.SkyVisionCatalogClient;
import org.astra.core.skyvision.CatalogExoplanet;
import org.astra.core.skyvision.SkyCoordinate;
import org.astra.desktop.ui.AstraComponents;
import org.astra.validation.pipeline.AutomatedSystemAnalysisEngine;
import org.astra.validation.pipeline.BatchAnalysisRunner;

import java.io.File;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * ASTRA NEXUS Planet Explorer &amp; Automated Intelligence Workspace (Phase 5A).
 *
 * <p>Provides searchable/filterable access to the complete cached/live NASA Exoplanet Archive
 * catalog, dynamic NASA MAST observation discovery, 12-stage automated blind system analysis
 * with iterative multi-planet BLS detection, and a bounded Batch Analysis dashboard.
 */
public class PlanetExplorerView extends BorderPane {

    private final SkyVisionCatalogClient catalogClient = new SkyVisionCatalogClient();
    private final MastObservationFinder mastFinder = new MastObservationFinder();
    private final AutomatedSystemAnalysisEngine analysisEngine = new AutomatedSystemAnalysisEngine();
    private final BatchAnalysisRunner batchRunner = new BatchAnalysisRunner(analysisEngine);

    private final Supplier<Stage> stageSupplier;
    private final Consumer<String> statusConsumer;
    private final Consumer<Path> openLightCurveConsumer;

    private List<SkyVisionCatalogClient.CatalogPlanetRecord> allRecords = List.of();
    private SkyVisionCatalogClient.CatalogPlanetRecord selectedRecord;

    // Filter controls
    private final Label catalogStatsBadge = AstraComponents.badge("Loading catalog...", "badge-info");
    private final Label matchCountLabel = new Label("0 matching planets");
    private final TextField searchField = new TextField();
    private final ComboBox<String> methodBox = new ComboBox<>();
    private final TextField minRadiusField = new TextField();
    private final TextField maxRadiusField = new TextField();
    private final TextField minMassField = new TextField();
    private final TextField maxMassField = new TextField();
    private final TextField minPeriodField = new TextField();
    private final TextField maxPeriodField = new TextField();
    private final TextField minYearField = new TextField();
    private final TextField maxYearField = new TextField();
    private final TextField minTeqField = new TextField();
    private final TextField maxTeqField = new TextField();

    // Center tabs
    private final TabPane centerTabs = new TabPane();
    private final TableView<SkyVisionCatalogClient.CatalogPlanetRecord> catalogTable = new TableView<>();

    // Automated Analysis tab
    private final ProgressBar pipelineProgress = new ProgressBar(0.0);
    private final Label pipelineStageLabel = new Label("Select a system and click 'Analyze System' to run the 12-stage blind pipeline.");
    private final Button cancelAnalysisBtn = new Button("Cancel");
    private final AtomicBoolean analysisCancelFlag = new AtomicBoolean(false);
    private final TextArea analysisSummaryArea = new TextArea();
    private final TableView<AutomatedSystemAnalysisEngine.AnalyzedCandidateReport> candidatesTable = new TableView<>();

    // Batch tab
    private final ObservableList<BatchAnalysisRunner.BatchTargetRequest> batchQueue = FXCollections.observableArrayList();
    private final ObservableList<BatchAnalysisRunner.BatchTargetOutcome> batchOutcomes = FXCollections.observableArrayList();
    private final TableView<BatchAnalysisRunner.BatchTargetOutcome> batchTable = new TableView<>(batchOutcomes);
    private final ComboBox<Integer> concurrencyBox = new ComboBox<>();
    private final Label batchStatusLabel = new Label("Queue 1–15 stellar systems from the catalog.");
    private final AtomicBoolean batchCancelFlag = new AtomicBoolean(false);
    private final Button runBatchBtn = new Button("Run Batch Analysis");
    private final Button cancelBatchBtn = new Button("Cancel Batch");

    // Right inspector
    private final VBox selectedCardHost = new VBox(8);
    private final Label hostInfoLabel = new Label("—");
    private final Label siblingsLabel = new Label("—");
    private final Button discoverMastBtn = new Button("Discover MAST Observations");
    private final ComboBox<MastObservationFinder.MastTimeSeriesObservation> mastObsBox = new ComboBox<>();
    private final Button downloadOpenBtn = new Button("Open Selected in Explorer →");
    private final Button analyzeSystemBtn = new Button("Analyze System (12-Stage Blind)");
    private final Button exploreOrbitalBtn = new Button("Explore in ASTRA ORBITAL →");
    private final Button queueBatchBtn = new Button("+ Queue Host for Batch");
    private final Label mastDiscoveryLabel = new Label("");
    private Consumer<org.astra.desktop.orbital.OrbitalPlanetModel> onExploreOrbital;

    public PlanetExplorerView(
            Supplier<Stage> stageSupplier,
            Consumer<String> statusConsumer,
            Consumer<Path> openLightCurveConsumer
    ) {
        this.stageSupplier = stageSupplier;
        this.statusConsumer = statusConsumer;
        this.openLightCurveConsumer = openLightCurveConsumer;

        setPadding(new Insets(12));
        setTop(buildTopFilterBar());
        setCenter(buildCenterTabs());
        setRight(buildRightInspector());

        loadCatalogAsync(false);
    }

    private VBox buildTopFilterBar() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(0, 0, 10, 0));

        Button syncBtn = new Button("Sync NASA Catalog");
        syncBtn.getStyleClass().add("btn-secondary");
        syncBtn.setMinWidth(Region.USE_PREF_SIZE);
        syncBtn.setOnAction(e -> loadCatalogAsync(true));

        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);

        HBox topRow = new HBox(10, catalogStatsBadge, matchCountLabel, sp, syncBtn);
        topRow.setAlignment(Pos.CENTER_LEFT);

        searchField.setPromptText("Search planet, host, TIC, Gaia, method...");
        searchField.setPrefWidth(250);
        searchField.textProperty().addListener((o, ov, nv) -> applyFilters());

        methodBox.getItems().setAll("All Methods", "Transit", "Radial Velocity", "Imaging",
                "Microlensing", "Transit Timing Variations", "Eclipse Timing Variations");
        methodBox.setValue("All Methods");
        methodBox.setOnAction(e -> applyFilters());

        configureNumField(minRadiusField, "Min R\u2295", 72);
        configureNumField(maxRadiusField, "Max R\u2295", 72);
        configureNumField(minMassField, "Min M\u2295", 72);
        configureNumField(maxMassField, "Max M\u2295", 72);
        configureNumField(minPeriodField, "Min P(d)", 76);
        configureNumField(maxPeriodField, "Max P(d)", 76);
        configureNumField(minYearField, "Min Yr", 68);
        configureNumField(maxYearField, "Max Yr", 68);
        configureNumField(minTeqField, "Min K", 68);
        configureNumField(maxTeqField, "Max K", 68);

        Button applyBtn = new Button("Apply Filters");
        applyBtn.getStyleClass().add("btn-primary");
        applyBtn.setMinWidth(Region.USE_PREF_SIZE);
        applyBtn.setOnAction(e -> applyFilters());

        Button clearBtn = new Button("Reset");
        clearBtn.getStyleClass().add("btn-secondary");
        clearBtn.setMinWidth(Region.USE_PREF_SIZE);
        clearBtn.setOnAction(e -> resetFilters());

        FlowPane filterFlow = new FlowPane(8, 8,
                searchField, methodBox,
                minRadiusField, maxRadiusField,
                minMassField, maxMassField,
                minPeriodField, maxPeriodField,
                minYearField, maxYearField,
                minTeqField, maxTeqField,
                applyBtn, clearBtn
        );
        filterFlow.getStyleClass().add("card-subtle");
        filterFlow.setAlignment(Pos.CENTER_LEFT);

        box.getChildren().addAll(topRow, filterFlow);
        return box;
    }

    private TabPane buildCenterTabs() {
        // Tab 1: Catalog Table
        buildCatalogTable();
        Tab catalogTab = new Tab("NASA Exoplanet Catalog", catalogTable);
        catalogTab.setClosable(false);

        // Tab 2: Automated System Analysis
        VBox analysisBox = buildAutomatedAnalysisPane();
        Tab analysisTab = new Tab("Automated System Analysis", analysisBox);
        analysisTab.setClosable(false);

        // Tab 3: Batch Analysis
        VBox batchBox = buildBatchPane();
        Tab batchTab = new Tab("Batch Analysis (1–15 Targets)", batchBox);
        batchTab.setClosable(false);

        centerTabs.getTabs().addAll(catalogTab, analysisTab, batchTab);
        BorderPane.setMargin(centerTabs, new Insets(0, 12, 0, 0));
        return centerTabs;
    }

    @SuppressWarnings("unchecked")
    private void buildCatalogTable() {
        catalogTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        TableColumn<SkyVisionCatalogClient.CatalogPlanetRecord, String> colPlanet = new TableColumn<>("Planet");
        colPlanet.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().planet().planetName()));

        TableColumn<SkyVisionCatalogClient.CatalogPlanetRecord, String> colHost = new TableColumn<>("Host Star");
        colHost.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().planet().hostName()));

        TableColumn<SkyVisionCatalogClient.CatalogPlanetRecord, String> colPer = new TableColumn<>("Period (d)");
        colPer.setCellValueFactory(c -> new SimpleStringProperty(fmtNum(c.getValue().planet().orbitalPeriodDays(), "%.4f")));

        TableColumn<SkyVisionCatalogClient.CatalogPlanetRecord, String> colRad = new TableColumn<>("Radius (R\u2295)");
        colRad.setCellValueFactory(c -> new SimpleStringProperty(fmtNum(c.getValue().planet().planetRadiusEarth(), "%.2f")));

        TableColumn<SkyVisionCatalogClient.CatalogPlanetRecord, String> colMass = new TableColumn<>("Mass (M\u2295)");
        colMass.setCellValueFactory(c -> new SimpleStringProperty(fmtNum(c.getValue().planet().planetMassEarth(), "%.2f")));

        TableColumn<SkyVisionCatalogClient.CatalogPlanetRecord, String> colTeq = new TableColumn<>("Teq (K)");
        colTeq.setCellValueFactory(c -> new SimpleStringProperty(fmtNum(c.getValue().planet().equilibriumTempK(), "%.0f")));

        TableColumn<SkyVisionCatalogClient.CatalogPlanetRecord, String> colMethod = new TableColumn<>("Method");
        colMethod.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().planet().discoveryMethod() != null ? c.getValue().planet().discoveryMethod() : "—"));

        TableColumn<SkyVisionCatalogClient.CatalogPlanetRecord, String> colYear = new TableColumn<>("Year");
        colYear.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().planet().discoveryYear() != null ? c.getValue().planet().discoveryYear().toString() : "—"));

        TableColumn<SkyVisionCatalogClient.CatalogPlanetRecord, String> colIds = new TableColumn<>("TIC / Gaia");
        colIds.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().ticId() != null ? c.getValue().ticId()
                        : (c.getValue().gaiaId() != null ? c.getValue().gaiaId() : "—")));

        catalogTable.getColumns().addAll(colPlanet, colHost, colPer, colRad, colMass, colTeq, colMethod, colYear, colIds);
        catalogTable.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
            if (newV != null) {
                selectCatalogRecord(newV);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private VBox buildAutomatedAnalysisPane() {
        VBox box = new VBox(10);
        box.setPadding(new Insets(10, 0, 0, 0));

        pipelineProgress.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(pipelineProgress, Priority.ALWAYS);
        cancelAnalysisBtn.getStyleClass().add("btn-danger");
        cancelAnalysisBtn.setDisable(true);
        cancelAnalysisBtn.setOnAction(e -> analysisCancelFlag.set(true));

        HBox progRow = new HBox(10, pipelineProgress, cancelAnalysisBtn);
        progRow.setAlignment(Pos.CENTER_LEFT);
        pipelineStageLabel.setWrapText(true);

        VBox progCard = AstraComponents.featuredCard("12-Stage Automated Blind Pipeline", progRow, pipelineStageLabel);

        TableColumn<AutomatedSystemAnalysisEngine.AnalyzedCandidateReport, String> cIdx = new TableColumn<>("#");
        cIdx.setCellValueFactory(c -> new SimpleStringProperty(String.valueOf(c.getValue().candidateIndex())));
        cIdx.setPrefWidth(36);

        TableColumn<AutomatedSystemAnalysisEngine.AnalyzedCandidateReport, String> cPer = new TableColumn<>("Detected Period (d)");
        cPer.setCellValueFactory(c -> new SimpleStringProperty(String.format(Locale.US, "%.6f", c.getValue().blsCandidate().periodDays())));

        TableColumn<AutomatedSystemAnalysisEngine.AnalyzedCandidateReport, String> cSde = new TableColumn<>("BLS SDE");
        cSde.setCellValueFactory(c -> new SimpleStringProperty(String.format(Locale.US, "%.2f", c.getValue().blsCandidate().sde())));

        TableColumn<AutomatedSystemAnalysisEngine.AnalyzedCandidateReport, String> cDepth = new TableColumn<>("Depth (ppm)");
        cDepth.setCellValueFactory(c -> new SimpleStringProperty(String.format(Locale.US, "%.1f", c.getValue().blsCandidate().transitDepthPpm())));

        TableColumn<AutomatedSystemAnalysisEngine.AnalyzedCandidateReport, String> cRp = new TableColumn<>("Rp/R*");
        cRp.setCellValueFactory(c -> new SimpleStringProperty(String.format(Locale.US, "%.4f", c.getValue().physicalFit().fittedRadiusRatioRpOverRs().value())));

        TableColumn<AutomatedSystemAnalysisEngine.AnalyzedCandidateReport, String> cVet = new TableColumn<>("Vetting");
        cVet.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().vettingReport().assessmentCategory().name()));

        TableColumn<AutomatedSystemAnalysisEngine.AnalyzedCandidateReport, String> cComp = new TableColumn<>("Post-Hoc Catalog Comparison");
        cComp.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().catalogComparisonNote()));

        candidatesTable.getColumns().addAll(cIdx, cPer, cSde, cDepth, cRp, cVet, cComp);
        candidatesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        candidatesTable.setPrefHeight(200);

        analysisSummaryArea.setEditable(false);
        analysisSummaryArea.setWrapText(true);
        analysisSummaryArea.setPrefHeight(160);
        VBox.setVgrow(analysisSummaryArea, Priority.ALWAYS);

        box.getChildren().addAll(progCard, candidatesTable, analysisSummaryArea);
        return box;
    }

    @SuppressWarnings("unchecked")
    private VBox buildBatchPane() {
        VBox box = new VBox(10);
        box.setPadding(new Insets(10, 0, 0, 0));

        concurrencyBox.getItems().setAll(1, 2, 3);
        concurrencyBox.setValue(2);

        runBatchBtn.getStyleClass().add("btn-primary");
        runBatchBtn.setOnAction(e -> runBatchAnalysis());

        cancelBatchBtn.getStyleClass().add("btn-danger");
        cancelBatchBtn.setDisable(true);
        cancelBatchBtn.setOnAction(e -> batchCancelFlag.set(true));

        Button clearBtn = new Button("Clear Queue");
        clearBtn.getStyleClass().add("btn-secondary");
        clearBtn.setOnAction(e -> {
            batchQueue.clear();
            batchOutcomes.clear();
            batchStatusLabel.setText("Batch queue cleared.");
        });

        Button exportCsvBtn = new Button("Export Batch CSV");
        exportCsvBtn.getStyleClass().add("btn-accent-violet");
        exportCsvBtn.setOnAction(e -> exportBatchCsv());

        FlowPane controls = new FlowPane(8, 8,
                new Label("Concurrency:"), concurrencyBox,
                runBatchBtn, cancelBatchBtn, clearBtn, exportCsvBtn
        );
        controls.getStyleClass().add("card-subtle");
        controls.setAlignment(Pos.CENTER_LEFT);

        TableColumn<BatchAnalysisRunner.BatchTargetOutcome, String> bHost = new TableColumn<>("Host Star");
        bHost.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().hostName()));

        TableColumn<BatchAnalysisRunner.BatchTargetOutcome, String> bStatus = new TableColumn<>("Status");
        bStatus.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status().name()));

        TableColumn<BatchAnalysisRunner.BatchTargetOutcome, String> bObs = new TableColumn<>("Obs");
        bObs.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().result() != null ? String.valueOf(c.getValue().result().observationsAnalyzed()) : "0"));

        TableColumn<BatchAnalysisRunner.BatchTargetOutcome, String> bCands = new TableColumn<>("Candidates");
        bCands.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().result() != null ? String.valueOf(c.getValue().result().candidateReports().size()) : "0"));

        TableColumn<BatchAnalysisRunner.BatchTargetOutcome, String> bTopP = new TableColumn<>("Top P (d)");
        bTopP.setCellValueFactory(c -> new SimpleStringProperty(
                (c.getValue().result() != null && !c.getValue().result().candidateReports().isEmpty())
                        ? String.format(Locale.US, "%.6f", c.getValue().result().candidateReports().get(0).blsCandidate().periodDays())
                        : "—"));

        TableColumn<BatchAnalysisRunner.BatchTargetOutcome, String> bNotes = new TableColumn<>("Summary / Error");
        bNotes.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().errorMessage() != null ? c.getValue().errorMessage()
                        : (c.getValue().result() != null && !c.getValue().result().candidateReports().isEmpty()
                        ? c.getValue().result().candidateReports().get(0).catalogComparisonNote()
                        : "No transit candidates above SDE threshold")));

        batchTable.getColumns().addAll(bHost, bStatus, bObs, bCands, bTopP, bNotes);
        batchTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        VBox.setVgrow(batchTable, Priority.ALWAYS);

        box.getChildren().addAll(controls, batchStatusLabel, batchTable);
        return box;
    }

    private ScrollPane buildRightInspector() {
        VBox right = new VBox(12);
        right.setPrefWidth(392);
        right.setPadding(new Insets(0, 0, 8, 0));

        selectedCardHost.getChildren().setAll(AstraComponents.emptyState(
                "Select a Cataloged Exoplanet",
                "Choose any row from the NASA Exoplanet Archive table to inspect its parameters, sibling planets, and MAST observations.",
                AstraComponents.svgIcon(AstraComponents.ICON_CHARACTERIZE, 28, "#42E8F5")
        ));

        hostInfoLabel.setWrapText(true);
        hostInfoLabel.getStyleClass().add("muted-text");
        siblingsLabel.setWrapText(true);
        siblingsLabel.getStyleClass().add("muted-text");

        VBox systemCard = AstraComponents.sectionCard(
                "Host Star & Multi-Planet System",
                hostInfoLabel,
                siblingsLabel
        );

        discoverMastBtn.getStyleClass().add("btn-secondary");
        discoverMastBtn.setMaxWidth(Double.MAX_VALUE);
        discoverMastBtn.setDisable(true);
        discoverMastBtn.setOnAction(e -> discoverMastObservations());

        mastObsBox.setMaxWidth(Double.MAX_VALUE);
        mastObsBox.setDisable(true);

        downloadOpenBtn.getStyleClass().add("btn-secondary");
        downloadOpenBtn.setMaxWidth(Double.MAX_VALUE);
        downloadOpenBtn.setDisable(true);
        downloadOpenBtn.setOnAction(e -> downloadAndOpenInExplorer());

        analyzeSystemBtn.getStyleClass().add("btn-primary");
        analyzeSystemBtn.setMaxWidth(Double.MAX_VALUE);
        analyzeSystemBtn.setDisable(true);
        analyzeSystemBtn.setOnAction(e -> runAnalyzeSystem());

        exploreOrbitalBtn.getStyleClass().add("btn-primary");
        exploreOrbitalBtn.setMaxWidth(Double.MAX_VALUE);
        exploreOrbitalBtn.setDisable(true);
        exploreOrbitalBtn.setOnAction(e -> {
            if (selectedRecord != null && onExploreOrbital != null) {
                onExploreOrbital.accept(org.astra.desktop.orbital.OrbitalPlanetModel.fromCatalogRecord(selectedRecord));
            }
        });

        queueBatchBtn.getStyleClass().add("btn-accent-violet");
        queueBatchBtn.setMaxWidth(Double.MAX_VALUE);
        queueBatchBtn.setDisable(true);
        queueBatchBtn.setOnAction(e -> queueSelectedHostForBatch());

        mastDiscoveryLabel.setWrapText(true);
        mastDiscoveryLabel.getStyleClass().add("muted-text");

        VBox actionsCard = AstraComponents.featuredCard(
                "NASA MAST & Automated Analysis",
                discoverMastBtn,
                mastObsBox,
                downloadOpenBtn,
                new Separator(),
                analyzeSystemBtn,
                exploreOrbitalBtn,
                queueBatchBtn,
                mastDiscoveryLabel
        );

        right.getChildren().addAll(selectedCardHost, systemCard, actionsCard);

        ScrollPane sp = new ScrollPane(right);
        sp.setFitToWidth(true);
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        return sp;
    }

    private void loadCatalogAsync(boolean forceSync) {
        catalogStatsBadge.setText(forceSync ? "Syncing NASA TAP..." : "Loading catalog...");
        statusConsumer.accept(forceSync ? "Syncing full NASA Exoplanet Archive catalog..." : "Loading Planet Explorer catalog...");
        Thread t = new Thread(() -> {
            try {
                if (forceSync) {
                    catalogClient.syncFullCatalogCache();
                }
                List<SkyVisionCatalogClient.CatalogPlanetRecord> recs = catalogClient.getAllCatalogRecords(true);
                Instant syncedAt = catalogClient.getCacheLastSyncedAt();
                String ts = syncedAt != null
                        ? DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").format(syncedAt.atOffset(ZoneOffset.UTC))
                        : "Live";
                Platform.runLater(() -> {
                    this.allRecords = recs;
                    catalogStatsBadge.setText(recs.size() + " Confirmed Exoplanets | Synced " + ts);
                    applyFilters();
                    statusConsumer.accept("Planet Explorer ready: " + recs.size() + " NASA catalog records loaded.");
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    catalogStatsBadge.setText("Catalog Load Failed");
                    catalogStatsBadge.getStyleClass().setAll("badge-error");
                    statusConsumer.accept("Catalog error: " + ex.getMessage());
                });
            }
        }, "astra-planet-explorer-catalog");
        t.setDaemon(true);
        t.start();
    }

    private void applyFilters() {
        List<SkyVisionCatalogClient.CatalogPlanetRecord> filtered = SkyVisionCatalogClient.filterCatalogRecords(
                allRecords,
                searchField.getText(),
                methodBox.getValue(),
                parseNullableDouble(minRadiusField.getText()),
                parseNullableDouble(maxRadiusField.getText()),
                parseNullableDouble(minMassField.getText()),
                parseNullableDouble(maxMassField.getText()),
                parseNullableDouble(minPeriodField.getText()),
                parseNullableDouble(maxPeriodField.getText()),
                parseNullableInt(minYearField.getText()),
                parseNullableInt(maxYearField.getText()),
                parseNullableDouble(minTeqField.getText()),
                parseNullableDouble(maxTeqField.getText())
        );
        catalogTable.getItems().setAll(filtered);
        matchCountLabel.setText(filtered.size() + " of " + allRecords.size() + " planets shown");
        if (!filtered.isEmpty() && catalogTable.getSelectionModel().getSelectedItem() == null) {
            catalogTable.getSelectionModel().select(0);
        }
    }

    private void resetFilters() {
        searchField.clear();
        methodBox.setValue("All Methods");
        minRadiusField.clear();
        maxRadiusField.clear();
        minMassField.clear();
        maxMassField.clear();
        minPeriodField.clear();
        maxPeriodField.clear();
        minYearField.clear();
        maxYearField.clear();
        minTeqField.clear();
        maxTeqField.clear();
        applyFilters();
    }

    private void selectCatalogRecord(SkyVisionCatalogClient.CatalogPlanetRecord rec) {
        this.selectedRecord = rec;
        CatalogExoplanet p = rec.planet();
        selectedCardHost.getChildren().setAll(AstraComponents.planetCard(p, p.hostName()));

        hostInfoLabel.setText(String.format(Locale.US,
                "Host: %s  |  %s\nTIC: %s  |  Gaia: %s\nR*: %s R\u2609  |  M*: %s M\u2609  |  Teff: %s K  |  Dist: %s pc",
                p.hostName(),
                new SkyCoordinate(p.raDeg(), p.decDeg()).formatSexagesimal(),
                rec.ticId() != null ? rec.ticId() : "—",
                rec.gaiaId() != null ? rec.gaiaId() : "—",
                fmtNum(rec.stellarRadiusSolar(), "%.2f"),
                fmtNum(rec.stellarMassSolar(), "%.2f"),
                fmtNum(rec.stellarTeffK(), "%.0f"),
                fmtNum(rec.stellarDistancePc(), "%.1f")));

        List<String> siblings = allRecords.stream()
                .filter(r -> r.planet().hostName().equalsIgnoreCase(p.hostName()))
                .map(r -> r.planet().planetName() + " (P=" + fmtNum(r.planet().orbitalPeriodDays(), "%.2f") + " d)")
                .toList();
        siblingsLabel.setText("System Planets (" + siblings.size() + "): " + String.join(", ", siblings));

        discoverMastBtn.setDisable(false);
        analyzeSystemBtn.setDisable(false);
        exploreOrbitalBtn.setDisable(false);
        queueBatchBtn.setDisable(false);
        mastObsBox.getItems().clear();
        mastObsBox.setDisable(true);
        downloadOpenBtn.setDisable(true);
        mastDiscoveryLabel.setText("Click 'Discover MAST Observations' or 'Analyze System' to query Kepler/K2/TESS light curves.");
    }

    public void setOnExploreOrbital(Consumer<org.astra.desktop.orbital.OrbitalPlanetModel> onExploreOrbital) {
        this.onExploreOrbital = onExploreOrbital;
    }

    private void discoverMastObservations() {
        if (selectedRecord == null) return;
        CatalogExoplanet p = selectedRecord.planet();
        discoverMastBtn.setDisable(true);
        mastDiscoveryLabel.setText("Searching NASA MAST CAOM for " + p.hostName() + "...");

        Thread t = new Thread(() -> {
            try {
                List<MastObservationFinder.MastTimeSeriesObservation> obs =
                        mastFinder.findTimeSeriesObservations(p.raDeg(), p.decDeg());
                Platform.runLater(() -> {
                    discoverMastBtn.setDisable(false);
                    if (obs.isEmpty()) {
                        mastObsBox.getItems().clear();
                        mastObsBox.setDisable(true);
                        downloadOpenBtn.setDisable(true);
                        mastDiscoveryLabel.setText("No Kepler/K2/TESS time-series FITS products found in MAST for " + p.hostName() + ".");
                    } else {
                        mastObsBox.getItems().setAll(obs);
                        mastObsBox.getSelectionModel().select(0);
                        mastObsBox.setDisable(false);
                        downloadOpenBtn.setDisable(false);
                        mastDiscoveryLabel.setText("Discovered " + obs.size() + " compatible MAST FITS observation(s).");
                    }
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    discoverMastBtn.setDisable(false);
                    mastDiscoveryLabel.setText("MAST discovery failed: " + ex.getMessage());
                });
            }
        }, "astra-pe-mast-discover");
        t.setDaemon(true);
        t.start();
    }

    private void downloadAndOpenInExplorer() {
        MastObservationFinder.MastTimeSeriesObservation obs = mastObsBox.getValue();
        if (obs == null) return;
        downloadOpenBtn.setDisable(true);
        mastDiscoveryLabel.setText("Downloading / loading cached " + obs.suggestedFileName() + "...");

        Thread t = new Thread(() -> {
            try {
                Path destDir = Path.of(System.getProperty("user.home", "."), ".astra", "downloads");
                Path fits = mastFinder.downloadProduct(obs, destDir);
                Platform.runLater(() -> {
                    downloadOpenBtn.setDisable(false);
                    mastDiscoveryLabel.setText("Opened " + fits.getFileName() + " in Data Explorer.");
                    openLightCurveConsumer.accept(fits);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    downloadOpenBtn.setDisable(false);
                    mastDiscoveryLabel.setText("Download failed: " + ex.getMessage());
                });
            }
        }, "astra-pe-mast-download");
        t.setDaemon(true);
        t.start();
    }

    private void runAnalyzeSystem() {
        if (selectedRecord == null) return;
        CatalogExoplanet p = selectedRecord.planet();
        List<CatalogExoplanet> hostPlanets = allRecords.stream()
                .filter(r -> r.planet().hostName().equalsIgnoreCase(p.hostName()))
                .map(SkyVisionCatalogClient.CatalogPlanetRecord::planet)
                .toList();

        analysisCancelFlag.set(false);
        analyzeSystemBtn.setDisable(true);
        cancelAnalysisBtn.setDisable(false);
        pipelineProgress.setProgress(0.05);
        centerTabs.getSelectionModel().select(1);
        candidatesTable.getItems().clear();
        analysisSummaryArea.clear();

        Thread t = new Thread(() -> {
            try {
                AutomatedSystemAnalysisEngine.SystemAnalysisResult res = analysisEngine.analyzeSystem(
                        p.hostName(), p.raDeg(), p.decDeg(), hostPlanets,
                        2, 3, 7.0, analysisCancelFlag,
                        (stage, msg) -> Platform.runLater(() -> {
                            pipelineProgress.setProgress(stage / 12.0);
                            pipelineStageLabel.setText("Stage " + stage + "/12: " + msg);
                            statusConsumer.accept("Analyze System (" + p.hostName() + "): " + msg);
                        })
                );
                Platform.runLater(() -> {
                    analyzeSystemBtn.setDisable(false);
                    cancelAnalysisBtn.setDisable(true);
                    pipelineProgress.setProgress(1.0);
                    candidatesTable.getItems().setAll(res.candidateReports());
                    analysisSummaryArea.setText(res.summaryText());
                    pipelineStageLabel.setText("Complete: " + res.candidateReports().size()
                            + " candidate(s) analyzed across " + res.observationsAnalyzed() + " observation(s).");
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    analyzeSystemBtn.setDisable(false);
                    cancelAnalysisBtn.setDisable(true);
                    pipelineProgress.setProgress(0.0);
                    pipelineStageLabel.setText("Analysis stopped: " + ex.getMessage());
                    analysisSummaryArea.setText("Error / Notice: " + ex.getMessage());
                    statusConsumer.accept("Analyze System failed: " + ex.getMessage());
                });
            }
        }, "astra-pe-analyze-system");
        t.setDaemon(true);
        t.start();
    }

    private void queueSelectedHostForBatch() {
        if (selectedRecord == null) return;
        String host = selectedRecord.planet().hostName();
        if (batchQueue.size() >= BatchAnalysisRunner.MAX_BATCH_TARGETS) {
            batchStatusLabel.setText("Batch queue full (max " + BatchAnalysisRunner.MAX_BATCH_TARGETS + " targets).");
            return;
        }
        boolean already = batchQueue.stream().anyMatch(q -> q.hostName().equalsIgnoreCase(host));
        if (!already) {
            List<CatalogExoplanet> hostPlanets = allRecords.stream()
                    .filter(r -> r.planet().hostName().equalsIgnoreCase(host))
                    .map(SkyVisionCatalogClient.CatalogPlanetRecord::planet)
                    .toList();
            batchQueue.add(new BatchAnalysisRunner.BatchTargetRequest(
                    host, selectedRecord.planet().raDeg(), selectedRecord.planet().decDeg(), hostPlanets, List.of()));
            batchOutcomes.add(new BatchAnalysisRunner.BatchTargetOutcome(
                    host, BatchAnalysisRunner.JobStatus.QUEUED, null, null));
        }
        batchStatusLabel.setText("Queued " + batchQueue.size() + " target(s) for bounded batch analysis.");
        centerTabs.getSelectionModel().select(2);
    }

    private void runBatchAnalysis() {
        if (batchQueue.isEmpty()) {
            batchStatusLabel.setText("Queue at least 1 stellar target first.");
            return;
        }
        batchCancelFlag.set(false);
        runBatchBtn.setDisable(true);
        cancelBatchBtn.setDisable(false);
        int conc = concurrencyBox.getValue() != null ? concurrencyBox.getValue() : 2;
        List<BatchAnalysisRunner.BatchTargetRequest> snapshot = List.copyOf(batchQueue);
        batchStatusLabel.setText("Running batch analysis on " + snapshot.size() + " target(s) (concurrency=" + conc + ")...");

        Thread t = new Thread(() -> {
            List<BatchAnalysisRunner.BatchTargetOutcome> finalOutcomes = batchRunner.runBatch(
                    snapshot, conc, 1, 2, 7.0, batchCancelFlag,
                    outcome -> Platform.runLater(() -> {
                        for (int i = 0; i < batchOutcomes.size(); i++) {
                            if (batchOutcomes.get(i).hostName().equalsIgnoreCase(outcome.hostName())) {
                                batchOutcomes.set(i, outcome);
                                break;
                            }
                        }
                    })
            );
            Platform.runLater(() -> {
                runBatchBtn.setDisable(false);
                cancelBatchBtn.setDisable(true);
                long done = finalOutcomes.stream().filter(o -> o.status() == BatchAnalysisRunner.JobStatus.COMPLETED).count();
                long failed = finalOutcomes.stream().filter(o -> o.status() == BatchAnalysisRunner.JobStatus.FAILED).count();
                batchStatusLabel.setText(String.format(Locale.US,
                        "Batch complete: %d completed, %d failed (out of %d targets).",
                        done, failed, finalOutcomes.size()));
            });
        }, "astra-pe-batch");
        t.setDaemon(true);
        t.start();
    }

    private void exportBatchCsv() {
        if (batchOutcomes.isEmpty()) return;
        FileChooser fc = new FileChooser();
        fc.setTitle("Export Batch Analysis CSV");
        fc.setInitialFileName("astra_batch_analysis.csv");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        File f = fc.showSaveDialog(stageSupplier.get());
        if (f != null) {
            try {
                BatchAnalysisRunner.exportBatchCsv(List.copyOf(batchOutcomes), f.toPath());
                batchStatusLabel.setText("Exported batch CSV to " + f.getName());
            } catch (Exception ex) {
                batchStatusLabel.setText("Export failed: " + ex.getMessage());
            }
        }
    }

    private static void configureNumField(TextField tf, String prompt, double width) {
        tf.setPromptText(prompt);
        tf.setPrefWidth(width);
    }

    private static Double parseNullableDouble(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer parseNullableInt(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String fmtNum(double val, String fmt) {
        return Double.isFinite(val) ? String.format(Locale.US, fmt, val) : "—";
    }
}
