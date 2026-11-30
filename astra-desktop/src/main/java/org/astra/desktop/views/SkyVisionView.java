package org.astra.desktop.views;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.astra.astronomy.mast.MastObservationFinder;
import org.astra.astronomy.skyvision.AstrometryNetClient;
import org.astra.astronomy.skyvision.SkyVisionService;
import org.astra.astronomy.skyvision.TelescopeImageData;
import org.astra.core.skyvision.*;
import org.astra.desktop.state.AstraState;
import org.astra.desktop.ui.AstraComponents;

import java.io.File;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * ASTRA NEXUS Sky Vision Workspace — Telescope Image Exoplanet Identification.
 *
 * <p>Image-dominant 3-column command layout with compact left import/WCS/collapsible settings,
 * central interactive sky canvas (zoom, pan, RA/Dec grid, cyan/amber-violet markers, smart label
 * collision avoidance, hover tooltips), and right hierarchical host-star + PlanetCard inspector
 * with NASA MAST light-curve handoff.
 */
public class SkyVisionView extends BorderPane implements org.astra.desktop.runtime.WorkspaceLifecycle {
    private boolean initializedSample = false;

    private final AstraState state;
    private final SkyVisionService skyVisionService = new SkyVisionService();
    private final MastObservationFinder mastFinder = new MastObservationFinder();
    private final Supplier<Stage> stageSupplier;
    private final Consumer<String> statusConsumer;
    private final Consumer<Path> openLightCurveConsumer;
    private final List<Runnable> fieldListeners = new ArrayList<>();
    private org.astra.desktop.service.AstraPersistenceBridge persistenceBridge;

    public void setPersistenceBridge(org.astra.desktop.service.AstraPersistenceBridge persistenceBridge) {
        this.persistenceBridge = persistenceBridge;
    }

    private Path currentImagePath;
    private TelescopeImageData currentImage;
    private WritableImage renderedFxImage;
    private SkyVisionAnalysisResult currentResult;

    public SkyVisionAnalysisResult getCurrentResult() {
        return currentResult;
    }
    private ExoplanetHostSystem selectedHost;
    private Consumer<org.astra.desktop.orbital.OrbitalPlanetModel> onExploreOrbital;
    private ExoplanetHostSystem hoveredHost;

    // Viewer transform state
    private double zoom = 1.0;
    private double panX = 0.0;
    private double panY = 0.0;
    private double dragStartX;
    private double dragStartY;
    private boolean dragging = false;
    private double pulsePhase = 0.0;
    private Timeline pulseTimeline;

    // Left controls
    private final Label metaFileVal = new Label("None");
    private final Label metaDimsVal = new Label("—");
    private final Label wcsStatusBadge = AstraComponents.badge("No Image", "badge-neutral");
    private final Label wcsCenterVal = new Label("—");
    private final Label wcsFovVal = new Label("—");
    private final Label wcsScaleVal = new Label("—");
    private final Label wcsProvVal = new Label("—");
    private final Button plateSolveBtn = new Button("Plate Solve (Astrometry.net)");
    private final Button cancelPlateSolveBtn = new Button("Cancel");
    private final AtomicBoolean plateSolveCancelFlag = new AtomicBoolean(false);

    private final ComboBox<TelescopeImageData.StretchMode> stretchBox = new ComboBox<>();
    private final CheckBox invertCheck = new CheckBox("Invert Intensity");
    private final CheckBox gridCheck = new CheckBox("RA/Dec Grid");
    private final CheckBox declutterCheck = new CheckBox("Declutter Labels");

    private final TextField marginField = new TextField("0.02");
    private final CheckBox useCacheCheck = new CheckBox("Use Local Catalog Cache");
    private final Label cacheCountLabel = new Label("Cache: checking...");
    private final Button identifyBtn = new Button("Identify Exoplanet Hosts");

    // Center viewer
    private final Pane canvasHost = new Pane();
    private final Canvas skyCanvas = new Canvas(800, 600);
    private final Label cursorPixelLabel = new Label("px: —");
    private final Label cursorSkyLabel = new Label("J2000: —");
    private final Tooltip markerTooltip = new Tooltip();

    // Right results
    private final Label resultsSummaryLabel = new Label("Upload a telescope image or load a DSS2 field.");
    private final Label resultsSourceLabel = new Label("");
    private final TextField filterField = new TextField();
    private final ObservableList<ExoplanetHostSystem> allMatchedHosts = FXCollections.observableArrayList();
    private final FilteredList<ExoplanetHostSystem> filteredHosts = new FilteredList<>(allMatchedHosts, s -> true);
    private final ListView<ExoplanetHostSystem> hostListView = new ListView<>(filteredHosts);
    private final Label hostDetailTitle = new Label("Select an Exoplanet Host");
    private final Label hostCoordsVal = new Label("—");
    private final Label hostIdsVal = new Label("—");
    private final Label hostStellarVal = new Label("—");
    private final Label hostMatchVal = new Label("—");
    private final VBox planetsBox = new VBox(10);

    // MAST Light Curve integration
    private final Button searchMastBtn = new Button("Search NASA MAST Light Curves");
    private final ComboBox<MastObservationFinder.MastTimeSeriesObservation> mastObsBox = new ComboBox<>();
    private final Button openInExplorerBtn = new Button("Open in Transit Analysis →");
    private final Label mastStatusLabel = new Label("");

    public SkyVisionView(
            AstraState state,
            Supplier<Stage> stageSupplier,
            Consumer<String> statusConsumer,
            Consumer<Path> openLightCurveConsumer
    ) {
        this.state = state;
        this.stageSupplier = stageSupplier;
        this.statusConsumer = statusConsumer;
        this.openLightCurveConsumer = openLightCurveConsumer;

        setPadding(new Insets(12));
        setLeft(buildLeftPanel());
        setCenter(buildCenterViewer());
        setRight(buildRightPanel());

        refreshCacheStatus();
        setupSelectionPulse();
    }

    public void addFieldListener(Runnable listener) {
        fieldListeners.add(listener);
    }

    private void notifyFieldListeners() {
        for (Runnable r : fieldListeners) {
            r.run();
        }
    }

    public String getActiveFieldBadgeText() {
        if (currentImage == null) {
            return "No Sky Image Loaded";
        }
        if (currentResult != null) {
            return currentImage.fileName() + " (" + currentResult.matchedSystems().size() + " hosts)";
        }
        return currentImage.fileName();
    }

