package org.astra.desktop.orbital;

import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.Sphere;
import javafx.stage.FileChooser;

import java.io.File;
import java.util.*;

/**
 * Side-by-side 3D Planet Comparison Lab for ASTRA ORBITAL.
 * Compares 2-3 worlds (including Earth &amp; Jupiter references) in Relative Radius Scale
 * or Normalized Size, with a parameter &amp; uncertainty comparison table and screenshot export.
 */
public class PlanetComparisonLabView extends BorderPane {

    public record ComparisonRow(String metric, String worldA, String worldB, String worldC) {}

    private final ComboBox<String> slotABox = new ComboBox<>();
    private final ComboBox<String> slotBBox = new ComboBox<>();
    private final ComboBox<String> slotCBox = new ComboBox<>();
    private final ToggleButton relativeScaleBtn = new ToggleButton("Relative Radius Scale");
    private final Button exportBtn = new Button("Export Comparison PNG");

    private final StackPane viewportHost = new StackPane();
    private final TableView<ComparisonRow> table = new TableView<>();
    private final Group sceneGroup = new Group();

    private final GlobalAstronomicalSearchService searchService;
    private final Map<String, OrbitalPlanetModel> presets = new LinkedHashMap<>();

    public PlanetComparisonLabView(GlobalAstronomicalSearchService searchService) {
        this.searchService = searchService;
        setStyle("-fx-background-color: #050814;");

        presets.put("Earth (Reference)", OrbitalPlanetModel.earthReference());
        presets.put("Jupiter (Reference)", OrbitalPlanetModel.jupiterReference());

        buildTopBar();
        buildCenter();
        refreshSelectors();
        rebuildComparison();
    }

    public void setCompareTarget(OrbitalPlanetModel planet) {
        if (planet == null) {
            return;
        }
        presets.put(planet.planetName(), planet);
        refreshSelectors();
        slotBBox.setValue(planet.planetName());
        rebuildComparison();
    }

    public void refreshSelectors() {
        List<String> names = new ArrayList<>(presets.keySet());
        for (String featured : List.of("TRAPPIST-1 e", "Kepler-11 b", "Kepler-10 b", "Kepler-186 f", "55 Cnc e", "HD 209458 b")) {
            searchService.findExactPlanet(featured).ifPresent(m -> presets.putIfAbsent(m.planetName(), m));
        }
        names = new ArrayList<>(presets.keySet());
        String curA = slotABox.getValue();
        String curB = slotBBox.getValue();
        String curC = slotCBox.getValue();

        slotABox.getItems().setAll(names);
        slotBBox.getItems().setAll(names);
        slotCBox.getItems().setAll(names);

        slotABox.setValue(curA != null && names.contains(curA) ? curA : "Earth (Reference)");
        slotBBox.setValue(curB != null && names.contains(curB) ? curB : (names.size() > 2 ? names.get(2) : "Jupiter (Reference)"));
        slotCBox.setValue(curC != null && names.contains(curC) ? curC : "Jupiter (Reference)");
    }

    private void buildTopBar() {
        slotABox.setOnAction(e -> rebuildComparison());
        slotBBox.setOnAction(e -> rebuildComparison());
        slotCBox.setOnAction(e -> rebuildComparison());

        relativeScaleBtn.setSelected(true);
        relativeScaleBtn.getStyleClass().add("btn-secondary");
        relativeScaleBtn.selectedProperty().addListener((o, a, sel) -> {
            relativeScaleBtn.setText(sel ? "Relative Radius Scale" : "Normalized Size (1:1)");
            rebuildComparison();
        });

        exportBtn.getStyleClass().add("btn-secondary");
        exportBtn.setOnAction(e -> exportScreenshot());

        FlowPane top = new FlowPane(8, 6,
                new Label("World A:"), slotABox,
                new Label("World B:"), slotBBox,
                new Label("World C:"), slotCBox,
                relativeScaleBtn, exportBtn
        );
        top.setPadding(new Insets(10, 12, 10, 12));
        top.setAlignment(Pos.CENTER_LEFT);
        top.setStyle("-fx-background-color: rgba(12,18,36,0.92); -fx-border-color: rgba(88,180,255,0.2); -fx-border-width: 0 0 1 0;");
        setTop(top);
    }

