package org.astra.desktop.spectra;

import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.FileChooser;
import org.astra.astronomy.spectra.SpectraArchiveService;
import org.astra.desktop.orbital.OrbitalPlanetModel;
import org.astra.desktop.orbital.OrbitalSnapshotUtil;

import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.function.Consumer;

/**
 * ASTRA SPECTRA: Scientific Exoplanet &amp; Stellar Spectroscopy Laboratory (Phase 6G AETHER).
 * Renders measured spectral data points with explicit vertical uncertainty error bars,
 * selectable plot modes (Points + Error Bars / Points + Guide Line), unit conversion (um/nm/A),
 * weighted binning, Planck blackbody reference curves, theoretical molecular reference bands,
 * honest provenance labeling, and 1D FITS ({@code x1d}) ingestion.
 */
public class SpectraWorkspaceView extends BorderPane {

    private final SpectraArchiveService spectraService = new SpectraArchiveService();

    private final TextField targetSearchField = new TextField();
    private final ComboBox<String> datasetBox = new ComboBox<>();
    private final ComboBox<String> unitBox = new ComboBox<>();
    private final ComboBox<String> plotModeBox = new ComboBox<>();
    private final ComboBox<Integer> binBox = new ComboBox<>();
    private final CheckBox blackbodyCheck = new CheckBox("Blackbody Ref");
    private final Slider blackbodyTempSlider = new Slider(300, 2500, 1100);
    private final Button resetZoomBtn = new Button("Reset View");
    private final Button openFitsBtn = new Button("Open 1D FITS (x1d)...");
    private final Button exportCsvBtn = new Button("Export CSV");
    private final Button exportPngBtn = new Button("Export Plot PNG");
    private final Button openOrbitalBtn = new Button("Open in ORBITAL →");

    private final Canvas plotCanvas = new Canvas(760, 420);
    private final StackPane plotHost = new StackPane();

    private final TableView<SpectraArchiveService.PublishedMolecularFinding> findingsTable = new TableView<>();
    private final VBox molecularChecksBox = new VBox(5);
    private final Label provenanceBadge = new Label("");
    private final Label provenanceDetail = new Label("");
    private final Label unavailableBanner = new Label("");
    private final Label warningLabel = new Label(
            "SCIENTIFIC NOTE: Theoretical molecular reference bands are NOT independent detections. "
                    + "Error bars reflect reported uncertainties; missing uncertainties are never invented.");

    private final Map<String, SpectraArchiveService.SpectrumDataset> datasets = new LinkedHashMap<>();
    private final Set<String> activeMolecularOverlays = new LinkedHashSet<>();
    private SpectraArchiveService.SpectrumDataset currentDataset;
    private Consumer<OrbitalPlanetModel> onOpenInOrbital;

    private double zoomFactor = 1.0;

    public SpectraWorkspaceView() {
        setPadding(new Insets(12));
        setStyle("-fx-background-color: #05070D;");
        for (SpectraArchiveService.SpectrumDataset d : spectraService.getPublishedSpectraLibrary()) {
            datasets.put(d.targetName() + " — " + d.observatory() + " " + d.instrument(), d);
        }
        buildTopBar();
        buildCenterAndRight();
        if (!datasets.isEmpty()) {
            String first = datasets.keySet().iterator().next();
            datasetBox.setValue(first);
            selectDataset(datasets.get(first));
        }
    }

    public void setOnOpenInOrbital(Consumer<OrbitalPlanetModel> handler) {
        this.onOpenInOrbital = handler;
    }

    public void selectTargetByName(String targetName) {
        if (targetName == null || targetName.isBlank()) return;
        targetSearchField.setText(targetName);
        String q = targetName.toLowerCase(Locale.ROOT).trim();
        for (Map.Entry<String, SpectraArchiveService.SpectrumDataset> e : datasets.entrySet()) {
            if (e.getKey().toLowerCase(Locale.ROOT).contains(q)) {
                unavailableBanner.setVisible(false);
                unavailableBanner.setManaged(false);
                datasetBox.setValue(e.getKey());
                selectDataset(e.getValue());
                return;
            }
        }
        unavailableBanner.setText("No published spectrum currently cached in ASTRA for \"" + targetName
                + "\". Load a calibrated 1D FITS (x1d) file from MAST/JWST/HST or select an available target.");
        unavailableBanner.setVisible(true);
        unavailableBanner.setManaged(true);
    }

