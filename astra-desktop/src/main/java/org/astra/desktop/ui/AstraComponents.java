package org.astra.desktop.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.SVGPath;
import org.astra.core.skyvision.CatalogExoplanet;

import java.util.Locale;
import java.util.function.DoubleConsumer;

/**
 * Reusable JavaFX UI Components &amp; Scientific Chart Factory for the ASTRA Workstation.
 */
public final class AstraComponents {

    private AstraComponents() {
    }

    // Crisp Lucide-style 24x24 SVG path data
    public static final String ICON_DASHBOARD = "M3 3h7v9H3V3zm11 0h7v5h-7V3zm0 9h7v9h-7v-9zM3 16h7v5H3v-5z";
    public static final String ICON_EXPLORER = "M3 12h4l3-9 4 18 3-9h4";
    public static final String ICON_PREPROCESS = "M4 21v-7m0-4V3m8 18v-9m0-4V3m8 18v-5m0-4V3M1 14h6m2-6h6m2 8h6";
    public static final String ICON_DETECTION = "M12 2v4m0 12v4M4.93 4.93l2.83 2.83m8.48 8.48l2.83 2.83M2 12h4m12 0h4M4.93 19.07l2.83-2.83m8.48-8.48l2.83-2.83";
    public static final String ICON_CHARACTERIZE = "M12 2a10 10 0 1 0 10 10A10 10 0 0 0 12 2zm0 5a5 5 0 1 1-5 5 5 5 0 0 1 5-5z";
    public static final String ICON_VETTING = "M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10zm-1.5-7l5-5-1.4-1.4L10.5 12.2 8.9 10.6 7.5 12l3 3z";
    public static final String ICON_EXPORT = "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4m4-5l5 5 5-5m-5 5V3";
    public static final String ICON_SETTINGS = "M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6zm7.4-2.5a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 0 1-4 0v-.09a1.65 1.65 0 0 0-1-1.51 1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1 0-4h.09a1.65 1.65 0 0 0 1.51-1 1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33h.09a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82v.09a1.65 1.65 0 0 0 1.51 1H21a2 2 0 0 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z";
    public static final String ICON_LOGO = "M12 2L14.8 9.2L22 12L14.8 14.8L12 22L9.2 14.8L2 12L9.2 9.2Z";
    public static final String ICON_SKY_VISION = "M12 3a9 9 0 1 0 9 9M12 3v4m0 10v4M3 12h4m10 0h4m-9-3a3 3 0 1 0 3 3";

    public static Node nexusBrandmark(double size) {
        StackPane pane = new StackPane();
        pane.setMinSize(size + 6, size + 6);
        pane.setPrefSize(size + 6, size + 6);
        pane.setMaxSize(size + 6, size + 6);

        Circle outerRing = new Circle(size * 0.48);
        outerRing.setFill(Color.TRANSPARENT);
        outerRing.setStroke(Color.web("#42E8F5", 0.55));
        outerRing.setStrokeWidth(1.3);

        Circle innerRing = new Circle(size * 0.30);
        innerRing.setFill(Color.TRANSPARENT);
        innerRing.setStroke(Color.web("#A78BFA", 0.65));
        innerRing.setStrokeWidth(1.1);

        Node star = solidIcon(ICON_LOGO, size * 0.62, "#42E8F5");
        pane.getChildren().addAll(outerRing, innerRing, star);
        return pane;
    }

    public static Node svgIcon(String pathData, double size, String hexColor) {
        SVGPath svg = new SVGPath();
        svg.setContent(pathData);
        svg.setFill(Color.TRANSPARENT);
        svg.setStroke(Color.web(hexColor));
        svg.setStrokeWidth(1.8);
        double scale = size / 24.0;
        svg.setScaleX(scale);
        svg.setScaleY(scale);
        StackPane holder = new StackPane(svg);
        holder.setMinSize(size + 4, size + 4);
        holder.setPrefSize(size + 4, size + 4);
        holder.setMaxSize(size + 4, size + 4);
        return holder;
    }