    @SuppressWarnings("unchecked")
    private void buildCenter() {
        viewportHost.setMinHeight(240);
        if (Platform.isSupported(ConditionalFeature.SCENE3D)) {
            PerspectiveCamera cam = new PerspectiveCamera(true);
            cam.setTranslateZ(-650);
            cam.setNearClip(1);
            cam.setFarClip(3000);
            PointLight light = new PointLight(Color.rgb(255, 248, 238));
            light.setTranslateX(-300);
            light.setTranslateY(-200);
            light.setTranslateZ(-500);
            AmbientLight amb = new AmbientLight(Color.rgb(70, 80, 105));
            Group root = new Group(sceneGroup, light, amb);
            SubScene sub = new SubScene(root, 640, 280, true, SceneAntialiasing.BALANCED);
            sub.setFill(Color.web("#05070D"));
            sub.setCamera(cam);
            ResponsiveSubSceneHost host = new ResponsiveSubSceneHost(sub);
            host.setOnResizeCallback(() -> cam.setTranslateZ(Math.min(-420, host.computeFitZ(305.0, cam.getFieldOfView(), 1.18))));
            viewportHost.setMinSize(0, 0);
            viewportHost.getChildren().add(host);
        } else {
            viewportHost.getChildren().add(new Label("3D Comparison unavailable in headless mode."));
        }

        TableColumn<ComparisonRow, String> mCol = new TableColumn<>("Parameter");
        mCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().metric()));
        TableColumn<ComparisonRow, String> aCol = new TableColumn<>("World A");
        aCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().worldA()));
        TableColumn<ComparisonRow, String> bCol = new TableColumn<>("World B");
        bCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().worldB()));
        TableColumn<ComparisonRow, String> cCol = new TableColumn<>("World C");
        cCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().worldC()));
        table.getColumns().setAll(mCol, aCol, bCol, cCol);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        SplitPane split = new SplitPane(viewportHost, table);
        split.setOrientation(javafx.geometry.Orientation.VERTICAL);
        split.setDividerPositions(0.55);
        setCenter(split);
    }

    private void rebuildComparison() {
        OrbitalPlanetModel a = presets.getOrDefault(slotABox.getValue(), OrbitalPlanetModel.earthReference());
        OrbitalPlanetModel b = presets.getOrDefault(slotBBox.getValue(), OrbitalPlanetModel.earthReference());
        OrbitalPlanetModel c = presets.getOrDefault(slotCBox.getValue(), OrbitalPlanetModel.jupiterReference());

        if (Platform.isSupported(ConditionalFeature.SCENE3D)) {
            sceneGroup.getChildren().clear();
            OrbitalPlanetModel[] arr = {a, b, c};
            double maxR = 1.0;
            for (OrbitalPlanetModel m : arr) {
                if (Double.isFinite(m.planetRadiusEarth()) && m.planetRadiusEarth() > maxR) {
                    maxR = m.planetRadiusEarth();
                }
            }
            double[] xPos = {-210.0, 0.0, 210.0};
            for (int i = 0; i < 3; i++) {
                OrbitalPlanetModel m = arr[i];
                double rPx = 56.0;
                if (relativeScaleBtn.isSelected()) {
                    double rEarth = Double.isFinite(m.planetRadiusEarth()) && m.planetRadiusEarth() > 0 ? m.planetRadiusEarth() : 1.0;
                    rPx = Math.max(10.0, Math.min(82.0, 82.0 * (rEarth / maxR)));
                }
                ProceduralPlanetRenderer.PlanetTextures tex =
                        ProceduralPlanetRenderer.generateTextures(m, ProceduralPlanetRenderer.GraphicsPreset.LOW);
                PhongMaterial mat = new PhongMaterial();
                mat.setDiffuseMap(tex.diffuseMap());
                mat.setBumpMap(tex.bumpMap());
                mat.setSpecularMap(tex.specularMap());
                Sphere sp = new Sphere(rPx, 32);
                sp.setMaterial(mat);
                sp.setTranslateX(xPos[i]);
                sceneGroup.getChildren().add(sp);
            }
        }

        table.setItems(FXCollections.observableArrayList(
                new ComparisonRow("Name", a.planetName(), b.planetName(), c.planetName()),
                new ComparisonRow("Host Star", a.hostName(), b.hostName(), c.hostName()),
                new ComparisonRow("Class (Artistic)", a.classify().displayName(), b.classify().displayName(), c.classify().displayName()),
                new ComparisonRow("Radius (R⊕)", fmt(a.planetRadiusEarth(), a.planetRadiusErr(), " R⊕"),
                        fmt(b.planetRadiusEarth(), b.planetRadiusErr(), " R⊕"),
                        fmt(c.planetRadiusEarth(), c.planetRadiusErr(), " R⊕")),
                new ComparisonRow("Mass (M⊕)", fmt(a.planetMassEarth(), a.planetMassErr(), " M⊕"),
                        fmt(b.planetMassEarth(), b.planetMassErr(), " M⊕"),
                        fmt(c.planetMassEarth(), c.planetMassErr(), " M⊕")),
                new ComparisonRow("Period (d)", fmt(a.orbitalPeriodDays(), a.orbitalPeriodErr(), " d"),
                        fmt(b.orbitalPeriodDays(), b.orbitalPeriodErr(), " d"),
                        fmt(c.orbitalPeriodDays(), c.orbitalPeriodErr(), " d")),
                new ComparisonRow("Eq. Temp (K)", fmt(a.equilibriumTempK(), Double.NaN, " K"),
                        fmt(b.equilibriumTempK(), Double.NaN, " K"),
                        fmt(c.equilibriumTempK(), Double.NaN, " K")),
                new ComparisonRow("Distance (pc)", fmt(a.stellarDistancePc(), Double.NaN, " pc"),
                        fmt(b.stellarDistancePc(), Double.NaN, " pc"),
                        fmt(c.stellarDistancePc(), Double.NaN, " pc"))
        ));
    }

    private void exportScreenshot() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Export Planet Comparison PNG");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG Image", "*.png"));
        fc.setInitialFileName("astra_orbital_comparison.png");
        File f = fc.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (f != null) {
            try {
                WritableImage img = snapshot(new SnapshotParameters(), null);
                OrbitalSnapshotUtil.savePng(img, f.toPath());
            } catch (Exception ignored) {
            }
        }
    }

    private static String fmt(double val, double err, String suffix) {
        if (!Double.isFinite(val)) {
            return "Unavailable";
        }
        if (Double.isFinite(err) && err > 0) {
            return String.format(Locale.US, "%.2f ± %.2f%s", val, err, suffix);
        }
        return String.format(Locale.US, "%.2f%s", val, suffix);
    }
}
