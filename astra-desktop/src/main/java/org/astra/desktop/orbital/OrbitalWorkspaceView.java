package org.astra.desktop.orbital;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.astra.astronomy.skyvision.SkyVisionCatalogClient;
import org.astra.desktop.state.AstraState;

import org.astra.desktop.runtime.WorkspaceLifecycle;

import java.io.File;
import java.util.*;
import java.util.function.Supplier;

/**
 * Main ASTRA ORBITAL Workspace uniting:
 * <ul>
 *     <li>3D Planet Explorer + Scientific Info Panel</li>
 *     <li>Interactive Stellar System Simulator</li>
 *     <li>Interactive Transit Simulation (LimbDarkenedTransitModel)</li>
 *     <li>Planet Comparison Lab</li>
 *     <li>Interactive 3D Star Atlas</li>
 *     <li>Global Search, Random World Discovery, Favorites, History, and Presentation Mode</li>
 * </ul>
 */
public class OrbitalWorkspaceView extends BorderPane implements WorkspaceLifecycle {

    private final GlobalAstronomicalSearchService searchService = new GlobalAstronomicalSearchService();
    private final OrbitalPlanetView3D planetView3D = new OrbitalPlanetView3D(true);
    private final PlanetaryInfoPanel infoPanel = new PlanetaryInfoPanel();
    private final StellarSystemSimulatorView systemView = new StellarSystemSimulatorView(searchService);
    private final InteractiveTransitSimulatorView transitView;
    private final PlanetComparisonLabView comparisonView = new PlanetComparisonLabView(searchService);
    private final StarAtlas3DView starAtlasView = new StarAtlas3DView(searchService);
    private final AmbientSpaceAudio ambientAudio = new AmbientSpaceAudio();

    private final TabPane tabs = new TabPane();
    private final Tab tabExplorer = new Tab("3D Planet Explorer");
    private final Tab tabSystem = new Tab("Stellar System Simulator");
    private final Tab tabTransit = new Tab("Transit Simulation");
    private final Tab tabCompare = new Tab("Comparison Lab");
    private final Tab tabAtlas = new Tab("3D Star Atlas");
    private final Tab tabAtmosphere = new Tab("Atmosphere");

    private final OrbitalPlanetView3D atmoView3D = new OrbitalPlanetView3D(false);
    private final Label atmoStatusLabel = new Label("No atmospheric measurements available.");
    private final TextArea atmoDetailsArea = new TextArea();
    private final org.astra.astronomy.spectra.SpectraArchiveService spectraService =
            new org.astra.astronomy.spectra.SpectraArchiveService();
    private java.util.function.Consumer<String> onOpenSpectra;
    private java.util.function.Consumer<String> onOpenObservatory;

    private final Button backBtn = new Button("← Back");
    private final Button forwardBtn = new Button("Forward →");
    private final TextField globalSearchField = new TextField();
    private final ContextMenu searchPopup = new ContextMenu();
    private final ComboBox<RandomWorldDiscovery.FilterPreset> randomFilterBox = new ComboBox<>();
    private final ComboBox<String> favoritesBox = new ComboBox<>();
    private final ComboBox<String> recentBox = new ComboBox<>();
    private final ToggleButton audioToggle = new ToggleButton("Audio: Off");
    private final ToggleButton infoToggle = new ToggleButton("Info Panel");
    private final Button presentationBtn = new Button("Presentation Mode");

    private final Deque<OrbitalPlanetModel> backStack = new ArrayDeque<>();
    private final Deque<OrbitalPlanetModel> forwardStack = new ArrayDeque<>();
    private final Deque<String> recentPlanetNames = new ArrayDeque<>(12);
    private OrbitalPlanetModel activePlanet;

    private final Supplier<Stage> stageSupplier;
    private final AstraState astraState;
    private Stage presentationStage;
    private Timeline presentationTimeline;

    private boolean catalogInitialized = false;

    public OrbitalWorkspaceView(AstraState state, Supplier<Stage> stageSupplier) {
        this.astraState = state;
        this.stageSupplier = stageSupplier;
        this.transitView = new InteractiveTransitSimulatorView(state);

        setStyle("-fx-background-color: #05070D;");
        buildTopToolbar();
        buildTabs();
        wireCallbacks();
        // Lazy initialization: defer catalog & initial 3D texture synthesis until ORBITAL is activated (Phase 7)
    }

