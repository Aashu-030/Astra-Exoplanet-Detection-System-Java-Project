package org.astra.desktop.observatory;

import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import org.astra.astronomy.observatory.ObservatoryArchiveService;
import org.astra.astronomy.skyvision.TelescopeImageData;
import org.astra.desktop.orbital.OrbitalPlanetModel;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;

import org.astra.desktop.runtime.WorkspaceLifecycle;

/**
 * ASTRA OBSERVATORY Workspace: Universal Astronomical Archive Explorer
 * supporting Kepler/K2, TESS, Gaia, JWST (NIRCam, NIRSpec, NIRISS, MIRI),
 * Hubble (WFC3, STIS, COS, ACS), and DSS2, plus Scientific FITS Image Viewer,
 * Multi-Wavelength Comparison, and Direct Exoplanet Imaging.
 */
public class ObservatoryWorkspaceView extends BorderPane implements WorkspaceLifecycle {

    private final ObservatoryArchiveService archiveService = new ObservatoryArchiveService();
    private final ScientificFitsImageViewer fitsViewer = new ScientificFitsImageViewer();

    private final TextField targetField = new TextField("WASP-39");
    private final ComboBox<String> obsFilterBox = new ComboBox<>();
    private final ComboBox<String> instFilterBox = new ComboBox<>();
    private final Button searchBtn = new Button("Search Archives");
    private final Button loadFitsBtn = new Button("Open Local FITS...");
    private final Button downloadOpenBtn = new Button("Download & Inspect Selected");
    private final ProgressBar downloadProgress = new ProgressBar(0.0);
    private final Label statusLabel = new Label("Ready across Kepler/K2, TESS, Gaia, JWST, Hubble & DSS2.");

    private final TableView<ObservatoryArchiveService.ObservatoryObservation> obsTable = new TableView<>();
    private final TabPane tabs = new TabPane();
    private final Tab tabArchive = new Tab("Archive Discovery & FITS Viewer");
    private final Tab tabCompare = new Tab("Multi-Wavelength Comparison");
    private final Tab tabDirect = new Tab("Direct Exoplanet Imaging");

    // Multi-wavelength comparison controls
    private final Canvas compareCanvas = new Canvas(760, 420);
    private final Slider wipeSlider = new Slider(0.0, 1.0, 0.5);
    private final ToggleButton blinkBtn = new ToggleButton("Blink A/B");
    private final Label wcsAlignLabel = new Label("WCS Alignment: Load two FITS images to compare wavelength bands.");
    private TelescopeImageData compareImgA;
    private TelescopeImageData compareImgB;

    // Direct Imaging controls
    private final ComboBox<String> directPresetBox = new ComboBox<>();
    private final Label directInfoLabel = new Label("");
    private Consumer<OrbitalPlanetModel> onCompareInOrbital;
    private Consumer<String> onOpenInSpectra;

    private boolean initialized = false;

    public ObservatoryWorkspaceView() {
        setPadding(new Insets(12));
        buildTopArea();
        buildTabs();
        // Lazy initialization: defer FITS decode until workspace is first activated (Phase 7)
    }

    @Override
    public void onActivate() {
        if (!initialized) {
            initialized = true;
            loadDefaultBundledSample();
        }
    }

    public void setOfflineMode(boolean offline) {
        archiveService.setOfflineMode(offline);
    }

    public void setOnCompareInOrbital(Consumer<OrbitalPlanetModel> handler) {
        this.onCompareInOrbital = handler;
    }

    public void setOnOpenInSpectra(Consumer<String> handler) {
        this.onOpenInSpectra = handler;
    }

    public void searchTarget(String target) {
        if (target != null && !target.isBlank()) {
            targetField.setText(target);
            runSearch();
        }
    }

