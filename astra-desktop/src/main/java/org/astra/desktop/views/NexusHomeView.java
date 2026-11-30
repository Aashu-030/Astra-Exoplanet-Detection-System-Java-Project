package org.astra.desktop.views;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import org.astra.desktop.AstraVersion;
import org.astra.desktop.brand.ElysianBrand;
import org.astra.desktop.orbital.GlobalAstronomicalSearchService;
import org.astra.desktop.orbital.OrbitalPlanetModel;

import java.util.*;
import java.util.function.Consumer;

/**
 * ASTRA NEXUS — Dedicated Flagship Research Homepage (Phase 6G AETHER).
 * Serves as the unified gateway to all ASTRA scientific divisions, universal astronomical search,
 * live PostgreSQL &amp; HORIZON research metrics, procedural workspace cards, and persisted recent activity.
 */
public class NexusHomeView extends ScrollPane {

    private final GlobalAstronomicalSearchService searchService = new GlobalAstronomicalSearchService();
    private final TextField universalSearchField = new TextField();
    private final VBox searchResultsBox = new VBox(6);
    private final HBox recentSearchChips = new HBox(6);
    private final LinkedList<String> recentSearches = new LinkedList<>();

    private final Label dbStatusBadge = new Label("PostgreSQL: Checking...");
    private final Label starsMetricVal = metricValue("—", "#D97706");
    private final Label starsMetricSub = metricSub("Querying stellar_sources...");
    private final Label planetsMetricVal = metricValue("6,470", "#A78BFA");
    private final Label obsMetricVal = metricValue("7 Missions", "#FB923C");
    private final Label analysesMetricVal = metricValue("—", "#34D399");
    private final Label storageMetricVal = metricValue("—", "#22D3EE");

    private final VBox recentActivityList = new VBox(6);

    private Consumer<String> onNavigateWorkspace;
    private Consumer<OrbitalPlanetModel> onOpenPlanetInOrbital;
    private Consumer<String> onSearchObservatory;
    private Consumer<String> onSearchSpectra;
    private Runnable onRandomWorld;

    public NexusHomeView() {
        setFitToWidth(true);
        setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        VBox page = new VBox(20);
        page.setPadding(new Insets(22, 28, 28, 28));
        page.setStyle("-fx-background-color: transparent;");

        page.getChildren().addAll(
                buildHeroSection(),
                buildLiveMetricsRow(),
                buildWorkspaceCardsSection(),
                buildRecentActivitySection()
        );
        setContent(page);

        // Seed recent searches with genuine high-interest scientific targets
        for (String q : List.of("Kepler-10 b", "WASP-39 b", "TRAPPIST-1 e", "K2-18 b", "HIP 65426")) {
            recentSearches.add(q);
        }
        rebuildRecentSearchChips();
    }

    public void setOnNavigateWorkspace(Consumer<String> handler) {
        this.onNavigateWorkspace = handler;
    }

    public void setOnOpenPlanetInOrbital(Consumer<OrbitalPlanetModel> handler) {
        this.onOpenPlanetInOrbital = handler;
    }

    public void setOnSearchObservatory(Consumer<String> handler) {
        this.onSearchObservatory = handler;
    }

    public void setOnSearchSpectra(Consumer<String> handler) {
        this.onSearchSpectra = handler;
    }

    public void setOnRandomWorld(Runnable handler) {
        this.onRandomWorld = handler;
    }

