package org.astra.desktop.ui;

import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.astra.desktop.runtime.WorkspaceLifecycle;
import org.astra.storage.DbConfig;
import org.astra.storage.PrecisionRepository;
import org.astra.storage.StorageQuotaManager;

import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * ASTRA HORIZON — Expandable Astronomical Catalog &amp; Dataset Intelligence Workspace.
 * Lazily queries PostgreSQL on activation to keep application startup fast and responsive.
 */
public final class PrecisionIntelligenceView extends ScrollPane implements WorkspaceLifecycle {

    private static final int PAGE_SIZE = 50;

    private final DbConfig dbConfig;
    private final PrecisionRepository repo;
    private final StorageQuotaManager quotaManager;

    private final Label totalStarsVal = kpiValue("...");
    private final Label verifiedObsVal = kpiValue("...");
    private final Label dbSizeVal = kpiValue("...");
    private final Label freeSsdVal = kpiValue("...");
    private final Label hardwareVal = kpiValue("...");
    private final Label mlModelVal = kpiValue("...");
    private final Label mlMetricsVal = kpiValue("...");
    private final Label storageSummaryLbl = new Label("Additional Storage vs 25.0 GiB Hard Ceiling:");
    private final Label dbBudgetSummaryLbl = new Label("PostgreSQL Database Footprint vs 9.00 GiB Authorized DB Budget:");
    private final Label dbBreakdownLbl = new Label("Table / Index breakdown: querying PostgreSQL...");
    private final Label ingestionProgressLbl = new Label("HORIZON 50M Target Milestone: querying live count...");
    private final Label statusLabel = new Label("Ready");

    private final ProgressBar storageBar = new ProgressBar(0.0);
    private final ProgressBar dbBudgetBar = new ProgressBar(0.0);
    private final ProgressBar horizonProgressBar = new ProgressBar(0.0);

    private final TextField searchField = new TextField();
    private final Label pageLabel = new Label("Page 1");
    private final TableView<PrecisionRepository.StellarSourceSummary> starTable = new TableView<>();
    private final TableView<PrecisionRepository.BenchmarkRunRecord> benchmarkTable = new TableView<>();

    private int currentPage = 0;

