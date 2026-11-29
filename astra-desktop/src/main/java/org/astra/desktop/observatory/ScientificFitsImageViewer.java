package org.astra.desktop.observatory;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import org.astra.astronomy.skyvision.TelescopeImageData;
import org.astra.core.skyvision.SkyCoordinate;
import org.astra.desktop.orbital.OrbitalSnapshotUtil;

import java.io.File;
import java.util.Arrays;
import java.util.Locale;

/**
 * Interactive Scientific FITS Image Viewer for ASTRA OBSERVATORY (Phase 6E).
 * Preserves original underlying pixel arrays while applying non-destructive
 * Linear, Log, Asinh, and Z-Scale stretches, scientific colormaps, zoom/pan/rotation,
 * pixel/WCS coordinate readout, and intensity histogram visualization.
 */
public class ScientificFitsImageViewer extends BorderPane {

    public enum StretchMode { LINEAR, LOG, ASINH, ZSCALE }
    public enum ColorMap { GRAYSCALE, VIRIDIS, INFERNO, CIVIDIS, COOLWARM }

    private final ComboBox<StretchMode> stretchBox = new ComboBox<>();
    private final ComboBox<ColorMap> cmapBox = new ComboBox<>();
    private final Slider brightnessSlider = new Slider(-0.4, 0.4, 0.0);
    private final Slider contrastSlider = new Slider(0.3, 3.0, 1.0);
    private final ToggleButton invertBtn = new ToggleButton("Invert");
    private final Button rotLeftBtn = new Button("⟲ 90°");
    private final Button rotRightBtn = new Button("⟳ 90°");
    private final Button fitBtn = new Button("Fit");
    private final Button exportBtn = new Button("Export PNG");

    private final Canvas imageCanvas = new Canvas(680, 480);
    private final Canvas histCanvas = new Canvas(220, 90);
    private final Label readoutLabel = new Label("Pixel: —  |  WCS: —");
    private final Label provenanceBadge = new Label("ACTUAL CALIBRATED TELESCOPE IMAGERY (NON-DESTRUCTIVE DISPLAY)");
    private final TextArea metadataArea = new TextArea();

    private TelescopeImageData currentImage;
    private WritableImage renderedImage;
    private double zoom = 1.0;
    private double panX = 0.0;
    private double panY = 0.0;
    private double rotationDeg = 0.0;
    private double lastMouseX;
    private double lastMouseY;
    private double dataMin = 0.0;
    private double dataMax = 1.0;

    public ScientificFitsImageViewer() {
        setStyle("-fx-background-color: #090B19;");
        buildControls();
        buildCenter();
        buildRightInspector();
    }

    private void buildControls() {
        stretchBox.getItems().setAll(StretchMode.values());
        stretchBox.setValue(StretchMode.ASINH);
        stretchBox.setOnAction(e -> rerenderTexture());

        cmapBox.getItems().setAll(ColorMap.values());
        cmapBox.setValue(ColorMap.INFERNO);
        cmapBox.setOnAction(e -> rerenderTexture());

        brightnessSlider.setPrefWidth(80);
        brightnessSlider.valueProperty().addListener((o, a, b) -> rerenderTexture());
        contrastSlider.setPrefWidth(80);
        contrastSlider.valueProperty().addListener((o, a, b) -> rerenderTexture());

        invertBtn.getStyleClass().add("btn-secondary");
        invertBtn.setOnAction(e -> rerenderTexture());

        rotLeftBtn.getStyleClass().add("btn-secondary");
        rotLeftBtn.setOnAction(e -> { rotationDeg = (rotationDeg - 90) % 360; drawViewport(); });
        rotRightBtn.getStyleClass().add("btn-secondary");
        rotRightBtn.setOnAction(e -> { rotationDeg = (rotationDeg + 90) % 360; drawViewport(); });
        fitBtn.getStyleClass().add("btn-secondary");
        fitBtn.setOnAction(e -> fitToWindow());
        exportBtn.getStyleClass().add("btn-secondary");
        exportBtn.setOnAction(e -> exportPng());

        provenanceBadge.setStyle("-fx-text-fill: #2DD4BF; -fx-font-size: 10.5px; -fx-font-weight: bold;");

        FlowPane top = new FlowPane(8, 6,
                new Label("Stretch:"), stretchBox,
                new Label("Colormap:"), cmapBox,
                new Label("Bright:"), brightnessSlider,
                new Label("Contrast:"), contrastSlider,
                invertBtn, rotLeftBtn, rotRightBtn, fitBtn, exportBtn, provenanceBadge
        );
        top.setPadding(new Insets(8, 10, 8, 10));
        top.setAlignment(Pos.CENTER_LEFT);
        top.getStyleClass().add("card-subtle");
        setTop(top);
    }