    public void updateLiveTelemetry(
            long stellarSources,
            int catalogExoplanets,
            int savedAnalyses,
            int candidateCount,
            String ssdFreeSummary,
            boolean dbOnline,
            List<String> recentItems
    ) {
        if (dbOnline) {
            dbStatusBadge.setText("PostgreSQL 16 Connected");
            dbStatusBadge.getStyleClass().setAll("badge-success");
            starsMetricVal.setText(String.format(Locale.US, "%,d", stellarSources));
            String ingState = org.astra.storage.HorizonStandaloneIngestor.resolveEffectiveState(
                    org.astra.storage.HorizonStandaloneIngestor.loadStatus());
            String shortState = ingState.contains("(") ? ingState.substring(0, ingState.indexOf('(')).trim() : ingState;
            starsMetricSub.setText("Expandable Catalog (Ceiling: 50M) • " + shortState);
        } else {
            dbStatusBadge.setText("PostgreSQL Offline (Local Cache Active)");
            dbStatusBadge.getStyleClass().setAll("badge-warning");
            starsMetricVal.setText("Offline");
            starsMetricSub.setText("Connect PostgreSQL for 10M+ index");
        }
        planetsMetricVal.setText(String.format(Locale.US, "%,d", catalogExoplanets));
        analysesMetricVal.setText(savedAnalyses + " / " + candidateCount);
        storageMetricVal.setText(ssdFreeSummary != null && !ssdFreeSummary.isBlank() ? ssdFreeSummary : "Unavailable");

        recentActivityList.getChildren().clear();
        if (recentItems == null || recentItems.isEmpty()) {
            Label empty = new Label("No persisted sessions yet. Run a Kepler/TESS transit analysis or explore a world in ASTRA ORBITAL to record research activity.");
            empty.setWrapText(true);
            empty.setStyle("-fx-text-fill: #8E9BAE; -fx-font-size: 12px;");
            recentActivityList.getChildren().add(empty);
        } else {
            for (String item : recentItems) {
                HBox row = new HBox(10);
                row.setAlignment(Pos.CENTER_LEFT);
                row.setPadding(new Insets(8, 12, 8, 12));
                row.setStyle("-fx-background-color: #0E1119; -fx-background-radius: 7; -fx-border-color: #1C2230; -fx-border-radius: 7;");
                Label dot = new Label("●");
                dot.setStyle("-fx-text-fill: #818CF8; -fx-font-size: 9px;");
                Label lbl = new Label(item);
                lbl.setStyle("-fx-text-fill: #E2E8F0; -fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11.5px;");
                row.getChildren().addAll(dot, lbl);
                recentActivityList.getChildren().add(row);
            }
        }
    }

    private VBox buildHeroSection() {
        VBox hero = new VBox(14);
        hero.setPadding(new Insets(24, 26, 22, 26));
        hero.setStyle("-fx-background-color: rgba(9, 11, 18, 0.84);"
                + "-fx-background-radius: 14; -fx-border-color: #2C3443; -fx-border-radius: 14; -fx-border-width: 1;");

        HBox topRow = new HBox(16);
        topRow.setAlignment(Pos.CENTER_LEFT);

        Node wordmark = ElysianBrand.createWordmark(ElysianBrand.Division.GENERAL, 235);
        Label nexusSub = new Label("NEXUS  •  YOUR GATEWAY TO THE UNIVERSE");
        nexusSub.setStyle("-fx-font-family: 'Space Grotesk', sans-serif; -fx-font-size: 12.5px; "
                + "-fx-font-weight: bold; -fx-text-fill: #C4B5FD; -fx-letter-spacing: 2.0px;");
        Label formal = new Label(AstraVersion.FORMAL_NAME);
        formal.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #8E9BAE;");

        VBox brandBlock = new VBox(5, wordmark, nexusSub, formal);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label versionBadge = new Label(AstraVersion.SIDEBAR_VERSION_BADGE);
        versionBadge.getStyleClass().add("badge-violet");
        dbStatusBadge.getStyleClass().add("badge-info");
        VBox statusCol = new VBox(6, versionBadge, dbStatusBadge);
        statusCol.setAlignment(Pos.CENTER_RIGHT);

        topRow.getChildren().addAll(brandBlock, spacer, statusCol);

        // Universal Astronomical Search Bar
        universalSearchField.setPromptText("Universal Astronomical Search: exoplanet, host star, Gaia DR3, TIC, KIC, EPIC, galaxy, nebula, or RA/Dec...");
        universalSearchField.setPrefHeight(40);
        universalSearchField.setStyle("-fx-background-color: #05070D; -fx-text-fill: #F5F7FA; "
                + "-fx-prompt-text-fill: #6D7A8E; -fx-border-color: #3B465E; -fx-border-radius: 9; "
                + "-fx-background-radius: 9; -fx-font-size: 13px; -fx-padding: 8 14;");
        HBox.setHgrow(universalSearchField, Priority.ALWAYS);
        universalSearchField.setOnAction(e -> executeUniversalSearch(universalSearchField.getText()));
        universalSearchField.textProperty().addListener((o, oldV, newV) -> {
            if (newV == null || newV.trim().length() < 2) {
                searchResultsBox.setVisible(false);
                searchResultsBox.setManaged(false);
            } else {
                executeUniversalSearch(newV);
            }
        });

        Button searchBtn = new Button("Search Universe");
        searchBtn.getStyleClass().add("btn-primary");
        searchBtn.setPrefHeight(40);
        searchBtn.setOnAction(e -> executeUniversalSearch(universalSearchField.getText()));

        Button randomBtn = new Button("Random World");
        randomBtn.getStyleClass().add("btn-secondary");
        randomBtn.setPrefHeight(40);
        randomBtn.setOnAction(e -> {
            if (onRandomWorld != null) onRandomWorld.run();
        });

        HBox searchRow = new HBox(10, universalSearchField, searchBtn, randomBtn);
        searchRow.setAlignment(Pos.CENTER_LEFT);

        searchResultsBox.setVisible(false);
        searchResultsBox.setManaged(false);
        searchResultsBox.setPadding(new Insets(10));
        searchResultsBox.setStyle("-fx-background-color: #05070D; -fx-background-radius: 9; -fx-border-color: #2C3443; -fx-border-radius: 9;");

        recentSearchChips.setAlignment(Pos.CENTER_LEFT);

        hero.getChildren().addAll(topRow, searchRow, recentSearchChips, searchResultsBox);
        return hero;
    }