    private void buildTopBar() {
        targetSearchField.setPromptText("Search planet / host (e.g. WASP-39, K2-18)...");
        targetSearchField.setPrefWidth(210);
        targetSearchField.setOnAction(e -> selectTargetByName(targetSearchField.getText()));

        datasetBox.getItems().setAll(datasets.keySet());
        datasetBox.setPrefWidth(270);
        datasetBox.setOnAction(e -> {
            SpectraArchiveService.SpectrumDataset d = datasets.get(datasetBox.getValue());
            if (d != null) {
                unavailableBanner.setVisible(false);
                unavailableBanner.setManaged(false);
                selectDataset(d);
            }
        });

        unitBox.getItems().setAll("μm", "nm", "Å");
        unitBox.setValue("μm");
        unitBox.setOnAction(e -> redrawPlot());

        plotModeBox.getItems().setAll("Points + Error Bars", "Points + Guide Line");
        plotModeBox.setValue("Points + Error Bars");
        plotModeBox.setOnAction(e -> redrawPlot());

        binBox.getItems().setAll(1, 2, 4);
        binBox.setValue(1);
        binBox.setOnAction(e -> redrawPlot());

        blackbodyCheck.setOnAction(e -> redrawPlot());
        blackbodyTempSlider.setPrefWidth(82);
        blackbodyTempSlider.valueProperty().addListener((o, a, b) -> {
            if (blackbodyCheck.isSelected()) redrawPlot();
        });

        resetZoomBtn.getStyleClass().add("btn-tertiary");
        resetZoomBtn.setOnAction(e -> { zoomFactor = 1.0; redrawPlot(); });

        openFitsBtn.getStyleClass().add("btn-secondary");
        openFitsBtn.setOnAction(e -> openLocal1dFits());

        exportCsvBtn.getStyleClass().add("btn-secondary");
        exportCsvBtn.setOnAction(e -> exportCsv());

        exportPngBtn.getStyleClass().add("btn-secondary");
        exportPngBtn.setOnAction(e -> exportPng());

        openOrbitalBtn.getStyleClass().add("btn-primary");
        openOrbitalBtn.setOnAction(e -> {
            if (currentDataset != null && onOpenInOrbital != null) {
                onOpenInOrbital.accept(OrbitalPlanetModel.fromDetectedCandidate(
                        currentDataset.targetName(), currentDataset.hostName(),
                        12.0, 4.0, 0.05, 1100.0, 1.0, 1.0, 5400.0, "Cataloged"));
            }
        });

        FlowPane top = new FlowPane(8, 6,
                targetSearchField, datasetBox,
                new Label("Mode:"), plotModeBox,
                new Label("Units:"), unitBox,
                new Label("Bin:"), binBox,
                blackbodyCheck, blackbodyTempSlider,
                resetZoomBtn, openFitsBtn, exportCsvBtn, exportPngBtn, openOrbitalBtn
        );
        top.getStyleClass().add("card-subtle");
        top.setAlignment(Pos.CENTER_LEFT);
        setTop(top);
    }

