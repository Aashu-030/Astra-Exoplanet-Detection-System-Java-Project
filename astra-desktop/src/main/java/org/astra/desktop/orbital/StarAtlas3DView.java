package org.astra.desktop.orbital;

import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.Sphere;
import javafx.scene.transform.Rotate;
import javafx.scene.transform.Translate;
import org.astra.astronomy.skyvision.SkyVisionCatalogClient;
import org.astra.storage.DbConfig;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Interactive 3D Star Atlas for ASTRA ORBITAL.
 * Renders a bounded LOD subset of PostgreSQL {@code stellar_sources} in 3D heliocentric
 * Cartesian space (when {@code distance_pc} is finite) or on a unit Celestial Sphere
 * (for stars lacking distance measurements), with offline catalog fallback.
 */
public class StarAtlas3DView extends BorderPane {

    public record StarNode(
            String name,
            double raDeg,
            double decDeg,
            double distancePc,
            double teffK,
            double gMag,
            int planetCount,
            String gaiaId,
            String ticId
    ) {}

    private static final int MAX_RENDERED_STARS = 1800;

    private final Group worldRoot = new Group();
    private final Group starCloudGroup = new Group();
    private final PerspectiveCamera camera = new PerspectiveCamera(true);
    private final Rotate camRotX = new Rotate(-18, Rotate.X_AXIS);
    private final Rotate camRotY = new Rotate(20, Rotate.Y_AXIS);
    private final Translate camZoom = new Translate(0, 0, -640);

    private final ComboBox<String> modeBox = new ComboBox<>();
    private final Slider maxDistSlider = new Slider(25, 2000, 300);
    private final Slider maxMagSlider = new Slider(4, 18, 14);
    private final CheckBox hostsOnlyCheck = new CheckBox("Known Exoplanet Hosts Only");
    private final TextField focusField = new TextField();
    private final Label statusLabel = new Label("Ready");
    private final Label selectedStarLabel = new Label("Click any star to focus or open in ORBITAL");
    private final Button exploreSelectedBtn = new Button("Explore Star/System in ORBITAL");

    private final GlobalAstronomicalSearchService searchService;
    private Consumer<OrbitalPlanetModel> onExploreStar;
    private StarNode selectedNode;
    private double lastMouseX;
    private double lastMouseY;

    public StarAtlas3DView(GlobalAstronomicalSearchService searchService) {
        this.searchService = searchService;
        setStyle("-fx-background-color: #050814;");

        buildTopBar();
        buildCenter3D();
        buildBottomBar();
    }

    public void setOnExploreStar(Consumer<OrbitalPlanetModel> onExploreStar) {
        this.onExploreStar = onExploreStar;
    }

    private void buildTopBar() {
        modeBox.getItems().setAll("3D Cartesian (Distance)", "Celestial Sphere (No Distance)");
        modeBox.setValue("3D Cartesian (Distance)");
        modeBox.setOnAction(e -> reloadAtlas());

        maxDistSlider.setPrefWidth(100);
        maxMagSlider.setPrefWidth(90);
        hostsOnlyCheck.setSelected(false);

        Button refreshBtn = new Button("Load / Filter");
        refreshBtn.getStyleClass().add("btn-primary");
        refreshBtn.setOnAction(e -> reloadAtlas());

        focusField.setPromptText("Focus star (e.g. TRAPPIST-1)");
        focusField.setPrefWidth(170);
        focusField.setOnAction(e -> reloadAtlas());

        FlowPane top = new FlowPane(8, 6,
                new Label("Mode:"), modeBox,
                new Label("Max Dist (pc):"), maxDistSlider,
                new Label("Max Gmag:"), maxMagSlider,
                hostsOnlyCheck, focusField, refreshBtn, statusLabel
        );
        top.setPadding(new Insets(10, 12, 10, 12));
        top.setAlignment(Pos.CENTER_LEFT);
        top.setStyle("-fx-background-color: rgba(12,18,36,0.92); -fx-border-color: rgba(88,180,255,0.2); -fx-border-width: 0 0 1 0;");
        setTop(top);
    }