    private void buildCenter() {
        StackPane canvasHost = new StackPane(imageCanvas);
        canvasHost.setStyle("-fx-background-color: #050712; -fx-border-color: rgba(167,139,250,0.22); -fx-border-radius: 8;");
        imageCanvas.widthProperty().bind(canvasHost.widthProperty());
        imageCanvas.heightProperty().bind(canvasHost.heightProperty());
        imageCanvas.widthProperty().addListener((o, a, b) -> drawViewport());
        imageCanvas.heightProperty().addListener((o, a, b) -> drawViewport());

        imageCanvas.setOnMousePressed(e -> {
            lastMouseX = e.getX();
            lastMouseY = e.getY();
        });
        imageCanvas.setOnMouseDragged(e -> {
            panX += e.getX() - lastMouseX;
            panY += e.getY() - lastMouseY;
            lastMouseX = e.getX();
            lastMouseY = e.getY();
            drawViewport();
        });
        imageCanvas.setOnScroll(e -> {
            double factor = e.getDeltaY() > 0 ? 1.15 : 0.87;
            zoom = Math.max(0.15, Math.min(20.0, zoom * factor));
            drawViewport();
        });
        imageCanvas.setOnMouseMoved(e -> updatePixelReadout(e.getX(), e.getY()));

        readoutLabel.setStyle("-fx-text-fill: #F5C76B; -fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11px; -fx-padding: 6 10;");
        BorderPane centerPane = new BorderPane(canvasHost);
        centerPane.setBottom(readoutLabel);
        setCenter(centerPane);
    }

    private void buildRightInspector() {
        VBox right = new VBox(8);
        right.setPrefWidth(250);
        right.setPadding(new Insets(8));
        right.getStyleClass().add("card-subtle");

        Label hLbl = new Label("Intensity Histogram");
        hLbl.getStyleClass().add("card-title");

        Label mLbl = new Label("FITS Metadata & Provenance");
        mLbl.getStyleClass().add("card-title");

        metadataArea.setEditable(false);
        metadataArea.setWrapText(true);
        metadataArea.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11px;");
        VBox.setVgrow(metadataArea, Priority.ALWAYS);

        right.getChildren().addAll(hLbl, histCanvas, mLbl, metadataArea);
        setRight(right);
    }

    public void setImageData(TelescopeImageData data) {
        this.currentImage = data;
        if (data == null) {
            renderedImage = null;
            metadataArea.setText("No FITS image loaded.");
            drawViewport();
            return;
        }
        computeZScaleBounds();
        rerenderTexture();
        fitToWindow();
        drawHistogram();

        StringBuilder sb = new StringBuilder();
        sb.append("Source: ").append(data.fileName()).append("\n");
        sb.append("Dimensions: ").append(data.width()).append(" x ").append(data.height()).append(" px\n");
        sb.append("WCS Valid: ").append(data.hasValidWcs()).append("\n");
        if (data.hasValidWcs()) {
            SkyCoordinate center = data.wcsSolution().pixelToSky(data.width() / 2.0, data.height() / 2.0);
            sb.append(String.format(Locale.US, "Center RA/Dec: %.5f°, %.5f°\n", center.raDeg(), center.decDeg()));
        }
        sb.append(String.format(Locale.US, "Z-Scale Range: [%.4g, %.4g]\n", dataMin, dataMax));
        metadataArea.setText(sb.toString());
    }