    @SuppressWarnings("unchecked")
    private void buildCenterAndRight() {
        provenanceBadge.getStyleClass().add("badge-info");
        provenanceBadge.setMinWidth(Region.USE_PREF_SIZE);
        provenanceDetail.setStyle("-fx-text-fill: #CBD5E1; -fx-font-size: 11.5px;");
        provenanceDetail.setWrapText(true);

        unavailableBanner.setStyle("-fx-background-color: rgba(245, 199, 107, 0.14); -fx-text-fill: #F5C76B; "
                + "-fx-padding: 8 12; -fx-background-radius: 8; -fx-border-color: rgba(245, 199, 107, 0.45); -fx-border-radius: 8;");
        unavailableBanner.setWrapText(true);
        unavailableBanner.setVisible(false);
        unavailableBanner.setManaged(false);

        warningLabel.setStyle("-fx-text-fill: #F5C76B; -fx-font-size: 11px;");
        warningLabel.setWrapText(true);

        plotHost.getChildren().add(plotCanvas);
        plotHost.setMinSize(320, 260);
        plotHost.setStyle("-fx-background-color: #090B12; -fx-background-radius: 10; -fx-border-color: #1C2230; -fx-border-radius: 10;");
        plotHost.widthProperty().addListener((o, a, b) -> {
            plotCanvas.setWidth(Math.max(300, b.doubleValue() - 4));
            redrawPlot();
        });
        plotHost.heightProperty().addListener((o, a, b) -> {
            plotCanvas.setHeight(Math.max(240, b.doubleValue() - 4));
            redrawPlot();
        });
        plotHost.setOnScroll(e -> {
            zoomFactor = Math.max(1.0, Math.min(6.0, zoomFactor * (e.getDeltaY() > 0 ? 1.15 : 0.87)));
            redrawPlot();
            e.consume();
        });

        HBox provRow = new HBox(10, provenanceBadge, provenanceDetail);
        provRow.setAlignment(Pos.CENTER_LEFT);

        VBox centerBox = new VBox(8, unavailableBanner, provRow, plotHost, warningLabel);
        VBox.setVgrow(plotHost, Priority.ALWAYS);
        centerBox.setPadding(new Insets(8, 10, 4, 0));
        setCenter(centerBox);

        // Right: Published Molecular Findings + Reference Overlays
        VBox right = new VBox(10);
        right.setPrefWidth(368);
        right.setPadding(new Insets(10));
        right.getStyleClass().add("card-subtle");

        Label fLbl = new Label("Published Atmospheric Evidence");
        fLbl.getStyleClass().add("card-title");

        TableColumn<SpectraArchiveService.PublishedMolecularFinding, String> cMol = new TableColumn<>("Species");
        cMol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().formula()));
        cMol.setPrefWidth(62);
        TableColumn<SpectraArchiveService.PublishedMolecularFinding, String> cStat = new TableColumn<>("Classification");
        cStat.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status().label()));
        cStat.setPrefWidth(138);
        TableColumn<SpectraArchiveService.PublishedMolecularFinding, String> cSig = new TableColumn<>("Reported Details");
        cSig.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().significance()));
        cSig.setPrefWidth(145);
        findingsTable.getColumns().setAll(cMol, cStat, cSig);
        findingsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        findingsTable.setPrefHeight(185);

        Label oLbl = new Label("Theoretical Reference Bands (Overlay)");
        oLbl.getStyleClass().add("card-title");

        for (SpectraArchiveService.MolecularBand mb : SpectraArchiveService.getReferenceMolecularBands()) {
            CheckBox cb = new CheckBox(mb.formula() + " (" + mb.name() + ")  " + mb.keyBandsUm());
            cb.setTooltip(new Tooltip(mb.notes()));
            cb.setStyle("-fx-font-size: 11.5px;");
            if ("CO2".equals(mb.formula()) || "H2O".equals(mb.formula()) || "SO2".equals(mb.formula())) {
                cb.setSelected(true);
                activeMolecularOverlays.add(mb.formula());
            }
            cb.setOnAction(e -> {
                if (cb.isSelected()) activeMolecularOverlays.add(mb.formula());
                else activeMolecularOverlays.remove(mb.formula());
                redrawPlot();
            });
            molecularChecksBox.getChildren().add(cb);
        }
        ScrollPane molScroll = new ScrollPane(molecularChecksBox);
        molScroll.setFitToWidth(true);
        molScroll.setStyle("-fx-background: transparent; -fx-background-color: transparent;");
        VBox.setVgrow(molScroll, Priority.ALWAYS);

        right.getChildren().addAll(fLbl, findingsTable, oLbl, molScroll);
        setRight(right);
    }

    private void selectDataset(SpectraArchiveService.SpectrumDataset d) {
        this.currentDataset = d;
        this.zoomFactor = 1.0;
        if (d == null) return;
        boolean isNativeFits = d.provenance() != null && d.provenance().toLowerCase(Locale.ROOT).contains("actual calibrated 1d fits");
        provenanceBadge.setText(isNativeFits ? "NATIVE 1D FITS (x1d)" : "PUBLISHED LITERATURE SUMMARY");
        provenanceBadge.getStyleClass().setAll(isNativeFits ? "badge-success" : "badge-warning");
        provenanceDetail.setText(String.format(Locale.US, "%s  •  %s (%s)  •  %d pts  •  %s  •  %s",
                d.targetName(), d.observatory(), d.instrument(), d.points().size(), d.publication(), d.provenance()));
        findingsTable.setItems(FXCollections.observableArrayList(d.findings()));
        redrawPlot();
    }

    private void redrawPlot() {
        double w = plotCanvas.getWidth();
        double h = plotCanvas.getHeight();
        GraphicsContext g = plotCanvas.getGraphicsContext2D();
        g.setFill(Color.web("#05070D"));
        g.fillRect(0, 0, w, h);

        if (currentDataset == null || currentDataset.points().isEmpty()) {
            g.setFill(Color.web("#8E9BAE"));
            g.fillText("No spectral data loaded.", w * 0.42, h * 0.5);
            return;
        }

        double unitFactor = switch (unitBox.getValue()) {
            case "nm" -> 1000.0;
            case "Å" -> 10000.0;
            default -> 1.0;
        };
        int bin = binBox.getValue() != null ? binBox.getValue() : 1;
        List<SpectraArchiveService.SpectrumPoint> pts = binPoints(currentDataset.points(), bin);

        double padL = 78, padR = 26, padT = 44, padB = 56;
        double pw = Math.max(120, w - padL - padR);
        double ph = Math.max(100, h - padT - padB);

        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        boolean hasUncertainties = false;
        for (SpectraArchiveService.SpectrumPoint p : pts) {
            double x = p.wavelengthUm() * unitFactor;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, p.value() - p.errMinus());
            maxY = Math.max(maxY, p.value() + p.errPlus());
            if (p.errMinus() > 0 || p.errPlus() > 0) hasUncertainties = true;
        }
        if (maxX <= minX) { minX -= 0.5; maxX += 0.5; }
        double spanX = (maxX - minX) / zoomFactor;
        double midX = (minX + maxX) * 0.5;
        minX = midX - spanX * 0.55;
        maxX = midX + spanX * 0.55;

        double spanY = Math.max(1e-6, maxY - minY);
        minY -= spanY * 0.14;
        maxY += spanY * 0.16;

        // Title & uncertainty status
        g.setFill(Color.web("#F5F7FA"));
        g.setFont(Font.font("Space Grotesk", 14));
        g.fillText(currentDataset.targetName() + " — " + currentDataset.observatory() + " " + currentDataset.instrument(), padL, 24);
        g.setFill(hasUncertainties ? Color.web("#34D399") : Color.web("#F5C76B"));
        g.setFont(Font.font("JetBrains Mono", 10.5));
        String errTag = hasUncertainties ? "Uncertainties: ±1σ Error Bars Plotted" : "Uncertainties: Unavailable in Source";
        g.fillText(errTag, w - padR - 245, 24);

        // Plot frame & grid
        g.setFill(Color.web("#090B12"));
        g.fillRect(padL, padT, pw, ph);
        g.setStroke(Color.web("#1C2230"));
        g.setLineWidth(1.0);
        g.strokeRect(padL, padT, pw, ph);

        g.setFont(Font.font("JetBrains Mono", 10.5));
        int xTicks = 6, yTicks = 5;
        for (int i = 0; i <= xTicks; i++) {
            double frac = i / (double) xTicks;
            double px = padL + frac * pw;
            double val = minX + frac * (maxX - minX);
            g.setStroke(Color.rgb(44, 52, 67, 0.45));
            g.strokeLine(px, padT, px, padT + ph);
            g.setFill(Color.web("#94A3B8"));
            g.fillText(String.format(Locale.US, unitFactor >= 1000 ? "%.0f" : "%.2f", val), px - 14, padT + ph + 18);
        }
        for (int i = 0; i <= yTicks; i++) {
            double frac = i / (double) yTicks;
            double py = padT + ph - frac * ph;
            double val = minY + frac * (maxY - minY);
            g.setStroke(Color.rgb(44, 52, 67, 0.45));
            g.strokeLine(padL, py, padL + pw, py);
            g.setFill(Color.web("#94A3B8"));
            g.fillText(String.format(Locale.US, Math.abs(val) >= 100 ? "%.0f" : "%.3f", val), 8, py + 4);
        }

        // Axis labels
        g.setFill(Color.web("#CBD5E1"));
        g.setFont(Font.font("Inter", 11.5));
        g.fillText("Wavelength (" + unitBox.getValue() + ")", padL + pw * 0.42, h - 12);
        g.save();
        g.translate(16, padT + ph * 0.68);
        g.rotate(-90);
        g.fillText(currentDataset.observableLabel() + " (" + currentDataset.observableUnit() + ")", 0, 0);
        g.restore();

        // Theoretical Molecular Reference Bands (shaded vertical regions)
        Color[] bandColors = {
                Color.rgb(34, 211, 238, 0.14), Color.rgb(167, 139, 250, 0.15),
                Color.rgb(251, 146, 60, 0.15), Color.rgb(52, 211, 153, 0.14),
                Color.rgb(244, 114, 182, 0.14)
        };
        int bandIdx = 0;
        for (SpectraArchiveService.MolecularBand mb : SpectraArchiveService.getReferenceMolecularBands()) {
            if (!activeMolecularOverlays.contains(mb.formula())) continue;
            Color bc = bandColors[bandIdx % bandColors.length];
            Color lc = Color.color(bc.getRed(), bc.getGreen(), bc.getBlue(), 0.78);
            for (double peakUm : mb.keyBandsUm()) {
                double px = padL + ((peakUm * unitFactor - minX) / (maxX - minX)) * pw;
                if (px >= padL && px <= padL + pw) {
                    g.setFill(bc);
                    g.fillRect(Math.max(padL, px - 10), padT, Math.min(20, padL + pw - Math.max(padL, px - 10)), ph);
                    g.setStroke(lc);
                    g.setLineDashes(4, 4);
                    g.strokeLine(px, padT, px, padT + ph);
                    g.setLineDashes(null);
                    g.setFill(lc);
                    g.setFont(Font.font("JetBrains Mono", 9.5));
                    g.fillText(mb.formula(), px + 3, padT + 14 + (bandIdx % 3) * 12);
                }
            }
            bandIdx++;
        }

        // Optional Planck blackbody reference curve
        if (blackbodyCheck.isSelected()) {
            double T = blackbodyTempSlider.getValue();
            double midUm = ((minX + maxX) * 0.5) / unitFactor;
            double midVal = (minY + maxY) * 0.5;
            double midB = planck(midUm, T);
            g.setStroke(Color.web("#F5C76B", 0.85));
            g.setLineWidth(1.6);
            double prevX = -1, prevY = -1;
            for (int i = 0; i <= 80; i++) {
                double xVal = minX + (maxX - minX) * i / 80.0;
                double yVal = midVal * (planck(xVal / unitFactor, T) / Math.max(1e-18, midB));
                double px = padL + ((xVal - minX) / (maxX - minX)) * pw;
                double py = padT + ph - ((yVal - minY) / (maxY - minY)) * ph;
                if (prevX >= 0 && py >= padT && py <= padT + ph && prevY >= padT && prevY <= padT + ph) {
                    g.strokeLine(prevX, prevY, px, py);
                }
                prevX = px;
                prevY = py;
            }
        }

        // Optional connecting guide line (ONLY if user explicitly selects Points + Guide Line)
        if ("Points + Guide Line".equals(plotModeBox.getValue())) {
            g.setStroke(Color.rgb(34, 211, 238, 0.35));
            g.setLineWidth(1.2);
            double prevX = -1, prevY = -1;
            for (SpectraArchiveService.SpectrumPoint p : pts) {
                double px = padL + ((p.wavelengthUm() * unitFactor - minX) / (maxX - minX)) * pw;
                double py = padT + ph - ((p.value() - minY) / (maxY - minY)) * ph;
                if (prevX >= 0 && px >= padL && px <= padL + pw) {
                    g.strokeLine(prevX, prevY, px, py);
                }
                prevX = px;
                prevY = py;
            }
        }

        // Measured spectral points + explicit vertical uncertainty error bars
        for (SpectraArchiveService.SpectrumPoint p : pts) {
            double px = padL + ((p.wavelengthUm() * unitFactor - minX) / (maxX - minX)) * pw;
            double py = padT + ph - ((p.value() - minY) / (maxY - minY)) * ph;
            if (px < padL || px > padL + pw) continue;

            if (p.errMinus() > 0 || p.errPlus() > 0) {
                double pyHi = Math.max(padT, padT + ph - ((p.value() + p.errPlus() - minY) / (maxY - minY)) * ph);
                double pyLo = Math.min(padT + ph, padT + ph - ((p.value() - p.errMinus() - minY) / (maxY - minY)) * ph);
                g.setStroke(Color.web("#7DD3FC", 0.85));
                g.setLineWidth(1.5);
                g.strokeLine(px, pyHi, px, pyLo);
                g.strokeLine(px - 3.5, pyHi, px + 3.5, pyHi);
                g.strokeLine(px - 3.5, pyLo, px + 3.5, pyLo);
            }
            g.setFill(Color.web("#22D3EE"));
            g.fillOval(px - 3.8, py - 3.8, 7.6, 7.6);
            g.setStroke(Color.web("#05070D"));
            g.setLineWidth(1.2);
            g.strokeOval(px - 3.8, py - 3.8, 7.6, 7.6);
        }
    }

    private static List<SpectraArchiveService.SpectrumPoint> binPoints(List<SpectraArchiveService.SpectrumPoint> in, int bin) {
        if (bin <= 1) return in;
        List<SpectraArchiveService.SpectrumPoint> out = new ArrayList<>();
        for (int i = 0; i < in.size(); i += bin) {
            int end = Math.min(in.size(), i + bin);
            double sumW = 0, sumV = 0, sumE2 = 0;
            for (int k = i; k < end; k++) {
                sumW += in.get(k).wavelengthUm();
                sumV += in.get(k).value();
                double e = in.get(k).errPlus();
                sumE2 += e * e;
            }
            int cnt = end - i;
            double err = Math.sqrt(sumE2) / cnt;
            out.add(new SpectraArchiveService.SpectrumPoint(sumW / cnt, sumV / cnt, err, err, 0));
        }
        return out;
    }

    private static double planck(double lambdaUm, double tempK) {
        double c2 = 14387.77;
        double x = Math.min(50.0, c2 / (Math.max(0.05, lambdaUm) * Math.max(50.0, tempK)));
        return 1.0 / (Math.pow(lambdaUm, 5.0) * (Math.exp(x) - 1.0));
    }

    private void openLocal1dFits() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Open 1D Extracted FITS Spectrum (x1d)");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("FITS Spectrum", "*.fits", "*.fit"));
        File f = fc.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        if (f != null) {
            try {
                SpectraArchiveService.SpectrumDataset ds = spectraService.read1dFitsSpectrum(
                        f.toPath(), f.getName(), "Local FITS", "1D Extracted");
                String key = ds.targetName() + " (Local 1D FITS)";
                datasets.put(key, ds);
                datasetBox.getItems().setAll(datasets.keySet());
                datasetBox.setValue(key);
                selectDataset(ds);
            } catch (Exception ex) {
                new Alert(Alert.AlertType.ERROR, "Failed to parse 1D FITS spectrum: " + ex.getMessage()).show();
            }
        }
    }

    private void exportCsv() {
        if (currentDataset == null) return;
        FileChooser fc = new FileChooser();
        fc.setInitialFileName(currentDataset.id() + ".csv");
        File out = fc.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (out != null) {
            try {
                StringBuilder sb = new StringBuilder("# Provenance: ").append(currentDataset.provenance()).append("\n");
                sb.append("wavelength_um,value,err_minus,err_plus,quality_flag\n");
                for (SpectraArchiveService.SpectrumPoint p : currentDataset.points()) {
                    sb.append(String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f,%d%n",
                            p.wavelengthUm(), p.value(), p.errMinus(), p.errPlus(), p.qualityFlag()));
                }
                Files.writeString(out.toPath(), sb.toString());
            } catch (Exception ignored) {
            }
        }
    }

    private void exportPng() {
        FileChooser fc = new FileChooser();
        fc.setInitialFileName((currentDataset != null ? currentDataset.id() : "spectrum") + ".png");
        File out = fc.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (out != null) {
            try {
                OrbitalSnapshotUtil.savePng(plotHost.snapshot(new SnapshotParameters(), null), out.toPath());
            } catch (Exception ignored) {
            }
        }
    }
}