    private void buildCenter3D() {
        if (!Platform.isSupported(ConditionalFeature.SCENE3D)) {
            setCenter(new Label("3D Star Atlas unavailable in headless mode."));
            return;
        }
        camera.setNearClip(1);
        camera.setFarClip(6000);
        camera.setFieldOfView(42);
        camera.getTransforms().addAll(camRotY, camRotX, camZoom);

        AmbientLight amb = new AmbientLight(Color.rgb(220, 230, 255));
        worldRoot.getChildren().addAll(starCloudGroup, amb);

        SubScene sub = new SubScene(worldRoot, 640, 440, true, SceneAntialiasing.BALANCED);
        sub.setFill(Color.web("#05070D"));
        sub.setCamera(camera);

        ResponsiveSubSceneHost host = new ResponsiveSubSceneHost(sub);
        host.setOnResizeCallback(() -> camZoom.setZ(Math.max(-2200, Math.min(-280, host.computeFitZ(340.0, camera.getFieldOfView(), 1.15)))));

        sub.setOnMousePressed(e -> {
            lastMouseX = e.getSceneX();
            lastMouseY = e.getSceneY();
        });
        sub.setOnMouseDragged(e -> {
            double dx = e.getSceneX() - lastMouseX;
            double dy = e.getSceneY() - lastMouseY;
            lastMouseX = e.getSceneX();
            lastMouseY = e.getSceneY();
            camRotY.setAngle(camRotY.getAngle() + dx * 0.4);
            camRotX.setAngle(Math.max(-88, Math.min(88, camRotX.getAngle() - dy * 0.4)));
        });
        sub.setOnScroll(e -> {
            camZoom.setZ(Math.max(-2200, Math.min(-120, camZoom.getZ() + e.getDeltaY() * 1.1)));
            e.consume();
        });

        setCenter(host);
    }

    private void buildBottomBar() {
        selectedStarLabel.setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 12px;");
        exploreSelectedBtn.getStyleClass().add("btn-secondary");
        exploreSelectedBtn.setDisable(true);
        exploreSelectedBtn.setOnAction(e -> {
            if (selectedNode != null && onExploreStar != null) {
                List<OrbitalPlanetModel> siblings = searchService.findSiblingsByHost(selectedNode.name());
                if (!siblings.isEmpty()) {
                    onExploreStar.accept(siblings.get(0));
                } else {
                    onExploreStar.accept(new OrbitalPlanetModel(
                            selectedNode.name() + " (Host Star)", selectedNode.name(),
                            selectedNode.raDeg(), selectedNode.decDeg(),
                            Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                            Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                            Double.NaN, "Star Atlas", null,
                            selectedNode.planetCount() > 0 ? "Confirmed Host" : "Field Star",
                            "ASTRA 3D Star Atlas", selectedNode.ticId(), selectedNode.gaiaId(),
                            Double.NaN, Double.NaN, selectedNode.teffK(), selectedNode.distancePc(),
                            "Cataloged"
                    ));
                }
            }
        });

        HBox bottom = new HBox(12, selectedStarLabel, new Region(), exploreSelectedBtn);
        HBox.setHgrow(bottom.getChildren().get(1), Priority.ALWAYS);
        bottom.setPadding(new Insets(8, 12, 8, 12));
        bottom.setAlignment(Pos.CENTER_LEFT);
        bottom.setStyle("-fx-background-color: rgba(12,18,36,0.92); -fx-border-color: rgba(88,180,255,0.2); -fx-border-width: 1 0 0 0;");
        setBottom(bottom);
    }

    public void reloadAtlas() {
        boolean celestialMode = modeBox.getValue() != null && modeBox.getValue().startsWith("Celestial");
        double maxDist = maxDistSlider.getValue();
        double maxMag = maxMagSlider.getValue();
        boolean hostsOnly = hostsOnlyCheck.isSelected();
        String focus = focusField.getText() != null ? focusField.getText().trim() : "";

        statusLabel.setText("Loading LOD stars...");
        CompletableFuture.supplyAsync(() -> fetchStars(celestialMode, maxDist, maxMag, hostsOnly, focus))
                .thenAccept(nodes -> Platform.runLater(() -> renderNodes(nodes, celestialMode)));
    }