    private void buildTopArea() {
        VBox top = new VBox(8);

        // Observatory identity cards strip
        HBox cards = new HBox(10,
                obsCard("JWST", "NIRCam · NIRSpec · NIRISS · MIRI", "#F472B6", "JWST"),
                obsCard("HUBBLE", "WFC3 · STIS · COS · ACS", "#A78BFA", "HST"),
                obsCard("TESS / KEPLER", "Time-Series Photometry", "#2DD4BF", "TESS"),
                obsCard("GAIA / DSS2", "Astrometry & Survey Plates", "#F5C76B", "DSS2")
        );

        obsFilterBox.getItems().setAll("ALL", "JWST", "HST", "TESS", "KEPLER", "K2", "DSS2");
        obsFilterBox.setValue("ALL");

        instFilterBox.getItems().setAll("ALL", "NIRCam", "NIRSpec", "NIRISS", "MIRI", "WFC3", "STIS", "COS", "ACS");
        instFilterBox.setValue("ALL");

        targetField.setPromptText("Target, alias, or RA,Dec (e.g. WASP-39, HIP 65426, M42)");
        targetField.setPrefWidth(280);
        targetField.setOnAction(e -> runSearch());

        searchBtn.getStyleClass().add("btn-primary");
        searchBtn.setOnAction(e -> runSearch());

        loadFitsBtn.getStyleClass().add("btn-secondary");
        loadFitsBtn.setOnAction(e -> chooseLocalFits());

        downloadOpenBtn.getStyleClass().add("btn-gold");
        downloadOpenBtn.setOnAction(e -> downloadAndInspectSelected());

        downloadProgress.setPrefWidth(100);
        statusLabel.getStyleClass().add("muted-text");

        FlowPane bar = new FlowPane(8, 6,
                new Label("Target:"), targetField,
                new Label("Observatory:"), obsFilterBox,
                new Label("Instrument:"), instFilterBox,
                searchBtn, loadFitsBtn, downloadProgress, statusLabel
        );
        bar.getStyleClass().add("card-subtle");
        bar.setAlignment(Pos.CENTER_LEFT);

        top.getChildren().addAll(cards, bar);
        setTop(top);
    }

    private VBox obsCard(String name, String instruments, String accent, String filterKey) {
        VBox box = new VBox(3);
        box.getStyleClass().add("card-subtle");
        box.setStyle("-fx-border-color: " + accent + "; -fx-border-width: 1 1 1 3; -fx-cursor: hand;");
        HBox.setHgrow(box, Priority.ALWAYS);
        Label t = new Label(name);
        t.setStyle("-fx-text-fill: " + accent + "; -fx-font-weight: bold; -fx-font-size: 13px;");
        Label sub = new Label(instruments);
        sub.setStyle("-fx-text-fill: #A8B3CF; -fx-font-size: 11px;");
        box.getChildren().addAll(t, sub);
        box.setOnMouseClicked(e -> {
            obsFilterBox.setValue(filterKey);
            runSearch();
        });
        return box;
    }

