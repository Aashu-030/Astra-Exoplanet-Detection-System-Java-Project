package org.astra.desktop.views;

import javafx.application.Platform;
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
import org.astra.astronomy.mast.MastObservationFinder;
import org.astra.astronomy.skyvision.AstrometryNetClient;
import org.astra.astronomy.skyvision.SkyVisionService;
import org.astra.astronomy.skyvision.TelescopeImageData;
import org.astra.core.skyvision.*;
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
 * Workspace 8: ASTRA Sky Vision — Telescope Image Exoplanet Identification.
 *
 * <p>Supports 2D FITS images (with WCS extraction) and PNG/JPEG images (with consent-gated
 * Astrometry.net plate solving), spatial querying of the NASA Exoplanet Archive ({@code pscomppars}),
 * interactive zoom/pan sky viewer with RA/Dec coordinate grid and decluttered host markers,
 * and direct handoff to NASA MAST light-curve retrieval and ASTRA's Transit Detection pipeline.
 */
public class SkyVisionView extends BorderPane {

    private final SkyVisionService skyVisionService = new SkyVisionService();
    private final MastObservationFinder mastFinder = new MastObservationFinder();
    private final Supplier<Stage> stageSupplier;
    private final Consumer<String> statusConsumer;
    private final Consumer<Path> openLightCurveConsumer;

    private Path currentImagePath;
    private TelescopeImageData currentImage;
    private WritableImage renderedFxImage;
    private SkyVisionAnalysisResult currentResult;
    private ExoplanetHostSystem selectedHost;

    // Viewer transform state
    private double zoom = 1.0;
    private double panX = 0.0;
    private double panY = 0.0;
    private double dragStartX;
    private double dragStartY;
    private boolean dragging = false;

    // Left controls
    private final Label metaFileVal = new Label("None");
    private final Label metaDimsVal = new Label("—");
    private final Label metaRangeVal = new Label("—");
    private final Label wcsStatusBadge = AstraComponents.badge("No Image", "badge-info");
    private final Label wcsCenterVal = new Label("—");
    private final Label wcsFovVal = new Label("—");
    private final Label wcsScaleVal = new Label("—");
    private final Label wcsProjVal = new Label("—");
    private final Label wcsProvVal = new Label("—");
    private final Button plateSolveBtn = new Button("Plate Solve (Astrometry.net)");

    private final ComboBox<TelescopeImageData.StretchMode> stretchBox = new ComboBox<>();
    private final CheckBox invertCheck = new CheckBox("Invert Intensity");
    private final CheckBox gridCheck = new CheckBox("Show RA/Dec Coordinate Grid");
    private final CheckBox declutterCheck = new CheckBox("Declutter Crowded Labels");

    private final TextField marginField = new TextField("0.02");
    private final CheckBox useCacheCheck = new CheckBox("Use Local Catalog Cache");
    private final Label cacheCountLabel = new Label("Cache: checking...");
    private final Button identifyBtn = new Button("Identify Exoplanet Hosts");

    // Center viewer
    private final Pane canvasHost = new Pane();
    private final Canvas skyCanvas = new Canvas(800, 600);
    private final Label cursorPixelLabel = new Label("Pixel: —");
    private final Label cursorSkyLabel = new Label("J2000 Sky: —");

    // Right results
    private final Label resultsSummaryLabel = new Label("Upload a telescope image or load a verified DSS2 field.");
    private final Label resultsSourceLabel = new Label("");
    private final ListView<ExoplanetHostSystem> hostListView = new ListView<>();
    private final Label hostDetailTitle = new Label("Select an Exoplanet Host");
    private final Label hostCoordsVal = new Label("—");
    private final Label hostIdsVal = new Label("—");
    private final Label hostStellarVal = new Label("—");
    private final Label hostMatchVal = new Label("—");
    private final VBox planetsBox = new VBox(8);

    // MAST Light Curve integration
    private final Button searchMastBtn = new Button("Search NASA MAST Light Curves");
    private final ComboBox<MastObservationFinder.MastTimeSeriesObservation> mastObsBox = new ComboBox<>();
    private final Button openInExplorerBtn = new Button("Open in Light Curve Explorer →");
    private final Label mastStatusLabel = new Label("");