    private void buildTopToolbar() {
        backBtn.getStyleClass().add("btn-secondary");
        backBtn.setDisable(true);
        backBtn.setOnAction(e -> navigateBack());

        forwardBtn.getStyleClass().add("btn-secondary");
        forwardBtn.setDisable(true);
        forwardBtn.setOnAction(e -> navigateForward());

        globalSearchField.setPromptText("Global Search: planet, host, Gaia DR3, TIC, KIC... (Ctrl+K)");
        globalSearchField.setPrefWidth(310);
        globalSearchField.textProperty().addListener((obs, oldV, newV) -> triggerDebouncedSearch(newV));

        randomFilterBox.getItems().setAll(RandomWorldDiscovery.FilterPreset.values());
        randomFilterBox.setValue(RandomWorldDiscovery.FilterPreset.ANY);
        Button randomBtn = new Button("Random World");
        randomBtn.getStyleClass().add("btn-primary");
        randomBtn.setOnAction(e -> RandomWorldDiscovery
                .pickRandom(searchService.getLocalCatalog(), randomFilterBox.getValue())
                .ifPresent(this::explorePlanet));

        favoritesBox.setPromptText("Favorites ★");
        favoritesBox.setOnAction(e -> {
            String sel = favoritesBox.getValue();
            if (sel != null && !sel.isBlank()) {
                searchService.findExactPlanet(sel).ifPresent(this::explorePlanet);
            }
        });

        recentBox.setPromptText("Recent");
        recentBox.setOnAction(e -> {
            String sel = recentBox.getValue();
            if (sel != null && !sel.isBlank()) {
                searchService.findExactPlanet(sel).ifPresent(this::explorePlanet);
            }
        });

        Button screenshotBtn = new Button("Screenshot");
        screenshotBtn.getStyleClass().add("btn-secondary");
        screenshotBtn.setOnAction(e -> exportActiveScreenshot());

        infoToggle.setSelected(true);
        infoToggle.getStyleClass().add("btn-secondary");
        infoToggle.setOnAction(e -> updateInfoPanelVisibility());

        audioToggle.setSelected(false);
        audioToggle.getStyleClass().add("btn-secondary");
        audioToggle.setOnAction(e -> {
            boolean on = audioToggle.isSelected();
            audioToggle.setText(on ? "Audio: On" : "Audio: Off");
            ambientAudio.setEnabled(on);
            savePrefs();
        });

        presentationBtn.getStyleClass().add("btn-primary");
        presentationBtn.setOnAction(e -> launchPresentationMode());

        FlowPane topBar = new FlowPane(6, 4,
                backBtn, forwardBtn, globalSearchField,
                randomFilterBox, randomBtn, favoritesBox, recentBox,
                infoToggle, screenshotBtn, audioToggle, presentationBtn
        );
        topBar.setPadding(new Insets(5, 10, 5, 10));
        topBar.setAlignment(Pos.CENTER_LEFT);
        topBar.setStyle("-fx-background-color: rgba(9,11,18,0.96); -fx-border-color: rgba(44,52,67,0.75); -fx-border-width: 0 0 1 0;");
        setTop(topBar);
    }

    private void buildTabs() {
        BorderPane explorerPane = new BorderPane(planetView3D);
        explorerPane.setMinSize(0, 0);
        planetView3D.setMinSize(0, 0);
        explorerPane.setRight(infoPanel);
        BorderPane.setMargin(infoPanel, new Insets(8));

        tabExplorer.setContent(explorerPane);
        tabSystem.setContent(systemView);
        tabTransit.setContent(transitView);
        tabCompare.setContent(comparisonView);
        tabAtlas.setContent(starAtlasView);
        tabAtmosphere.setContent(buildAtmosphereTab());

        for (Tab t : List.of(tabExplorer, tabSystem, tabTransit, tabCompare, tabAtlas, tabAtmosphere)) {
            t.setClosable(false);
        }

        tabs.getTabs().addAll(tabExplorer, tabSystem, tabTransit, tabCompare, tabAtlas, tabAtmosphere);
        tabs.getSelectionModel().selectedItemProperty().addListener((o, oldT, newT) -> {
            if (newT == tabAtlas) {
                starAtlasView.reloadAtlas();
            }
        });
        setCenter(tabs);
    }

