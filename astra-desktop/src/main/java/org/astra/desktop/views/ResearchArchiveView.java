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
import org.astra.desktop.service.AstraPersistenceBridge;
import org.astra.desktop.state.AstraState;
import org.astra.storage.PersistenceModels;

import java.io.File;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * ASTRA NEXUS Research Archive Workspace (Phase 5C).
 *
 * <p>Provides persistent PostgreSQL-backed browsing, search, reopening, comparison,
 * renaming, deletion, and portable JSON backup of analysis sessions, Sky Vision fields,
 * wide-field surveys, candidate library entries, and favorite targets.
 */
public class ResearchArchiveView extends BorderPane {

    private static final DateTimeFormatter TS_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC);

    private final AstraPersistenceBridge bridge;
    private final AstraState state;
    private final Supplier<Stage> stageSupplier;
    private final Consumer<String> statusConsumer;
    private final Consumer<PersistenceModels.SavedAnalysisSession> reopenAnalysisConsumer;
    private final Consumer<PersistenceModels.SavedSkyField> reopenSkyFieldConsumer;
    private final Consumer<PersistenceModels.SavedSurveyRecord> reopenSurveyConsumer;

    private final Label dbStatusBadge = new Label("Checking PostgreSQL...");
    private final Label kpiSessions = kpiVal("0");
    private final Label kpiSkyFields = kpiVal("0");
    private final Label kpiSurveys = kpiVal("0");
    private final Label kpiCandidates = kpiVal("0");
    private final Label kpiFavorites = kpiVal("0");

    private final TextField searchField = new TextField();
    private final ComboBox<String> missionFilter = new ComboBox<>();
    private final TextArea inspectorArea = new TextArea();

    private final ObservableList<PersistenceModels.SavedAnalysisSession> sessionItems = FXCollections.observableArrayList();
    private final ObservableList<PersistenceModels.SavedSkyField> skyFieldItems = FXCollections.observableArrayList();
    private final ObservableList<PersistenceModels.SavedSurveyRecord> surveyItems = FXCollections.observableArrayList();
    private final ObservableList<PersistenceModels.CandidateLibraryEntry> candidateItems = FXCollections.observableArrayList();
    private final ObservableList<PersistenceModels.FavoriteTargetRecord> favoriteItems = FXCollections.observableArrayList();

    private final TableView<PersistenceModels.SavedAnalysisSession> sessionTable = new TableView<>(sessionItems);
    private final TableView<PersistenceModels.SavedSkyField> skyTable = new TableView<>(skyFieldItems);
    private final TableView<PersistenceModels.SavedSurveyRecord> surveyTable = new TableView<>(surveyItems);
    private final TableView<PersistenceModels.CandidateLibraryEntry> candTable = new TableView<>(candidateItems);
    private final TableView<PersistenceModels.FavoriteTargetRecord> favTable = new TableView<>(favoriteItems);

    public ResearchArchiveView(
            AstraPersistenceBridge bridge,
            AstraState state,
            Supplier<Stage> stageSupplier,
            Consumer<String> statusConsumer,
            Consumer<PersistenceModels.SavedAnalysisSession> reopenAnalysisConsumer,
            Consumer<PersistenceModels.SavedSkyField> reopenSkyFieldConsumer,
            Consumer<PersistenceModels.SavedSurveyRecord> reopenSurveyConsumer) {
        this.bridge = Objects.requireNonNull(bridge, "bridge");
        this.state = Objects.requireNonNull(state, "state");
        this.stageSupplier = stageSupplier;
        this.statusConsumer = statusConsumer;
        this.reopenAnalysisConsumer = reopenAnalysisConsumer;
        this.reopenSkyFieldConsumer = reopenSkyFieldConsumer;
        this.reopenSurveyConsumer = reopenSurveyConsumer;

        setPadding(new Insets(14));
        getStyleClass().add("workspace-root");

        setTop(buildHeaderAndKpis());
        setCenter(buildCenterTabs());
        setBottom(buildInspectorFooter());

        refreshArchiveAsync();
    }

    private VBox buildHeaderAndKpis() {
        VBox top = new VBox(10);
        top.setPadding(new Insets(0, 0, 12, 0));

        HBox bar = new HBox(10);
        bar.setAlignment(Pos.CENTER_LEFT);
        dbStatusBadge.setStyle("-fx-background-color: #111B2E; -fx-border-color: #283C54; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 6 12 6 12; -fx-text-fill: #91A6BF; -fx-font-weight: bold;");

        searchField.setPromptText("Search target, session, or sky region...");
        searchField.setPrefWidth(260);
        searchField.setOnAction(e -> refreshArchiveAsync());

        missionFilter.getItems().addAll("ALL", "KEPLER", "K2", "TESS");
        missionFilter.getSelectionModel().select("ALL");
        missionFilter.setOnAction(e -> refreshArchiveAsync());

        Button refreshBtn = new Button("Refresh / Reconnect DB");
        refreshBtn.getStyleClass().add("primary-button");
        refreshBtn.setOnAction(e -> refreshArchiveAsync());

        Button saveCurBtn = new Button("Save Current Analysis");
        saveCurBtn.getStyleClass().add("secondary-button");
        saveCurBtn.setOnAction(e -> saveCurrentSessionPrompt());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        bar.getChildren().addAll(dbStatusBadge, spacer, searchField, missionFilter, refreshBtn, saveCurBtn);

        HBox kpis = new HBox(10);
        kpis.getChildren().addAll(
                kpiTile("SAVED ANALYSES", kpiSessions),
                kpiTile("SAVED SKY FIELDS", kpiSkyFields),
                kpiTile("SURVEY RUNS", kpiSurveys),
                kpiTile("CANDIDATE LIBRARY", kpiCandidates),
                kpiTile("FAVORITE TARGETS", kpiFavorites)
        );
        top.getChildren().addAll(bar, kpis);
        return top;
    }

    private TabPane buildCenterTabs() {
        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        tabs.getTabs().addAll(
                new Tab("Saved Analyses", buildSessionsTab()),
                new Tab("Saved Sky Fields", buildSkyFieldsTab()),
                new Tab("Previous Surveys", buildSurveysTab()),
                new Tab("Candidate Library", buildCandidatesTab()),
                new Tab("Favorite Targets", buildFavoritesTab())
        );
        return tabs;
    }

    private VBox buildSessionsTab() {
        sessionTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        sessionTable.getColumns().addAll(
                col("Session Name", s -> s.sessionName(), 210),
                col("Target", s -> s.targetName(), 120),
                col("Mission", s -> nz(s.mission()), 80),
                col("Stage", s -> s.workflowStage(), 100),
                col("Epochs", s -> String.valueOf(s.epochCount()), 75),
                col("Top P (d)", s -> s.candidates().isEmpty() ? "-" : fmt(s.candidates().get(0).periodDays(), 4), 95),
                col("Top SDE", s -> s.candidates().isEmpty() ? "-" : fmt(s.candidates().get(0).sde(), 2), 80),
                col("Updated (UTC)", s -> TS_FMT.format(s.updatedAt()), 130)
        );
        sessionTable.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            if (b != null) showSessionInspector(b);
        });
        VBox.setVgrow(sessionTable, Priority.ALWAYS);

        Button reopenBtn = btn("Reopen Analysis", "primary-button", e -> reopenSelectedSession());
        Button exploreOrbitalBtn = btn("Explore in ORBITAL", "secondary-button", e -> {
            PersistenceModels.SavedAnalysisSession sel = sessionTable.getSelectionModel().getSelectedItem();
            if (sel != null && onExploreOrbital != null) {
                String t = sel.targetName() != null ? sel.targetName() : "Archived Target";
                double rp = (sel.candidates() != null && !sel.candidates().isEmpty())
                        ? sel.candidates().get(0).planetRadiusEarth() : Double.NaN;
                double p = (sel.candidates() != null && !sel.candidates().isEmpty())
                        ? sel.candidates().get(0).periodDays() : Double.NaN;
                onExploreOrbital.accept(org.astra.desktop.orbital.OrbitalPlanetModel.fromDetectedCandidate(
                        t + " b", t, rp, p, Double.NaN, Double.NaN, 1.0, 1.0, 5772.0, "Cataloged"));
            }
        });
        Button renameBtn = btn("Rename", "secondary-button", e -> renameSelectedSession());
        Button dupBtn = btn("Duplicate", "secondary-button", e -> duplicateSelectedSession());
        Button compareBtn = btn("Compare Selected (2)", "secondary-button", e -> compareSelectedSessions());
        Button comparePdfBtn = btn("Comparison PDF", "secondary-button", e -> exportComparisonPdf());
        Button exportBtn = btn("Export JSON", "secondary-button", e -> exportSelectedSessionJson());
        Button deleteBtn = btn("Delete", "danger-button", e -> deleteSelectedSession());

        HBox actions = new HBox(8, reopenBtn, exploreOrbitalBtn, renameBtn, dupBtn, compareBtn, comparePdfBtn, exportBtn, deleteBtn);
        actions.setPadding(new Insets(8, 0, 0, 0));

        VBox box = new VBox(8, sessionTable, actions);
        box.setPadding(new Insets(10));
        return box;
    }

    private VBox buildSkyFieldsTab() {
        skyTable.getColumns().addAll(
                col("Image Name", f -> f.imageName(), 210),
                col("RA (deg)", f -> fmt(f.centerRaDeg(), 4), 95),
                col("Dec (deg)", f -> fmt(f.centerDecDeg(), 4), 95),
                col("Radius (°)", f -> fmt(f.radiusDeg(), 3), 85),
                col("WCS Source", f -> f.wcsSource(), 120),
                col("Hosts Matched", f -> String.valueOf(f.matches().size()), 105),
                col("Saved (UTC)", f -> TS_FMT.format(f.createdAt()), 130)
        );
        skyTable.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            if (b != null) {
                inspectorArea.setText("Sky Field: " + b.imageName()
                        + "\nCached File: " + nz(b.cachedFilePath())
                        + "\nSHA-256: " + nz(b.cachedFileSha256())
                        + "\nMatches (" + b.matches().size() + "): "
                        + b.matches().stream().map(m -> m.hostName() + " [" + m.planetCount() + " pl]")
                        .reduce((x, y) -> x + ", " + y).orElse("None"));
            }
        });
        VBox.setVgrow(skyTable, Priority.ALWAYS);

        Button reopenBtn = btn("Reopen in Sky Vision", "primary-button", e -> {
            var sel = skyTable.getSelectionModel().getSelectedItem();
            if (sel != null && reopenSkyFieldConsumer != null) {
                reopenSkyFieldConsumer.accept(sel);
            }
        });
        Button delBtn = btn("Delete", "danger-button", e -> {
            var sel = skyTable.getSelectionModel().getSelectedItem();
            if (sel == null || !confirmDelete("Sky Field", sel.imageName())) return;
            runAsync(() -> {
                bridge.getRepository().deleteSkyVisionField(sel.imageId());
                refreshArchiveAsync();
            }, "Deleted Sky Vision field " + sel.imageName());
        });

        HBox actions = new HBox(8, reopenBtn, delBtn);
        actions.setPadding(new Insets(8, 0, 0, 0));
        VBox box = new VBox(8, skyTable, actions);
        box.setPadding(new Insets(10));
        return box;
    }

    private VBox buildSurveysTab() {
        surveyTable.getColumns().addAll(
                col("Region Name", s -> s.regionName(), 210),
                col("Mission", s -> s.missionFilter(), 75),
                col("Discovered", s -> String.valueOf(s.discoveredStarsCount()), 85),
                col("Analyzed", s -> String.valueOf(s.analyzedTargetsCount()), 75),
                col("Transit-Like", s -> String.valueOf(s.transitLikeCount()), 85),
                col("Verify", s -> String.valueOf(s.needsVerificationCount()), 65),
                col("No-Det", s -> String.valueOf(s.noDetectionCount()), 65),
                col("Failed", s -> String.valueOf(s.failedTargetsCount()), 65),
                col("Completed (UTC)", s -> TS_FMT.format(s.completedAt()), 130)
        );
        surveyTable.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            if (b != null) {
                inspectorArea.setText(String.format(Locale.US,
                        "Survey: %s (ID=%s)\nCenter: RA %.4f°, Dec %.4f° | Radius %.2f° | Runtime: %.1f s\n"
                                + "Discovered=%d, Eligible=%d, Analyzed=%d, TransitLike=%d, NeedsVerif=%d, FP=%d, NoDet=%d, Failed=%d",
                        b.regionName(), b.surveyId(), b.centerRaDeg(), b.centerDecDeg(), b.radiusDeg(),
                        b.elapsedMs() / 1000.0, b.discoveredStarsCount(), b.eligibleTargetsCount(),
                        b.analyzedTargetsCount(), b.transitLikeCount(), b.needsVerificationCount(),
                        b.fpWarningCount(), b.noDetectionCount(), b.failedTargetsCount()));
            }
        });
        VBox.setVgrow(surveyTable, Priority.ALWAYS);

        Button reopenBtn = btn("Reopen in Survey Intelligence", "primary-button", e -> {
            var sel = surveyTable.getSelectionModel().getSelectedItem();
            if (sel != null && reopenSurveyConsumer != null) {
                reopenSurveyConsumer.accept(sel);
            }
        });
        Button delBtn = btn("Delete", "danger-button", e -> {
            var sel = surveyTable.getSelectionModel().getSelectedItem();
            if (sel == null || !confirmDelete("Survey", sel.regionName())) return;
            runAsync(() -> {
                bridge.getRepository().deleteSurvey(sel.surveyId());
                refreshArchiveAsync();
            }, "Deleted survey " + sel.regionName());
        });

        HBox actions = new HBox(8, reopenBtn, delBtn);
        actions.setPadding(new Insets(8, 0, 0, 0));
        VBox box = new VBox(8, surveyTable, actions);
        box.setPadding(new Insets(10));
        return box;
    }

    private VBox buildCandidatesTab() {
        candTable.getColumns().addAll(
                col("Target", c -> c.targetName(), 120),
                col("Session", c -> c.sessionName(), 180),
                col("Mission", c -> nz(c.mission()), 75),
                col("Period (d)", c -> fmt(c.periodDays(), 5), 100),
                col("Depth (ppm)", c -> fmt(c.depthPpm(), 1), 95),
                col("SDE", c -> fmt(c.sde(), 2), 70),
                col("Radius (R⊕)", c -> fmt(c.planetRadiusEarth(), 2), 95),
                col("Vetting Category", c -> nz(c.vettingCategory()), 210)
        );
        VBox.setVgrow(candTable, Priority.ALWAYS);
        VBox box = new VBox(8, candTable);
        box.setPadding(new Insets(10));
        return box;
    }

    private VBox buildFavoritesTab() {
        favTable.getColumns().addAll(
                col("Target Name", f -> f.canonicalName(), 160),
                col("Mission", f -> nz(f.primaryMission()), 80),
                col("RA (deg)", f -> fmt(f.raDeg(), 5), 100),
                col("Dec (deg)", f -> fmt(f.decDeg(), 5), 100),
                col("Mag", f -> f.apparentMag() != null ? fmt(f.apparentMag(), 2) : "-", 70),
                col("Notes", f -> nz(f.notes()), 240),
                col("Updated (UTC)", f -> TS_FMT.format(f.updatedAt()), 130)
        );
        VBox.setVgrow(favTable, Priority.ALWAYS);

        Button unfavBtn = btn("Remove Favorite", "danger-button", e -> {
            var sel = favTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            runAsync(() -> {
                bridge.getRepository().setFavoriteTarget(
                        sel.canonicalName(), sel.raDeg(), sel.decDeg(), sel.primaryMission(),
                        sel.apparentMag(), false, sel.notes());
                refreshArchiveAsync();
            }, "Removed " + sel.canonicalName() + " from favorites");
        });

        HBox actions = new HBox(8, unfavBtn);
        actions.setPadding(new Insets(8, 0, 0, 0));
        VBox box = new VBox(8, favTable, actions);
        box.setPadding(new Insets(10));
        return box;
    }

    private VBox buildInspectorFooter() {
        VBox box = new VBox(4);
        box.setPadding(new Insets(10, 0, 0, 0));
        Label lbl = new Label("PROVENANCE, INTEGRITY & COMPARISON INSPECTOR");
        lbl.setStyle("-fx-text-fill: #42E8F5; -fx-font-size: 11px; -fx-font-weight: bold;");
        inspectorArea.setEditable(false);
        inspectorArea.setPrefRowCount(4);
        inspectorArea.setWrapText(true);
        inspectorArea.setStyle("-fx-control-inner-background: #070B14; -fx-text-fill: #EDF6FF; -fx-font-family: monospace; -fx-font-size: 11px;");
        box.getChildren().addAll(lbl, inspectorArea);
        return box;
    }

    public void refreshArchiveAsync() {
        String q = searchField.getText();
        String mission = missionFilter.getValue();
        Thread t = new Thread(() -> {
            PersistenceModels.DatabaseStatus status = bridge.checkStatus();
            if (!status.connected()) {
                Platform.runLater(() -> {
                    dbStatusBadge.setText("PostgreSQL Unavailable");
                    dbStatusBadge.setStyle("-fx-background-color: #2A121B; -fx-border-color: #FA7185; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 6 12 6 12; -fx-text-fill: #FA7185; -fx-font-weight: bold;");
                    inspectorArea.setText(status.message() + "\nASTRA remains fully usable in offline mode.");
                });
                return;
            }
            try {
                var repo = bridge.getRepository();
                var sessions = repo.listAnalysisSessions(q, mission, 150);
                var skies = repo.listSkyVisionFields(q, 100);
                var surveys = repo.listSurveys(q, mission, 100);
                var cands = repo.listCandidateLibrary(q, "ALL", 200);
                var favs = repo.listFavoriteTargets(100);

                Platform.runLater(() -> {
                    dbStatusBadge.setText("PostgreSQL Connected (Schema v" + status.schemaVersion() + ")");
                    dbStatusBadge.setStyle("-fx-background-color: #0D2621; -fx-border-color: #A4F9C8; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 6 12 6 12; -fx-text-fill: #A4F9C8; -fx-font-weight: bold;");
                    sessionItems.setAll(sessions);
                    skyFieldItems.setAll(skies);
                    surveyItems.setAll(surveys);
                    candidateItems.setAll(cands);
                    favoriteItems.setAll(favs);

                    kpiSessions.setText(String.valueOf(sessions.size()));
                    kpiSkyFields.setText(String.valueOf(skies.size()));
                    kpiSurveys.setText(String.valueOf(surveys.size()));
                    kpiCandidates.setText(String.valueOf(cands.size()));
                    kpiFavorites.setText(String.valueOf(favs.size()));
                });
            } catch (Exception ex) {
                Platform.runLater(() -> inspectorArea.setText("Archive query error: " + ex.getMessage()));
            }
        }, "astra-archive-refresh");
        t.setDaemon(true);
        t.start();
    }

    private void saveCurrentSessionPrompt() {
        if (state.getDataset() == null) {
            setStatus("Load an observation first before saving an analysis session.");
            return;
        }
        TextInputDialog dlg = new TextInputDialog(state.getDataset().getMetadata().targetId() + " Analysis");
        dlg.setTitle("Save Analysis Session");
        dlg.setHeaderText("Persist current scientific analysis to PostgreSQL");
        dlg.setContentText("Session name:");
        dlg.showAndWait().ifPresent(name -> runAsync(() -> {
            String id = bridge.saveCurrentAnalysis(state, name);
            Platform.runLater(() -> {
                setStatus("Saved analysis session '" + name + "' (ID=" + id.substring(0, 8) + ")");
                refreshArchiveAsync();
            });
        }, null));
    }

    private Consumer<org.astra.desktop.orbital.OrbitalPlanetModel> onExploreOrbital;

    public void setOnExploreOrbital(Consumer<org.astra.desktop.orbital.OrbitalPlanetModel> onExploreOrbital) {
        this.onExploreOrbital = onExploreOrbital;
    }

    private void reopenSelectedSession() {
        var sel = sessionTable.getSelectionModel().getSelectedItem();
        if (sel == null) return;
        runAsync(() -> {
            var loaded = bridge.getRepository().loadAnalysisSession(sel.sessionId());
            Platform.runLater(() -> loaded.ifPresent(s -> {
                if (reopenAnalysisConsumer != null) reopenAnalysisConsumer.accept(s);
            }));
        }, null);
    }

    private void renameSelectedSession() {
        var sel = sessionTable.getSelectionModel().getSelectedItem();
        if (sel == null) return;
        TextInputDialog dlg = new TextInputDialog(sel.sessionName());
        dlg.setTitle("Rename Analysis Session");
        dlg.setContentText("New session name:");
        dlg.showAndWait().ifPresent(newName -> runAsync(() -> {
            bridge.getRepository().renameAnalysisSession(sel.sessionId(), newName);
            refreshArchiveAsync();
        }, "Renamed session to '" + newName + "'"));
    }

    private void duplicateSelectedSession() {
        var sel = sessionTable.getSelectionModel().getSelectedItem();
        if (sel == null) return;
        runAsync(() -> {
            PersistenceModels.SavedAnalysisSession copy = new PersistenceModels.SavedAnalysisSession(
                    UUID.randomUUID().toString(),
                    sel.sessionName() + " (Copy)",
                    sel.targetName(), sel.mission(), sel.sourceFileName(),
                    sel.cachedFilePath(), sel.cachedFileSha256(), sel.cachedFileSizeBytes(),
                    sel.epochCount(), sel.baselineDays(),
                    sel.preprocessingConfigJson(), sel.blsConfigJson(),
                    sel.workflowStage(), sel.status(), sel.provenanceNotes(),
                    sel.scientificLimitations(), sel.snapshotJson(),
                    sel.createdAt(), sel.updatedAt(), sel.candidates());
            Path cached = sel.cachedFilePath() != null ? Path.of(sel.cachedFilePath()) : null;
            bridge.getRepository().saveAnalysisSession(copy, cached);
            refreshArchiveAsync();
        }, "Duplicated analysis session '" + sel.sessionName() + "'");
    }

    private void compareSelectedSessions() {
        var sel = sessionTable.getSelectionModel().getSelectedItems();
        if (sel.size() != 2) {
            inspectorArea.setText("Select exactly 2 analysis sessions (Ctrl+Click) to compare repeated runs.");
            return;
        }
        var a = sel.get(0);
        var b = sel.get(1);
        String pA = a.candidates().isEmpty() ? "N/A" : fmt(a.candidates().get(0).periodDays(), 6) + " d (SDE=" + fmt(a.candidates().get(0).sde(), 2) + ")";
        String pB = b.candidates().isEmpty() ? "N/A" : fmt(b.candidates().get(0).periodDays(), 6) + " d (SDE=" + fmt(b.candidates().get(0).sde(), 2) + ")";
        inspectorArea.setText(String.format(Locale.US,
                "COMPARISON:\n  [A] %s | Target=%s | Epochs=%d | Baseline=%.2fd | Top=%s | Stage=%s\n"
                        + "  [B] %s | Target=%s | Epochs=%d | Baseline=%.2fd | Top=%s | Stage=%s",
                a.sessionName(), a.targetName(), a.epochCount(), a.baselineDays(), pA, a.workflowStage(),
                b.sessionName(), b.targetName(), b.epochCount(), b.baselineDays(), pB, b.workflowStage()));
    }

    private void exportComparisonPdf() {
        var sel = sessionTable.getSelectionModel().getSelectedItems();
        if (sel.size() != 2) {
            inspectorArea.setText("Select exactly 2 analysis sessions (Ctrl+Click) to export a Comparative PDF Report.");
            return;
        }
        FileChooser fc = new FileChooser();
        fc.setTitle("Export Comparative Research Session PDF");
        fc.setInitialFileName("astra_session_comparison.pdf");
        File out = fc.showSaveDialog(stageSupplier != null ? stageSupplier.get() : null);
        if (out == null) return;
        var a = sel.get(0);
        var b = sel.get(1);
        runAsync(() -> {
            org.astra.desktop.export.AstraPdfReportGenerator.exportSessionComparisonPdf(a, b, out.toPath());
            bridge.getRepository().recordExport("SESSION_COMPARISON", a.sessionId(), "PDF", out.toPath());
        }, "Exported comparative PDF report to " + out.getAbsolutePath());
    }

    private void exportSelectedSessionJson() {
        var sel = sessionTable.getSelectionModel().getSelectedItem();
        if (sel == null) return;
        FileChooser fc = new FileChooser();
        fc.setTitle("Export Research Session JSON");
        fc.setInitialFileName(sel.targetName() + "_session.json");
        File out = fc.showSaveDialog(stageSupplier != null ? stageSupplier.get() : null);
        if (out == null) return;
        runAsync(() -> {
            bridge.getRepository().exportSessionToJson(sel, out.toPath());
            bridge.getRepository().recordExport("ANALYSIS_SESSION", sel.sessionId(), "JSON", out.toPath());
        }, "Exported session backup to " + out.getAbsolutePath());
    }

    private void deleteSelectedSession() {
        var sel = sessionTable.getSelectionModel().getSelectedItem();
        if (sel == null || !confirmDelete("Analysis Session", sel.sessionName())) return;
        runAsync(() -> {
            bridge.getRepository().deleteAnalysisSession(sel.sessionId());
            refreshArchiveAsync();
        }, "Deleted analysis session '" + sel.sessionName() + "'");
    }

    private void showSessionInspector(PersistenceModels.SavedAnalysisSession s) {
        boolean cacheOk = s.cachedFilePath() != null && s.cachedFileSha256() != null
                && bridge.getRepository().getFileCache().verifyFileIntegrity(
                Path.of(s.cachedFilePath()), s.cachedFileSha256(), s.cachedFileSizeBytes());
        inspectorArea.setText(String.format(Locale.US,
                "Session: %s (ID=%s) | Target=%s (%s) | Stage=%s\n"
                        + "Cached FITS: %s | SHA-256 Verified=%s\n"
                        + "Provenance: %s\nLimitations: %s",
                s.sessionName(), s.sessionId(), s.targetName(), nz(s.mission()), s.workflowStage(),
                nz(s.cachedFilePath()), cacheOk ? "VALID" : "UNAVAILABLE/EXTERNAL",
                nz(s.provenanceNotes()), nz(s.scientificLimitations())));
    }

    private boolean confirmDelete(String kind, String name) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                "Delete saved " + kind + " '" + name + "' from PostgreSQL?",
                ButtonType.OK, ButtonType.CANCEL);
        alert.setHeaderText("Confirm Deletion");
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    @FunctionalInterface
    private interface ThrowingTask {
        void run() throws Exception;
    }

    private void runAsync(ThrowingTask task, String successMsg) {
        Thread t = new Thread(() -> {
            try {
                task.run();
                if (successMsg != null) {
                    Platform.runLater(() -> setStatus(successMsg));
                }
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    setStatus("Database operation failed: " + ex.getMessage());
                    inspectorArea.setText("Error: " + ex.getMessage());
                });
            }
        }, "astra-archive-op");
        t.setDaemon(true);
        t.start();
    }

    private void setStatus(String msg) {
        if (statusConsumer != null) statusConsumer.accept(msg);
    }

    private static <T> TableColumn<T, String> col(
            String title, java.util.function.Function<T, String> mapper, double width) {
        TableColumn<T, String> c = new TableColumn<>(title);
        c.setPrefWidth(width);
        c.setCellValueFactory(d -> new SimpleStringProperty(mapper.apply(d.getValue())));
        return c;
    }

    private static Button btn(String text, String styleClass, javafx.event.EventHandler<javafx.event.ActionEvent> h) {
        Button b = new Button(text);
        b.getStyleClass().add(styleClass);
        b.setOnAction(h);
        return b;
    }

    private static VBox kpiTile(String title, Label val) {
        VBox box = new VBox(2);
        box.getStyleClass().add("card");
        box.setPadding(new Insets(8, 12, 8, 12));
        HBox.setHgrow(box, Priority.ALWAYS);
        Label t = new Label(title);
        t.setStyle("-fx-text-fill: #91A6BF; -fx-font-size: 10px; -fx-font-weight: bold;");
        box.getChildren().addAll(t, val);
        return box;
    }

    private static Label kpiVal(String init) {
        Label l = new Label(init);
        l.setStyle("-fx-text-fill: #EDF6FF; -fx-font-size: 17px; -fx-font-weight: bold;");
        return l;
    }

    private static String fmt(double v, int dec) {
        return Double.isFinite(v) ? String.format(Locale.US, "%." + dec + "f", v) : "-";
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
