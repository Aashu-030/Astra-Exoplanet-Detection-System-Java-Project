package org.astra.desktop.orbital;

import javafx.animation.AnimationTimer;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.MeshView;
import javafx.scene.shape.Sphere;
import javafx.scene.shape.TriangleMesh;
import javafx.scene.transform.Rotate;
import javafx.scene.transform.Translate;

import java.util.*;
import java.util.function.Consumer;

/**
 * Interactive 3D Stellar System Simulator for ASTRA ORBITAL.
 * Simulates multi-planet orbital motion around single or circumbinary host stars
 * (e.g., TRAPPIST-1, Kepler-90, Kepler-11, Kepler-10, Kepler-16) with
 * Physical-scale vs Cinematic-scale modes, play/pause/reverse, speed control, and camera focus.
 */
public class StellarSystemSimulatorView extends BorderPane {

    private record OrbitingBody(
            OrbitalPlanetModel model,
            Sphere sphere,
            MeshView orbitRing,
            double physicalOrbitRadius,
            double cinematicOrbitRadius,
            double periodDays,
            double phaseOffsetRad,
            double inclinationRad
    ) {}

    private final Group worldRoot = new Group();
    private final Group systemGroup = new Group();
    private final PerspectiveCamera camera = new PerspectiveCamera(true);
    private final Rotate camRotX = new Rotate(-28, Rotate.X_AXIS);
    private final Rotate camRotY = new Rotate(15, Rotate.Y_AXIS);
    private final Translate camZoom = new Translate(0, 0, -760);

    private final ComboBox<String> presetSystemBox = new ComboBox<>();
    private final ComboBox<String> scaleModeBox = new ComboBox<>();
    private final ComboBox<String> focusTargetBox = new ComboBox<>();
    private final ToggleButton playPauseBtn = new ToggleButton("Pause");
    private final ToggleButton reverseBtn = new ToggleButton("Reverse");
    private final ToggleButton orbitsBtn = new ToggleButton("Orbits");
    private final Slider speedSlider = new Slider(0.2, 25.0, 4.0);
    private final Label simTimeLabel = new Label("t = 0.0 d");
    private final Label scaleNoticeLabel = new Label("Cinematic-scale (NOT TO SCALE)");

    private final List<OrbitingBody> bodies = new ArrayList<>();
    private final GlobalAstronomicalSearchService searchService;
    private Consumer<OrbitalPlanetModel> onExplorePlanet;

    private String currentHost = "TRAPPIST-1";
    private double simDays = 0.0;
    private double lastMouseX;
    private double lastMouseY;
    private boolean reducedMotion = false;

    private final AnimationTimer timer = new AnimationTimer() {
        private long lastNs = 0;

        @Override
        public void handle(long now) {
            if (lastNs == 0) {
                lastNs = now;
                return;
            }
            double dt = (now - lastNs) / 1_000_000_000.0;
            lastNs = now;
            if (!reducedMotion && playPauseBtn.isSelected()) {
                double dir = reverseBtn.isSelected() ? -1.0 : 1.0;
                simDays += dt * speedSlider.getValue() * dir;
                updatePositions();
            }
        }
    };

    public StellarSystemSimulatorView(GlobalAstronomicalSearchService searchService) {
        this.searchService = searchService;
        setStyle("-fx-background-color: #05070D;");

        buildControlsBar();
        if (Platform.isSupported(ConditionalFeature.SCENE3D)) {
            build3DViewport();
        } else {
            setCenter(new Label("3D Scene3D unavailable in headless mode."));
        }
        // Lifecycle-managed: timer starts only when activated (Phase 6H NOCTIS)
    }

    public void setActive(boolean active) {
        if (active && !reducedMotion) {
            timer.start();
        } else {
            timer.stop();
        }
    }

    public void setOnExplorePlanet(Consumer<OrbitalPlanetModel> onExplorePlanet) {
        this.onExplorePlanet = onExplorePlanet;
    }

    public void setReducedMotion(boolean reducedMotion) {
        this.reducedMotion = reducedMotion;
        if (reducedMotion) {
            playPauseBtn.setSelected(false);
        }
    }