    private void wireCallbacks() {
        infoPanel.setActions(
                m -> {
                    systemView.loadSystem(m.hostName());
                    tabs.getSelectionModel().select(tabSystem);
                },
                m -> {
                    transitView.loadFromPlanet(m);
                    tabs.getSelectionModel().select(tabTransit);
                },
                m -> {
                    comparisonView.setCompareTarget(m);
                    tabs.getSelectionModel().select(tabCompare);
                },
                fav -> {
                    if (activePlanet != null) {
                        searchService.setFavorite(activePlanet.planetName(), fav);
                        refreshFavoritesBox();
                        savePrefs();
                    }
                }
        );

        systemView.setOnExplorePlanet(this::explorePlanet);
        starAtlasView.setOnExploreStar(this::explorePlanet);
        planetView3D.setFullscreenHandler(this::launchPresentationMode);
        planetView3D.setPresetChangeHandler(p -> savePrefs());

        sceneProperty().addListener((obs, oldS, newS) -> {
            if (newS != null) {
                newS.getAccelerators().put(new KeyCodeCombination(KeyCode.K, KeyCombination.CONTROL_DOWN),
                        () -> globalSearchField.requestFocus());
                newS.getAccelerators().put(new KeyCodeCombination(KeyCode.M, KeyCombination.CONTROL_DOWN),
                        () -> audioToggle.fire());
            }
        });
    }