    private List<StarNode> fetchStars(boolean celestialMode, double maxDist, double maxMag,
                                      boolean hostsOnly, String focus) {
        List<StarNode> out = new ArrayList<>();
        try {
            DbConfig cfg = DbConfig.fromEnvironment();
            if (cfg.isConfigured()) {
                StringBuilder sql = new StringBuilder("""
                        SELECT canonical_name, ra_deg, dec_deg, distance_pc, teff_k, g_mag,
                               known_planet_count, gaia_dr3_id, tic_id
                        FROM stellar_sources
                        WHERE 1=1
                        """);
                if (celestialMode) {
                    sql.append(" AND distance_pc IS NULL ");
                } else {
                    sql.append(" AND distance_pc IS NOT NULL AND distance_pc > 0 AND distance_pc <= ? ");
                }
                sql.append(" AND (g_mag IS NULL OR g_mag <= ?) ");
                if (hostsOnly) {
                    sql.append(" AND known_planet_count > 0 ");
                }
                if (!focus.isBlank()) {
                    sql.append(" AND LOWER(canonical_name) LIKE ? ");
                }
                sql.append(" ORDER BY known_planet_count DESC, g_mag ASC NULLS LAST LIMIT ? ");

                try (Connection conn = cfg.openConnection();
                     PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                    int idx = 1;
                    if (!celestialMode) {
                        ps.setDouble(idx++, maxDist);
                    }
                    ps.setDouble(idx++, maxMag);
                    if (!focus.isBlank()) {
                        ps.setString(idx++, "%" + focus.toLowerCase(Locale.ROOT) + "%");
                    }
                    ps.setInt(idx, MAX_RENDERED_STARS);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            out.add(new StarNode(
                                    rs.getString("canonical_name"),
                                    rs.getDouble("ra_deg"),
                                    rs.getDouble("dec_deg"),
                                    rs.getObject("distance_pc") != null ? rs.getDouble("distance_pc") : Double.NaN,
                                    rs.getObject("teff_k") != null ? rs.getDouble("teff_k") : Double.NaN,
                                    rs.getObject("g_mag") != null ? rs.getDouble("g_mag") : Double.NaN,
                                    rs.getInt("known_planet_count"),
                                    rs.getString("gaia_dr3_id"),
                                    rs.getString("tic_id")
                            ));
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Fall back to local catalog below
        }

        if (out.isEmpty() && !celestialMode) {
            Set<String> seenHosts = new HashSet<>();
            for (SkyVisionCatalogClient.CatalogPlanetRecord r : searchService.getLocalCatalog()) {
                String host = r.planet().hostName();
                if (!seenHosts.add(host)) {
                    continue;
                }
                double d = r.stellarDistancePc();
                if (Double.isFinite(d) && d > 0 && d <= maxDist) {
                    if (focus.isBlank() || host.toLowerCase(Locale.ROOT).contains(focus.toLowerCase(Locale.ROOT))) {
                        out.add(new StarNode(host, r.planet().raDeg(), r.planet().decDeg(),
                                d, r.stellarTeffK(), Double.NaN, 1, r.gaiaId(), r.ticId()));
                        if (out.size() >= MAX_RENDERED_STARS) {
                            break;
                        }
                    }
                }
            }
        }
        return out;
    }

    private void renderNodes(List<StarNode> nodes, boolean celestialMode) {
        starCloudGroup.getChildren().clear();
        statusLabel.setText(String.format(Locale.US, "Rendered %,d stars (%s)",
                nodes.size(), celestialMode ? "Celestial Sphere" : "3D Cartesian"));
        if (!Platform.isSupported(ConditionalFeature.SCENE3D)) {
            return;
        }
        double scale = 280.0 / Math.max(25.0, maxDistSlider.getValue());
        // Solar origin marker
        Sphere sun = new Sphere(4.0, 12);
        sun.setMaterial(new PhongMaterial(Color.rgb(255, 240, 120)));
        starCloudGroup.getChildren().add(sun);

        for (StarNode n : nodes) {
            double ra = Math.toRadians(n.raDeg());
            double dec = Math.toRadians(n.decDeg());
            double r = celestialMode ? 360.0 : Math.max(8.0, n.distancePc() * scale);
            double x = r * Math.cos(dec) * Math.cos(ra);
            double y = -r * Math.sin(dec);
            double z = r * Math.cos(dec) * Math.sin(ra);

            double radius = n.planetCount() > 0 ? 3.2 : 1.7;
            Sphere sp = new Sphere(radius, 8);
            Color c = n.planetCount() > 0 ? Color.rgb(56, 189, 248) : OrbitalPlanetView3D.stellarColorFromTeff(n.teffK());
            sp.setMaterial(new PhongMaterial(c));
            sp.setTranslateX(x);
            sp.setTranslateY(y);
            sp.setTranslateZ(z);
            sp.setOnMouseClicked(e -> {
                selectedNode = n;
                exploreSelectedBtn.setDisable(false);
                selectedStarLabel.setText(String.format(Locale.US,
                        "%s • RA %.3f° Dec %.3f° • %s • Hosts %d planet(s)",
                        n.name(), n.raDeg(), n.decDeg(),
                        Double.isFinite(n.distancePc()) ? String.format(Locale.US, "%.1f pc", n.distancePc()) : "No Distance",
                        n.planetCount()));
                if (e.getClickCount() == 2) {
                    exploreSelectedBtn.fire();
                }
            });
            starCloudGroup.getChildren().add(sp);
        }
    }
}