    private void rebuildRecentSearchChips() {
        recentSearchChips.getChildren().clear();
        Label lbl = new Label("Quick Targets:");
        lbl.setStyle("-fx-text-fill: #6D7A8E; -fx-font-size: 11px;");
        recentSearchChips.getChildren().add(lbl);
        for (String q : recentSearches) {
            Button chip = new Button(q);
            chip.getStyleClass().add("btn-tertiary");
            chip.setStyle("-fx-padding: 3 10; -fx-font-size: 11px;");
            chip.setOnAction(e -> {
                universalSearchField.setText(q);
                executeUniversalSearch(q);
            });
            recentSearchChips.getChildren().add(chip);
        }
    }

    private void executeUniversalSearch(String rawQuery) {
        String q = rawQuery == null ? "" : rawQuery.trim();
        if (q.isEmpty()) {
            searchResultsBox.setVisible(false);
            searchResultsBox.setManaged(false);
            return;
        }
        if (!recentSearches.contains(q) && q.length() >= 3) {
            recentSearches.addFirst(q);
            while (recentSearches.size() > 6) recentSearches.removeLast();
            rebuildRecentSearchChips();
        }
        org.astra.desktop.runtime.AstraTaskManager.getInstance().submitLatest(
                org.astra.desktop.runtime.AstraTaskManager.Category.SEARCH,
                "nexus-universal-search",
                "Search " + q,
                gen -> {
            if (searchService.getLocalCatalog().isEmpty()) {
                try {
                    var records = new org.astra.astronomy.skyvision.SkyVisionCatalogClient().getAllCatalogRecords(false);
                    if (records != null) {
                        searchService.setLocalCatalog(records);
                    }
                } catch (Exception ignored) {
                }
            }
            if (!org.astra.desktop.runtime.AstraTaskManager.getInstance().isLatest("nexus-universal-search", gen)) return;
            List<GlobalAstronomicalSearchService.SearchResultItem> localMatches = searchService.searchSync(q, 5);
            if (!org.astra.desktop.runtime.AstraTaskManager.getInstance().isLatest("nexus-universal-search", gen)) return;
            Platform.runLater(() -> {
                if (!org.astra.desktop.runtime.AstraTaskManager.getInstance().isLatest("nexus-universal-search", gen)) return;
                searchResultsBox.getChildren().clear();
                Label localHdr = new Label("LOCAL CATALOG & POSTGRESQL MATCHES (" + localMatches.size() + ")");
                localHdr.setStyle("-fx-text-fill: #34D399; -fx-font-size: 10.5px; -fx-font-weight: bold;");
                searchResultsBox.getChildren().add(localHdr);

                if (localMatches.isEmpty()) {
                    Label none = new Label("No direct local exoplanet catalog match for \"" + q + "\".");
                    none.setStyle("-fx-text-fill: #8E9BAE; -fx-font-size: 11.5px;");
                    searchResultsBox.getChildren().add(none);
                } else {
                    for (GlobalAstronomicalSearchService.SearchResultItem r : localMatches) {
                        HBox row = new HBox(10);
                        row.setAlignment(Pos.CENTER_LEFT);
                        row.setPadding(new Insets(6, 10, 6, 10));
                        row.setStyle("-fx-background-color: #0E1119; -fx-background-radius: 6;");
                        Label name = new Label(r.displayName());
                        name.setStyle("-fx-text-fill: #F5F7FA; -fx-font-weight: bold; -fx-font-size: 12px;");
                        Label meta = new Label(r.subtitle() + "  [" + r.category() + "]");
                        meta.setStyle("-fx-text-fill: #94A3B8; -fx-font-size: 11px;");
                        Region sp = new Region();
                        HBox.setHgrow(sp, Priority.ALWAYS);
                        Button openOrb = new Button("Open in ORBITAL");
                        openOrb.getStyleClass().add("btn-accent-violet");
                        openOrb.setStyle("-fx-padding: 4 10; -fx-font-size: 11px;");
                        openOrb.setOnAction(e -> {
                            if (r.planetModel() != null && onOpenPlanetInOrbital != null) {
                                onOpenPlanetInOrbital.accept(r.planetModel());
                            }
                        });
                        row.getChildren().addAll(name, meta, sp, openOrb);
                        searchResultsBox.getChildren().add(row);
                    }
                }

                // Remote archive & cross-workspace dispatch row
                Label remoteHdr = new Label("LIVE ARCHIVE & WORKSPACE DISCOVERY");
                remoteHdr.setStyle("-fx-text-fill: #FB923C; -fx-font-size: 10.5px; -fx-font-weight: bold; -fx-padding: 4 0 0 0;");
                Button obsBtn = new Button("Search JWST / Hubble / TESS Archives for \"" + q + "\"");
                obsBtn.getStyleClass().add("btn-coral");
                obsBtn.setStyle("-fx-padding: 5 12; -fx-font-size: 11.5px;");
                obsBtn.setOnAction(e -> {
                    if (onSearchObservatory != null) onSearchObservatory.accept(q);
                });
                Button specBtn = new Button("Inspect Spectroscopy for \"" + q + "\"");
                specBtn.getStyleClass().add("btn-secondary");
                specBtn.setStyle("-fx-padding: 5 12; -fx-font-size: 11.5px;");
                specBtn.setOnAction(e -> {
                    if (onSearchSpectra != null) onSearchSpectra.accept(q);
                });
                HBox remoteRow = new HBox(8, obsBtn, specBtn);
                searchResultsBox.getChildren().addAll(remoteHdr, remoteRow);

                searchResultsBox.setVisible(true);
                searchResultsBox.setManaged(true);
            });
        });
    }