    private void buildControlsBar() {
        presetSystemBox.getItems().addAll("TRAPPIST-1", "Kepler-90", "Kepler-11", "Kepler-10", "Kepler-16");
        presetSystemBox.setValue("TRAPPIST-1");
        presetSystemBox.setOnAction(e -> {
            if (presetSystemBox.getValue() != null) {
                loadSystem(presetSystemBox.getValue());
            }
        });

        scaleModeBox.getItems().addAll("Cinematic-scale", "Physical-scale");
        scaleModeBox.setValue("Cinematic-scale");
        scaleModeBox.setOnAction(e -> rebuildGeometryForScale());

        focusTargetBox.setOnAction(e -> updatePositions());

        playPauseBtn.setSelected(true);
        playPauseBtn.getStyleClass().add("btn-secondary");
        playPauseBtn.selectedProperty().addListener((obs, o, sel) -> playPauseBtn.setText(sel ? "Pause" : "Play"));

        reverseBtn.getStyleClass().add("btn-secondary");
        orbitsBtn.setSelected(true);
        orbitsBtn.getStyleClass().add("btn-secondary");
        orbitsBtn.setOnAction(e -> {
            boolean show = orbitsBtn.isSelected();
            for (OrbitingBody b : bodies) {
                b.orbitRing().setVisible(show);
            }
        });

        speedSlider.setPrefWidth(95);
        simTimeLabel.setStyle("-fx-text-fill: #7dd3fc; -fx-font-weight: bold; -fx-font-size: 12px;");
        scaleNoticeLabel.setStyle("-fx-text-fill: #fbbf24; -fx-font-size: 11px; -fx-font-weight: bold;");

        Button exploreFocusedBtn = new Button("Explore Focused in ORBITAL");
        exploreFocusedBtn.getStyleClass().add("btn-primary");
        exploreFocusedBtn.setOnAction(e -> {
            String target = focusTargetBox.getValue();
            if (target != null && onExplorePlanet != null) {
                for (OrbitingBody b : bodies) {
                    if (b.model().planetName().equals(target)) {
                        onExplorePlanet.accept(b.model());
                        return;
                    }
                }
                if (!bodies.isEmpty()) {
                    onExplorePlanet.accept(bodies.get(0).model());
                }
            }
        });

        FlowPane top = new FlowPane(8, 6,
                new Label("System:"), presetSystemBox,
                new Label("Scale:"), scaleModeBox,
                new Label("Focus:"), focusTargetBox,
                playPauseBtn, reverseBtn, orbitsBtn,
                new Label("Speed:"), speedSlider,
                simTimeLabel, scaleNoticeLabel, exploreFocusedBtn
        );
        top.setPadding(new Insets(10, 12, 10, 12));
        top.setAlignment(Pos.CENTER_LEFT);
        top.setStyle("-fx-background-color: rgba(12,18,36,0.92); -fx-border-color: rgba(88,180,255,0.2); -fx-border-width: 0 0 1 0;");
        setTop(top);
    }

    private void build3DViewport() {
        camera.setNearClip(1.0);
        camera.setFarClip(8000.0);
        camera.setFieldOfView(40.0);
        camera.getTransforms().addAll(camRotY, camRotX, camZoom);

        PointLight sunLight = new PointLight(Color.rgb(255, 240, 215));
        AmbientLight ambient = new AmbientLight(Color.rgb(75, 85, 110));
        worldRoot.getChildren().addAll(systemGroup, sunLight, ambient);

        SubScene sub = new SubScene(worldRoot, 640, 440, true, SceneAntialiasing.BALANCED);
        sub.setFill(Color.web("#05070D"));
        sub.setCamera(camera);

        ResponsiveSubSceneHost host = new ResponsiveSubSceneHost(sub);
        host.setOnResizeCallback(() -> {
            double maxOrbit = bodies.stream()
                    .mapToDouble(b -> "Physical-scale".equals(scaleModeBox.getValue())
                            ? b.physicalOrbitRadius() : b.cinematicOrbitRadius())
                    .max().orElse(320.0);
            camZoom.setZ(Math.max(-2800, Math.min(-260, host.computeFitZ(maxOrbit + 30.0, camera.getFieldOfView(), 1.18))));
        });

        sub.setOnMousePressed(e -> {
            lastMouseX = e.getSceneX();
            lastMouseY = e.getSceneY();
        });
        sub.setOnMouseDragged(e -> {
            double dx = e.getSceneX() - lastMouseX;
            double dy = e.getSceneY() - lastMouseY;
            lastMouseX = e.getSceneX();
            lastMouseY = e.getSceneY();
            camRotY.setAngle(camRotY.getAngle() + dx * 0.42);
            camRotX.setAngle(Math.max(-88, Math.min(88, camRotX.getAngle() - dy * 0.42)));
        });
        sub.setOnScroll(e -> {
            double z = camZoom.getZ() + e.getDeltaY() * 1.1;
            camZoom.setZ(Math.max(-2800, Math.min(-200, z)));
            e.consume();
        });

        setCenter(host);
    }