    public TelescopeImageData getCurrentImage() {
        return currentImage;
    }

    public WritableImage getRenderedImage() {
        return renderedImage;
    }

    private void computeZScaleBounds() {
        if (currentImage == null) return;
        int h = currentImage.height();
        int w = currentImage.width();
        double[] sample = new double[Math.min(12000, w * h)];
        int step = Math.max(1, (w * h) / sample.length);
        int idx = 0;
        for (int y = 0; y < h && idx < sample.length; y++) {
            for (int x = 0; x < w && idx < sample.length; x += step) {
                double v = currentImage.getPixelIntensity(x, y);
                if (Double.isFinite(v)) {
                    sample[idx++] = v;
                }
            }
        }
        if (idx == 0) {
            dataMin = 0.0;
            dataMax = 1.0;
            return;
        }
        Arrays.sort(sample, 0, idx);
        dataMin = sample[(int) (idx * 0.02)];
        dataMax = sample[Math.min(idx - 1, (int) (idx * 0.992))];
        if (dataMax <= dataMin) {
            dataMax = dataMin + 1e-6;
        }
    }

    private void rerenderTexture() {
        if (currentImage == null) return;
        int w = currentImage.width();
        int h = currentImage.height();
        WritableImage img = new WritableImage(w, h);
        PixelWriter pw = img.getPixelWriter();

        StretchMode mode = stretchBox.getValue();
        ColorMap cmap = cmapBox.getValue();
        double bright = brightnessSlider.getValue();
        double contrast = contrastSlider.getValue();
        boolean invert = invertBtn.isSelected();
        double span = Math.max(1e-9, dataMax - dataMin);

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double raw = currentImage.getPixelIntensity(x, y);
                if (!Double.isFinite(raw)) {
                    pw.setColor(x, y, Color.rgb(12, 14, 24));
                    continue;
                }
                double norm = clamp01((raw - dataMin) / span);
                double stretched = switch (mode) {
                    case LINEAR, ZSCALE -> norm;
                    case LOG -> Math.log1p(norm * 100.0) / Math.log1p(100.0);
                    case ASINH -> asinh(norm * 10.0) / asinh(10.0);
                };
                double adj = clamp01((stretched - 0.5) * contrast + 0.5 + bright);
                if (invert) adj = 1.0 - adj;
                pw.setColor(x, y, mapColor(adj, cmap));
            }
        }
        this.renderedImage = img;
        drawViewport();
    }

    private void drawHistogram() {
        GraphicsContext gc = histCanvas.getGraphicsContext2D();
        double w = histCanvas.getWidth();
        double h = histCanvas.getHeight();
        gc.setFill(Color.web("#090B19"));
        gc.fillRect(0, 0, w, h);
        if (currentImage == null) return;

        int bins = 36;
        int[] counts = new int[bins];
        double span = Math.max(1e-9, dataMax - dataMin);
        int step = Math.max(1, (currentImage.width() * currentImage.height()) / 15000);
        int maxC = 1;
        for (int y = 0; y < currentImage.height(); y += Math.max(1, step / 8)) {
            for (int x = 0; x < currentImage.width(); x += Math.max(1, step / 8)) {
                double v = currentImage.getPixelIntensity(x, y);
                if (!Double.isFinite(v)) continue;
                int b = Math.min(bins - 1, Math.max(0, (int) (((v - dataMin) / span) * (bins - 1))));
                counts[b]++;
                if (counts[b] > maxC) maxC = counts[b];
            }
        }
        gc.setFill(Color.web("#A78BFA"));
        double bw = w / bins;
        for (int i = 0; i < bins; i++) {
            double bh = (counts[i] / (double) maxC) * (h - 8);
            gc.fillRect(i * bw, h - bh, Math.max(1, bw - 1), bh);
        }
    }

    private void fitToWindow() {
        if (currentImage == null) return;
        double cw = Math.max(100, imageCanvas.getWidth());
        double ch = Math.max(100, imageCanvas.getHeight());
        zoom = Math.min(cw / currentImage.width(), ch / currentImage.height()) * 0.92;
        panX = 0;
        panY = 0;
        drawViewport();
    }

    private void drawViewport() {
        GraphicsContext gc = imageCanvas.getGraphicsContext2D();
        double cw = imageCanvas.getWidth();
        double ch = imageCanvas.getHeight();
        gc.setFill(Color.web("#050712"));
        gc.fillRect(0, 0, cw, ch);
        if (renderedImage == null) {
            gc.setFill(Color.web("#A8B3CF"));
            gc.fillText("Select an observation or load a FITS image to inspect pixel & WCS data.", 24, 40);
            return;
        }
        gc.save();
        gc.translate(cw / 2.0 + panX, ch / 2.0 + panY);
        gc.rotate(rotationDeg);
        double dw = renderedImage.getWidth() * zoom;
        double dh = renderedImage.getHeight() * zoom;
        gc.drawImage(renderedImage, -dw / 2.0, -dh / 2.0, dw, dh);
        gc.restore();
    }

    private void updatePixelReadout(double mx, double my) {
        if (currentImage == null || renderedImage == null) return;
        double cw = imageCanvas.getWidth();
        double ch = imageCanvas.getHeight();
        double dw = renderedImage.getWidth() * zoom;
        double dh = renderedImage.getHeight() * zoom;
        int ix = (int) Math.floor((mx - (cw / 2.0 + panX - dw / 2.0)) / zoom);
        int iy = (int) Math.floor((my - (ch / 2.0 + panY - dh / 2.0)) / zoom);
        if (ix >= 0 && ix < currentImage.width() && iy >= 0 && iy < currentImage.height()) {
            double val = currentImage.getPixelIntensity(ix, iy);
            String wcsStr = "WCS Unavailable";
            if (currentImage.hasValidWcs()) {
                SkyCoordinate sky = currentImage.wcsSolution().pixelToSky(ix, iy);
                wcsStr = String.format(Locale.US, "RA %.5f° Dec %.5f°", sky.raDeg(), sky.decDeg());
            }
            readoutLabel.setText(String.format(Locale.US, "Pixel (%d, %d) = %.5g  |  %s", ix, iy, val, wcsStr));
        }
    }

    private void exportPng() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Export FITS Visualization PNG");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG Image", "*.png"));
        fc.setInitialFileName("astra_fits_viewer.png");
        File f = fc.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (f != null) {
            try {
                OrbitalSnapshotUtil.savePng(imageCanvas.snapshot(new SnapshotParameters(), null), f.toPath());
            } catch (Exception ignored) {
            }
        }
    }

    private static Color mapColor(double t, ColorMap cmap) {
        return switch (cmap) {
            case GRAYSCALE -> Color.gray(t);
            case VIRIDIS -> Color.color(
                    clamp01(0.267 + 0.72 * Math.pow(t, 1.4)),
                    clamp01(0.005 + 0.90 * Math.pow(t, 0.75)),
                    clamp01(0.329 + 0.25 * Math.sin(t * Math.PI) - 0.2 * t));
            case INFERNO -> Color.color(
                    clamp01(Math.pow(t, 0.55) * 1.05),
                    clamp01(Math.pow(Math.max(0, t - 0.25) / 0.75, 1.35)),
                    clamp01(0.18 + 0.55 * Math.sin(t * Math.PI * 0.9) * (1.0 - t * 0.5) + Math.pow(Math.max(0, t - 0.7) / 0.3, 2.0)));
            case CIVIDIS -> Color.color(
                    clamp01(0.0 + 0.98 * t),
                    clamp01(0.13 + 0.75 * t),
                    clamp01(0.30 + 0.28 * (1.0 - t)));
            case COOLWARM -> Color.color(
                    clamp01(0.23 + 0.72 * t),
                    clamp01(0.30 + 0.55 * Math.sin(t * Math.PI)),
                    clamp01(0.75 - 0.55 * t));
        };
    }

    private static double asinh(double x) {
        return Math.log(x + Math.sqrt(x * x + 1.0));
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }
}