    private FlowPane buildLiveMetricsRow() {
        FlowPane grid = new FlowPane(12, 12);
        grid.setPrefWrapLength(1100);
        grid.getChildren().addAll(
                metricCard("INDEXED STELLAR RECORDS", starsMetricVal, starsMetricSub, "#D97706"),
                metricCard("CATALOGED EXOPLANETS", planetsMetricVal, metricSub("NASA Exoplanet Archive pscomppars"), "#A78BFA"),
                metricCard("SUPPORTED OBSERVATORIES", obsMetricVal, metricSub("JWST · HST · TESS · Kepler · K2 · Gaia · DSS2"), "#FB923C"),
                metricCard("SAVED ANALYSES / CANDIDATES", analysesMetricVal, metricSub("Persisted PostgreSQL Research Archive"), "#34D399"),
                metricCard("STORAGE & SSD HEADROOM", storageMetricVal, metricSub("25 GiB Ceiling · 15 GiB Reserve Guard"), "#22D3EE")
        );
        return grid;
    }

    private VBox buildWorkspaceCardsSection() {
        Label heading = new Label("ASTRA SCIENTIFIC DIVISIONS");
        heading.setStyle("-fx-font-family: 'Space Grotesk', sans-serif; -fx-font-size: 13px; "
                + "-fx-font-weight: bold; -fx-text-fill: #CBD5E1; -fx-letter-spacing: 1.4px;");

        FlowPane cards = new FlowPane(14, 14);
        cards.setPrefWrapLength(1140);
        cards.getChildren().addAll(
                workspaceCard("ASTRA ORBITAL", "WORLDS BEYOND OUR OWN",
                        "Interactive 3D procedural planets, stellar systems, transit simulations, and 3D star atlas.",
                        "#A78BFA", "Explore Worlds", "orbital", drawMiniPlanet()),
                workspaceCard("ASTRA OBSERVATORY", "A WINDOW INTO THE UNIVERSE",
                        "Search JWST, Hubble, TESS, Kepler & DSS2 archives with scientific FITS inspection.",
                        "#FB923C", "Search Archives", "observatory", drawMiniTelescope()),
                workspaceCard("ASTRA SPECTRA", "DECODING THE LANGUAGE OF LIGHT",
                        "Transmission, emission & 1D FITS spectra with uncertainty bars and molecular references.",
                        "#22D3EE", "Explore Spectra", "spectra", drawMiniSpectrum()),
                workspaceCard("ASTRA HORIZON", "BEYOND THE KNOWN",
                        "10M+ deduplicated PostgreSQL stellar catalog, quota guard, and ML benchmark telemetry.",
                        "#D97706", "Open Catalog", "horizon", drawMiniStarfield()),
                workspaceCard("ASTRA PRECISION", "DISCOVERY THROUGH SCIENCE",
                        "Full Kepler/TESS photometric transit detection, BLS periodograms, and limb-darkened fitting.",
                        "#34D399", "New Analysis", "precision", drawMiniLightCurve()),
                workspaceCard("ASTRA SKY VISION", "REVEAL THE UNSEEN",
                        "WCS-verified telescope image analysis and in-field confirmed exoplanet host matching.",
                        "#6366F1", "Import Image", "skyvision", drawMiniWcsField()),
                workspaceCard("ASTRA SURVEY INTELLIGENCE", "DISCOVER WHAT LIES BEYOND",
                        "Autonomous wide-field stellar discovery, batch telemetry retrieval, and candidate vetting.",
                        "#14B8A6", "Launch Survey", "survey", drawMiniSurveyGrid()),
                workspaceCard("ASTRA RESEARCH ARCHIVE", "PRESERVING DISCOVERY",
                        "Persisted PostgreSQL sessions, candidate library, comparisons, and PDF report exports.",
                        "#D4AF77", "Resume Research", "archive", drawMiniArchive())
        );
        return new VBox(10, heading, cards);
    }

