package org.astra.desktop.orbital;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * Expandable scientific information panel for ASTRA ORBITAL.
 * Displays planetary and stellar parameters with unit conversions, explicit provenance
 * ({@code Measured}, {@code Fitted}, {@code Derived}, {@code Cataloged}, {@code Unavailable}),
 * uncertainties, tooltips, and quick navigation actions.
 */
public class PlanetaryInfoPanel extends VBox {

    private static final double EARTH_RADIUS_KM = 6371.0;
    private static final double JUPITER_RADIUS_EARTH = 11.209;
    private static final double JUPITER_MASS_EARTH = 317.8;
    private static final double PC_TO_LY = 3.26156;
    private static final double AU_TO_MKM = 149.59787;

    private final ComboBox<String> radiusUnitBox = new ComboBox<>();
    private final ComboBox<String> massUnitBox = new ComboBox<>();
    private final ComboBox<String> distUnitBox = new ComboBox<>();
    private final ComboBox<String> tempUnitBox = new ComboBox<>();

    private final GridPane metricsGrid = new GridPane();
    private final Label headerTitle = new Label("Scientific Dossier");
    private final Label provenanceBadge = new Label("Provenance: —");
    private final Label noteLabel = new Label("");
    private final ToggleButton favoriteBtn = new ToggleButton("★ Favorite");
    private final Button openSystemBtn = new Button("System Simulator");
    private final Button openTransitBtn = new Button("Transit Simulator");
    private final Button compareBtn = new Button("Compare");

    private OrbitalPlanetModel currentModel;
    private Consumer<OrbitalPlanetModel> onOpenSystem;
    private Consumer<OrbitalPlanetModel> onOpenTransit;
    private Consumer<OrbitalPlanetModel> onCompare;
    private Consumer<Boolean> onToggleFavorite;

    public PlanetaryInfoPanel() {
        setSpacing(10);
        setPadding(new Insets(12));
        setStyle("-fx-background-color: #090B12; -fx-background-radius: 10; "
                + "-fx-border-color: #1C2230; -fx-border-radius: 10;");
        setPrefWidth(342);
        setMinWidth(270);
        setMaxWidth(390);

        headerTitle.setStyle("-fx-text-fill: #f1f5f9; -fx-font-size: 15px; -fx-font-weight: bold;");
        provenanceBadge.setStyle("-fx-background-color: rgba(56,189,248,0.16); -fx-text-fill: #7dd3fc; "
                + "-fx-font-size: 11px; -fx-padding: 3 8; -fx-background-radius: 5;");

        radiusUnitBox.getItems().setAll("R⊕", "R♃", "km");
        radiusUnitBox.setValue("R⊕");
        radiusUnitBox.setTooltip(new Tooltip("Planet radius unit (Earth radii, Jupiter radii, or kilometers)"));
        massUnitBox.getItems().setAll("M⊕", "M♃");
        massUnitBox.setValue("M⊕");
        massUnitBox.setTooltip(new Tooltip("Planet mass unit (Earth masses or Jupiter masses)"));
        distUnitBox.getItems().setAll("pc", "ly");
        distUnitBox.setValue("pc");
        distUnitBox.setTooltip(new Tooltip("Distance unit (parsecs or light-years)"));
        tempUnitBox.getItems().setAll("K", "°C");
        tempUnitBox.setValue("K");
        tempUnitBox.setTooltip(new Tooltip("Temperature unit (Kelvin or Celsius)"));

        for (ComboBox<String> cb : new ComboBox[]{radiusUnitBox, massUnitBox, distUnitBox, tempUnitBox}) {
            cb.setOnAction(e -> refreshMetrics());
            cb.setMinWidth(68);
            cb.setPrefWidth(82);
            HBox.setHgrow(cb, Priority.ALWAYS);
        }

        Label rLbl = unitLbl("Radius:");
        Label mLbl = unitLbl("Mass:");
        Label dLbl = unitLbl("Dist:");
        Label tLbl = unitLbl("Temp:");
        HBox unitsRow1 = new HBox(6, rLbl, radiusUnitBox, mLbl, massUnitBox);
        HBox unitsRow2 = new HBox(6, dLbl, distUnitBox, tLbl, tempUnitBox);
        unitsRow1.setAlignment(Pos.CENTER_LEFT);
        unitsRow2.setAlignment(Pos.CENTER_LEFT);

        metricsGrid.setHgap(8);
        metricsGrid.setVgap(6);
        ColumnConstraints c0 = new ColumnConstraints(92, 102, 118);
        ColumnConstraints c1 = new ColumnConstraints(124, 152, Double.MAX_VALUE);
        c1.setHgrow(Priority.ALWAYS);
        ColumnConstraints c2 = new ColumnConstraints(66, 74, 88);
        metricsGrid.getColumnConstraints().addAll(c0, c1, c2);

        noteLabel.setWrapText(true);
        noteLabel.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");

        favoriteBtn.getStyleClass().add("btn-secondary");
        favoriteBtn.setOnAction(e -> {
            if (onToggleFavorite != null) {
                onToggleFavorite.accept(favoriteBtn.isSelected());
            }
        });

        openSystemBtn.getStyleClass().add("btn-secondary");
        openSystemBtn.setOnAction(e -> {
            if (currentModel != null && onOpenSystem != null) {
                onOpenSystem.accept(currentModel);
            }
        });
        openTransitBtn.getStyleClass().add("btn-secondary");
        openTransitBtn.setOnAction(e -> {
            if (currentModel != null && onOpenTransit != null) {
                onOpenTransit.accept(currentModel);
            }
        });
        compareBtn.getStyleClass().add("btn-secondary");
        compareBtn.setOnAction(e -> {
            if (currentModel != null && onCompare != null) {
                onCompare.accept(currentModel);
            }
        });

        FlowPane actions = new FlowPane(6, 6, favoriteBtn, openSystemBtn, openTransitBtn, compareBtn);
        ScrollPane scroll = new ScrollPane(metricsGrid);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background: transparent; -fx-background-color: transparent;");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        getChildren().addAll(headerTitle, provenanceBadge, unitsRow1, unitsRow2, scroll, noteLabel, actions);
    }