    public SkyVisionView(
            Supplier<Stage> stageSupplier,
            Consumer<String> statusConsumer,
            Consumer<Path> openLightCurveConsumer
    ) {
        this.stageSupplier = stageSupplier;
        this.statusConsumer = statusConsumer;
        this.openLightCurveConsumer = openLightCurveConsumer;

        setPadding(new Insets(12));
        setLeft(buildLeftPanel());
        setCenter(buildCenterViewer());
        setRight(buildRightPanel());

        refreshCacheStatus();
    }

    private ScrollPane buildLeftPanel() {
        VBox left = new VBox(12);
        left.setPrefWidth(308);
        left.setPadding(new Insets(0, 12, 8, 0));

        // 1. Upload & Fixtures
        Button uploadBtn = new Button("Upload Telescope Image");
        uploadBtn.getStyleClass().add("btn-primary");
        uploadBtn.setMaxWidth(Double.MAX_VALUE);
        uploadBtn.setOnAction(e -> openImageDialog());

        Button k10Btn = new Button("Kepler-10 Field");
        k10Btn.getStyleClass().add("btn-secondary");
        k10Btn.setOnAction(e -> loadAndAnalyzePath(
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler10_dss2_red.fits")));

        Button hatp7Btn = new Button("HAT-P-7 Field");
        hatp7Btn.getStyleClass().add("btn-secondary");
        hatp7Btn.setOnAction(e -> loadAndAnalyzePath(
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\hatp7_dss2_red.fits")));

        Button k11Btn = new Button("Kepler-11 Wide");
        k11Btn.getStyleClass().add("btn-secondary");
        k11Btn.setOnAction(e -> loadAndAnalyzePath(
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler11_field_dss2_red.fits")));

        FlowPane quickFields = new FlowPane(6, 6, k10Btn, hatp7Btn, k11Btn);

        VBox uploadCard = AstraComponents.sectionCard(
                "1. Telescope Image Input",
                uploadBtn,
                new Label("Verified DSS2 Red Sky Fields:"),
                quickFields,
                AstraComponents.keyValueRow("File", metaFileVal),
                AstraComponents.keyValueRow("Dimensions", metaDimsVal),
                AstraComponents.keyValueRow("Intensity", metaRangeVal)
        );

        // 2. Astrometric Calibration
        plateSolveBtn.getStyleClass().add("btn-accent-violet");
        plateSolveBtn.setMaxWidth(Double.MAX_VALUE);
        plateSolveBtn.setDisable(true);
        plateSolveBtn.setOnAction(e -> promptConsentAndPlateSolve());

        HBox wcsStatusRow = new HBox(8, new Label("Status:"), wcsStatusBadge);
        wcsStatusRow.setAlignment(Pos.CENTER_LEFT);

        VBox wcsCard = AstraComponents.sectionCard(
                "2. Astrometric Calibration (WCS)",
                wcsStatusRow,
                AstraComponents.keyValueRow("Center", wcsCenterVal),
                AstraComponents.keyValueRow("Field of View", wcsFovVal),
                AstraComponents.keyValueRow("Pixel Scale", wcsScaleVal),
                AstraComponents.keyValueRow("Projection", wcsProjVal),
                AstraComponents.keyValueRow("Provenance", wcsProvVal),
                plateSolveBtn
        );

        // 3. Display Controls
        stretchBox.getItems().setAll(TelescopeImageData.StretchMode.values());
        stretchBox.setValue(TelescopeImageData.StretchMode.ASINH);
        stretchBox.setMaxWidth(Double.MAX_VALUE);
        stretchBox.setOnAction(e -> rerenderImage());

        invertCheck.setOnAction(e -> rerenderImage());
        gridCheck.setSelected(true);
        gridCheck.setOnAction(e -> redrawCanvas());
        declutterCheck.setSelected(true);
        declutterCheck.setOnAction(e -> redrawCanvas());

        VBox displayCard = AstraComponents.sectionCard(
                "3. Image Display & Overlays",
                AstraComponents.labeledField("Intensity Stretch", stretchBox),
                invertCheck,
                gridCheck,
                declutterCheck
        );

        // 4. Catalog Search
        useCacheCheck.setSelected(true);
        cacheCountLabel.getStyleClass().add("muted-text");

        identifyBtn.getStyleClass().add("btn-primary");
        identifyBtn.setMaxWidth(Double.MAX_VALUE);
        identifyBtn.setDisable(true);
        identifyBtn.setOnAction(e -> runIdentification());

        Button syncCacheBtn = new Button("Sync Full NASA Catalog");
        syncCacheBtn.getStyleClass().add("btn-secondary");
        syncCacheBtn.setMaxWidth(Double.MAX_VALUE);
        syncCacheBtn.setOnAction(e -> syncFullCatalog());

        VBox catalogCard = AstraComponents.sectionCard(
                "4. NASA Exoplanet Catalog",
                AstraComponents.labeledField("Edge Margin (deg)", marginField),
                useCacheCheck,
                cacheCountLabel,
                identifyBtn,
                syncCacheBtn
        );

        left.getChildren().addAll(uploadCard, wcsCard, displayCard, catalogCard);

        ScrollPane sp = new ScrollPane(left);
        sp.setFitToWidth(true);
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sp.setStyle("-fx-background-color: transparent;");
        return sp;
    }

    private VBox buildCenterViewer() {
        VBox center = new VBox(8);
        center.setPadding(new Insets(0, 12, 0, 0));

        Button zoomInBtn = new Button("Zoom +");
        zoomInBtn.getStyleClass().add("btn-secondary");
        zoomInBtn.setOnAction(e -> applyZoom(1.25, canvasHost.getWidth() * 0.5, canvasHost.getHeight() * 0.5));

        Button zoomOutBtn = new Button("Zoom -");
        zoomOutBtn.getStyleClass().add("btn-secondary");
        zoomOutBtn.setOnAction(e -> applyZoom(0.8, canvasHost.getWidth() * 0.5, canvasHost.getHeight() * 0.5));

        Button fitBtn = new Button("Fit Image");
        fitBtn.getStyleClass().add("btn-secondary");
        fitBtn.setOnAction(e -> fitImageToCanvas());

        cursorPixelLabel.getStyleClass().add("muted-text");
        cursorSkyLabel.setStyle("-fx-text-fill: #38BDF8; -fx-font-family: 'Consolas', monospace;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox toolbar = new HBox(8, zoomInBtn, zoomOutBtn, fitBtn, spacer, cursorPixelLabel, new Label("|"), cursorSkyLabel);
        toolbar.getStyleClass().add("card-subtle");
        toolbar.setAlignment(Pos.CENTER_LEFT);

        canvasHost.setStyle("-fx-background-color: #070B16; -fx-border-color: #243247; -fx-border-radius: 10; -fx-background-radius: 10;");
        VBox.setVgrow(canvasHost, Priority.ALWAYS);
        canvasHost.getChildren().add(skyCanvas);

        // Bind canvas size to host pane
        skyCanvas.widthProperty().bind(canvasHost.widthProperty());
        skyCanvas.heightProperty().bind(canvasHost.heightProperty());
        canvasHost.widthProperty().addListener((o, ov, nv) -> redrawCanvas());
        canvasHost.heightProperty().addListener((o, ov, nv) -> redrawCanvas());

        // Interactive zoom, pan, cursor inspection, and marker selection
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
                selectNearestHostAtCanvas(e.getX(), e.getY());
            }
        });

        canvasHost.setOnMouseMoved(e -> updateCursorReadout(e.getX(), e.getY()));

        center.getChildren().addAll(toolbar, canvasHost);
        return center;
    }

    private ScrollPane buildRightPanel() {
        VBox right = new VBox(12);
        right.setPrefWidth(368);
        right.setPadding(new Insets(0, 0, 8, 0));

        resultsSummaryLabel.setWrapText(true);
        resultsSummaryLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: #F3F6FC;");
        resultsSourceLabel.setWrapText(true);
        resultsSourceLabel.getStyleClass().add("muted-text");

        hostListView.setPrefHeight(165);
        hostListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(ExoplanetHostSystem item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(String.format(Locale.US, "%s (%d planet%s)  |  px (%.1f, %.1f)%s",
                            item.hostName(),
                            item.planetCount(),
                            item.planetCount() == 1 ? "" : "s",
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

        VBox listCard = AstraComponents.sectionCard(
                "Identified Exoplanet Systems",
                resultsSummaryLabel,
                resultsSourceLabel,
                hostListView
        );

        hostDetailTitle.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: #38BDF8;");
        Label disclaimer = new Label(
                "Positional catalog match only. A single static telescope image cannot resolve an exoplanet "
                        + "or reveal a transit; select MAST Light Curves below for time-series transit analysis.");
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

        VBox detailCard = AstraComponents.sectionCard(
                "Selected Host & Planets",
                hostDetailTitle,
                AstraComponents.keyValueRow("Sky Position", hostCoordsVal),
                AstraComponents.keyValueRow("Identifiers", hostIdsVal),
                AstraComponents.keyValueRow("Host Star", hostStellarVal),
                AstraComponents.keyValueRow("Match Status", hostMatchVal),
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
        sp.setStyle("-fx-background-color: transparent;");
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
                    hostListView.getItems().clear();
                    planetsBox.getChildren().clear();
                    updateImageMetadataUi();
                    rerenderImage();
                    fitImageToCanvas();
                    if (img.hasValidWcs()) {
                        runIdentification();
                    } else {
                        resultsSummaryLabel.setText("No valid WCS coordinates in this image.");
                        resultsSourceLabel.setText(img.wcsStatusMessage() + " Use 'Plate Solve (Astrometry.net)' with explicit consent.");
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
        if (currentImage == null || !currentImage.hasValidWcs()) {
            return;
        }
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
                    hostListView.getItems().setAll(res.matchedSystems());
                    if (res.matchedSystems().isEmpty()) {
                        resultsSummaryLabel.setText("0 confirmed exoplanet-hosting systems found in this field.");
                        selectedHost = null;
                        planetsBox.getChildren().clear();
                        hostDetailTitle.setText("No Catalog Matches in Field");
                        searchMastBtn.setDisable(true);
                    } else {
                        resultsSummaryLabel.setText(String.format(Locale.US,
                                "%d Host System%s | %d Confirmed Exoplanet%s in Field",
                                res.matchedSystems().size(), res.matchedSystems().size() == 1 ? "" : "s",
                                res.totalPlanetsInField(), res.totalPlanetsInField() == 1 ? "" : "s"));
                        hostListView.getSelectionModel().select(0);
                    }
                    resultsSourceLabel.setText(res.catalogSource() + " | Retrieved "
                            + DateTimeFormatter.ISO_INSTANT.format(res.retrievedAt().atOffset(ZoneOffset.UTC)));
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
        apiKeyField.setPromptText("Astrometry.net API key (or set ASTROMETRY_NET_API_KEY)");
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
        if (choice.isEmpty() || choice.get() != ButtonType.OK) {
            return;
        }
        if (!consentCheck.isSelected()) {
            statusConsumer.accept("Plate solve cancelled: explicit user consent checkbox was not selected.");
            return;
        }

        String apiKey = apiKeyField.getText();
        plateSolveBtn.setDisable(true);
        statusConsumer.accept("Sky Vision: Uploading image to Astrometry.net for plate solving...");

        Thread t = new Thread(() -> {
            try {
                TelescopeImageData solved = skyVisionService.plateSolveImage(
                        currentImage, currentImagePath, apiKey, true, new AtomicBoolean(false));
                Platform.runLater(() -> {
                    this.currentImage = solved;
                    updateImageMetadataUi();
                    redrawCanvas();
                    runIdentification();
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    plateSolveBtn.setDisable(false);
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
                    cacheCountLabel.setText("Cache: " + count + " confirmed planets (pscomppars)");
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
        cacheCountLabel.setText(count > 0
                ? "Cache: " + count + " planets ready"
                : "Cache: empty (live TAP or Sync)");
    }

    private void updateImageMetadataUi() {
        if (currentImage == null) return;
        metaFileVal.setText(currentImage.fileName());
        metaDimsVal.setText(currentImage.width() + " x " + currentImage.height() + " px (" + currentImage.format() + ")");
        metaRangeVal.setText(String.format(Locale.US, "%.1f .. %.1f", currentImage.minVal(), currentImage.maxVal()));

        if (currentImage.hasValidWcs()) {
            WcsSolution wcs = currentImage.wcsSolution();
            SkyFootprint fp = wcs.computeFootprint();
            wcsStatusBadge.setText("WCS Verified");
            wcsStatusBadge.getStyleClass().setAll("badge", "badge-success");
            wcsCenterVal.setText(new SkyCoordinate(fp.centerRaDeg(), fp.centerDecDeg()).formatSexagesimal());
            wcsFovVal.setText(String.format(Locale.US, "%.2f' x %.2f'", fp.fovWidthDeg() * 60.0, fp.fovHeightDeg() * 60.0));
            wcsScaleVal.setText(String.format(Locale.US, "%.3f \"/px (PA %.1f\u00b0)", fp.pixelScaleArcsecPerPx(), fp.orientationDeg()));
            wcsProjVal.setText(wcs.ctype1() + " / " + wcs.ctype2());
            wcsProvVal.setText(wcs.provenance());
            identifyBtn.setDisable(false);
            plateSolveBtn.setDisable(false);
        } else {
            wcsStatusBadge.setText("Plate Solve Required");
            wcsStatusBadge.getStyleClass().setAll("badge", "badge-warning");
            wcsCenterVal.setText("Unknown");
            wcsFovVal.setText("Unknown");
            wcsScaleVal.setText("Unknown");
            wcsProjVal.setText("None");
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
        gc.setFill(Color.web("#070B16"));
        gc.fillRect(0, 0, cw, ch);

        if (renderedFxImage == null || currentImage == null) {
            gc.setFill(Color.web("#9CAFC5"));
            gc.setFont(Font.font("System", 14));
            gc.fillText("Upload a FITS, PNG, or JPEG telescope image to inspect sky coordinates and exoplanet hosts.", 40, ch * 0.5);
            return;
        }

        double iw = renderedFxImage.getWidth();
        double ih = renderedFxImage.getHeight();
        gc.setImageSmoothing(false);
        gc.drawImage(renderedFxImage, panX, panY, iw * zoom, ih * zoom);

        // Coordinate grid
        if (gridCheck.isSelected() && currentImage.hasValidWcs()) {
            drawWcsGrid(gc, currentImage.wcsSolution(), iw, ih);
        }

        // Host markers
        if (currentResult != null && !currentResult.matchedSystems().isEmpty()) {
            drawHostMarkers(gc, currentResult.matchedSystems(), ih);
        }
    }

    private void drawWcsGrid(GraphicsContext gc, WcsSolution wcs, double iw, double ih) {
        SkyFootprint fp = wcs.computeFootprint();
        double stepDeg = chooseGridStepDeg(Math.max(fp.fovWidthDeg(), fp.fovHeightDeg()));
        if (stepDeg <= 0) return;

        gc.setStroke(Color.web("#38BDF8", 0.28));
        gc.setLineWidth(1.0);
        gc.setFill(Color.web("#38BDF8", 0.78));
        gc.setFont(Font.font("Consolas", 10));

        double decStart = Math.floor(fp.minDecDeg() / stepDeg) * stepDeg;
        for (double dec = decStart; dec <= fp.maxDecDeg() + stepDeg; dec += stepDeg) {
            if (dec < -90 || dec > 90) continue;
            List<double[]> pts = new ArrayList<>();
            for (int i = 0; i <= 16; i++) {
                double ra = fp.centerRaDeg() + (i - 8) * (fp.fovWidthDeg() * 0.1);
                try {
                    PixelCoordinate p = wcs.skyToPixel(ra, dec);
                    double cx = panX + p.x() * zoom;
                    double cy = panY + (ih - 1.0 - p.y()) * zoom;
                    pts.add(new double[]{cx, cy});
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
                    double cx = panX + p.x() * zoom;
                    double cy = panY + (ih - 1.0 - p.y()) * zoom;
                    pts.add(new double[]{cx, cy});
                } catch (IllegalArgumentException ignored) {
                }
            }
            strokePolyline(gc, pts);
        }
    }

    private void drawHostMarkers(GraphicsContext gc, List<ExoplanetHostSystem> systems, double ih) {
        List<double[]> placedLabels = new ArrayList<>();
        gc.setFont(Font.font("System", FontWeight.BOLD, 11));

        for (ExoplanetHostSystem sys : systems) {
            double cx = panX + sys.pixelX() * zoom;
            double cy = panY + (ih - 1.0 - sys.pixelY()) * zoom;
            boolean isSelected = selectedHost != null && selectedHost.hostName().equals(sys.hostName());

            Color ringColor = isSelected ? Color.web("#FBBF24")
                    : (sys.inImageBounds() ? Color.web("#34D399") : Color.web("#818CF8"));
            double r = isSelected ? 13.0 : 9.0;

            gc.setStroke(ringColor);
            gc.setLineWidth(isSelected ? 2.4 : 1.7);
            gc.strokeOval(cx - r, cy - r, 2 * r, 2 * r);
            gc.strokeLine(cx - r - 4, cy, cx - r + 2, cy);
            gc.strokeLine(cx + r - 2, cy, cx + r + 4, cy);
            gc.strokeLine(cx, cy - r - 4, cx, cy - r + 2);
            gc.strokeLine(cx, cy + r - 2, cx, cy + r + 4);

            String label = sys.hostName() + " (" + sys.planetCount() + ")";
            double lx = cx + r + 5;
            double ly = cy + 4;
            boolean overlaps = declutterCheck.isSelected() && !isSelected && placedLabels.stream()
                    .anyMatch(p -> Math.abs(p[0] - lx) < 95 && Math.abs(p[1] - ly) < 16);

            if (!overlaps) {
                placedLabels.add(new double[]{lx, ly});
                gc.setFill(Color.web("#0B1020", 0.78));
                gc.fillRoundRect(lx - 3, ly - 11, label.length() * 6.5 + 8, 15, 4, 4);
                gc.setFill(ringColor);
                gc.fillText(label, lx + 1, ly);
            }
        }
    }

    private void selectNearestHostAtCanvas(double canvasX, double canvasY) {
        if (currentImage == null || currentResult == null) return;
        double ih = currentImage.height();
        ExoplanetHostSystem best = null;
        double bestDist = 22.0;
        for (ExoplanetHostSystem sys : currentResult.matchedSystems()) {
            double cx = panX + sys.pixelX() * zoom;
            double cy = panY + (ih - 1.0 - sys.pixelY()) * zoom;
            double d = Math.hypot(cx - canvasX, cy - canvasY);
            if (d < bestDist) {
                bestDist = d;
                best = sys;
            }
        }
        if (best != null) {
            hostListView.getSelectionModel().select(best);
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
        hostMatchVal.setText(sys.matchConfidence() + " (+/-" + sys.positionalUncertaintyArcsec() + "\")");

        planetsBox.getChildren().clear();
        for (CatalogExoplanet pl : sys.planets()) {
            VBox card = new VBox(4);
            card.getStyleClass().add("card-subtle");
            Label name = new Label(pl.planetName());
            name.setStyle("-fx-font-weight: bold; -fx-text-fill: #34D399;");

            String props = String.format(Locale.US,
                    "Rp: %s  |  Mp: %s\nPeriod: %s  |  a: %s  |  Teq: %s\nDiscovered: %s (%s)\nRef: %s",
                    fmtVal(pl.planetRadiusEarth(), pl.planetRadiusErr(), "R\u2295"),
                    fmtVal(pl.planetMassEarth(), pl.planetMassErr(), "M\u2295"),
                    fmtVal(pl.orbitalPeriodDays(), pl.orbitalPeriodErr(), "d"),
                    fmtVal(pl.semiMajorAxisAu(), pl.semiMajorAxisErr(), "AU"),
                    Double.isFinite(pl.equilibriumTempK()) ? String.format(Locale.US, "%.0f K", pl.equilibriumTempK()) : "—",
                    pl.discoveryMethod() != null ? pl.discoveryMethod() : "—",
                    pl.discoveryYear() != null ? pl.discoveryYear().toString() : "—",
                    pl.reference());
            Label body = new Label(props);
            body.setWrapText(true);
            body.getStyleClass().add("muted-text");
            card.getChildren().addAll(name, body);
            planetsBox.getChildren().add(card);
        }

        searchMastBtn.setDisable(false);
        mastObsBox.getItems().clear();
        mastObsBox.setDisable(true);
        openInExplorerBtn.setDisable(true);
        mastStatusLabel.setText("Click 'Search NASA MAST Light Curves' to check Kepler/TESS time-series availability.");
        redrawCanvas();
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
            cursorPixelLabel.setText(String.format(Locale.US, "px (%d, %d) | val=%.2f", ix, iy, val));
            if (currentImage.hasValidWcs()) {
                try {
                    SkyCoordinate sc = currentImage.wcsSolution().pixelToSky(x, yFits);
                    cursorSkyLabel.setText(sc.formatSexagesimal()
                            + String.format(Locale.US, " (%.4f\u00b0, %.4f\u00b0)", sc.raDeg(), sc.decDeg()));
                } catch (IllegalArgumentException ex) {
                    cursorSkyLabel.setText("Outside projection");
                }
            } else {
                cursorSkyLabel.setText("Uncalibrated (No WCS)");
            }
        } else {
            cursorPixelLabel.setText("Pixel: outside image");
            cursorSkyLabel.setText("J2000 Sky: —");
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

    private static String fmtVal(double val, double err, String unit) {
        if (!Double.isFinite(val)) return "—";
        if (Double.isFinite(err)) {
            return String.format(Locale.US, "%.3f +/- %.3f %s", val, err, unit);
        }
        return String.format(Locale.US, "%.3f %s", val, unit);
    }
}