    public static Node solidIcon(String pathData, double size, String hexColor) {
        SVGPath svg = new SVGPath();
        svg.setContent(pathData);
        svg.setFill(Color.web(hexColor));
        double scale = size / 24.0;
        svg.setScaleX(scale);
        svg.setScaleY(scale);
        StackPane holder = new StackPane(svg);
        holder.setMinSize(size + 4, size + 4);
        holder.setPrefSize(size + 4, size + 4);
        holder.setMaxSize(size + 4, size + 4);
        return holder;
    }

    public static VBox metricCard(String title, Label valueLabel, Label subLabel, String accentHex) {
        VBox card = new VBox(6);
        card.getStyleClass().add("card");
        card.setStyle("-fx-border-color: #283C54; -fx-border-width: 1 1 1 3; "
                + "-fx-border-style: solid; -fx-border-radius: 12; -fx-background-radius: 12;");
        HBox top = new HBox(8);
        top.setAlignment(Pos.CENTER_LEFT);
        Region dot = new Region();
        dot.setMinSize(8, 8);
        dot.setMaxSize(8, 8);
        dot.setStyle("-fx-background-color: " + accentHex + "; -fx-background-radius: 4;");
        Label titleLbl = new Label(title);
        titleLbl.getStyleClass().add("section-label");
        top.getChildren().addAll(dot, titleLbl);

        valueLabel.getStyleClass().add("metric-value");
        valueLabel.setWrapText(true);
        subLabel.getStyleClass().add("metric-sub");
        subLabel.setWrapText(true);
        card.getChildren().addAll(top, valueLabel, subLabel);
        HBox.setHgrow(card, Priority.ALWAYS);
        return card;
    }

    public static VBox sectionCard(String title, Node... children) {
        VBox card = new VBox(10);
        card.getStyleClass().add("card");
        Label titleLbl = new Label(title);
        titleLbl.getStyleClass().add("card-title");
        card.getChildren().add(titleLbl);
        card.getChildren().addAll(children);
        return card;
    }

    public static VBox featuredCard(String title, Node... children) {
        VBox card = new VBox(10);
        card.getStyleClass().add("nexus-card-featured");
        Label titleLbl = new Label(title);
        titleLbl.getStyleClass().add("card-title");
        card.getChildren().add(titleLbl);
        card.getChildren().addAll(children);
        return card;
    }

    public static TitledPane collapsibleSection(String title, boolean expanded, Node content) {
        TitledPane tp = new TitledPane(title, content);
        tp.setExpanded(expanded);
        tp.setAnimated(true);
        return tp;
    }

    public static VBox emptyState(String title, String message, Node icon) {
        VBox box = new VBox(10);
        box.getStyleClass().add("empty-state-card");
        Label t = new Label(title);
        t.getStyleClass().add("card-title");
        Label m = new Label(message);
        m.getStyleClass().add("muted-text");
        m.setWrapText(true);
        m.setAlignment(Pos.CENTER);
        if (icon != null) {
            box.getChildren().add(icon);
        }
        box.getChildren().addAll(t, m);
        return box;
    }