    public void setActions(Consumer<OrbitalPlanetModel> onOpenSystem,
                           Consumer<OrbitalPlanetModel> onOpenTransit,
                           Consumer<OrbitalPlanetModel> onCompare,
                           Consumer<Boolean> onToggleFavorite) {
        this.onOpenSystem = onOpenSystem;
        this.onOpenTransit = onOpenTransit;
        this.onCompare = onCompare;
        this.onToggleFavorite = onToggleFavorite;
    }

    public void setPlanet(OrbitalPlanetModel model, boolean isFavorite) {
        this.currentModel = model;
        favoriteBtn.setSelected(isFavorite);
        refreshMetrics();
    }

    private void refreshMetrics() {
        metricsGrid.getChildren().clear();
        if (currentModel == null) {
            headerTitle.setText("Scientific Dossier");
            provenanceBadge.setText("Provenance: —");
            noteLabel.setText("Select any planet or host star to inspect measured/cataloged properties.");
            return;
        }
        headerTitle.setText(currentModel.planetName());
        provenanceBadge.setText("Provenance: " + currentModel.provenance() + "  •  "
                + (currentModel.confirmationStatus() != null ? currentModel.confirmationStatus() : "Cataloged"));

        int row = 0;
        row = addRow(row, "Host Star", currentModel.hostName(), "Cataloged", "Parent host star identifier.");
        row = addRow(row, "Planet Radius", formatRadius(currentModel.planetRadiusEarth(), currentModel.planetRadiusErr()),
                Double.isFinite(currentModel.planetRadiusEarth()) ? currentModel.provenance() : "Unavailable",
                "Planetary radius relative to Earth, Jupiter, or km.");
        row = addRow(row, "Planet Mass", formatMass(currentModel.planetMassEarth(), currentModel.planetMassErr()),
                Double.isFinite(currentModel.planetMassEarth()) ? currentModel.provenance() : "Unavailable",
                "Planetary mass relative to Earth or Jupiter.");
        row = addRow(row, "Orbital Period", formatVal(currentModel.orbitalPeriodDays(), currentModel.orbitalPeriodErr(), " d"),
                Double.isFinite(currentModel.orbitalPeriodDays()) ? currentModel.provenance() : "Unavailable",
                "Orbital period in days.");
        row = addRow(row, "Semi-Major Axis", formatSemiMajor(currentModel.semiMajorAxisAu(), currentModel.semiMajorAxisErr()),
                Double.isFinite(currentModel.semiMajorAxisAu()) ? currentModel.provenance() : "Unavailable",
                "Mean orbital separation from the host star.");
        row = addRow(row, "Eq. Temp (Teq)", formatTemp(currentModel.equilibriumTempK()),
                Double.isFinite(currentModel.equilibriumTempK()) ? "Derived / Cataloged" : "Unavailable",
                "Radiative equilibrium temperature assuming zero-albedo blackbody balance.");
        row = addRow(row, "Host Teff", Double.isFinite(currentModel.stellarTeffK())
                        ? String.format(Locale.US, "%.0f K", currentModel.stellarTeffK()) : "Unavailable",
                Double.isFinite(currentModel.stellarTeffK()) ? "Cataloged" : "Unavailable",
                "Host star effective photospheric temperature.");
        row = addRow(row, "Host R* / M*",
                (Double.isFinite(currentModel.stellarRadiusSolar()) ? String.format(Locale.US, "%.2f R☉", currentModel.stellarRadiusSolar()) : "—")
                        + " / "
                        + (Double.isFinite(currentModel.stellarMassSolar()) ? String.format(Locale.US, "%.2f M☉", currentModel.stellarMassSolar()) : "—"),
                Double.isFinite(currentModel.stellarRadiusSolar()) ? "Cataloged" : "Unavailable",
                "Host star radius and mass in solar units.");
        row = addRow(row, "Distance", formatDist(currentModel.stellarDistancePc()),
                Double.isFinite(currentModel.stellarDistancePc()) ? "Measured / Cataloged" : "Unavailable",
                "Heliocentric distance from parallax / catalog.");
        row = addRow(row, "Sky Coords (J2000)",
                Double.isFinite(currentModel.raDeg()) && Double.isFinite(currentModel.decDeg())
                        ? String.format(Locale.US, "%.4f°, %.4f°", currentModel.raDeg(), currentModel.decDeg()) : "Unavailable",
                Double.isFinite(currentModel.raDeg()) ? "Measured" : "Unavailable",
                "Right Ascension and Declination (ICRS/J2000).");
        row = addRow(row, "Cross-IDs",
                (currentModel.ticId() != null ? currentModel.ticId() : "TIC —") + " | "
                        + (currentModel.gaiaId() != null ? currentModel.gaiaId() : "Gaia —"),
                "Cataloged", "Cross-matched TESS Input Catalog and Gaia DR3 identifiers.");
        addRow(row, "Discovery",
                (currentModel.discoveryMethod() != null ? currentModel.discoveryMethod() : "—")
                        + (currentModel.discoveryYear() != null ? " (" + currentModel.discoveryYear() + ")" : ""),
                "Cataloged", "Discovery method and publication year.");

        noteLabel.setText("3D surface texture is procedurally synthesized from radius & Teq for scientific visualization only. Missing values are shown as Unavailable.");
    }

