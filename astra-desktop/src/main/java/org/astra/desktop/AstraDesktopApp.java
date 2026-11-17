package org.astra.desktop;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.astra.astronomy.csv.CsvLightCurveReader;
import org.astra.astronomy.fits.FitsLightCurveReader;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.model.ObservationMetadata;
import org.astra.core.model.LightCurve;

import java.io.File;
import java.nio.file.Path;
import java.util.DoubleSummaryStatistics;

/**
 * Minimal JavaFX entry point for ASTRA desktop application.
 * Provides interactive light-curve visualization and analysis workbench.
 */
public class AstraDesktopApp extends Application {

    public static final String TITLE = "ASTRA — Astronomical Signal & Transit Research Analyzer";

    @Override
    public void start(Stage primaryStage) {
        primaryStage.setTitle(TITLE);

        BorderPane root = new BorderPane();
        root.setStyle("-fx-background-color: #12141d;");

        VBox topBox = new VBox(10);
        topBox.setAlignment(Pos.CENTER);
        topBox.setPadding(new Insets(20, 20, 10, 20));

        Label header = new Label("ASTRA Research Workbench");
        header.setStyle("-fx-text-fill: #e1e7f0; -fx-font-size: 22px; -fx-font-weight: bold;");

        Label status = new Label("Architecture: 6-Module Scientific Suite | Engine: Java " + System.getProperty("java.version"));
        status.setStyle("-fx-text-fill: #8b9bb4; -fx-font-size: 13px;");

        topBox.getChildren().addAll(header, status);
        root.setTop(topBox);

        VBox centerBox = new VBox(15);
        centerBox.setAlignment(Pos.CENTER);
        centerBox.setPadding(new Insets(10, 25, 25, 25));

        TextArea summaryArea = new TextArea();
        summaryArea.setEditable(false);
        summaryArea.setPrefRowCount(12);
        summaryArea.setWrapText(true);
        summaryArea.setStyle("-fx-control-inner-background: #1a1e29; -fx-text-fill: #34d399; -fx-font-family: monospace; -fx-font-size: 12px;");
        summaryArea.setText("Ready to load astronomical observations.\nUse buttons below to load Kepler/TESS FITS or CSV files.\n");

        Button loadFitsBtn = new Button("Load FITS Light Curve");
        loadFitsBtn.setStyle("-fx-background-color: #2563eb; -fx-text-fill: white; -fx-font-weight: bold; -fx-padding: 8 16;");

        Button loadCsvBtn = new Button("Load CSV Light Curve");
        loadCsvBtn.setStyle("-fx-background-color: #059669; -fx-text-fill: white; -fx-font-weight: bold; -fx-padding: 8 16;");

        HBox buttonBox = new HBox(15, loadFitsBtn, loadCsvBtn);
        buttonBox.setAlignment(Pos.CENTER);

        loadFitsBtn.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Open Kepler/TESS FITS File");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("FITS Files", "*.fits", "*.fits.gz"));
            File file = chooser.showOpenDialog(primaryStage);
            if (file != null) {
                summaryArea.setText("Ingesting FITS: " + file.getName() + " ...\n");
                new Thread(() -> {
                    try {
                        FitsLightCurveReader reader = new FitsLightCurveReader();
                        AstronomicalDataSet dataset = reader.read(file.toPath());
                        LightCurve lc = dataset.getLightCurve();
                        ObservationMetadata meta = dataset.getMetadata();

                        DoubleSummaryStatistics stats = new DoubleSummaryStatistics();
                        for (int i = 0; i < lc.size(); i++) {
                            stats.accept(lc.getFluxAt(i));
                        }

                        String summary = String.format("""
                                === Ingested Astronomical Observation ===
                                Target:         %s
                                Mission:        %s (%s)
                                Apparent Mag:   %.2f
                                Extracted Flux: %s (%s)
                                Time Standard:  %s
                                Total Frames:   %d
                                Valid Epochs:   %d
                                Start Time:     %.6f %s
                                End Time:       %.6f %s
                                Time Span:      %.4f days
                                Flux Mean:      %.4f %s
                                Flux Range:     [%.4f, %.4f] %s
                                Origin:         %s
                                =========================================
                                """,
                                meta.targetId(), meta.mission().getDisplayName(), meta.objectName(),
                                meta.keplerOrTessMag(), meta.fluxType(), meta.fluxUnit(),
                                meta.timeStandard(), meta.totalFrames(), lc.size(),
                                meta.startTimeBjd(), meta.timeStandard(),
                                meta.endTimeBjd(), meta.timeStandard(),
                                meta.endTimeBjd() - meta.startTimeBjd(),
                                stats.getAverage(), meta.fluxUnit(),
                                stats.getMin(), stats.getMax(), meta.fluxUnit(),
                                dataset.getSourceOrigin());

                        Platform.runLater(() -> summaryArea.setText(summary));
                    } catch (Exception ex) {
                        Platform.runLater(() -> summaryArea.setText("Error reading FITS: " + ex.getMessage()));
                    }
                }).start();
            }
        });

        loadCsvBtn.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Open CSV Light Curve File");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV / Text Files", "*.csv", "*.txt"));
            File file = chooser.showOpenDialog(primaryStage);
            if (file != null) {
                summaryArea.setText("Ingesting CSV: " + file.getName() + " ...\n");
                new Thread(() -> {
                    try {
                        CsvLightCurveReader reader = new CsvLightCurveReader();
                        AstronomicalDataSet dataset = reader.read(file.toPath(), file.getName());
                        LightCurve lc = dataset.getLightCurve();

                        Platform.runLater(() -> summaryArea.setText(String.format(
                                "CSV Loaded successfully: %s\nValid Epochs: %d\nTime Range: %.4f -> %.4f\n",
                                dataset.getMetadata().targetId(), lc.size(),
                                lc.getTimeAt(0), lc.getTimeAt(lc.size() - 1))));
                    } catch (Exception ex) {
                        Platform.runLater(() -> summaryArea.setText("Error reading CSV: " + ex.getMessage()));
                    }
                }).start();
            }
        });

        centerBox.getChildren().addAll(summaryArea, buttonBox);
        root.setCenter(centerBox);

        Scene scene = new Scene(root, 780, 520);
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