    private VBox buildRecentActivitySection() {
        Label heading = new Label("RECENT RESEARCH ACTIVITY");
        heading.setStyle("-fx-font-family: 'Space Grotesk', sans-serif; -fx-font-size: 13px; "
                + "-fx-font-weight: bold; -fx-text-fill: #CBD5E1; -fx-letter-spacing: 1.4px;");
        VBox card = new VBox(10, heading, recentActivityList);
        card.setPadding(new Insets(16));
        card.setStyle("-fx-background-color: #090B12; -fx-background-radius: 12; -fx-border-color: #1C2230; -fx-border-radius: 12;");
        return card;
    }

    private VBox workspaceCard(String title, String tagline, String desc, String accent, String actionLabel, String targetKey, Canvas art) {
        VBox card = new VBox(10);
        card.setPrefWidth(272);
        card.setMinWidth(240);
        card.setPadding(new Insets(14));
        card.setStyle("-fx-background-color: #090B12; -fx-background-radius: 12; "
                + "-fx-border-color: #1C2230; -fx-border-radius: 12; -fx-border-width: 1; -fx-cursor: hand;");

        StackPane artFrame = new StackPane(art);
        artFrame.setPrefHeight(78);
        artFrame.setMaxHeight(78);
        artFrame.setStyle("-fx-background-color: #05070D; -fx-background-radius: 8; -fx-border-color: " + accent + "44; -fx-border-radius: 8;");

        Label t = new Label(title);
        t.setStyle("-fx-font-family: 'Space Grotesk', sans-serif; -fx-font-size: 13.5px; -fx-font-weight: bold; -fx-text-fill: " + accent + ";");
        Label tag = new Label(tagline);
        tag.setStyle("-fx-font-size: 9.5px; -fx-text-fill: #8E9BAE; -fx-letter-spacing: 1.1px;");
        Label d = new Label(desc);
        d.setWrapText(true);
        d.setPrefHeight(48);
        d.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #CBD5E1;");

        Button actBtn = new Button(actionLabel + " →");
        actBtn.setMaxWidth(Double.MAX_VALUE);
        actBtn.setStyle("-fx-background-color: " + accent + "22; -fx-text-fill: " + accent + "; "
                + "-fx-border-color: " + accent + "66; -fx-border-radius: 7; -fx-background-radius: 7; -fx-font-weight: bold; -fx-padding: 6 12;");
        actBtn.setOnAction(e -> {
            if (onNavigateWorkspace != null) onNavigateWorkspace.accept(targetKey);
        });
        card.setOnMouseClicked(e -> {
            if (onNavigateWorkspace != null) onNavigateWorkspace.accept(targetKey);
        });

        card.getChildren().addAll(artFrame, t, tag, d, actBtn);
        return card;
    }