    public PrecisionIntelligenceView(DbConfig dbConfig, StorageQuotaManager quotaManager) {
        this.dbConfig = dbConfig;
        this.repo = new PrecisionRepository(dbConfig);
        this.quotaManager = quotaManager;

        setFitToWidth(true);
        getStyleClass().add("astra-scroll-pane");

        VBox root = new VBox(16);
        root.setPadding(new Insets(20));
        root.setStyle("-fx-background-color: #05070D;");

        Label title = new Label("ASTRA HORIZON — EXPANDABLE ASTRONOMICAL CATALOG");
        title.setStyle("-fx-font-family: 'Space Grotesk', sans-serif; -fx-font-size: 19px; -fx-font-weight: bold; -fx-text-fill: #F5F7FA;");
        Label subtitle = new Label("Currently Indexed Stellar Sources  •  Configured Expansion Ceiling: 50,000,000  •  25 GiB Storage Guard");
        subtitle.setStyle("-fx-font-size: 12px; -fx-text-fill: #8E9BAE;");

        HBox headerRow = new HBox(12);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        VBox titleBox = new VBox(4, title, subtitle);
        HBox.setHgrow(titleBox, Priority.ALWAYS);
        Button refreshBtn = new Button("Refresh Live Telemetry");
        refreshBtn.getStyleClass().add("btn-primary");
        refreshBtn.setOnAction(e -> refreshAll());
        Button evictBtn = new Button("Clean Temp & Check Quota");
        evictBtn.getStyleClass().add("btn-secondary");
        evictBtn.setOnAction(e -> {
            int cleaned = quotaManager.cleanupTempFiles(0L);
            statusLabel.setText("Cleaned " + cleaned + " temp files. Quota verified.");
            refreshAll();
        });
        headerRow.getChildren().addAll(titleBox, evictBtn, refreshBtn);

        double dbBudgetGiB = StorageQuotaManager.DEFAULT_DB_BUDGET_BYTES / (1024.0 * 1024.0 * 1024.0);

        // KPI Row
        HBox kpiRow = new HBox(12,
                kpiCard("INDEXED STELLAR SOURCES", totalStarsVal, "Committed PostgreSQL rows"),
                kpiCard("VERIFIED OBS / HOSTS", verifiedObsVal, "Kepler / K2 / TESS / EXO"),
                kpiCard("POSTGRESQL DB FOOTPRINT", dbSizeVal, String.format(Locale.US, "Authorized DB Budget: %.2f GiB", dbBudgetGiB)),
                kpiCard("SSD FREE RESERVE", freeSsdVal, "Min Safety Reserve: 15.0 GiB"),
                kpiCard("CPU / JVM HEAP / GPU", hardwareVal, "RTX 3050: CPU Fallback")
        );

        // Storage & ML Row
        VBox storageBox = panelBox("STORAGE QUOTA & HORIZON INGESTION PROGRESS");
        storageBar.setMaxWidth(Double.MAX_VALUE);
        dbBudgetBar.setMaxWidth(Double.MAX_VALUE);
        horizonProgressBar.setMaxWidth(Double.MAX_VALUE);
        storageSummaryLbl.setStyle("-fx-text-fill: #CBD5E1; -fx-font-size: 12px;");
        dbBudgetSummaryLbl.setStyle("-fx-text-fill: #CBD5E1; -fx-font-size: 12px;");
        dbBreakdownLbl.setStyle("-fx-text-fill: #8E9BAE; -fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11px;");
        ingestionProgressLbl.setStyle("-fx-text-fill: #F5C76B; -fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11.5px;");
        storageBox.getChildren().addAll(
                storageSummaryLbl, storageBar,
                dbBudgetSummaryLbl, dbBudgetBar,
                dbBreakdownLbl,
                ingestionProgressLbl, horizonProgressBar
        );

        VBox mlBox = panelBox("KEPLER DR25 ML CANDIDATE VETTING");
        mlBox.getChildren().addAll(mlModelVal, mlMetricsVal);
        HBox midRow = new HBox(12, storageBox, mlBox);
        HBox.setHgrow(storageBox, Priority.ALWAYS);
        HBox.setHgrow(mlBox, Priority.ALWAYS);

        // Benchmark Table
        VBox benchBox = panelBox("PROGRESSIVE BENCHMARKS (BASELINE RAPID SCAN vs PRECISION ANALYSIS)");
        configureBenchmarkTable();
        benchmarkTable.setPrefHeight(210);
        benchBox.getChildren().add(benchmarkTable);

        // Paginated 1M-Star Explorer
        VBox starBox = panelBox("PAGINATED MILLION-STAR CATALOG EXPLORER (50 ROWS / PAGE)");
        HBox searchRow = new HBox(8);
        searchRow.setAlignment(Pos.CENTER_LEFT);
        searchField.setPromptText("Search by star name or source_id (e.g. Kepler-10, TIC, GAIA3:, KIC:)");
        HBox.setHgrow(searchField, Priority.ALWAYS);
        searchField.setOnAction(e -> { currentPage = 0; loadStarPage(); });
        Button searchBtn = new Button("Query DB");
        searchBtn.setOnAction(e -> { currentPage = 0; loadStarPage(); });
        Button prevBtn = new Button("< Prev");
        prevBtn.setOnAction(e -> { if (currentPage > 0) { currentPage--; loadStarPage(); } });
        Button nextBtn = new Button("Next >");
        nextBtn.setOnAction(e -> { currentPage++; loadStarPage(); });
        pageLabel.setStyle("-fx-text-fill: #8EA4C8;");
        searchRow.getChildren().addAll(searchField, searchBtn, prevBtn, pageLabel, nextBtn);

        configureStarTable();
        starTable.setPrefHeight(280);
        starBox.getChildren().addAll(searchRow, starTable);

        statusLabel.setStyle("-fx-text-fill: #64FFDA; -fx-font-size: 11px;");
        root.getChildren().addAll(headerRow, kpiRow, midRow, benchBox, starBox, statusLabel);
        setContent(root);
        // Lazy initialization: query PostgreSQL only when HORIZON workspace is activated (Phase 7)
    }