    public boolean hasValidWcsLoaded() {
        return currentImage != null && currentImage.hasValidWcs();
    }

    private void exportSkyVisionPdf() {
        if (currentResult == null) {
            statusConsumer.accept("Analyze a Sky Vision field before exporting PDF.");
            return;
        }
        FileChooser fc = new FileChooser();
        fc.setTitle("Export Sky Vision PDF Report");
        fc.setInitialFileName("astra_skyvision_report.pdf");
        File f = fc.showSaveDialog(stageSupplier.get());
        if (f == null) return;
        Thread t = new Thread(() -> {
            try {
                org.astra.desktop.export.AstraPdfReportGenerator.exportSkyVisionPdf(currentResult, f.toPath());
                Platform.runLater(() -> statusConsumer.accept("Exported Sky Vision PDF: " + f.getName()));
            } catch (Exception ex) {
                Platform.runLater(() -> statusConsumer.accept("PDF export failed: " + ex.getMessage()));
            }
        }, "astra-skyvision-pdf");
        t.setDaemon(true);
        t.start();
    }

    private void saveCurrentFieldAsync() {
        if (persistenceBridge == null || currentResult == null) {
            statusConsumer.accept("Analyze a calibrated Sky Vision field before saving.");
            return;
        }
        statusConsumer.accept("Saving Sky Vision field to PostgreSQL...");
        Thread t = new Thread(() -> {
            try {
                String id = persistenceBridge.saveSkyVisionResult(currentResult, currentImagePath, "Saved from Sky Vision");
                Platform.runLater(() -> statusConsumer.accept(
                        "Saved Sky Vision field '" + currentResult.imageName() + "' (ID=" + id.substring(0, 8) + ")"));
            } catch (Exception ex) {
                Platform.runLater(() -> statusConsumer.accept("Save Sky Field failed: " + ex.getMessage()));
            }
        }, "astra-save-skyfield");
        t.setDaemon(true);
        t.start();
    }

    private void setupSelectionPulse() {
        pulseTimeline = new Timeline(new KeyFrame(Duration.millis(80), e -> {
            if (state.isReducedMotion() || selectedHost == null || !isVisible()) {
                return;
            }
            pulsePhase = (pulsePhase + 0.14) % (2.0 * Math.PI);
            redrawCanvas();
        }));
        pulseTimeline.setCycleCount(Animation.INDEFINITE);
        // Lifecycle-managed: pulseTimeline plays ONLY while Sky Vision is active (Phase 7)
    }

    @Override
    public void onActivate() {
        if (!state.isReducedMotion() && pulseTimeline != null) {
            pulseTimeline.play();
        }
        if (!initializedSample) {
            initializedSample = true;
            Path sample = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler90_field_dss2_red.fits");
            if (!java.nio.file.Files.exists(sample)) {
                sample = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler11_field_dss2_red.fits");
            }
            if (java.nio.file.Files.exists(sample)) {
                loadAndAnalyzePath(sample);
            }
        }
    }

    @Override
    public void onDeactivate() {
        if (pulseTimeline != null) pulseTimeline.stop();
    }

    @Override
    public void onPause() {
        if (pulseTimeline != null) pulseTimeline.stop();
    }

    @Override
    public void onResume() {
        if (isVisible() && !state.isReducedMotion() && pulseTimeline != null) {
            pulseTimeline.play();
        }
    }