    private VBox metricCard(String label, Label value, Label sub, String accent) {
        VBox box = new VBox(4);
        box.setPrefWidth(212);
        box.setMinWidth(185);
        box.setPadding(new Insets(12, 14, 12, 14));
        box.setStyle("-fx-background-color: #090B12; -fx-background-radius: 10; "
                + "-fx-border-color: #1C2230; -fx-border-width: 1 1 1 3; -fx-border-radius: 10; "
                + "-fx-border-style: solid; -fx-border-insets: 0; "
                + "-fx-border-color: #1C2230 #1C2230 #1C2230 " + accent + ";");
        Label l = new Label(label);
        l.setStyle("-fx-font-size: 10px; -fx-font-weight: bold; -fx-text-fill: #8E9BAE;");
        box.getChildren().addAll(l, value, sub);
        return box;
    }

    private static Label metricValue(String txt, String color) {
        Label l = new Label(txt);
        l.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 19px; -fx-font-weight: bold; -fx-text-fill: " + color + ";");
        return l;
    }

    private static Label metricSub(String txt) {
        Label l = new Label(txt);
        l.setStyle("-fx-font-size: 10.5px; -fx-text-fill: #6D7A8E;");
        return l;
    }

    // --- Original Procedural Local Vector/Canvas Thumbnails (Zero Network Dependency) ---