    private boolean initialized = false;

    @Override
    public void onActivate() {
        if (!initialized) {
            initialized = true;
            refreshAll();
        }
    }

    public void refreshAll() {
        statusLabel.setText("Querying PostgreSQL & StorageQuotaManager...");
        CompletableFuture.runAsync(() -> {
            try {
                PrecisionRepository.DatasetOverview ov = repo.fetchOverview();
                PrecisionRepository.MlModelRecord ml = repo.loadLatestMlModel();
                List<PrecisionRepository.BenchmarkRunRecord> runs = repo.listRecentBenchmarkRuns(15);
                StorageQuotaManager.StorageSnapshot snap = quotaManager.inspect(ov.dbSizeBytes());
                long tableBytes = -1L;
                long indexBytes = -1L;
                int checkpoints = -1;
                String lastCheckpointTime = "Unavailable";
                try (var conn = dbConfig.openConnection()) {
                    try (var ps = conn.prepareStatement("SELECT pg_table_size('stellar_sources'), pg_indexes_size('stellar_sources')");
                         var rs = ps.executeQuery()) {
                        if (rs.next()) {
                            tableBytes = rs.getLong(1);
                            indexBytes = rs.getLong(2);
                        }
                    }
                    try (var ps = conn.prepareStatement("SELECT COUNT(*), COALESCE(MAX(completed_at)::text, 'N/A') FROM horizon_ingestion_checkpoints");
                         var rs = ps.executeQuery()) {
                        if (rs.next()) {
                            checkpoints = rs.getInt(1);
                            lastCheckpointTime = rs.getString(2);
                        }
                    } catch (Exception ignored) {
                    }
                } catch (Exception ignored) {
                }
                final long fTableBytes = tableBytes;
                final long fIndexBytes = indexBytes;
                final int fCheckpoints = checkpoints;
                final String fLastCp = lastCheckpointTime;
                Platform.runLater(() -> {
                    double dbGiB = ov.dbSizeBytes() / (1024.0 * 1024.0 * 1024.0);
                    double dbBudgetGiB = StorageQuotaManager.DEFAULT_DB_BUDGET_BYTES / (1024.0 * 1024.0 * 1024.0);
                    double addGiB = snap.additionalUsedBytes() / (1024.0 * 1024.0 * 1024.0);
                    double hardGiB = snap.hardLimitBytes() / (1024.0 * 1024.0 * 1024.0);
                    totalStarsVal.setText(String.format(Locale.US, "%,d", ov.totalStellarSources()));
                    verifiedObsVal.setText(String.format(Locale.US, "%,d / %,d", ov.verifiedObservationCount(), ov.confirmedHostCount()));
                    dbSizeVal.setText(String.format(Locale.US, "%.2f GiB (%.0f MB)", dbGiB, ov.dbSizeBytes() / (1024.0 * 1024.0)));
                    freeSsdVal.setText(String.format(Locale.US, "%.1f GiB", snap.freeSsdBytes() / (1024.0 * 1024.0 * 1024.0)));
                    long heapMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024L * 1024L);
                    int cores = Runtime.getRuntime().availableProcessors();
                    hardwareVal.setText(String.format(Locale.US, "%dC | %d MB", cores, heapMb));

                    storageSummaryLbl.setText(String.format(Locale.US,
                            "Cumulative ASTRA Storage: %.2f GiB / %.2f GiB Hard Ceiling (Headroom: %.2f GiB)",
                            addGiB, hardGiB, Math.max(0.0, hardGiB - addGiB)));
                    dbBudgetSummaryLbl.setText(String.format(Locale.US,
                            "PostgreSQL Database Footprint: %.2f GiB / %.2f GiB Authorized DB Budget",
                            dbGiB, dbBudgetGiB));
                    if (fTableBytes >= 0 && fIndexBytes >= 0) {
                        dbBreakdownLbl.setText(String.format(Locale.US,
                                "stellar_sources Table: %.0f MB  |  Indexes: %.0f MB  |  Checkpoints: %s  |  Last Activity: %s",
                                fTableBytes / (1024.0 * 1024.0), fIndexBytes / (1024.0 * 1024.0),
                                fCheckpoints >= 0 ? String.valueOf(fCheckpoints) : "N/A", fLastCp));
                    }
                    double pct50m = Math.min(1.0, ov.totalStellarSources() / 50_000_000.0);
                    horizonProgressBar.setProgress(pct50m);
                    String effIngest = org.astra.storage.HorizonStandaloneIngestor.resolveEffectiveState(
                            org.astra.storage.HorizonStandaloneIngestor.loadStatus());
                    ingestionProgressLbl.setText(String.format(Locale.US,
                            "Currently Indexed: %,d  |  Expansion Ceiling: 50,000,000 (%.2f%%)  |  Ingestion: %s",
                            ov.totalStellarSources(), pct50m * 100.0, effIngest));

                    storageBar.setProgress(Math.min(1.0, (double) snap.additionalUsedBytes() / snap.hardLimitBytes()));
                    dbBudgetBar.setProgress(Math.min(1.0, (double) ov.dbSizeBytes() / StorageQuotaManager.DEFAULT_DB_BUDGET_BYTES));

                    if (ml != null) {
                        mlModelVal.setText(ml.modelId() + " (" + ml.algorithm() + ") | Active: " + ml.enabledByDefault());
                        mlMetricsVal.setText(String.format(Locale.US,
                                "Held-Out (N=%d stars): PR-AUC=%.4f  |  F1=%.4f  |  Brier=%.4f",
                                ml.heldoutSize(), ml.heldoutPrAuc(), ml.heldoutF1(), ml.heldoutBrier()));
                    } else {
                        mlModelVal.setText("Rule-based fallback active (no persisted ML model yet)");
                        mlMetricsVal.setText("Run Kepler DR25 ML training to populate metrics.");
                    }
                    benchmarkTable.setItems(FXCollections.observableArrayList(runs));
                    statusLabel.setText(String.format(Locale.US,
                            "Live DB connected | Provenances: %s | Within Storage Limits: %s",
                            ov.countsByProvenance(), snap.withinLimits()));
                });
                loadStarPage();
            } catch (SQLException ex) {
                Platform.runLater(() -> statusLabel.setText("PostgreSQL unavailable: " + ex.getMessage()));
            }
        });
    }

    private void loadStarPage() {
        final int page = currentPage;
        final String q = searchField.getText();
        CompletableFuture.runAsync(() -> {
            try {
                List<PrecisionRepository.StellarSourceSummary> rows =
                        repo.searchStellarSources(q, PAGE_SIZE, page * PAGE_SIZE);
                Platform.runLater(() -> {
                    starTable.setItems(FXCollections.observableArrayList(rows));
                    pageLabel.setText("Page " + (page + 1) + " (" + rows.size() + " rows)");
                });
            } catch (SQLException ex) {
                Platform.runLater(() -> statusLabel.setText("Query failed: " + ex.getMessage()));
            }
        });
    }

    private void configureBenchmarkTable() {
        TableColumn<PrecisionRepository.BenchmarkRunRecord, String> c1 = col("Run ID", r -> r.runId(), 170);
        TableColumn<PrecisionRepository.BenchmarkRunRecord, String> c2 = col("Mode", r -> r.mode(), 145);
        TableColumn<PrecisionRepository.BenchmarkRunRecord, String> c3 = col("Cohort", r -> r.cohortType(), 95);
        TableColumn<PrecisionRepository.BenchmarkRunRecord, String> c4 = col("Targets", r -> String.format(Locale.US, "%,d", r.targetCount()), 80);
        TableColumn<PrecisionRepository.BenchmarkRunRecord, String> c5 = col("Recall", r -> fmtOpt(r.recall(), "%.3f"), 75);
        TableColumn<PrecisionRepository.BenchmarkRunRecord, String> c6 = col("Precision", r -> fmtOpt(r.precisionVal(), "%.3f"), 80);
        TableColumn<PrecisionRepository.BenchmarkRunRecord, String> c7 = col("PR-AUC", r -> fmtOpt(r.prAuc(), "%.3f"), 75);
        TableColumn<PrecisionRepository.BenchmarkRunRecord, String> c8 = col("Runtime", r -> r.runtimeMs() + " ms", 85);
        TableColumn<PrecisionRepository.BenchmarkRunRecord, String> c9 = col("Status", r -> r.status(), 90);
        benchmarkTable.getColumns().setAll(List.of(c1, c2, c3, c4, c5, c6, c7, c8, c9));
    }

    private void configureStarTable() {
        TableColumn<PrecisionRepository.StellarSourceSummary, String> c1 = col("Source ID", s -> s.sourceId(), 165);
        TableColumn<PrecisionRepository.StellarSourceSummary, String> c2 = col("Primary Name", s -> s.primaryName(), 160);
        TableColumn<PrecisionRepository.StellarSourceSummary, String> c3 = col("RA (deg)", s -> String.format(Locale.US, "%.4f", s.raDeg()), 90);
        TableColumn<PrecisionRepository.StellarSourceSummary, String> c4 = col("Dec (deg)", s -> String.format(Locale.US, "%.4f", s.decDeg()), 90);
        TableColumn<PrecisionRepository.StellarSourceSummary, String> c5 = col("Teff (K)", s -> fmtOpt(s.teffK(), "%.0f"), 80);
        TableColumn<PrecisionRepository.StellarSourceSummary, String> c6 = col("G mag", s -> fmtOpt(s.magG(), "%.2f"), 70);
        TableColumn<PrecisionRepository.StellarSourceSummary, String> c7 = col("Missions", s -> s.missionFlags(), 85);
        TableColumn<PrecisionRepository.StellarSourceSummary, String> c8 = col("Planets", s -> String.valueOf(s.confirmedPlanetCount()), 65);
        TableColumn<PrecisionRepository.StellarSourceSummary, String> c9 = col("Provenance", s -> s.provenance(), 180);
        starTable.getColumns().setAll(List.of(c1, c2, c3, c4, c5, c6, c7, c8, c9));
    }

    private static <T> TableColumn<T, String> col(String title, java.util.function.Function<T, String> fn, double width) {
        TableColumn<T, String> c = new TableColumn<>(title);
        c.setPrefWidth(width);
        c.setCellValueFactory(data -> new SimpleStringProperty(fn.apply(data.getValue())));
        return c;
    }

    private static String fmtOpt(Double v, String fmt) {
        return (v == null || !Double.isFinite(v)) ? "-" : String.format(Locale.US, fmt, v);
    }

    private static Label kpiValue(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-size: 20px; -fx-font-weight: bold; -fx-text-fill: #64FFDA;");
        return l;
    }

    private static VBox kpiCard(String title, Label valueLbl, String foot) {
        Label t = new Label(title);
        t.setStyle("-fx-font-size: 10px; -fx-font-weight: bold; -fx-text-fill: #8EA4C8;");
        Label f = new Label(foot);
        f.setStyle("-fx-font-size: 10px; -fx-text-fill: #64748B;");
        VBox box = new VBox(4, t, valueLbl, f);
        box.setPadding(new Insets(12));
        box.setStyle("-fx-background-color: #090B12; -fx-border-color: #1C2230; -fx-border-radius: 8; -fx-background-radius: 8;");
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private static VBox panelBox(String title) {
        Label t = new Label(title);
        t.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #F5C76B;");
        VBox box = new VBox(8, t);
        box.setPadding(new Insets(14));
        box.setStyle("-fx-background-color: #090B12; -fx-border-color: #1C2230; -fx-border-radius: 8; -fx-background-radius: 8;");
        return box;
    }
}