    public void loadSystem(String hostName) {
        if (hostName == null || hostName.isBlank()) {
            return;
        }
        this.currentHost = hostName;
        if (!presetSystemBox.getItems().contains(hostName)) {
            presetSystemBox.getItems().add(hostName);
        }
        presetSystemBox.setValue(hostName);

        List<OrbitalPlanetModel> planets = searchService.findSiblingsByHost(hostName);
        if (planets.isEmpty()) {
            planets = fallbackPreset(hostName);
        }

        systemGroup.getChildren().clear();
        bodies.clear();
        focusTargetBox.getItems().clear();
        focusTargetBox.getItems().add("Host Star (" + hostName + ")");

        double teff = planets.isEmpty() ? 5500.0
                : (Double.isFinite(planets.get(0).stellarTeffK()) ? planets.get(0).stellarTeffK() : 5500.0);
        Color starColor = OrbitalPlanetView3D.stellarColorFromTeff(teff);
        javafx.scene.image.WritableImage glowImg = new javafx.scene.image.WritableImage(2, 2);
        for (int gx = 0; gx < 2; gx++) {
            for (int gy = 0; gy < 2; gy++) {
                glowImg.getPixelWriter().setColor(gx, gy, starColor);
            }
        }
        PhongMaterial starMat = new PhongMaterial(starColor);
        starMat.setSelfIlluminationMap(glowImg);

        boolean circumbinary = hostName.toLowerCase(Locale.ROOT).contains("kepler-16")
                || hostName.toLowerCase(Locale.ROOT).contains("kepler-47");
        if (circumbinary) {
            Sphere starA = new Sphere(22.0, 28);
            starA.setMaterial(starMat);
            starA.setTranslateX(-18);
            Sphere starB = new Sphere(12.0, 24);
            starB.setMaterial(new PhongMaterial(Color.rgb(255, 145, 90)));
            starB.setTranslateX(20);
            systemGroup.getChildren().addAll(starA, starB);
        } else {
            Sphere star = new Sphere(26.0, 36);
            star.setMaterial(starMat);
            Sphere corona = new Sphere(33.0, 28);
            corona.setMaterial(new PhongMaterial(new Color(starColor.getRed(), starColor.getGreen(), starColor.getBlue(), 0.22)));
            systemGroup.getChildren().addAll(star, corona);
        }

        double maxA = planets.stream()
                .mapToDouble(p -> Double.isFinite(p.semiMajorAxisAu()) ? p.semiMajorAxisAu() : 0.1)
                .max().orElse(1.0);

        for (int i = 0; i < planets.size(); i++) {
            OrbitalPlanetModel m = planets.get(i);
            double aAu = Double.isFinite(m.semiMajorAxisAu()) && m.semiMajorAxisAu() > 0
                    ? m.semiMajorAxisAu() : (0.04 * (i + 1));
            double physR = 65.0 + (aAu / Math.max(0.05, maxA)) * 320.0;
            double cinR = 70.0 + i * 48.0;
            double period = Double.isFinite(m.orbitalPeriodDays()) && m.orbitalPeriodDays() > 0
                    ? m.orbitalPeriodDays() : (3.0 + i * 6.0);
            double pRad = Double.isFinite(m.planetRadiusEarth())
                    ? Math.max(4.5, Math.min(18.0, 4.0 + m.planetRadiusEarth() * 1.4))
                    : 7.0;

            Sphere pSphere = new Sphere(pRad, 22);
            Color pCol = switch (m.classify()) {
                case LAVA_WORLD -> Color.rgb(255, 118, 52);
                case ROCKY_TERRESTRIAL -> Color.rgb(92, 168, 232);
                case SUPER_EARTH -> Color.rgb(142, 198, 224);
                case SUB_NEPTUNE, NEPTUNE_LIKE -> Color.rgb(68, 148, 245);
                case GAS_GIANT -> Color.rgb(222, 182, 134);
                case HOT_GIANT -> Color.rgb(235, 92, 68);
                default -> Color.rgb(160, 175, 195);
            };
            pSphere.setMaterial(new PhongMaterial(pCol));
            pSphere.setOnMouseClicked(e -> {
                focusTargetBox.setValue(m.planetName());
                if (e.getClickCount() == 2 && onExplorePlanet != null) {
                    onExplorePlanet.accept(m);
                }
            });

            MeshView ring = buildOrbitRing(cinR, 1.2f);
            ring.setVisible(orbitsBtn.isSelected());
            systemGroup.getChildren().addAll(ring, pSphere);

            bodies.add(new OrbitingBody(m, pSphere, ring, physR, cinR, period, i * 1.1, (i % 3 - 1) * 0.03));
            focusTargetBox.getItems().add(m.planetName());
        }

        focusTargetBox.getSelectionModel().selectFirst();
        rebuildGeometryForScale();
        updatePositions();
    }