    @SuppressWarnings("unchecked")
    private void buildTabs() {
        // Tab 1: Responsive Master-Detail Archive Discovery & Scientific FITS Viewer (AETHER Fix)
        TableColumn<ObservatoryArchiveService.ObservatoryObservation, String> cObs = new TableColumn<>("Telescope");
        cObs.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().observatory()));
        cObs.setPrefWidth(78);
        TableColumn<ObservatoryArchiveService.ObservatoryObservation, String> cInst = new TableColumn<>("Instrument");
        cInst.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().instrument()));
        cInst.setPrefWidth(110);
        TableColumn<ObservatoryArchiveService.ObservatoryObservation, String> cTarget = new TableColumn<>("Target");
        cTarget.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().targetName()));
        cTarget.setPrefWidth(115);
        TableColumn<ObservatoryArchiveService.ObservatoryObservation, String> cId = new TableColumn<>("Observation ID");
        cId.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().obsId()));
        cId.setPrefWidth(175);
        TableColumn<ObservatoryArchiveService.ObservatoryObservation, String> cFilt = new TableColumn<>("Filter / Band");
        cFilt.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().filter() + " (" + c.getValue().wavelengthRange() + ")"));
        cFilt.setPrefWidth(145);
        TableColumn<ObservatoryArchiveService.ObservatoryObservation, String> cType = new TableColumn<>("Product / Calib");
        cType.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().productType() + " · L" + c.getValue().calibLevel()));
        cType.setPrefWidth(115);
        TableColumn<ObservatoryArchiveService.ObservatoryObservation, String> cRights = new TableColumn<>("Availability & Compatibility");
        cRights.setCellValueFactory(c -> new SimpleStringProperty(
                (c.getValue().publicAvailable() ? "PUBLIC" : "RESTRICTED")
                        + (c.getValue().supportedForProcessing() ? " · FITS Ready" : " · Metadata Only")));
        cRights.setPrefWidth(165);

        obsTable.getColumns().setAll(cObs, cInst, cTarget, cId, cFilt, cType, cRights);
        obsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        obsTable.setPlaceholder(new Label("No observations loaded. Enter a target (e.g. WASP-39, HIP 65426, M42) and click Search Archives."));
        obsTable.setMinHeight(190);
        obsTable.setPrefHeight(250);
        VBox.setVgrow(obsTable, Priority.ALWAYS);

        // Selected Observation Detail & Provenance card
        Label detailTitle = new Label("SELECTED OBSERVATION PRODUCT");
        detailTitle.setStyle("-fx-text-fill: #FB923C; -fx-font-weight: bold; -fx-font-size: 11px;");
        Label detailBody = new Label("Select a compatible observation product above to inspect metadata, calibration level, and download calibrated FITS imagery.");
        detailBody.setWrapText(true);
        detailBody.setStyle("-fx-text-fill: #CBD5E1; -fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11.5px;");
        Button clearSelBtn = new Button("Clear Selection");
        clearSelBtn.getStyleClass().add("btn-tertiary");
        clearSelBtn.setOnAction(e -> obsTable.getSelectionModel().clearSelection());
        VBox detailCard = new VBox(8, detailTitle, detailBody, new HBox(8, downloadOpenBtn, clearSelBtn));
        detailCard.setPadding(new Insets(12));
        detailCard.setMinWidth(260);
        detailCard.setPrefWidth(310);
        detailCard.setStyle("-fx-background-color: #090B12; -fx-border-color: #1C2230; -fx-border-radius: 8; -fx-background-radius: 8;");

        obsTable.getSelectionModel().selectedItemProperty().addListener((o, oldV, sel) -> {
            if (sel == null) {
                detailBody.setText("Select a compatible observation product above to inspect metadata, calibration level, and download calibrated FITS imagery.");
            } else {
                detailBody.setText(String.format(Locale.US,
                        "Telescope:   %s\nInstrument:  %s\nTarget:      %s\nObs ID:      %s\nFilter/Band: %s (%s)\nProduct:     %s (Calib L%d)\nRights:      %s\nViewer:      %s",
                        sel.observatory(), sel.instrument(), sel.targetName(), sel.obsId(),
                        sel.filter(), sel.wavelengthRange(), sel.productType(), sel.calibLevel(),
                        sel.publicAvailable() ? "PUBLIC" : "RESTRICTED",
                        sel.supportedForProcessing() ? "Compatible FITS product" : "Metadata only — not directly renderable as 2D FITS"));
            }
        });

        // Search-within-results & Layout Controls bar
        TextField quickFilter = new TextField();
        quickFilter.setPromptText("Filter within results (instrument, filter, ID)...");
        quickFilter.setPrefWidth(250);
        Label resultsCountLbl = new Label("Observations");
        resultsCountLbl.setStyle("-fx-text-fill: #94A3B8; -fx-font-size: 11.5px;");
        Region rSpacer = new Region();
        HBox.setHgrow(rSpacer, Priority.ALWAYS);

        Button expandResultsBtn = new Button("Expand Results");
        expandResultsBtn.getStyleClass().add("btn-tertiary");
        Button expandViewerBtn = new Button("Expand Viewer");
        expandViewerBtn.getStyleClass().add("btn-tertiary");
        Button resetSplitBtn = new Button("Default Split");
        resetSplitBtn.getStyleClass().add("btn-tertiary");

        HBox resultsToolbar = new HBox(8, resultsCountLbl, quickFilter, rSpacer, expandResultsBtn, expandViewerBtn, resetSplitBtn);
        resultsToolbar.setAlignment(Pos.CENTER_LEFT);
        resultsToolbar.setPadding(new Insets(6, 10, 6, 10));
        resultsToolbar.setStyle("-fx-background-color: #090B12; -fx-border-color: #1C2230; -fx-border-width: 0 0 1 0;");

        VBox resultsContainer = new VBox(0, resultsToolbar, obsTable);
        resultsContainer.setMinHeight(230);
        resultsContainer.setPrefHeight(270);

        fitsViewer.setMinHeight(240);
        SplitPane bottomDetailSplit = new SplitPane(detailCard, fitsViewer);
        bottomDetailSplit.setDividerPositions(0.27);
        bottomDetailSplit.setMinHeight(240);

        SplitPane archiveSplit = new SplitPane(resultsContainer, bottomDetailSplit);
        archiveSplit.setOrientation(javafx.geometry.Orientation.VERTICAL);
        archiveSplit.setDividerPositions(0.42);
        SplitPane.setResizableWithParent(resultsContainer, true);
        SplitPane.setResizableWithParent(bottomDetailSplit, true);

        expandResultsBtn.setOnAction(e -> archiveSplit.setDividerPositions(0.72));
        expandViewerBtn.setOnAction(e -> archiveSplit.setDividerPositions(0.24));
        resetSplitBtn.setOnAction(e -> {
            archiveSplit.setDividerPositions(0.42);
            bottomDetailSplit.setDividerPositions(0.27);
        });

        quickFilter.textProperty().addListener((o, a, q) -> {
            if (obsTable.getUserData() instanceof List<?> raw) {
                String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
                List<ObservatoryArchiveService.ObservatoryObservation> filtered = new ArrayList<>();
                for (Object item : raw) {
                    if (item instanceof ObservatoryArchiveService.ObservatoryObservation obs) {
                        if (needle.isEmpty()
                                || obs.observatory().toLowerCase(Locale.ROOT).contains(needle)
                                || obs.instrument().toLowerCase(Locale.ROOT).contains(needle)
                                || obs.obsId().toLowerCase(Locale.ROOT).contains(needle)
                                || obs.filter().toLowerCase(Locale.ROOT).contains(needle)
                                || obs.targetName().toLowerCase(Locale.ROOT).contains(needle)) {
                            filtered.add(obs);
                        }
                    }
                }
                obsTable.setItems(FXCollections.observableArrayList(filtered));
                resultsCountLbl.setText("Showing " + filtered.size() + " of " + raw.size() + " observations");
            }
        });
        obsTable.itemsProperty().addListener((o, oldItems, newItems) -> {
            if (newItems != null && (quickFilter.getText() == null || quickFilter.getText().isBlank())) {
                obsTable.setUserData(new ArrayList<>(newItems));
                resultsCountLbl.setText(newItems.size() + " observations discovered");
            }
        });

        tabArchive.setContent(archiveSplit);

        // Tab 2: Multi-Wavelength Comparison
        tabCompare.setContent(buildMultiWavelengthPane());

        // Tab 3: Direct Exoplanet Imaging
        tabDirect.setContent(buildDirectImagingPane());

        for (Tab t : List.of(tabArchive, tabCompare, tabDirect)) t.setClosable(false);
        tabs.getTabs().addAll(tabArchive, tabCompare, tabDirect);
        setCenter(tabs);
    }

    private BorderPane buildMultiWavelengthPane() {
        Button loadABtn = new Button("Set Current FITS as Band A");
        loadABtn.getStyleClass().add("btn-secondary");
        loadABtn.setOnAction(e -> { compareImgA = fitsViewer.getCurrentImage(); updateCompareView(); });

        Button loadBBtn = new Button("Load Band B FITS...");
        loadBBtn.getStyleClass().add("btn-secondary");
        loadBBtn.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("FITS Image", "*.fits", "*.fit"));
            File f = fc.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
            if (f != null) {
                try {
                    compareImgB = archiveService.readLocalFitsImage(f.toPath());
                    updateCompareView();
                } catch (Exception ignored) {
                }
            }
        });

        wipeSlider.setPrefWidth(140);
        wipeSlider.valueProperty().addListener((o, a, b) -> drawCompareCanvas());
        blinkBtn.getStyleClass().add("btn-secondary");
        blinkBtn.setOnAction(e -> drawCompareCanvas());
        wcsAlignLabel.setStyle("-fx-text-fill: #F5C76B; -fx-font-size: 11.5px;");

        FlowPane bar = new FlowPane(8, 6, loadABtn, loadBBtn, new Label("Wipe Slider:"), wipeSlider, blinkBtn, wcsAlignLabel);
        bar.setPadding(new Insets(8));
        bar.getStyleClass().add("card-subtle");

        StackPane host = new StackPane(compareCanvas);
        host.setStyle("-fx-background-color: #050712;");
        compareCanvas.widthProperty().bind(host.widthProperty());
        compareCanvas.heightProperty().bind(host.heightProperty());
        compareCanvas.widthProperty().addListener((o, a, b) -> drawCompareCanvas());
        compareCanvas.heightProperty().addListener((o, a, b) -> drawCompareCanvas());

        BorderPane pane = new BorderPane(host);
        pane.setTop(bar);
        return pane;
    }

    private VBox buildDirectImagingPane() {
        VBox box = new VBox(12);
        box.setPadding(new Insets(14));

        Label badge = new Label("CORONAGRAPHIC / UNRESOLVED POINT SOURCE — NOT PLANETARY SURFACE IMAGERY");
        badge.getStyleClass().add("badge-warning");

        directPresetBox.getItems().setAll("HIP 65426 b (JWST NIRCam/MIRI)", "HR 8799 b/c/d/e (Keck/JWST)");
        directPresetBox.setValue("HIP 65426 b (JWST NIRCam/MIRI)");
        directPresetBox.setOnAction(e -> updateDirectImagingSummary());

        Button searchMastDirectBtn = new Button("Query MAST Direct-Imaging Archives");
        searchMastDirectBtn.getStyleClass().add("btn-primary");
        searchMastDirectBtn.setOnAction(e -> {
            String t = directPresetBox.getValue().startsWith("HIP") ? "HIP 65426" : "HR 8799";
            targetField.setText(t);
            obsFilterBox.setValue("JWST");
            tabs.getSelectionModel().select(tabArchive);
            runSearch();
        });

        Button openSpectraBtn = new Button("Open Direct-Imaging SED in SPECTRA");
        openSpectraBtn.getStyleClass().add("btn-emerald");
        openSpectraBtn.setOnAction(e -> {
            if (onOpenInSpectra != null) {
                onOpenInSpectra.accept("HIP 65426 b");
            }
        });

        Button compareOrbitalBtn = new Button("Compare with ORBITAL Artistic Render");
        compareOrbitalBtn.getStyleClass().add("btn-coral");
        compareOrbitalBtn.setOnAction(e -> {
            if (onCompareInOrbital != null) {
                onCompareInOrbital.accept(OrbitalPlanetModel.fromDetectedCandidate(
                        "HIP 65426 b", "HIP 65426", 16.2, Double.NaN, 92.0, 1280.0, 1.77, 1.96, 8840.0, "Cataloged"));
            }
        });

        HBox controls = new HBox(10, new Label("Reference System:"), directPresetBox,
                searchMastDirectBtn, openSpectraBtn, compareOrbitalBtn);
        controls.setAlignment(Pos.CENTER_LEFT);

        directInfoLabel.setWrapText(true);
        directInfoLabel.getStyleClass().add("card");
        updateDirectImagingSummary();

        box.getChildren().addAll(badge, controls, directInfoLabel);
        return box;
    }

    private void updateDirectImagingSummary() {
        String sel = directPresetBox.getValue();
        if (sel != null && sel.startsWith("HIP")) {
            directInfoLabel.setText(
                    "HIP 65426 b (Carter et al. 2023, JWST ERS 1386):\n"
                            + "• Separation: ~0.83 arcsec (~92 AU projected) from A-type host star HIP 65426.\n"
                            + "• JWST NIRCam F444W & MIRI coronagraphy directly detect thermal emission as an unresolved point source.\n"
                            + "• Note: Coronagraphic direct imaging resolves the planet from its host star's PSF, NOT surface features.");
        } else {
            directInfoLabel.setText(
                    "HR 8799 b/c/d/e (Marois et al. 2008; JWST Cycle 1):\n"
                            + "• Four directly imaged young giant planets orbiting at ~15–70 AU.\n"
                            + "• Detected as distinct point sources via high-contrast coronagraphy and angular differential imaging.");
        }
    }

    private void loadDefaultBundledSample() {
        Path sample = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler90_field_dss2_red.fits");
        if (Files.exists(sample)) {
            try {
                TelescopeImageData img = archiveService.readLocalFitsImage(sample);
                fitsViewer.setImageData(img);
                compareImgA = img;
            } catch (Exception ignored) {
            }
        }
        runSearch();
    }

    private void runSearch() {
        String q = targetField.getText();
        String obs = obsFilterBox.getValue();
        String inst = instFilterBox.getValue();
        statusLabel.setText("Querying astronomical archives for '" + q + "'...");
        archiveService.searchObservationsAsync(q, obs, inst, 80).thenAccept(list -> Platform.runLater(() -> {
            obsTable.setItems(FXCollections.observableArrayList(list));
            statusLabel.setText(String.format(Locale.US, "Found %d observation(s) for '%s'.", list.size(), q));
        }));
    }

    private void chooseLocalFits() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Open Scientific FITS Image");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("FITS Images", "*.fits", "*.fit"));
        File f = fc.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        if (f != null) {
            try {
                TelescopeImageData img = archiveService.readLocalFitsImage(f.toPath());
                fitsViewer.setImageData(img);
                compareImgA = img;
                statusLabel.setText("Loaded local FITS: " + f.getName());
            } catch (Exception ex) {
                statusLabel.setText("Failed to read FITS: " + ex.getMessage());
            }
        }
    }

    private void downloadAndInspectSelected() {
        ObservatoryArchiveService.ObservatoryObservation sel = obsTable.getSelectionModel().getSelectedItem();
        if (sel == null) {
            statusLabel.setText("Select an observation row first.");
            return;
        }
        if (!sel.publicAvailable()) {
            statusLabel.setText("Observation is proprietary/restricted and cannot be downloaded.");
            return;
        }
        if (sel.dataUri() == null || sel.dataUri().isBlank()) {
            statusLabel.setText("Cached metadata entry has no remote URL; use 'Open Local FITS...' or live MAST search.");
            return;
        }
        downloadProgress.setProgress(-1);
        statusLabel.setText("Downloading " + sel.obsId() + "...");
        new Thread(() -> {
            try {
                Path local = archiveService.downloadPublicProduct(sel, p -> Platform.runLater(() -> downloadProgress.setProgress(p)));
                TelescopeImageData img = archiveService.readLocalFitsImage(local);
                Platform.runLater(() -> {
                    fitsViewer.setImageData(img);
                    statusLabel.setText("Loaded " + local.getFileName());
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    downloadProgress.setProgress(0);
                    statusLabel.setText("Download/parse note: " + ex.getMessage());
                });
            }
        }, "observatory-dl").start();
    }

    private void updateCompareView() {
        if (compareImgA != null && compareImgB != null) {
            boolean bothWcs = compareImgA.hasValidWcs() && compareImgB.hasValidWcs();
            wcsAlignLabel.setText(bothWcs
                    ? "WCS Present on Both Bands (Inspect pixel scales before quantitative registration)"
                    : "Warning: Missing WCS on one or both images — pixel-space overlay only (NOT astrometrically registered)");
        }
        drawCompareCanvas();
    }

    private void drawCompareCanvas() {
        GraphicsContext gc = compareCanvas.getGraphicsContext2D();
        double w = compareCanvas.getWidth();
        double h = compareCanvas.getHeight();
        gc.setFill(Color.web("#050712"));
        gc.fillRect(0, 0, w, h);

        if (fitsViewer.getRenderedImage() == null) {
            gc.setFill(Color.web("#A8B3CF"));
            gc.fillText("Load Band A / Band B FITS images to compare wavelengths.", 24, 40);
            return;
        }
        javafx.scene.image.Image imgA = fitsViewer.getRenderedImage();
        double splitX = w * wipeSlider.getValue();
        gc.drawImage(imgA, 0, 0, w, h);
        gc.setStroke(Color.web("#F5C76B"));
        gc.setLineWidth(2.0);
        gc.strokeLine(splitX, 0, splitX, h);
        gc.setFill(Color.web("#F5C76B"));
        gc.fillText("Band A", 14, 24);
        gc.fillText(blinkBtn.isSelected() ? "Blink Active" : "Band B", Math.min(w - 90, splitX + 12), 24);
    }
}