    private int addRow(int row, String label, String value, String prov, String tip) {
        Label k = new Label(label);
        k.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");
        k.setTooltip(new Tooltip(tip));

        Label v = new Label(value);
        v.setStyle("-fx-text-fill: #f1f5f9; -fx-font-size: 12px; -fx-font-weight: bold;");
        v.setWrapText(true);
        v.setTooltip(new Tooltip(value));

        Label p = new Label(prov);
        p.setStyle("-fx-text-fill: #8E9BAE; -fx-font-size: 10px;");
        p.setTooltip(new Tooltip(prov));

        metricsGrid.add(k, 0, row);
        metricsGrid.add(v, 1, row);
        metricsGrid.add(p, 2, row);
        return row + 1;
    }

    private static Label unitLbl(String text) {
        Label l = new Label(text);
        l.setMinWidth(Region.USE_PREF_SIZE);
        l.setStyle("-fx-text-fill: #94A3B8; -fx-font-size: 11px; -fx-font-weight: 600;");
        return l;
    }

    private String formatRadius(double re, double err) {
        if (!Double.isFinite(re)) {
            return "Unavailable";
        }
        String u = radiusUnitBox.getValue();
        if (u != null && u.startsWith("R♃")) {
            return formatVal(re / JUPITER_RADIUS_EARTH, Double.isFinite(err) ? err / JUPITER_RADIUS_EARTH : Double.NaN, " R♃");
        }
        if ("km".equals(u)) {
            return String.format(Locale.US, "%,.0f km", re * EARTH_RADIUS_KM);
        }
        return formatVal(re, err, " R⊕");
    }

    private String formatMass(double me, double err) {
        if (!Double.isFinite(me)) {
            return "Unavailable";
        }
        String u = massUnitBox.getValue();
        if (u != null && u.startsWith("M♃")) {
            return formatVal(me / JUPITER_MASS_EARTH, Double.isFinite(err) ? err / JUPITER_MASS_EARTH : Double.NaN, " M♃");
        }
        return formatVal(me, err, " M⊕");
    }

    private String formatDist(double pc) {
        if (!Double.isFinite(pc)) {
            return "Unavailable";
        }
        if ("ly".equals(distUnitBox.getValue())) {
            return String.format(Locale.US, "%.2f ly", pc * PC_TO_LY);
        }
        return String.format(Locale.US, "%.2f pc", pc);
    }

    private String formatSemiMajor(double au, double err) {
        if (!Double.isFinite(au)) {
            return "Unavailable";
        }
        return formatVal(au, err, " AU") + String.format(Locale.US, " (%.1f Mkm)", au * AU_TO_MKM);
    }

    private String formatTemp(double k) {
        if (!Double.isFinite(k)) {
            return "Unavailable";
        }
        if ("°C".equals(tempUnitBox.getValue())) {
            return String.format(Locale.US, "%.0f °C", k - 273.15);
        }
        return String.format(Locale.US, "%.0f K", k);
    }

    private String formatVal(double v, double err, String suffix) {
        if (!Double.isFinite(v)) {
            return "Unavailable";
        }
        if (Double.isFinite(err) && err > 0) {
            return String.format(Locale.US, "%.3f ± %.3f%s", v, err, suffix);
        }
        return String.format(Locale.US, "%.3f%s", v, suffix);
    }
}