    /**
     * Renders a premium, scientifically grounded Exoplanet Card for Sky Vision.
     * Uses real catalog quantities and uncertainties; missing values render as "—".
     */
    public static VBox planetCard(CatalogExoplanet planet, String hostName) {
        VBox card = new VBox(8);
        card.getStyleClass().add("planet-card");
        card.setStyle("-fx-border-color: #2B425E #2B425E #2B425E #42E8F5;");

        // Header: Planet Name + Confirmation Chip + Category Chip
        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        Label nameLbl = new Label(planet.planetName());
        nameLbl.setStyle("-fx-font-family: 'Space Grotesk', sans-serif; -fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: #EDF6FF;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        String category = classifyPlanetCategory(planet.planetRadiusEarth());
        Label catBadge = badge(category, "badge-violet");
        Label confBadge = badge("Confirmed", "badge-success");
        header.getChildren().addAll(nameLbl, spacer, catBadge, confBadge);

        // Prominent Orbital Period + Schematic Orbit Diagram
        HBox heroRow = new HBox(12);
        heroRow.setAlignment(Pos.CENTER_LEFT);

        VBox periodBox = new VBox(2);
        Label periodCap = new Label("Orbital Period");
        periodCap.getStyleClass().add("section-label");
        Label periodVal = new Label(fmtQuantity(planet.orbitalPeriodDays(), planet.orbitalPeriodErr(), "d"));
        periodVal.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: #42E8F5;");
        Label hostLbl = new Label("Host: " + hostName);
        hostLbl.getStyleClass().add("muted-text");
        periodBox.getChildren().addAll(periodCap, periodVal, hostLbl);
        HBox.setHgrow(periodBox, Priority.ALWAYS);

        Canvas orbitDiagram = createSchematicOrbitCanvas(planet);
        heroRow.getChildren().addAll(periodBox, orbitDiagram);

        // Parameter Grid
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(4);
        addParamCell(grid, 0, 0, "Radius", fmtQuantity(planet.planetRadiusEarth(), planet.planetRadiusErr(), "R\u2295"));
        addParamCell(grid, 1, 0, "Mass", fmtQuantity(planet.planetMassEarth(), planet.planetMassErr(), "M\u2295"));
        addParamCell(grid, 0, 1, "Semi-Major Axis", fmtQuantity(planet.semiMajorAxisAu(), planet.semiMajorAxisErr(), "AU"));
        addParamCell(grid, 1, 1, "Eq. Temp", Double.isFinite(planet.equilibriumTempK())
                ? String.format(Locale.US, "%.0f K", planet.equilibriumTempK()) : "—");

        String discStr = (planet.discoveryMethod() != null ? planet.discoveryMethod() : "—")
                + (planet.discoveryYear() != null ? " (" + planet.discoveryYear() + ")" : "");
        Label refLbl = new Label("Discovery: " + discStr + "  |  Ref: " + planet.reference() + " [" + planet.catalogTable() + "]");
        refLbl.getStyleClass().add("muted-text");
        refLbl.setWrapText(true);

        card.getChildren().addAll(header, heroRow, grid, refLbl);
        return card;
    }

    private static void addParamCell(GridPane grid, int col, int row, String label, String value) {
        VBox cell = new VBox(1);
        Label k = new Label(label);
        k.setStyle("-fx-text-fill: #91A6BF; -fx-font-size: 11px;");
        Label v = new Label(value);
        v.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-text-fill: #EDF6FF; -fx-font-size: 12px; -fx-font-weight: bold;");
        cell.getChildren().addAll(k, v);
        grid.add(cell, col, row);
    }

    private static Canvas createSchematicOrbitCanvas(CatalogExoplanet planet) {
        Canvas c = new Canvas(60, 60);
        GraphicsContext gc = c.getGraphicsContext2D();
        gc.setFill(Color.web("#070B14"));
        gc.fillRoundRect(0, 0, 60, 60, 8, 8);
        gc.setStroke(Color.web("#283C54"));
        gc.strokeRoundRect(0.5, 0.5, 59, 59, 8, 8);

        // Star center
        gc.setFill(Color.web("#F7C66F"));
        gc.fillOval(27, 27, 6, 6);

        // Schematic orbit ring scaled monotonically by log(a) or period
        double normR = 18.0;
        if (Double.isFinite(planet.semiMajorAxisAu()) && planet.semiMajorAxisAu() > 0) {
            double logA = Math.log10(Math.max(0.005, Math.min(10.0, planet.semiMajorAxisAu())));
            normR = 10.0 + ((logA + 2.3) / 3.3) * 14.0;
            normR = Math.max(9.0, Math.min(24.0, normR));
        }
        gc.setStroke(Color.web("#42E8F5", 0.65));
        gc.setLineWidth(1.2);
        gc.strokeOval(30 - normR, 30 - normR, 2 * normR, 2 * normR);

        // Planet dot on ring
        gc.setFill(Color.web("#A78BFA"));
        gc.fillOval(30 + normR - 3, 27, 6, 6);

        gc.setFill(Color.web("#647D99"));
        gc.setFont(javafx.scene.text.Font.font("JetBrains Mono", 8));
        gc.fillText("Schematic", 7, 56);
        return c;
    }

    private static String classifyPlanetCategory(double radiusEarth) {
        if (!Double.isFinite(radiusEarth) || radiusEarth <= 0) {
            return "Radius Unmeasured";
        }
        if (radiusEarth < 1.25) return "Terrestrial";
        if (radiusEarth < 2.0) return "Super-Earth";
        if (radiusEarth < 4.0) return "Sub-Neptune";
        if (radiusEarth < 8.0) return "Neptune-like";
        return "Gas Giant";
    }

    private static String fmtQuantity(double val, double err, String unit) {
        if (!Double.isFinite(val)) return "—";
        if (Double.isFinite(err)) {
            return String.format(Locale.US, "%.3f \u00b1 %.3f %s", val, err, unit);
        }
        return String.format(Locale.US, "%.3f %s", val, unit);
    }

    public static Label badge(String text, String styleClass) {
        Label lbl = new Label(text);
        lbl.getStyleClass().add(styleClass);
        return lbl;
    }

    public static VBox labeledField(String labelText, Node control) {
        Label lbl = new Label(labelText);
        lbl.getStyleClass().add("section-label");
        VBox box = new VBox(4, lbl, control);
        return box;
    }

    public static LineChart<Number, Number> createScientificChart(
            String title,
            String xLabel,
            String yLabel,
            NumberAxis xAxis,
            NumberAxis yAxis,
            DoubleConsumer onScrollZoomFactor
    ) {
        xAxis.setLabel(xLabel);
        xAxis.setForceZeroInRange(false);
        yAxis.setLabel(yLabel);
        yAxis.setForceZeroInRange(false);

        LineChart<Number, Number> chart = new LineChart<>(xAxis, yAxis);
        chart.setTitle(title);
        chart.setAnimated(false);
        chart.setCreateSymbols(false);
        chart.setMinHeight(220);
        if (onScrollZoomFactor != null) {
            chart.setOnScroll(ev -> {
                ev.consume();
                double factor = (ev.getDeltaY() > 0) ? 0.80 : 1.25;
                onScrollZoomFactor.accept(factor);
            });
        }
        return chart;
    }

    public static void installHoverTooltips(XYChart.Series<Number, Number> series, String xUnit, String yUnit) {
        int step = Math.max(1, series.getData().size() / 250);
        for (int i = 0; i < series.getData().size(); i += step) {
            XYChart.Data<Number, Number> d = series.getData().get(i);
            d.nodeProperty().addListener((obs, oldNode, newNode) -> {
                if (newNode != null) {
                    Tooltip tip = new Tooltip(String.format(Locale.US, "%s\nX = %.6f %s\nY = %.6f %s",
                            series.getName(), d.getXValue().doubleValue(), xUnit, d.getYValue().doubleValue(), yUnit));
                    Tooltip.install(newNode, tip);
                }
            });
        }
    }

    public static HBox keyValueRow(String key, Label valueLabel) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        Label k = new Label(key);
        k.setStyle("-fx-text-fill: #91A6BF; -fx-font-size: 12px;");
        k.setMinWidth(Region.USE_PREF_SIZE);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        valueLabel.setStyle("-fx-text-fill: #EDF6FF; -fx-font-family: 'JetBrains Mono', 'Consolas', monospace; -fx-font-size: 12px; -fx-font-weight: bold;");
        row.getChildren().addAll(k, spacer, valueLabel);
        return row;
    }
}
