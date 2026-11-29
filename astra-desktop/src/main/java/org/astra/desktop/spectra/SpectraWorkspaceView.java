package org.astra.desktop.spectra;

import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.SnapshotParameters;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import org.astra.astronomy.spectra.SpectraArchiveService;
import org.astra.desktop.orbital.OrbitalPlanetModel;
import org.astra.desktop.orbital.OrbitalSnapshotUtil;

import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.function.Consumer;

/**
 * ASTRA SPECTRA: Scientific Exoplanet &amp; Stellar Spectroscopy Laboratory (Phase 6E).
 * Supports Transmission, Emission/Eclipse, Direct-Imaging, and 1D FITS spectra,
 * unit conversions (um/nm/A), weighted binning, blackbody reference curves,
 * and strictly classified molecular absorption science.
 */
public class SpectraWorkspaceView extends BorderPane {

    private final SpectraArchiveService spectraService = new SpectraArchiveService();

    private final ComboBox<String> datasetBox = new ComboBox<>();
    private final ComboBox<String> unitBox = new ComboBox<>();
    private final ComboBox<Integer> binBox = new ComboBox<>();
    private final CheckBox blackbodyCheck = new CheckBox("Blackbody Ref");
    private final Slider blackbodyTempSlider = new Slider(300, 2500, 1100);
    private final Button openFitsBtn = new Button("Open 1D FITS (x1d)...");
    private final Button exportCsvBtn = new Button("Export CSV");
    private final Button exportPngBtn = new Button("Export Chart PNG");
    private final Button openOrbitalBtn = new Button("Open Target in ORBITAL →");

    private final NumberAxis xAxis = new NumberAxis();
    private final NumberAxis yAxis = new NumberAxis();
    private final LineChart<Number, Number> spectrumChart = new LineChart<>(xAxis, yAxis);

    private final TableView<SpectraArchiveService.PublishedMolecularFinding> findingsTable = new TableView<>();
    private final VBox molecularChecksBox = new VBox(5);
    private final Label provenanceLabel = new Label("");
    private final Label warningLabel = new Label(
            "SCIENTIFIC NOTE: Spectral overlap with a theoretical reference band does NOT independently establish molecular presence.");

    private final Map<String, SpectraArchiveService.SpectrumDataset> datasets = new LinkedHashMap<>();
    private final Set<String> activeMolecularOverlays = new LinkedHashSet<>();
    private SpectraArchiveService.SpectrumDataset currentDataset;
    private Consumer<OrbitalPlanetModel> onOpenInOrbital;