    private void loadPreferencesAndCatalog() {
        OrbitalPreferences.PrefsData prefs = OrbitalPreferences.load();
        searchService.loadFavorites(prefs.favorites());
        recentPlanetNames.clear();
        recentPlanetNames.addAll(prefs.recentPlanets());
        refreshFavoritesBox();
        refreshRecentBox();
        try {
            planetView3D.setGraphicsPreset(ProceduralPlanetRenderer.GraphicsPreset.valueOf(prefs.graphicsPreset()));
        } catch (IllegalArgumentException ignored) {
        }
        if (astraState != null) {
            planetView3D.setReducedMotion(astraState.isReducedMotion() || prefs.reducedMotion());
            systemView.setReducedMotion(astraState.isReducedMotion() || prefs.reducedMotion());
            transitView.setReducedMotion(astraState.isReducedMotion() || prefs.reducedMotion());
        }

        Thread loader = new Thread(() -> {
            try {
                SkyVisionCatalogClient client = new SkyVisionCatalogClient();
                List<SkyVisionCatalogClient.CatalogPlanetRecord> records = client.getAllCatalogRecords(false);
                searchService.setLocalCatalog(records);
                Platform.runLater(() -> {
                    comparisonView.refreshSelectors();
                    OrbitalPlanetModel initial = searchService.findExactPlanet(prefs.lastPlanet())
                            .or(() -> searchService.findExactPlanet("TRAPPIST-1 e"))
                            .orElse(OrbitalPlanetModel.earthReference());
                    applyActivePlanet(initial);
                    systemView.loadSystem(initial.hostName());
                    transitView.loadFromPlanet(initial);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> explorePlanet(OrbitalPlanetModel.earthReference()));
            }
        }, "orbital-catalog-loader");
        loader.setDaemon(true);
        loader.start();
    }

    public void explorePlanet(OrbitalPlanetModel model) {
        if (model == null) {
            return;
        }
        if (activePlanet != null && !activePlanet.planetName().equals(model.planetName())) {
            backStack.push(activePlanet);
            forwardStack.clear();
        }
        applyActivePlanet(model);
        tabs.getSelectionModel().select(tabExplorer);
        savePrefs();
    }

    public void selectSubTab(int idx) {
        if (idx >= 0 && idx < tabs.getTabs().size()) {
            tabs.getSelectionModel().select(idx);
        }
    }

    public void openPlanetByName(String planetName) {
        searchService.findExactPlanet(planetName).ifPresentOrElse(
                this::explorePlanet,
                () -> explorePlanet(OrbitalPlanetModel.earthReference())
        );
    }

    private void applyActivePlanet(OrbitalPlanetModel model) {
        this.activePlanet = model;
        planetView3D.setPlanet(model);
        atmoView3D.setPlanet(model);
        updateAtmospherePanel(model);
        infoPanel.setPlanet(model, searchService.isFavorite(model.planetName()));
        if (!model.planetName().endsWith("(Reference)")) {
            recentPlanetNames.remove(model.planetName());
            recentPlanetNames.addFirst(model.planetName());
            while (recentPlanetNames.size() > 10) {
                recentPlanetNames.removeLast();
            }
            refreshRecentBox();
        }
        backBtn.setDisable(backStack.isEmpty());
        forwardBtn.setDisable(forwardStack.isEmpty());
    }

    private void navigateBack() {
        if (backStack.isEmpty()) {
            return;
        }
        if (activePlanet != null) {
            forwardStack.push(activePlanet);
        }
        applyActivePlanet(backStack.pop());
    }

    private void navigateForward() {
        if (forwardStack.isEmpty()) {
            return;
        }
        if (activePlanet != null) {
            backStack.push(activePlanet);
        }
        applyActivePlanet(forwardStack.pop());
    }

    private void updateInfoPanelVisibility() {
        BorderPane explorerPane = (BorderPane) tabExplorer.getContent();
        explorerPane.setRight(infoToggle.isSelected() ? infoPanel : null);
    }

    private void triggerDebouncedSearch(String query) {
        if (query == null || query.trim().length() < 2) {
            searchPopup.hide();
            return;
        }
        searchService.searchAsync(query, 10).thenAccept(results -> Platform.runLater(() -> {
            searchPopup.getItems().clear();
            if (results.isEmpty()) {
                MenuItem none = new MenuItem("No matching worlds or stars");
                none.setDisable(true);
                searchPopup.getItems().add(none);
            } else {
                for (GlobalAstronomicalSearchService.SearchResultItem item : results) {
                    MenuItem mi = new MenuItem("[" + item.category() + "] " + item.displayName() + " — " + item.subtitle());
                    mi.setOnAction(e -> {
                        searchService.recordRecentQuery(item.displayName());
                        globalSearchField.setText(item.displayName());
                        searchPopup.hide();
                        explorePlanet(item.planetModel());
                    });
                    searchPopup.getItems().add(mi);
                }
            }
            if (!searchPopup.isShowing() && globalSearchField.getScene() != null) {
                searchPopup.show(globalSearchField, javafx.geometry.Side.BOTTOM, 0, 2);
            }
        }));
    }

    private void refreshFavoritesBox() {
        favoritesBox.getItems().setAll(searchService.getFavorites());
    }

    private void refreshRecentBox() {
        recentBox.getItems().setAll(recentPlanetNames);
    }

    private void exportActiveScreenshot() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Export ASTRA ORBITAL Screenshot");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG Image", "*.png"));
        fc.setInitialFileName((activePlanet != null ? activePlanet.planetName().replaceAll("[^a-zA-Z0-9_-]", "_") : "orbital") + ".png");
        Stage owner = stageSupplier != null ? stageSupplier.get() : null;
        File f = fc.showSaveDialog(owner);
        if (f != null) {
            try {
                planetView3D.exportScreenshot(f.toPath());
            } catch (Exception ignored) {
            }
        }
    }

    private void launchPresentationMode() {
        if (presentationStage != null && presentationStage.isShowing()) {
            presentationStage.close();
            return;
        }
        OrbitalPlanetView3D tourView = new OrbitalPlanetView3D(false);
        tourView.setAutoRotate(true);

        List<String> tourTargets = List.of("TRAPPIST-1 e", "Kepler-11 b", "55 Cnc e", "HD 209458 b", "Kepler-186 f");
        List<OrbitalPlanetModel> models = new ArrayList<>();
        for (String name : tourTargets) {
            searchService.findExactPlanet(name).ifPresent(models::add);
        }
        if (models.isEmpty()) {
            models.add(activePlanet != null ? activePlanet : OrbitalPlanetModel.earthReference());
        }

        final int[] idx = {0};
        tourView.setPlanet(models.get(0));

        Label guideLabel = new Label("ASTRA ORBITAL PRESENTATION MODE  •  Press ESC to Exit  •  Offline Ready");
        guideLabel.setStyle("-fx-background-color: rgba(10,16,34,0.86); -fx-text-fill: #7dd3fc; "
                + "-fx-font-weight: bold; -fx-padding: 8 14; -fx-background-radius: 8;");

        Button prevBtn = new Button("← Previous World");
        Button nextBtn = new Button("Next World →");
        Button exitBtn = new Button("Exit Presentation (Esc)");
        prevBtn.getStyleClass().add("btn-secondary");
        nextBtn.getStyleClass().add("btn-secondary");
        exitBtn.getStyleClass().add("btn-primary");

        prevBtn.setOnAction(e -> {
            idx[0] = (idx[0] - 1 + models.size()) % models.size();
            tourView.setPlanet(models.get(idx[0]));
        });
        nextBtn.setOnAction(e -> {
            idx[0] = (idx[0] + 1) % models.size();
            tourView.setPlanet(models.get(idx[0]));
        });

        HBox controls = new HBox(10, guideLabel, prevBtn, nextBtn, exitBtn);
        controls.setAlignment(Pos.CENTER);
        controls.setPadding(new Insets(12));
        StackPane.setAlignment(controls, Pos.BOTTOM_CENTER);

        StackPane root = new StackPane(tourView, controls);
        Scene scene = new Scene(root, 1280, 760);
        presentationStage = new Stage();
        presentationStage.setTitle("ASTRA ORBITAL — Presentation Mode");
        presentationStage.setScene(scene);
        presentationStage.setFullScreen(true);

        Runnable closeAction = () -> {
            if (presentationTimeline != null) {
                presentationTimeline.stop();
            }
            presentationStage.close();
        };
        exitBtn.setOnAction(e -> closeAction.run());
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                closeAction.run();
            }
        });

        presentationTimeline = new Timeline(new KeyFrame(Duration.seconds(9), e -> {
            idx[0] = (idx[0] + 1) % models.size();
            tourView.setPlanet(models.get(idx[0]));
        }));
        presentationTimeline.setCycleCount(Timeline.INDEFINITE);
        presentationTimeline.play();
        presentationStage.show();
    }

    private void savePrefs() {
        OrbitalPreferences.save(
                astraState != null && astraState.isReducedMotion(),
                audioToggle.isSelected(),
                planetView3D.getGraphicsPreset().name(),
                activePlanet != null ? activePlanet.planetName() : "TRAPPIST-1 e",
                searchService.getFavorites(),
                recentPlanetNames
        );
    }

    public GlobalAstronomicalSearchService getSearchService() {
        return searchService;
    }

    public void setOnOpenSpectra(java.util.function.Consumer<String> handler) {
        this.onOpenSpectra = handler;
    }

    public void setOnOpenObservatory(java.util.function.Consumer<String> handler) {
        this.onOpenObservatory = handler;
    }

    public void triggerRandomWorld() {
        RandomWorldDiscovery.pickRandom(searchService.getLocalCatalog(), randomFilterBox.getValue())
                .ifPresent(this::explorePlanet);
    }

    private BorderPane buildAtmosphereTab() {
        VBox right = new VBox(10);
        right.setPrefWidth(390);
        right.setPadding(new Insets(12));
        right.getStyleClass().add("card-subtle");

        Label badge = new Label("ILLUSTRATIVE ATMOSPHERIC LAYER — NOT MEASURED CLOUD STRUCTURE");
        badge.getStyleClass().add("badge-warning");
        badge.setWrapText(true);

        atmoStatusLabel.setWrapText(true);
        atmoStatusLabel.setStyle("-fx-text-fill: #2DD4BF; -fx-font-weight: bold; -fx-font-size: 12px;");

        atmoDetailsArea.setEditable(false);
        atmoDetailsArea.setWrapText(true);
        VBox.setVgrow(atmoDetailsArea, Priority.ALWAYS);

        Button spectraBtn = new Button("Open in ASTRA SPECTRA →");
        spectraBtn.getStyleClass().add("btn-emerald");
        spectraBtn.setMaxWidth(Double.MAX_VALUE);
        spectraBtn.setOnAction(e -> {
            if (activePlanet != null && onOpenSpectra != null) {
                onOpenSpectra.accept(activePlanet.planetName());
            }
        });

        Button obsBtn = new Button("Discover JWST/Hubble in OBSERVATORY →");
        obsBtn.getStyleClass().add("btn-coral");
        obsBtn.setMaxWidth(Double.MAX_VALUE);
        obsBtn.setOnAction(e -> {
            if (activePlanet != null && onOpenObservatory != null) {
                onOpenObservatory.accept(activePlanet.hostName());
            }
        });

        right.getChildren().addAll(badge, atmoStatusLabel, atmoDetailsArea, spectraBtn, obsBtn);
        BorderPane pane = new BorderPane(atmoView3D);
        pane.setRight(right);
        BorderPane.setMargin(right, new Insets(8));
        return pane;
    }

    private void updateAtmospherePanel(OrbitalPlanetModel model) {
        if (model == null) return;
        List<org.astra.astronomy.spectra.SpectraArchiveService.SpectrumDataset> specs =
                spectraService.findByTarget(model.planetName());
        StringBuilder sb = new StringBuilder();
        sb.append("Target: ").append(model.planetName()).append(" (Host: ").append(model.hostName()).append(")\n");
        sb.append("Equilibrium Temp (Teq): ").append(Double.isFinite(model.equilibriumTempK())
                ? String.format(Locale.US, "%.0f K", model.equilibriumTempK()) : "Unavailable").append("\n");
        sb.append("Host Teff: ").append(Double.isFinite(model.stellarTeffK())
                ? String.format(Locale.US, "%.0f K", model.stellarTeffK()) : "Unavailable").append("\n\n");

        if (specs.isEmpty()) {
            atmoStatusLabel.setText("Atmospheric Spectroscopy: Unavailable in local published library");
            sb.append("No published atmospheric transmission/emission spectrum is cached for ")
                    .append(model.planetName())
                    .append(".\nUse OBSERVATORY to query MAST for JWST/Hubble observations.");
        } else {
            atmoStatusLabel.setText("Published Atmospheric Spectra Available (" + specs.size() + " dataset(s))");
            for (var s : specs) {
                sb.append("• ").append(s.observatory()).append(" ").append(s.instrument())
                        .append(" [").append(s.category().label()).append("]\n  Ref: ").append(s.publication()).append("\n");
                for (var f : s.findings()) {
                    sb.append("   - ").append(f.formula()).append(": ").append(f.status().label())
                            .append(" (").append(f.significance()).append(")\n");
                }
            }
        }
        atmoDetailsArea.setText(sb.toString());
    }

    public void selectPlanetByName(String query) {
        if (query == null || query.isBlank()) return;
        searchService.findExactPlanet(query).ifPresentOrElse(this::explorePlanet, () -> {
            List<GlobalAstronomicalSearchService.SearchResultItem> matches = searchService.searchSync(query, 3);
            for (var r : matches) {
                if (r.planetModel() != null) {
                    explorePlanet(r.planetModel());
                    return;
                }
            }
        });
    }

    public void setGraphicsPreset(ProceduralPlanetRenderer.GraphicsPreset preset) {
        if (preset != null) {
            planetView3D.setGraphicsPreset(preset);
            if (activePlanet != null) {
                planetView3D.setPlanet(activePlanet);
            }
        }
    }

    @Override
    public void onActivate() {
        if (!catalogInitialized) {
            catalogInitialized = true;
            loadPreferencesAndCatalog();
        }
        syncActiveSubTabTimers(true);
    }

    @Override
    public void onDeactivate() {
        syncActiveSubTabTimers(false);
    }

    @Override
    public void onPause() {
        syncActiveSubTabTimers(false);
    }

    @Override
    public void onResume() {
        syncActiveSubTabTimers(true);
    }

    @Override
    public void dispose() {
        syncActiveSubTabTimers(false);
        planetView3D.dispose();
        atmoView3D.dispose();
        ambientAudio.setEnabled(false);
    }

    private void syncActiveSubTabTimers(boolean workspaceActive) {
        int sel = tabs.getSelectionModel().getSelectedIndex();
        if (workspaceActive && sel == 0) planetView3D.onActivate(); else planetView3D.onDeactivate();
        systemView.setActive(workspaceActive && sel == 1);
        transitView.setActive(workspaceActive && sel == 2);
        if (workspaceActive && sel == 5) atmoView3D.onActivate(); else atmoView3D.onDeactivate();
    }
}