    private ScrollPane buildLeftPanel() {
        VBox left = new VBox(10);
        left.setPrefWidth(286);
        left.setPadding(new Insets(0, 12, 8, 0));

        // 1. Compact Import Card
        Button uploadBtn = new Button("Upload Telescope Image");
        uploadBtn.getStyleClass().add("btn-primary");
        uploadBtn.setMaxWidth(Double.MAX_VALUE);
        uploadBtn.setOnAction(e -> openImageDialog());

        Button k10Btn = new Button("Kepler-10");
        k10Btn.getStyleClass().add("btn-secondary");
        k10Btn.setOnAction(e -> loadAndAnalyzePath(
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler10_dss2_red.fits")));

        Button hatp7Btn = new Button("HAT-P-7");
        hatp7Btn.getStyleClass().add("btn-secondary");
        hatp7Btn.setOnAction(e -> loadAndAnalyzePath(
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\hatp7_dss2_red.fits")));

        Button k11Btn = new Button("Kepler-11 Wide");
        k11Btn.getStyleClass().add("btn-secondary");
        k11Btn.setOnAction(e -> loadAndAnalyzePath(
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler11_field_dss2_red.fits")));

        Button k90Btn = new Button("Kepler-90 Wide");
        k90Btn.getStyleClass().add("btn-secondary");
        k90Btn.setOnAction(e -> loadAndAnalyzePath(
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler90_field_dss2_red.fits")));

        Button trapBtn = new Button("TRAPPIST-1");
        trapBtn.getStyleClass().add("btn-secondary");
        trapBtn.setOnAction(e -> loadAndAnalyzePath(
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\trappist1_dss2_red.fits")));

        FlowPane quickFields = new FlowPane(6, 6, k10Btn, hatp7Btn, k11Btn, k90Btn, trapBtn);

        VBox uploadCard = AstraComponents.sectionCard(
                "Telescope Image",
                uploadBtn,
                new Label("Verified DSS2 Red Fields:"),
                quickFields,
                AstraComponents.keyValueRow("File", metaFileVal),
                AstraComponents.keyValueRow("Dimensions", metaDimsVal)
        );

        // 2. Astrometric Calibration
        plateSolveBtn.getStyleClass().add("btn-accent-violet");
        plateSolveBtn.setDisable(true);
        plateSolveBtn.setOnAction(e -> promptConsentAndPlateSolve());
        HBox.setHgrow(plateSolveBtn, Priority.ALWAYS);
        plateSolveBtn.setMaxWidth(Double.MAX_VALUE);

        cancelPlateSolveBtn.getStyleClass().add("btn-danger");
        cancelPlateSolveBtn.setMinWidth(Region.USE_PREF_SIZE);
        cancelPlateSolveBtn.setDisable(true);
        cancelPlateSolveBtn.setOnAction(e -> plateSolveCancelFlag.set(true));

        HBox solveRow = new HBox(6, plateSolveBtn, cancelPlateSolveBtn);
        HBox wcsStatusRow = new HBox(8, new Label("Status:"), wcsStatusBadge);
        wcsStatusRow.setAlignment(Pos.CENTER_LEFT);

        VBox wcsCard = AstraComponents.sectionCard(
                "Astrometry (WCS)",
                wcsStatusRow,
                AstraComponents.keyValueRow("Center", wcsCenterVal),
                AstraComponents.keyValueRow("FOV", wcsFovVal),
                AstraComponents.keyValueRow("Scale", wcsScaleVal),
                AstraComponents.keyValueRow("Source", wcsProvVal),
                solveRow
        );

        // 3. Primary Catalog Trigger
        identifyBtn.getStyleClass().add("btn-primary");
        identifyBtn.setMaxWidth(Double.MAX_VALUE);
        identifyBtn.setDisable(true);
        identifyBtn.setOnAction(e -> runIdentification());

        // 4. Collapsible Advanced Image & Catalog Settings
        stretchBox.getItems().setAll(TelescopeImageData.StretchMode.values());
        stretchBox.setValue(TelescopeImageData.StretchMode.ASINH);
        stretchBox.setMaxWidth(Double.MAX_VALUE);
        stretchBox.setOnAction(e -> rerenderImage());

        invertCheck.setOnAction(e -> rerenderImage());
        useCacheCheck.setSelected(true);
        cacheCountLabel.getStyleClass().add("muted-text");

        Button syncCacheBtn = new Button("Sync Full NASA Catalog");
        syncCacheBtn.getStyleClass().add("btn-secondary");
        syncCacheBtn.setMaxWidth(Double.MAX_VALUE);
        syncCacheBtn.setOnAction(e -> syncFullCatalog());

        VBox advBody = new VBox(8,
                AstraComponents.labeledField("Intensity Stretch", stretchBox),
                invertCheck,
                new Separator(),
                AstraComponents.labeledField("Edge Margin (deg)", marginField),
                useCacheCheck,
                cacheCountLabel,
                syncCacheBtn
        );
        TitledPane advPane = AstraComponents.collapsibleSection("Advanced Image & Catalog", false, advBody);

        Button saveFieldBtn = new Button("Save Sky Field to Archive");
        saveFieldBtn.getStyleClass().add("btn-secondary");
        saveFieldBtn.setMaxWidth(Double.MAX_VALUE);
        saveFieldBtn.setOnAction(e -> saveCurrentFieldAsync());

        Button exportSkyPdfBtn = new Button("Export Sky Vision PDF");
        exportSkyPdfBtn.getStyleClass().add("btn-secondary");
        exportSkyPdfBtn.setMaxWidth(Double.MAX_VALUE);
        exportSkyPdfBtn.setOnAction(e -> exportSkyVisionPdf());

        left.getChildren().addAll(uploadCard, wcsCard, identifyBtn, saveFieldBtn, exportSkyPdfBtn, advPane);

        ScrollPane sp = new ScrollPane(left);
        sp.setFitToWidth(true);
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        return sp;
    }

    private VBox buildCenterViewer() {
        VBox center = new VBox(8);
        center.setPadding(new Insets(0, 12, 0, 0));

        Button zoomInBtn = new Button("+");
        zoomInBtn.getStyleClass().add("btn-secondary");
        zoomInBtn.setMinWidth(Region.USE_PREF_SIZE);
        zoomInBtn.setTooltip(new Tooltip("Zoom In"));
        zoomInBtn.setOnAction(e -> applyZoom(1.25, canvasHost.getWidth() * 0.5, canvasHost.getHeight() * 0.5));

        Button zoomOutBtn = new Button("\u2212");
        zoomOutBtn.getStyleClass().add("btn-secondary");
        zoomOutBtn.setMinWidth(Region.USE_PREF_SIZE);
        zoomOutBtn.setTooltip(new Tooltip("Zoom Out"));
        zoomOutBtn.setOnAction(e -> applyZoom(0.8, canvasHost.getWidth() * 0.5, canvasHost.getHeight() * 0.5));

        Button fitBtn = new Button("Fit");
        fitBtn.getStyleClass().add("btn-secondary");
        fitBtn.setMinWidth(Region.USE_PREF_SIZE);
        fitBtn.setOnAction(e -> fitImageToCanvas());

        gridCheck.setText("Grid");
        gridCheck.setMinWidth(Region.USE_PREF_SIZE);
        gridCheck.setSelected(true);
        gridCheck.setOnAction(e -> redrawCanvas());
        declutterCheck.setText("Declutter");
        declutterCheck.setMinWidth(Region.USE_PREF_SIZE);
        declutterCheck.setSelected(true);
        declutterCheck.setOnAction(e -> redrawCanvas());

        cursorPixelLabel.getStyleClass().add("font-mono");
        cursorPixelLabel.setStyle("-fx-text-fill: #91A6BF; -fx-font-size: 11px;");
        cursorPixelLabel.setMinWidth(Region.USE_PREF_SIZE);
        cursorSkyLabel.getStyleClass().add("font-mono");
        cursorSkyLabel.setStyle("-fx-text-fill: #42E8F5; -fx-font-size: 12px; -fx-font-weight: bold;");
        cursorSkyLabel.setMinWidth(Region.USE_PREF_SIZE);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox toolbar = new HBox(8, zoomInBtn, zoomOutBtn, fitBtn, gridCheck, declutterCheck,
                spacer, cursorPixelLabel, new Label("|"), cursorSkyLabel);
        toolbar.getStyleClass().add("card-subtle");
        toolbar.setAlignment(Pos.CENTER_LEFT);

        canvasHost.setStyle("-fx-background-color: #050810; -fx-border-color: #283C54; -fx-border-radius: 12; -fx-background-radius: 12;");
        VBox.setVgrow(canvasHost, Priority.ALWAYS);
        canvasHost.getChildren().add(skyCanvas);

        skyCanvas.widthProperty().bind(canvasHost.widthProperty());
        skyCanvas.heightProperty().bind(canvasHost.heightProperty());
        canvasHost.widthProperty().addListener((o, ov, nv) -> redrawCanvas());
        canvasHost.heightProperty().addListener((o, ov, nv) -> redrawCanvas());

        canvasHost.setOnScroll(e -> {
            if (renderedFxImage == null) return;
            double factor = e.getDeltaY() > 0 ? 1.18 : 0.85;
            applyZoom(factor, e.getX(), e.getY());
            e.consume();
        });

        canvasHost.setOnMousePressed(e -> {
            dragStartX = e.getX();
            dragStartY = e.getY();
            dragging = false;
        });

        canvasHost.setOnMouseDragged(e -> {
            if (renderedFxImage == null) return;
            double dx = e.getX() - dragStartX;
            double dy = e.getY() - dragStartY;
            if (Math.hypot(dx, dy) > 3.0) {
                dragging = true;
            }
            panX += dx;
            panY += dy;
            dragStartX = e.getX();
            dragStartY = e.getY();
            redrawCanvas();
        });

        canvasHost.setOnMouseClicked(e -> {
            if (!dragging && currentResult != null) {
                ExoplanetHostSystem hit = findNearestHostAtCanvas(e.getX(), e.getY(), 22.0);
                if (hit != null) {
                    hostListView.getSelectionModel().select(hit);
                }
            }
        });

        canvasHost.setOnMouseMoved(e -> {
            updateCursorReadout(e.getX(), e.getY());
            updateMarkerHover(e.getX(), e.getY(), e.getScreenX(), e.getScreenY());
        });

        canvasHost.setOnMouseExited(e -> {
            hoveredHost = null;
            markerTooltip.hide();
        });

        center.getChildren().addAll(toolbar, canvasHost);
        return center;
    }

    private ScrollPane buildRightPanel() {
        VBox right = new VBox(12);
        right.setPrefWidth(392);
        right.setPadding(new Insets(0, 0, 8, 0));

        resultsSummaryLabel.setWrapText(true);
        resultsSummaryLabel.setStyle("-fx-font-family: 'Space Grotesk', sans-serif; -fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #EDF6FF;");
        resultsSourceLabel.setWrapText(true);
        resultsSourceLabel.getStyleClass().add("muted-text");

        filterField.setPromptText("Filter hosts, planets, or method...");
        filterField.textProperty().addListener((obs, oldV, newV) -> {
            String q = newV == null ? "" : newV.trim().toLowerCase(Locale.ROOT);
            filteredHosts.setPredicate(sys -> {
                if (q.isEmpty()) return true;
                if (sys.hostName().toLowerCase(Locale.ROOT).contains(q)) return true;
                return sys.planets().stream().anyMatch(p ->
                        p.planetName().toLowerCase(Locale.ROOT).contains(q)
                                || (p.discoveryMethod() != null && p.discoveryMethod().toLowerCase(Locale.ROOT).contains(q)));
            });
        });

        hostListView.setPrefHeight(135);
        hostListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(ExoplanetHostSystem item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(String.format(Locale.US, "%s (%d)  |  px (%.1f, %.1f)%s",
                            item.hostName(),
                            item.planetCount(),
                            item.pixelX(),
                            item.pixelY(),
                            item.inImageBounds() ? "" : " [EDGE]"));
                }
            }
        });
        hostListView.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
            if (newV != null) {
                selectHostSystem(newV);
            }
        });

        VBox listCard = AstraComponents.featuredCard(
                "Identified Exoplanet Systems",
                resultsSummaryLabel,
                resultsSourceLabel,
                filterField,
                hostListView
        );

        hostDetailTitle.setStyle("-fx-font-family: 'Space Grotesk', sans-serif; -fx-font-size: 20px; -fx-font-weight: bold; -fx-text-fill: #42E8F5;");
        Label disclaimer = new Label(
                "Catalog positional match only — a single static image cannot resolve a planet or confirm a transit. "
                        + "Use NASA MAST Light Curves below for time-series transit analysis.");
        disclaimer.setWrapText(true);
        disclaimer.getStyleClass().add("muted-text");

        searchMastBtn.getStyleClass().add("btn-accent-violet");
        searchMastBtn.setMaxWidth(Double.MAX_VALUE);
        searchMastBtn.setDisable(true);
        searchMastBtn.setOnAction(e -> searchMastForSelectedHost());

        mastObsBox.setMaxWidth(Double.MAX_VALUE);
        mastObsBox.setDisable(true);

        openInExplorerBtn.getStyleClass().add("btn-primary");
        openInExplorerBtn.setMaxWidth(Double.MAX_VALUE);
        openInExplorerBtn.setDisable(true);
        openInExplorerBtn.setOnAction(e -> downloadAndOpenSelectedMastObs());

        mastStatusLabel.setWrapText(true);
        mastStatusLabel.getStyleClass().add("muted-text");

        planetsBox.getChildren().setAll(AstraComponents.emptyState(
                "Awaiting Target Selection",
                "Select a cyan exoplanet-host marker on the sky image or from the list above to inspect verified planetary systems.",
                AstraComponents.svgIcon(AstraComponents.ICON_SKY_VISION, 28, "#42E8F5")
        ));

        VBox detailCard = AstraComponents.sectionCard(
                "Selected Host & Exoplanets",
                hostDetailTitle,
                AstraComponents.keyValueRow("Sky Position", hostCoordsVal),
                AstraComponents.keyValueRow("Identifiers", hostIdsVal),
                AstraComponents.keyValueRow("Host Star", hostStellarVal),
                AstraComponents.keyValueRow("Match Confidence", hostMatchVal),
                disclaimer,
                planetsBox,
                new Separator(),
                searchMastBtn,
                mastObsBox,
                openInExplorerBtn,
                mastStatusLabel
        );

        right.getChildren().addAll(listCard, detailCard);

        ScrollPane sp = new ScrollPane(right);
        sp.setFitToWidth(true);
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        return sp;
    }

    public void loadAndAnalyzePath(Path path) {
        if (path == null) return;
        statusConsumer.accept("Sky Vision: Loading telescope image " + path.getFileName() + "...");
        Thread t = new Thread(() -> {
            try {
                TelescopeImageData img = skyVisionService.loadImage(path);
                Platform.runLater(() -> {
                    this.currentImagePath = path;
                    this.currentImage = img;
                    this.currentResult = null;
                    this.selectedHost = null;
                    allMatchedHosts.clear();
                    filterField.clear();
                    planetsBox.getChildren().setAll(AstraComponents.emptyState(
                            "Querying Sky Field...",
                            "Resolving cataloged exoplanet hosts inside the WCS sky footprint.",
                            AstraComponents.svgIcon(AstraComponents.ICON_SKY_VISION, 26, "#42E8F5")
                    ));
                    updateImageMetadataUi();
                    rerenderImage();
                    fitImageToCanvas();
                    notifyFieldListeners();
                    if (img.hasValidWcs()) {
                        runIdentification();
                    } else {
                        resultsSummaryLabel.setText("No valid WCS coordinates in this image.");
                        resultsSourceLabel.setText(img.wcsStatusMessage());
                        planetsBox.getChildren().setAll(AstraComponents.emptyState(
                                "Astrometric Calibration Required",
                                "Use 'Plate Solve (Astrometry.net)' on the left panel with explicit consent.",
                                AstraComponents.svgIcon(AstraComponents.ICON_SKY_VISION, 26, "#F7C66F")
                        ));
                        statusConsumer.accept("Sky Vision: Loaded " + img.fileName() + " (plate solving required).");
                    }
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    statusConsumer.accept("Sky Vision Error: " + ex.getMessage());
                    resultsSummaryLabel.setText("Failed to load image: " + ex.getMessage());
                });
            }
        }, "astra-skyvision-loader");
        t.setDaemon(true);
        t.start();
    }

    private void openImageDialog() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Open Astronomical Telescope Image (FITS / PNG / JPEG)");
        fc.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Telescope Images (*.fits, *.fits.gz, *.png, *.jpg)",
                        "*.fits", "*.fit", "*.fts", "*.fits.gz", "*.png", "*.jpg", "*.jpeg")
        );
        File file = fc.showOpenDialog(stageSupplier.get());
        if (file != null) {
            loadAndAnalyzePath(file.toPath());
        }
    }

    private void runIdentification() {
        if (currentImage == null || !currentImage.hasValidWcs()) return;
        double marginDeg;
        try {
            marginDeg = Math.max(0.0, Math.min(2.0, Double.parseDouble(marginField.getText().trim())));
        } catch (NumberFormatException e) {
            marginDeg = 0.02;
        }
        final double finalMargin = marginDeg;
        final boolean useCache = useCacheCheck.isSelected();
        identifyBtn.setDisable(true);
        statusConsumer.accept("Sky Vision: Querying NASA Exoplanet Archive for field...");

        Thread t = new Thread(() -> {
            try {
                SkyVisionAnalysisResult res = skyVisionService.identifyExoplanetsInImage(
                        currentImage, finalMargin, useCache);
                Platform.runLater(() -> {
                    this.currentResult = res;
                    identifyBtn.setDisable(false);
                    allMatchedHosts.setAll(res.matchedSystems());
                    if (res.matchedSystems().isEmpty()) {
                        resultsSummaryLabel.setText("0 confirmed exoplanet-hosting systems found in this field.");
                        selectedHost = null;
                        hostDetailTitle.setText("No Catalog Matches");
                        searchMastBtn.setDisable(true);
                        planetsBox.getChildren().setAll(AstraComponents.emptyState(
                                "No Confirmed Exoplanets in Field",
                                "NASA Exoplanet Archive (pscomppars) returned 0 host systems within this WCS footprint.",
                                AstraComponents.svgIcon(AstraComponents.ICON_SKY_VISION, 26, "#91A6BF")
                        ));
                    } else {
                        resultsSummaryLabel.setText(String.format(Locale.US,
                                "%d Host System%s  \u2022  %d Confirmed Exoplanet%s",
                                res.matchedSystems().size(), res.matchedSystems().size() == 1 ? "" : "s",
                                res.totalPlanetsInField(), res.totalPlanetsInField() == 1 ? "" : "s"));
                        hostListView.getSelectionModel().select(0);
                    }
                    resultsSourceLabel.setText(res.catalogSource() + "  |  "
                            + DateTimeFormatter.ISO_INSTANT.format(res.retrievedAt().atOffset(ZoneOffset.UTC)));
                    notifyFieldListeners();
                    redrawCanvas();
                    statusConsumer.accept("Sky Vision: Matched " + res.matchedSystems().size()
                            + " host systems (" + res.totalPlanetsInField() + " exoplanets).");
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    identifyBtn.setDisable(false);
                    resultsSummaryLabel.setText("Catalog query failed: " + ex.getMessage());
                    statusConsumer.accept("Sky Vision Catalog Error: " + ex.getMessage());
                });
            }
        }, "astra-skyvision-query");
        t.setDaemon(true);
        t.start();
    }

    private void promptConsentAndPlateSolve() {
        if (currentImage == null || currentImagePath == null) return;

        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setTitle("Remote Plate Solving Consent (Astrometry.net)");
        dlg.setHeaderText("Upload telescope image to nova.astrometry.net?");

        CheckBox consentCheck = new CheckBox("I explicitly consent to upload '" + currentImage.fileName()
                + "' to https://nova.astrometry.net for blind astrometric plate solving.");
        consentCheck.setWrapText(true);

        PasswordField apiKeyField = new PasswordField();
        apiKeyField.setPromptText("Astrometry.net API key (or ASTROMETRY_NET_API_KEY)");
        String envKey = AstrometryNetClient.resolveApiKey(null);
        if (!envKey.isBlank()) {
            apiKeyField.setText(envKey);
        }

        VBox content = new VBox(10, consentCheck, new Label("Astrometry.net API Key:"), apiKeyField);
        content.setPadding(new Insets(12));
        content.setPrefWidth(440);
        dlg.getDialogPane().setContent(content);
        dlg.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        Optional<ButtonType> choice = dlg.showAndWait();
        if (choice.isEmpty() || choice.get() != ButtonType.OK) return;
        if (!consentCheck.isSelected()) {
            statusConsumer.accept("Plate solve cancelled: explicit user consent checkbox was not selected.");
            return;
        }

        String apiKey = apiKeyField.getText();
        plateSolveCancelFlag.set(false);
        plateSolveBtn.setDisable(true);
        cancelPlateSolveBtn.setDisable(false);
        statusConsumer.accept("Sky Vision: Uploading image to Astrometry.net for plate solving...");

        Thread t = new Thread(() -> {
            try {
                TelescopeImageData solved = skyVisionService.plateSolveImage(
                        currentImage, currentImagePath, apiKey, true, plateSolveCancelFlag);
                Platform.runLater(() -> {
                    cancelPlateSolveBtn.setDisable(true);
                    this.currentImage = solved;
                    updateImageMetadataUi();
                    notifyFieldListeners();
                    redrawCanvas();
                    runIdentification();
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    plateSolveBtn.setDisable(false);
                    cancelPlateSolveBtn.setDisable(true);
                    resultsSummaryLabel.setText("Plate solving failed: " + ex.getMessage());
                    statusConsumer.accept("Sky Vision Plate Solve Error: " + ex.getMessage());
                });
            }
        }, "astra-skyvision-platesolve");
        t.setDaemon(true);
        t.start();
    }

    private void syncFullCatalog() {
        statusConsumer.accept("Sky Vision: Syncing full NASA Exoplanet Archive pscomppars catalog...");
        Thread t = new Thread(() -> {
            try {
                int count = skyVisionService.syncFullCatalogCache();
                Platform.runLater(() -> {
                    refreshCacheStatus();
                    statusConsumer.accept("Sky Vision: Cached " + count + " exoplanet records locally.");
                });
            } catch (Exception ex) {
                Platform.runLater(() -> statusConsumer.accept("Catalog sync failed: " + ex.getMessage()));
            }
        }, "astra-skyvision-sync");
        t.setDaemon(true);
        t.start();
    }

    private void refreshCacheStatus() {
        int count = skyVisionService.getCachedRecordCount();
        java.time.Instant syncedAt = skyVisionService.getCacheLastSyncedAt();
        if (count > 0 && syncedAt != null) {
            String ts = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").format(syncedAt.atOffset(ZoneOffset.UTC));
            cacheCountLabel.setText("Cache: " + count + " planets | Synced " + ts);
        } else if (count > 0) {
            cacheCountLabel.setText("Cache: " + count + " planets ready");
        } else {
            cacheCountLabel.setText("Cache: empty (live TAP or Sync)");
        }
    }

    private void updateImageMetadataUi() {
        if (currentImage == null) return;
        metaFileVal.setText(currentImage.fileName());
        metaDimsVal.setText(currentImage.width() + " \u00d7 " + currentImage.height() + " (" + currentImage.format() + ")");

        if (currentImage.hasValidWcs()) {
            WcsSolution wcs = currentImage.wcsSolution();
            SkyFootprint fp = wcs.computeFootprint();
            wcsStatusBadge.setText("WCS Verified");
            wcsStatusBadge.getStyleClass().setAll("badge-success");
            wcsCenterVal.setText(new SkyCoordinate(fp.centerRaDeg(), fp.centerDecDeg()).formatSexagesimal());
            wcsFovVal.setText(String.format(Locale.US, "%.2f' \u00d7 %.2f'", fp.fovWidthDeg() * 60.0, fp.fovHeightDeg() * 60.0));
            wcsScaleVal.setText(String.format(Locale.US, "%.3f \"/px", fp.pixelScaleArcsecPerPx()));
            wcsProvVal.setText(wcs.provenance());
            identifyBtn.setDisable(false);
            plateSolveBtn.setDisable(false);
        } else {
            wcsStatusBadge.setText("Plate Solve Required");
            wcsStatusBadge.getStyleClass().setAll("badge-warning");
            wcsCenterVal.setText("Unknown");
            wcsFovVal.setText("Unknown");
            wcsScaleVal.setText("Unknown");
            wcsProvVal.setText("Unresolved");
            identifyBtn.setDisable(true);
            plateSolveBtn.setDisable(false);
        }
    }

    private void rerenderImage() {
        if (currentImage == null) return;
        int w = currentImage.width();
        int h = currentImage.height();
        int[] argb = currentImage.renderArgb(stretchBox.getValue(), invertCheck.isSelected());
        WritableImage wi = new WritableImage(w, h);
        PixelWriter pw = wi.getPixelWriter();
        pw.setPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(), argb, 0, w);
        this.renderedFxImage = wi;
        redrawCanvas();
    }

    private void fitImageToCanvas() {
        if (renderedFxImage == null) return;
        double cw = Math.max(200, canvasHost.getWidth());
        double ch = Math.max(200, canvasHost.getHeight());
        double iw = renderedFxImage.getWidth();
        double ih = renderedFxImage.getHeight();
        zoom = Math.min((cw - 24) / iw, (ch - 24) / ih);
        panX = (cw - iw * zoom) * 0.5;
        panY = (ch - ih * zoom) * 0.5;
        redrawCanvas();
    }

    private void applyZoom(double factor, double pivotX, double pivotY) {
        double newZoom = Math.max(0.1, Math.min(25.0, zoom * factor));
        double scaleChange = newZoom / zoom;
        panX = pivotX - (pivotX - panX) * scaleChange;
        panY = pivotY - (pivotY - panY) * scaleChange;
        zoom = newZoom;
        redrawCanvas();
    }

    private void redrawCanvas() {
        double cw = skyCanvas.getWidth();
        double ch = skyCanvas.getHeight();
        GraphicsContext gc = skyCanvas.getGraphicsContext2D();
        gc.setFill(Color.web("#050810"));
        gc.fillRect(0, 0, cw, ch);

        if (renderedFxImage == null || currentImage == null) {
            gc.setFill(Color.web("#91A6BF"));
            gc.setFont(Font.font("Inter", 14));
            gc.fillText("Upload a FITS, PNG, or JPEG telescope image to inspect sky coordinates and exoplanet hosts.", 40, ch * 0.5);
            return;
        }

        double iw = renderedFxImage.getWidth();
        double ih = renderedFxImage.getHeight();
        gc.setImageSmoothing(false);
        gc.drawImage(renderedFxImage, panX, panY, iw * zoom, ih * zoom);

        if (gridCheck.isSelected() && currentImage.hasValidWcs()) {
            drawWcsGrid(gc, currentImage.wcsSolution(), iw, ih);
        }

        if (currentResult != null && !currentResult.matchedSystems().isEmpty()) {
            drawHostMarkers(gc, currentResult.matchedSystems(), ih);
        }
    }

    private void drawWcsGrid(GraphicsContext gc, WcsSolution wcs, double iw, double ih) {
        SkyFootprint fp = wcs.computeFootprint();
        double stepDeg = chooseGridStepDeg(Math.max(fp.fovWidthDeg(), fp.fovHeightDeg()));
        if (stepDeg <= 0) return;

        gc.setStroke(Color.web("#42E8F5", 0.20));
        gc.setLineWidth(1.0);

        double decStart = Math.floor(fp.minDecDeg() / stepDeg) * stepDeg;
        for (double dec = decStart; dec <= fp.maxDecDeg() + stepDeg; dec += stepDeg) {
            if (dec < -90 || dec > 90) continue;
            List<double[]> pts = new ArrayList<>();
            for (int i = 0; i <= 16; i++) {
                double ra = fp.centerRaDeg() + (i - 8) * (fp.fovWidthDeg() * 0.1);
                try {
                    PixelCoordinate p = wcs.skyToPixel(ra, dec);
                    pts.add(new double[]{panX + p.x() * zoom, panY + (ih - 1.0 - p.y()) * zoom});
                } catch (IllegalArgumentException ignored) {
                }
            }
            strokePolyline(gc, pts);
        }

        double raStepDeg = stepDeg / Math.max(0.2, Math.cos(Math.toRadians(fp.centerDecDeg())));
        double raStart = Math.floor((fp.centerRaDeg() - fp.fovWidthDeg()) / raStepDeg) * raStepDeg;
        for (double ra = raStart; ra <= fp.centerRaDeg() + fp.fovWidthDeg() + raStepDeg; ra += raStepDeg) {
            List<double[]> pts = new ArrayList<>();
            for (int i = 0; i <= 16; i++) {
                double dec = fp.minDecDeg() + i * ((fp.maxDecDeg() - fp.minDecDeg()) / 16.0);
                if (dec < -90 || dec > 90) continue;
                try {
                    PixelCoordinate p = wcs.skyToPixel(ra, dec);
                    pts.add(new double[]{panX + p.x() * zoom, panY + (ih - 1.0 - p.y()) * zoom});
                } catch (IllegalArgumentException ignored) {
                }
            }
            strokePolyline(gc, pts);
        }
    }

    private void drawHostMarkers(GraphicsContext gc, List<ExoplanetHostSystem> systems, double ih) {
        List<double[]> placedBoxes = new ArrayList<>();
        gc.setFont(Font.font("JetBrains Mono", FontWeight.BOLD, 11));

        for (ExoplanetHostSystem sys : systems) {
            double cx = panX + sys.pixelX() * zoom;
            double cy = panY + (ih - 1.0 - sys.pixelY()) * zoom;
            boolean isSelected = selectedHost != null && selectedHost.hostName().equals(sys.hostName());
            boolean isHovered = hoveredHost != null && hoveredHost.hostName().equals(sys.hostName());

            Color ringColor = isSelected ? Color.web("#F7C66F")
                    : (isHovered ? Color.web("#A78BFA")
                    : (sys.inImageBounds() ? Color.web("#42E8F5") : Color.web("#A78BFA", 0.7)));
            double r = isSelected ? 13.0 : (isHovered ? 11.0 : 8.5);

            if (isSelected) {
                double pulseR = r + 5.0 + 2.5 * Math.sin(pulsePhase);
                gc.setStroke(Color.web("#A78BFA", 0.55));
                gc.setLineWidth(1.4);
                gc.strokeOval(cx - pulseR, cy - pulseR, 2 * pulseR, 2 * pulseR);
            }

            gc.setStroke(ringColor);
            gc.setLineWidth(isSelected ? 2.4 : 1.7);
            gc.strokeOval(cx - r, cy - r, 2 * r, 2 * r);
            gc.strokeLine(cx - r - 4, cy, cx - r + 2, cy);
            gc.strokeLine(cx + r - 2, cy, cx + r + 4, cy);
            gc.strokeLine(cx, cy - r - 4, cx, cy - r + 2);
            gc.strokeLine(cx, cy + r - 2, cx, cy + r + 4);

            String label = sys.hostName() + " (" + sys.planetCount() + ")";
            double labelW = label.length() * 6.8 + 10;
            double labelH = 16;

            // Try 4 quadrant offsets for smart collision-free label placement
            double[][] candidates = {
                    {cx + r + 6, cy + 4},
                    {cx - r - labelW - 4, cy + 4},
                    {cx + r + 6, cy - r - 2},
                    {cx + r + 6, cy + r + 12}
            };
            double chosenX = candidates[0][0];
            double chosenY = candidates[0][1];
            boolean foundSpot = false;
            for (double[] cand : candidates) {
                double bx = cand[0];
                double by = cand[1];
                boolean collides = declutterCheck.isSelected() && !isSelected && !isHovered && placedBoxes.stream()
                        .anyMatch(p -> Math.abs(p[0] - bx) < (p[2] + labelW) * 0.52 && Math.abs(p[1] - by) < 17);
                if (!collides) {
                    chosenX = bx;
                    chosenY = by;
                    foundSpot = true;
                    break;
                }
            }

            if (foundSpot || isSelected || isHovered || !declutterCheck.isSelected()) {
                placedBoxes.add(new double[]{chosenX, chosenY, labelW, labelH});
                gc.setFill(Color.web("#070B14", 0.84));
                gc.fillRoundRect(chosenX - 4, chosenY - 12, labelW, labelH, 5, 5);
                gc.setStroke(ringColor.deriveColor(0, 1, 1, 0.45));
                gc.setLineWidth(0.9);
                gc.strokeRoundRect(chosenX - 4, chosenY - 12, labelW, labelH, 5, 5);
                gc.setFill(ringColor);
                gc.fillText(label, chosenX + 1, chosenY);
            }
        }
    }

    private ExoplanetHostSystem findNearestHostAtCanvas(double canvasX, double canvasY, double maxRadius) {
        if (currentImage == null || currentResult == null) return null;
        double ih = currentImage.height();
        ExoplanetHostSystem best = null;
        double bestDist = maxRadius;
        for (ExoplanetHostSystem sys : currentResult.matchedSystems()) {
            double cx = panX + sys.pixelX() * zoom;
            double cy = panY + (ih - 1.0 - sys.pixelY()) * zoom;
            double d = Math.hypot(cx - canvasX, cy - canvasY);
            if (d < bestDist) {
                bestDist = d;
                best = sys;
            }
        }
        return best;
    }

    private void updateMarkerHover(double canvasX, double canvasY, double screenX, double screenY) {
        ExoplanetHostSystem hit = findNearestHostAtCanvas(canvasX, canvasY, 18.0);
        if (hit != hoveredHost) {
            hoveredHost = hit;
            redrawCanvas();
        }
        if (hit != null) {
            markerTooltip.setText(String.format(Locale.US,
                    "%s  (%d confirmed exoplanet%s)\nJ2000: %s\nClick marker to inspect system",
                    hit.hostName(), hit.planetCount(), hit.planetCount() == 1 ? "" : "s",
                    new SkyCoordinate(hit.raDeg(), hit.decDeg()).formatSexagesimal()));
            markerTooltip.show(skyCanvas, screenX + 14, screenY + 14);
        } else {
            markerTooltip.hide();
        }
    }

    private void selectHostSystem(ExoplanetHostSystem sys) {
        this.selectedHost = sys;
        hostDetailTitle.setText(sys.hostName() + " (" + sys.planetCount() + " planet" + (sys.planetCount() == 1 ? "" : "s") + ")");
        hostCoordsVal.setText(new SkyCoordinate(sys.raDeg(), sys.decDeg()).formatSexagesimal());
        hostIdsVal.setText((sys.ticId() != null ? sys.ticId() : "—")
                + (sys.gaiaId() != null ? " | " + sys.gaiaId() : ""));
        hostStellarVal.setText(String.format(Locale.US, "R*=%.2f R\u2609 | M*=%.2f M\u2609 | Teff=%.0f K",
                sys.stellarRadiusSolar(), sys.stellarMassSolar(), sys.stellarTeffK()));
        hostMatchVal.setText(sys.matchConfidence() + " (\u00b1" + sys.positionalUncertaintyArcsec() + "\")");

        planetsBox.getChildren().clear();
        for (CatalogExoplanet pl : sys.planets()) {
            VBox card = AstraComponents.planetCard(pl, sys.hostName());
            Button orbitalBtn = new Button("Explore " + pl.planetName() + " in ORBITAL (Artistic Transition)");
            orbitalBtn.getStyleClass().add("btn-secondary");
            orbitalBtn.setMaxWidth(Double.MAX_VALUE);
            orbitalBtn.setOnAction(e -> {
                if (onExploreOrbital != null) {
                    onExploreOrbital.accept(org.astra.desktop.orbital.OrbitalPlanetModel.fromCatalogExoplanet(
                            pl, sys.ticId(), sys.gaiaId(),
                            sys.stellarRadiusSolar(), sys.stellarMassSolar(), sys.stellarTeffK(), Double.NaN));
                }
            });
            card.getChildren().add(orbitalBtn);
            planetsBox.getChildren().add(card);
        }

        searchMastBtn.setDisable(false);
        mastObsBox.getItems().clear();
        mastObsBox.setDisable(true);
        openInExplorerBtn.setDisable(true);
        mastStatusLabel.setText("Click 'Search NASA MAST Light Curves' to check Kepler/TESS time-series availability.");
        redrawCanvas();
    }

    public void setOnExploreOrbital(Consumer<org.astra.desktop.orbital.OrbitalPlanetModel> onExploreOrbital) {
        this.onExploreOrbital = onExploreOrbital;
    }

    private void searchMastForSelectedHost() {
        if (selectedHost == null) return;
        searchMastBtn.setDisable(true);
        mastStatusLabel.setText("Querying NASA MAST CAOM for " + selectedHost.hostName() + "...");

        Thread t = new Thread(() -> {
            try {
                List<MastObservationFinder.MastTimeSeriesObservation> obs =
                        mastFinder.findTimeSeriesObservations(selectedHost.raDeg(), selectedHost.decDeg());
                Platform.runLater(() -> {
                    searchMastBtn.setDisable(false);
                    if (obs.isEmpty()) {
                        mastObsBox.getItems().clear();
                        mastObsBox.setDisable(true);
                        openInExplorerBtn.setDisable(true);
                        mastStatusLabel.setText("No Kepler/K2/TESS time-series FITS found in MAST at this coordinate.");
                    } else {
                        mastObsBox.getItems().setAll(obs);
                        mastObsBox.getSelectionModel().select(0);
                        mastObsBox.setDisable(false);
                        openInExplorerBtn.setDisable(false);
                        mastStatusLabel.setText("Found " + obs.size() + " MAST time-series FITS observation(s).");
                    }
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    searchMastBtn.setDisable(false);
                    mastStatusLabel.setText("MAST search failed: " + ex.getMessage());
                });
            }
        }, "astra-skyvision-mast");
        t.setDaemon(true);
        t.start();
    }

    private void downloadAndOpenSelectedMastObs() {
        MastObservationFinder.MastTimeSeriesObservation obs = mastObsBox.getValue();
        if (obs == null) return;
        openInExplorerBtn.setDisable(true);
        mastStatusLabel.setText("Downloading " + obs.suggestedFileName() + " from NASA MAST...");

        Thread t = new Thread(() -> {
            try {
                Path destDir = Path.of(System.getProperty("user.home", "."), ".astra", "downloads");
                Path fitsFile = mastFinder.downloadProduct(obs, destDir);
                Platform.runLater(() -> {
                    openInExplorerBtn.setDisable(false);
                    mastStatusLabel.setText("Opened " + fitsFile.getFileName() + " in Data Explorer.");
                    openLightCurveConsumer.accept(fitsFile);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    openInExplorerBtn.setDisable(false);
                    mastStatusLabel.setText("Download failed: " + ex.getMessage());
                });
            }
        }, "astra-skyvision-download");
        t.setDaemon(true);
        t.start();
    }

    private void updateCursorReadout(double canvasX, double canvasY) {
        if (currentImage == null) return;
        double x = (canvasX - panX) / zoom;
        double yTop = (canvasY - panY) / zoom;
        double yFits = currentImage.height() - 1.0 - yTop;
        int ix = (int) Math.round(x);
        int iy = (int) Math.round(yFits);

        if (ix >= 0 && ix < currentImage.width() && iy >= 0 && iy < currentImage.height()) {
            double val = currentImage.getPixelIntensity(ix, iy);
            cursorPixelLabel.setText(String.format(Locale.US, "px (%d, %d) | %.1f", ix, iy, val));
            if (currentImage.hasValidWcs()) {
                try {
                    SkyCoordinate sc = currentImage.wcsSolution().pixelToSky(x, yFits);
                    cursorSkyLabel.setText(sc.formatSexagesimal());
                } catch (IllegalArgumentException ex) {
                    cursorSkyLabel.setText("Outside projection");
                }
            } else {
                cursorSkyLabel.setText("Uncalibrated");
            }
        } else {
            cursorPixelLabel.setText("px: outside");
            cursorSkyLabel.setText("J2000: —");
        }
    }

    private static void strokePolyline(GraphicsContext gc, List<double[]> pts) {
        if (pts.size() < 2) return;
        for (int i = 0; i < pts.size() - 1; i++) {
            gc.strokeLine(pts.get(i)[0], pts.get(i)[1], pts.get(i + 1)[0], pts.get(i + 1)[1]);
        }
    }

    private static double chooseGridStepDeg(double fovDeg) {
        double raw = fovDeg / 4.0;
        double[] steps = {0.01, 0.02, 0.05, 0.1, 0.25, 0.5, 1.0, 2.0, 5.0};
        for (double s : steps) {
            if (s >= raw) return s;
        }
        return 5.0;
    }
}