    public SpectraWorkspaceView() {
        setPadding(new Insets(12));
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
        String q = targetName.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, SpectraArchiveService.SpectrumDataset> e : datasets.entrySet()) {
            if (e.getKey().toLowerCase(Locale.ROOT).contains(q)) {
                datasetBox.setValue(e.getKey());
                selectDataset(e.getValue());
                return;
            }
        }
    }

    private void buildTopBar() {
        datasetBox.getItems().setAll(datasets.keySet());
        datasetBox.setPrefWidth(290);
        datasetBox.setOnAction(e -> {
            SpectraArchiveService.SpectrumDataset d = datasets.get(datasetBox.getValue());
            if (d != null) selectDataset(d);
        });

        unitBox.getItems().setAll("μm (Micrometers)", "nm (Nanometers)", "Å (Angstroms)");
        unitBox.setValue("μm (Micrometers)");
        unitBox.setOnAction(e -> redrawChart());

        binBox.getItems().setAll(1, 2, 4);
        binBox.setValue(1);
        binBox.setOnAction(e -> redrawChart());

        blackbodyCheck.setOnAction(e -> redrawChart());
        blackbodyTempSlider.setPrefWidth(90);
        blackbodyTempSlider.valueProperty().addListener((o, a, b) -> {
            if (blackbodyCheck.isSelected()) redrawChart();
        });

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
                new Label("Spectrum:"), datasetBox,
                new Label("Units:"), unitBox,
                new Label("Bin:"), binBox,
                blackbodyCheck, blackbodyTempSlider,
                openFitsBtn, exportCsvBtn, exportPngBtn, openOrbitalBtn
        );
        top.getStyleClass().add("card-subtle");
        top.setAlignment(Pos.CENTER_LEFT);
        setTop(top);
    }

    @SuppressWarnings("unchecked")
    private void buildCenterAndRight() {
        spectrumChart.setAnimated(false);
        spectrumChart.setCreateSymbols(true);
        xAxis.setAutoRanging(true);
        yAxis.setAutoRanging(true);
        yAxis.setForceZeroInRange(false);

        provenanceLabel.setStyle("-fx-text-fill: #2DD4BF; -fx-font-size: 11.5px; -fx-font-weight: bold;");
        warningLabel.setStyle("-fx-text-fill: #F5C76B; -fx-font-size: 11px; -fx-font-weight: bold;");
        warningLabel.setWrapText(true);

        VBox centerBox = new VBox(8, provenanceLabel, spectrumChart, warningLabel);
        VBox.setVgrow(spectrumChart, Priority.ALWAYS);
        centerBox.setPadding(new Insets(8, 10, 4, 0));
        setCenter(centerBox);

        // Right: Published Molecular Findings + Reference Overlays
        VBox right = new VBox(10);
        right.setPrefWidth(360);
        right.setPadding(new Insets(8));
        right.getStyleClass().add("card-subtle");

        Label fLbl = new Label("Published Atmospheric Evidence");
        fLbl.getStyleClass().add("card-title");

        TableColumn<SpectraArchiveService.PublishedMolecularFinding, String> cMol = new TableColumn<>("Species");
        cMol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().formula()));
        TableColumn<SpectraArchiveService.PublishedMolecularFinding, String> cStat = new TableColumn<>("Classification");
        cStat.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status().label()));
        TableColumn<SpectraArchiveService.PublishedMolecularFinding, String> cSig = new TableColumn<>("Details");
        cSig.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().significance()));
        findingsTable.getColumns().setAll(cMol, cStat, cSig);
        findingsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        findingsTable.setPrefHeight(175);

        Label oLbl = new Label("Theoretical Molecular Reference Bands");
        oLbl.getStyleClass().add("card-title");

        for (SpectraArchiveService.MolecularBand mb : SpectraArchiveService.getReferenceMolecularBands()) {
            CheckBox cb = new CheckBox(mb.formula() + " (" + mb.name() + ")  " + mb.keyBandsUm());
            cb.setTooltip(new Tooltip(mb.notes()));
            cb.setStyle("-fx-font-size: 11.5px;");
            cb.setOnAction(e -> {
                if (cb.isSelected()) activeMolecularOverlays.add(mb.formula());
                else activeMolecularOverlays.remove(mb.formula());
                redrawChart();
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
        if (d == null) return;
        provenanceLabel.setText(String.format(Locale.US, "%s  •  %s (%s)  •  %s  •  %s",
                d.targetName(), d.observatory(), d.instrument(), d.category().label(), d.publication()));
        findingsTable.setItems(FXCollections.observableArrayList(d.findings()));
        redrawChart();
    }

    private void redrawChart() {
        spectrumChart.getData().clear();
        if (currentDataset == null || currentDataset.points().isEmpty()) return;

        double unitFactor = switch (unitBox.getValue()) {
            case "nm (Nanometers)" -> 1000.0;
            case "Å (Angstroms)" -> 10000.0;
            default -> 1.0;
        };
        xAxis.setLabel("Wavelength (" + unitBox.getValue() + ")");
        yAxis.setLabel(currentDataset.observableLabel() + " (" + currentDataset.observableUnit() + ")");
        spectrumChart.setTitle(currentDataset.targetName() + " — " + currentDataset.observatory() + " " + currentDataset.instrument());

        int bin = binBox.getValue() != null ? binBox.getValue() : 1;
        List<SpectraArchiveService.SpectrumPoint> pts = binPoints(currentDataset.points(), bin);

        XYChart.Series<Number, Number> mainSeries = new XYChart.Series<>();
        mainSeries.setName(currentDataset.observatory() + " " + currentDataset.instrument() + " (Observed)");
        double minY = Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (SpectraArchiveService.SpectrumPoint p : pts) {
            mainSeries.getData().add(new XYChart.Data<>(p.wavelengthUm() * unitFactor, p.value()));
            minY = Math.min(minY, p.value());
            maxY = Math.max(maxY, p.value());
        }
        spectrumChart.getData().add(mainSeries);

        if (blackbodyCheck.isSelected() && !pts.isEmpty()) {
            XYChart.Series<Number, Number> bbSeries = new XYChart.Series<>();
            bbSeries.setName(String.format(Locale.US, "Planck Blackbody Ref (%.0f K)", blackbodyTempSlider.getValue()));
            double T = blackbodyTempSlider.getValue();
            double minUm = pts.get(0).wavelengthUm();
            double maxUm = pts.get(pts.size() - 1).wavelengthUm();
            double midVal = (minY + maxY) * 0.5;
            double midUm = (minUm + maxUm) * 0.5;
            double midB = planck(midUm, T);
            for (int i = 0; i <= 40; i++) {
                double um = minUm + (maxUm - minUm) * i / 40.0;
                double scaled = midVal * (planck(um, T) / Math.max(1e-18, midB));
                bbSeries.getData().add(new XYChart.Data<>(um * unitFactor, scaled));
            }
            spectrumChart.getData().add(bbSeries);
        }

        // Molecular reference band markers
        for (SpectraArchiveService.MolecularBand mb : SpectraArchiveService.getReferenceMolecularBands()) {
            if (!activeMolecularOverlays.contains(mb.formula())) continue;
            XYChart.Series<Number, Number> molSeries = new XYChart.Series<>();
            molSeries.setName(mb.formula() + " Ref Band");
            for (double peakUm : mb.keyBandsUm()) {
                molSeries.getData().add(new XYChart.Data<>(peakUm * unitFactor, maxY));
            }
            spectrumChart.getData().add(molSeries);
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
        double c2 = 14387.77; // um * K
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
                provenanceLabel.setText("Error reading 1D FITS: " + ex.getMessage());
            }
        }
    }

    private void exportCsv() {
        if (currentDataset == null) return;
        FileChooser fc = new FileChooser();
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV", "*.csv"));
        fc.setInitialFileName(currentDataset.id() + ".csv");
        File f = fc.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (f != null) {
            try {
                StringBuilder sb = new StringBuilder("wavelength_um,value,err_minus,err_plus\n");
                for (SpectraArchiveService.SpectrumPoint p : currentDataset.points()) {
                    sb.append(String.format(Locale.US, "%.6f,%.6g,%.6g,%.6g%n",
                            p.wavelengthUm(), p.value(), p.errMinus(), p.errPlus()));
                }
                Files.writeString(f.toPath(), sb.toString());
            } catch (Exception ignored) {
            }
        }
    }

    private void exportPng() {
        FileChooser fc = new FileChooser();
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG", "*.png"));
        fc.setInitialFileName("astra_spectra.png");
        File f = fc.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (f != null) {
            try {
                OrbitalSnapshotUtil.savePng(spectrumChart.snapshot(new SnapshotParameters(), null), f.toPath());
            } catch (Exception ignored) {
            }
        }
    }
}