    private Canvas drawMiniPlanet() {
        Canvas c = new Canvas(240, 74);
        GraphicsContext g = c.getGraphicsContext2D();
        g.setFill(Color.web("#05070D"));
        g.fillRect(0, 0, 240, 74);
        Random r = new Random(11L);
        g.setFill(Color.rgb(220, 230, 255, 0.45));
        for (int i = 0; i < 32; i++) g.fillOval(r.nextDouble() * 240, r.nextDouble() * 74, 1.3, 1.3);
        RadialGradient rg = new RadialGradient(0, 0, 108, 30, 32, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#E0C3FC")), new Stop(0.55, Color.web("#7C3AED")), new Stop(1, Color.web("#110A24")));
        g.setFill(rg);
        g.fillOval(92, 10, 54, 54);
        g.setStroke(Color.rgb(244, 114, 182, 0.55));
        g.setLineWidth(2.0);
        g.strokeOval(66, 30, 106, 16);
        return c;
    }

    private Canvas drawMiniTelescope() {
        Canvas c = new Canvas(240, 74);
        GraphicsContext g = c.getGraphicsContext2D();
        g.setFill(Color.web("#05070D"));
        g.fillRect(0, 0, 240, 74);
        // Hexagonal JWST-inspired mirror array silhouette
        double cx = 120, cy = 37, rad = 11;
        g.setStroke(Color.web("#FB923C"));
        g.setFill(Color.rgb(251, 146, 60, 0.22));
        double[][] offsets = {{0, 0}, {19, 0}, {-19, 0}, {9.5, -16}, {-9.5, -16}, {9.5, 16}, {-9.5, 16}};
        for (double[] o : offsets) drawHex(g, cx + o[0], cy + o[1], rad);
        return c;
    }

    private static void drawHex(GraphicsContext g, double cx, double cy, double r) {
        double[] xs = new double[6], ys = new double[6];
        for (int i = 0; i < 6; i++) {
            double a = Math.toRadians(60 * i - 30);
            xs[i] = cx + r * Math.cos(a);
            ys[i] = cy + r * Math.sin(a);
        }
        g.fillPolygon(xs, ys, 6);
        g.strokePolygon(xs, ys, 6);
    }

    private Canvas drawMiniSpectrum() {
        Canvas c = new Canvas(240, 74);
        GraphicsContext g = c.getGraphicsContext2D();
        g.setFill(Color.web("#05070D"));
        g.fillRect(0, 0, 240, 74);
        LinearGradient lg = new LinearGradient(0, 0, 240, 0, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#22D3EE")), new Stop(0.5, Color.web("#A78BFA")), new Stop(1, Color.web("#F472B6")));
        g.setStroke(lg);
        g.setLineWidth(1.6);
        double[] pts = {48, 44, 46, 34, 42, 47, 45, 22, 26, 40, 44, 32, 46};
        for (int i = 0; i < pts.length; i++) {
            double x = 18 + i * 17;
            double y = pts[i];
            g.setStroke(Color.rgb(34, 211, 238, 0.45));
            g.strokeLine(x, y - 8, x, y + 8);
            g.setFill(Color.web("#22D3EE"));
            g.fillOval(x - 2.5, y - 2.5, 5, 5);
        }
        return c;
    }

    private Canvas drawMiniStarfield() {
        Canvas c = new Canvas(240, 74);
        GraphicsContext g = c.getGraphicsContext2D();
        g.setFill(Color.web("#05070D"));
        g.fillRect(0, 0, 240, 74);
        Random r = new Random(99L);
        for (int i = 0; i < 95; i++) {
            double x = r.nextDouble() * 240;
            double y = 37 + r.nextGaussian() * 14;
            g.setFill(i % 5 == 0 ? Color.web("#FBBF24", 0.85) : Color.rgb(254, 243, 199, 0.45));
            double s = 1.0 + r.nextDouble() * 1.8;
            g.fillOval(x, y, s, s);
        }
        return c;
    }

    private Canvas drawMiniLightCurve() {
        Canvas c = new Canvas(240, 74);
        GraphicsContext g = c.getGraphicsContext2D();
        g.setFill(Color.web("#05070D"));
        g.fillRect(0, 0, 240, 74);
        g.setStroke(Color.web("#34D399"));
        g.setLineWidth(2.0);
        g.strokeLine(16, 24, 92, 24);
        g.strokeLine(92, 24, 102, 54);
        g.strokeLine(102, 54, 138, 54);
        g.strokeLine(138, 54, 148, 24);
        g.strokeLine(148, 24, 224, 24);
        Random r = new Random(7L);
        g.setFill(Color.rgb(52, 211, 153, 0.55));
        for (int x = 18; x <= 222; x += 6) {
            double base = (x >= 100 && x <= 140) ? 54 : 24;
            g.fillOval(x - 1.5, base + r.nextGaussian() * 3.2 - 1.5, 3, 3);
        }
        return c;
    }

    private Canvas drawMiniWcsField() {
        Canvas c = new Canvas(240, 74);
        GraphicsContext g = c.getGraphicsContext2D();
        g.setFill(Color.web("#05070D"));
        g.fillRect(0, 0, 240, 74);
        g.setStroke(Color.rgb(99, 102, 241, 0.35));
        for (int x = 40; x < 240; x += 40) g.strokeLine(x, 0, x, 74);
        for (int y = 24; y < 74; y += 24) g.strokeLine(0, y, 240, y);
        g.setStroke(Color.web("#93C5FD"));
        g.strokeOval(106, 23, 28, 28);
        g.setFill(Color.web("#FFFFFF"));
        g.fillOval(118, 35, 4, 4);
        return c;
    }

    private Canvas drawMiniSurveyGrid() {
        Canvas c = new Canvas(240, 74);
        GraphicsContext g = c.getGraphicsContext2D();
        g.setFill(Color.web("#05070D"));
        g.fillRect(0, 0, 240, 74);
        g.setStroke(Color.rgb(20, 184, 166, 0.55));
        g.strokeOval(88, 7, 60, 60);
        g.strokeLine(118, 3, 118, 71);
        g.strokeLine(84, 37, 152, 37);
        g.setFill(Color.web("#FACC15"));
        g.fillOval(126, 24, 5, 5);
        g.fillOval(104, 44, 4, 4);
        return c;
    }

    private Canvas drawMiniArchive() {
        Canvas c = new Canvas(240, 74);
        GraphicsContext g = c.getGraphicsContext2D();
        g.setFill(Color.web("#05070D"));
        g.fillRect(0, 0, 240, 74);
        g.setFill(Color.rgb(212, 175, 119, 0.20));
        g.setStroke(Color.web("#D4AF77"));
        for (int i = 0; i < 3; i++) {
            g.fillRoundRect(34 + i * 10, 14 + i * 16, 156, 12, 4, 4);
            g.strokeRoundRect(34 + i * 10, 14 + i * 16, 156, 12, 4, 4);
        }
        return c;
    }
}