    private void rebuildGeometryForScale() {
        boolean physical = "Physical-scale".equals(scaleModeBox.getValue());
        scaleNoticeLabel.setText(physical
                ? "Physical-scale (relative semi-major axes; body radii enlarged for visibility)"
                : "Cinematic-scale (NOT TO SCALE)");
        for (OrbitingBody b : bodies) {
            double r = physical ? b.physicalOrbitRadius() : b.cinematicOrbitRadius();
            systemGroup.getChildren().remove(b.orbitRing());
            MeshView newRing = buildOrbitRing(r, 1.2f);
            newRing.setVisible(orbitsBtn.isSelected());
            systemGroup.getChildren().add(newRing);
            int idx = bodies.indexOf(b);
            bodies.set(idx, new OrbitingBody(b.model(), b.sphere(), newRing,
                    b.physicalOrbitRadius(), b.cinematicOrbitRadius(), b.periodDays(),
                    b.phaseOffsetRad(), b.inclinationRad()));
        }
        updatePositions();
    }

    private void updatePositions() {
        boolean physical = "Physical-scale".equals(scaleModeBox.getValue());
        double focusX = 0;
        double focusZ = 0;
        String focus = focusTargetBox.getValue();

        for (OrbitingBody b : bodies) {
            double r = physical ? b.physicalOrbitRadius() : b.cinematicOrbitRadius();
            double angle = b.phaseOffsetRad() + (2.0 * Math.PI * simDays / b.periodDays());
            double x = r * Math.cos(angle);
            double z = r * Math.sin(angle);
            double y = r * Math.sin(angle) * Math.sin(b.inclinationRad());
            b.sphere().setTranslateX(x);
            b.sphere().setTranslateY(y);
            b.sphere().setTranslateZ(z);
            if (focus != null && focus.equals(b.model().planetName())) {
                focusX = x;
                focusZ = z;
            }
        }
        systemGroup.setTranslateX(-focusX);
        systemGroup.setTranslateZ(-focusZ);
        simTimeLabel.setText(String.format(Locale.US, "t = %.1f d", simDays));
    }

    private static List<OrbitalPlanetModel> fallbackPreset(String host) {
        if ("Kepler-16".equalsIgnoreCase(host)) {
            return List.of(OrbitalPlanetModel.fromDetectedCandidate(
                    "Kepler-16 b", "Kepler-16", 8.45, 228.776, 0.7048, 200.0, 0.65, 0.69, 4450.0, "Cataloged"));
        }
        return List.of(
                OrbitalPlanetModel.fromDetectedCandidate(host + " b", host, 1.12, 1.51, 0.0115, 400.0, 0.12, 0.09, 2566.0, "Cataloged"),
                OrbitalPlanetModel.fromDetectedCandidate(host + " c", host, 1.10, 2.42, 0.0158, 342.0, 0.12, 0.09, 2566.0, "Cataloged"),
                OrbitalPlanetModel.fromDetectedCandidate(host + " d", host, 0.78, 4.05, 0.0223, 288.0, 0.12, 0.09, 2566.0, "Cataloged"),
                OrbitalPlanetModel.fromDetectedCandidate(host + " e", host, 0.92, 6.10, 0.0293, 251.0, 0.12, 0.09, 2566.0, "Cataloged")
        );
    }

    private static MeshView buildOrbitRing(double radius, float thickness) {
        int segs = 72;
        TriangleMesh mesh = new TriangleMesh();
        float rIn = (float) Math.max(1.0, radius - thickness);
        float rOut = (float) (radius + thickness);
        for (int i = 0; i <= segs; i++) {
            double ang = (2.0 * Math.PI * i) / segs;
            float cos = (float) Math.cos(ang);
            float sin = (float) Math.sin(ang);
            mesh.getPoints().addAll(rIn * cos, 0f, rIn * sin);
            mesh.getPoints().addAll(rOut * cos, 0f, rOut * sin);
            mesh.getTexCoords().addAll((float) i / segs, 0f, (float) i / segs, 1f);
        }
        for (int i = 0; i < segs; i++) {
            int p0 = i * 2;
            int p1 = p0 + 1;
            int p2 = p0 + 2;
            int p3 = p0 + 3;
            mesh.getFaces().addAll(p0, p0, p1, p1, p2, p2);
            mesh.getFaces().addAll(p2, p2, p1, p1, p3, p3);
            mesh.getFaces().addAll(p2, p2, p1, p1, p0, p0);
            mesh.getFaces().addAll(p3, p3, p1, p1, p2, p2);
        }
        MeshView mv = new MeshView(mesh);
        mv.setMaterial(new PhongMaterial(Color.rgb(56, 189, 248, 0.45)));
        return mv;
    }
}
