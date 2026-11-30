package org.astra.desktop.orbital;

import javafx.animation.AnimationTimer;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.MeshView;
import javafx.scene.shape.Sphere;
import javafx.scene.shape.TriangleMesh;
import javafx.scene.transform.Rotate;
import javafx.scene.transform.Translate;

import org.astra.desktop.runtime.AstraTaskManager;
import org.astra.desktop.runtime.WorkspaceLifecycle;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Random;

/**
 * Reusable interactive JavaFX 3D planetary exploration viewport for ASTRA ORBITAL.
 * Supports 360-degree orbit rotation, pan, scroll zoom with limits, auto-rotation,
 * quality presets, bounded asynchronous texture generation with cancellation,
 * explicit lifecycle pause/resume, screenshot export, and artistic-impression labeling.
 */
public class OrbitalPlanetView3D extends StackPane implements WorkspaceLifecycle {

    private static final double MIN_ZOOM_Z = -190.0;
    private static final double MAX_ZOOM_Z = -1400.0;
    private static final double DEFAULT_ZOOM_Z = -420.0;

    private final Group worldRoot = new Group();
    private final Group planetAssembly = new Group();
    private final Group starBackdrop = new Group();
    private final PerspectiveCamera camera = new PerspectiveCamera(true);
    private final Rotate camRotX = new Rotate(-12, Rotate.X_AXIS);
    private final Rotate camRotY = new Rotate(25, Rotate.Y_AXIS);
    private final Translate camPan = new Translate(0, 0, 0);
    private final Translate camZoom = new Translate(0, 0, DEFAULT_ZOOM_Z);

    private Sphere planetSphere;
    private Sphere cloudSphere;
    private Sphere atmosphereSphere;
    private MeshView ringMesh;
    private final PointLight starLight = new PointLight(Color.rgb(255, 244, 228));
    private final AmbientLight ambientLight = new AmbientLight(Color.rgb(14, 18, 28));

    private SubScene subScene;
    private ResponsiveSubSceneHost subSceneHost;
    private final StackPane viewportStack = new StackPane();
    private final BorderPane layoutRoot = new BorderPane();
    private boolean userAdjustedZoom = false;
    private boolean currentHasRings = false;
    private final VBox loadingOverlay = new VBox(8);
    private final Label titleLabel = new Label("No Planet Selected");
    private final Label subtitleLabel = new Label("");
    private final Label disclaimerLabel = new Label("SCIENTIFICALLY INFORMED ARTIST'S IMPRESSION — NOT DIRECT IMAGERY");

    private final ToggleButton autoRotateBtn = new ToggleButton("Auto-Rotate");
    private final Slider speedSlider = new Slider(0.1, 2.5, 0.7);
    private final ComboBox<ProceduralPlanetRenderer.GraphicsPreset> qualityBox = new ComboBox<>();
    private final Button resetCamBtn = new Button("Reset Camera");
    private final Button fullscreenBtn = new Button("Fullscreen");

    private OrbitalPlanetModel currentModel;
    private ProceduralPlanetRenderer.GraphicsPreset currentPreset = ProceduralPlanetRenderer.GraphicsPreset.MEDIUM;
    private boolean reducedMotion = false;
    private double lastMouseX;
    private double lastMouseY;
    private double planetSpinDeg = 0.0;
    private Runnable fullscreenHandler;
    private java.util.function.Consumer<ProceduralPlanetRenderer.GraphicsPreset> presetChangeHandler;

    private final AnimationTimer spinTimer = new AnimationTimer() {
        private long lastNs = 0;

        @Override
        public void handle(long now) {
            if (lastNs == 0) {
                lastNs = now;
                return;
            }
            double dt = (now - lastNs) / 1_000_000_000.0;
            lastNs = now;
            if (!reducedMotion && autoRotateBtn.isSelected() && planetSphere != null) {
                planetSpinDeg = (planetSpinDeg + dt * 14.0 * speedSlider.getValue()) % 360.0;
                planetAssembly.setRotationAxis(Rotate.Y_AXIS);
                planetAssembly.setRotate(planetSpinDeg);
                if (cloudSphere != null) {
                    cloudSphere.setRotationAxis(Rotate.Y_AXIS);
                    cloudSphere.setRotate((planetSpinDeg * 0.28) % 360.0);
                }
            }
        }
    };

    private boolean active = false;
    private final String textureSlotKey = "orbital-tex-" + System.identityHashCode(this);
    private volatile long lastTextureGenMs = 0L;

    public OrbitalPlanetView3D(boolean showControls) {
        setStyle("-fx-background-color: #05070D; -fx-background-radius: 10; -fx-border-color: #1C2230; -fx-border-radius: 10;");
        setMinSize(0, 0);
        setPrefSize(Region.USE_COMPUTED_SIZE, Region.USE_COMPUTED_SIZE);
        setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);

        viewportStack.setMinSize(0, 0);
        layoutRoot.setMinSize(0, 0);
        layoutRoot.setCenter(viewportStack);
        getChildren().add(layoutRoot);

        if (Platform.isSupported(ConditionalFeature.SCENE3D)) {
            build3DScene();
        } else {
            Label fallback = new Label("3D hardware/Scene3D unavailable in headless mode.\nShowing scientific artistic metadata view.");
            fallback.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 13px; -fx-alignment: center;");
            viewportStack.getChildren().add(fallback);
        }

        buildOverlays(showControls);
        // Lifecycle-managed: spinTimer starts only when workspace activates (Phase 6H NOCTIS)
    }

    @Override
    public void onActivate() {
        active = true;
        if (!reducedMotion) {
            spinTimer.start();
        }
    }

    @Override
    public void onDeactivate() {
        active = false;
        spinTimer.stop();
        AstraTaskManager.getInstance().cancelSlot(textureSlotKey);
    }

    @Override
    public void onPause() {
        spinTimer.stop();
    }

    @Override
    public void onResume() {
        if (active && !reducedMotion) {
            spinTimer.start();
        }
    }

    @Override
    public void dispose() {
        spinTimer.stop();
        AstraTaskManager.getInstance().cancelSlot(textureSlotKey);
    }

    public long getLastTextureGenMs() {
        return lastTextureGenMs;
    }

    private void build3DScene() {
        camera.setNearClip(1.0);
        camera.setFarClip(6000.0);
        camera.setFieldOfView(38.0);
        camera.getTransforms().addAll(camPan, camRotY, camRotX, camZoom);

        starLight.setTranslateX(-960);
        starLight.setTranslateY(-260);
        starLight.setTranslateZ(160);

        buildStarfield();
        worldRoot.getChildren().addAll(starBackdrop, planetAssembly, starLight, ambientLight);

        subScene = new SubScene(worldRoot, 640, 440, true, SceneAntialiasing.BALANCED);
        subScene.setFill(Color.web("#05070D"));
        subScene.setCamera(camera);

        subSceneHost = new ResponsiveSubSceneHost(subScene);
        subSceneHost.setOnResizeCallback(() -> {
            if (!userAdjustedZoom) {
                fitToView();
            }
        });

        subScene.setOnMousePressed(e -> {
            lastMouseX = e.getSceneX();
            lastMouseY = e.getSceneY();
        });
        subScene.setOnMouseDragged(e -> {
            double dx = e.getSceneX() - lastMouseX;
            double dy = e.getSceneY() - lastMouseY;
            lastMouseX = e.getSceneX();
            lastMouseY = e.getSceneY();
            if (e.getButton() == MouseButton.SECONDARY || e.isShiftDown()) {
                camPan.setX(clamp(camPan.getX() - dx * 0.45, -180, 180));
                camPan.setY(clamp(camPan.getY() - dy * 0.45, -150, 150));
            } else {
                camRotY.setAngle(camRotY.getAngle() + dx * 0.42);
                camRotX.setAngle(clamp(camRotX.getAngle() - dy * 0.42, -85, 85));
            }
        });
        subScene.setOnScroll(e -> {
            userAdjustedZoom = true;
            double delta = e.getDeltaY() * 0.85;
            camZoom.setZ(clamp(camZoom.getZ() + delta, MAX_ZOOM_Z, MIN_ZOOM_Z));
            e.consume();
        });

        viewportStack.getChildren().add(subSceneHost);
    }

    private void buildStarfield() {
        Random rng = new Random(424242L);
        PhongMaterial starMat = new PhongMaterial(Color.rgb(220, 232, 255));
        starMat.setSelfIlluminationMap(null);
        for (int i = 0; i < 220; i++) {
            double theta = rng.nextDouble() * Math.PI * 2.0;
            double phi = Math.acos(2.0 * rng.nextDouble() - 1.0);
            double r = 1800.0 + rng.nextDouble() * 800.0;
            Sphere s = new Sphere(1.1 + rng.nextDouble() * 1.6, 6);
            s.setMaterial(starMat);
            s.setTranslateX(r * Math.sin(phi) * Math.cos(theta));
            s.setTranslateY(r * Math.cos(phi));
            s.setTranslateZ(r * Math.sin(phi) * Math.sin(theta));
            starBackdrop.getChildren().add(s);
        }
    }

    private void buildOverlays(boolean showControls) {
        titleLabel.setStyle("-fx-text-fill: #f1f5f9; -fx-font-size: 18px; -fx-font-weight: bold;");
        subtitleLabel.setStyle("-fx-text-fill: #93c5fd; -fx-font-size: 12px;");
        VBox topLeft = new VBox(2, titleLabel, subtitleLabel);
        topLeft.setPadding(new Insets(12));
        topLeft.setMouseTransparent(true);
        StackPane.setAlignment(topLeft, Pos.TOP_LEFT);

        disclaimerLabel.setStyle("-fx-background-color: rgba(9,11,18,0.88); -fx-text-fill: #F5C76B; "
                + "-fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 4 9; "
                + "-fx-background-radius: 6; -fx-border-color: rgba(245,199,107,0.38); -fx-border-radius: 6;");
        disclaimerLabel.setMouseTransparent(true);
        Label atmoNotice = new Label("ILLUSTRATIVE ATMOSPHERIC LAYER — NOT MEASURED CLOUD STRUCTURE");
        atmoNotice.setStyle("-fx-background-color: rgba(9,11,18,0.84); -fx-text-fill: #94A3B8; "
                + "-fx-font-size: 9.5px; -fx-padding: 3 8; -fx-background-radius: 5; "
                + "-fx-border-color: #1C2230; -fx-border-radius: 5;");
        atmoNotice.setMouseTransparent(true);
        VBox topRightDisclaimers = new VBox(4, disclaimerLabel, atmoNotice);
        topRightDisclaimers.setAlignment(Pos.TOP_RIGHT);
        topRightDisclaimers.setMouseTransparent(true);
        StackPane.setAlignment(topRightDisclaimers, Pos.TOP_RIGHT);
        StackPane.setMargin(topRightDisclaimers, new Insets(12));

        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setMaxSize(36, 36);
        Label loadingText = new Label("Synthesizing 3D planetary surface...");
        loadingText.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 12px;");
        loadingOverlay.getChildren().addAll(spinner, loadingText);
        loadingOverlay.setAlignment(Pos.CENTER);
        loadingOverlay.setStyle("-fx-background-color: rgba(5,7,13,0.68);");
        loadingOverlay.setVisible(false);
        loadingOverlay.setMouseTransparent(true);

        viewportStack.getChildren().addAll(topLeft, topRightDisclaimers, loadingOverlay);

        if (showControls) {
            autoRotateBtn.setSelected(true);
            autoRotateBtn.getStyleClass().add("btn-secondary");
            speedSlider.setPrefWidth(88);
            speedSlider.setTooltip(new Tooltip("Rotation speed"));

            qualityBox.getItems().setAll(ProceduralPlanetRenderer.GraphicsPreset.values());
            qualityBox.setValue(currentPreset);
            qualityBox.setOnAction(e -> {
                ProceduralPlanetRenderer.GraphicsPreset selected = qualityBox.getValue();
                if (selected != null && selected != currentPreset) {
                    currentPreset = selected;
                    if (presetChangeHandler != null) {
                        presetChangeHandler.accept(selected);
                    }
                    if (currentModel != null) {
                        setPlanet(currentModel);
                    }
                }
            });

            Button zoomInBtn = new Button("+");
            zoomInBtn.getStyleClass().add("btn-secondary");
            zoomInBtn.setTooltip(new Tooltip("Zoom In"));
            zoomInBtn.setOnAction(e -> {
                userAdjustedZoom = true;
                camZoom.setZ(clamp(camZoom.getZ() + 65.0, MAX_ZOOM_Z, MIN_ZOOM_Z));
            });

            Button zoomOutBtn = new Button("-");
            zoomOutBtn.getStyleClass().add("btn-secondary");
            zoomOutBtn.setTooltip(new Tooltip("Zoom Out"));
            zoomOutBtn.setOnAction(e -> {
                userAdjustedZoom = true;
                camZoom.setZ(clamp(camZoom.getZ() - 65.0, MAX_ZOOM_Z, MIN_ZOOM_Z));
            });

            Button fitBtn = new Button("Fit");
            fitBtn.getStyleClass().add("btn-secondary");
            fitBtn.setTooltip(new Tooltip("Fit planet to viewport"));
            fitBtn.setOnAction(e -> fitToView());

            resetCamBtn.getStyleClass().add("btn-secondary");
            resetCamBtn.setOnAction(e -> resetCamera());

            fullscreenBtn.getStyleClass().add("btn-secondary");
            fullscreenBtn.setOnAction(e -> {
                if (fullscreenHandler != null) {
                    fullscreenHandler.run();
                }
            });

            FlowPane bar = new FlowPane(6, 6, zoomInBtn, zoomOutBtn, fitBtn, autoRotateBtn,
                    new Label("Speed:"), speedSlider, new Label("Quality:"), qualityBox, resetCamBtn, fullscreenBtn);
            bar.setAlignment(Pos.CENTER);
            bar.setPadding(new Insets(6, 10, 6, 10));
            bar.setStyle("-fx-background-color: #090B12; -fx-border-color: #2C3443; -fx-border-width: 1 0 0 0;");
            layoutRoot.setBottom(bar);
        }
    }

    public void setFullscreenHandler(Runnable handler) {
        this.fullscreenHandler = handler;
    }

    public void setPresetChangeHandler(java.util.function.Consumer<ProceduralPlanetRenderer.GraphicsPreset> handler) {
        this.presetChangeHandler = handler;
    }

    public ProceduralPlanetRenderer.GraphicsPreset getGraphicsPreset() {
        return currentPreset;
    }

    public void setGraphicsPreset(ProceduralPlanetRenderer.GraphicsPreset preset) {
        if (preset != null) {
            this.currentPreset = preset;
            qualityBox.setValue(preset);
        }
    }

    public void setReducedMotion(boolean reducedMotion) {
        this.reducedMotion = reducedMotion;
        if (reducedMotion) {
            autoRotateBtn.setSelected(false);
        }
    }

    public void setAutoRotate(boolean enabled) {
        autoRotateBtn.setSelected(enabled);
    }

    public void resetCamera() {
        userAdjustedZoom = false;
        camRotX.setAngle(-12);
        camRotY.setAngle(25);
        camPan.setX(0);
        camPan.setY(0);
        fitToView();
    }

    public void fitToView() {
        userAdjustedZoom = false;
        camPan.setX(0);
        camPan.setY(0);
        if (subSceneHost != null) {
            double bound = currentHasRings ? 184.0 : 98.0;
            camZoom.setZ(clamp(subSceneHost.computeFitZ(bound, camera.getFieldOfView(), 1.32), MAX_ZOOM_Z, MIN_ZOOM_Z));
        } else {
            camZoom.setZ(DEFAULT_ZOOM_Z);
        }
    }

    public void setPlanet(OrbitalPlanetModel model) {
        this.currentModel = model;
        if (model == null) {
            titleLabel.setText("No Planet Selected");
            subtitleLabel.setText("");
            planetAssembly.getChildren().clear();
            return;
        }
        titleLabel.setText(model.planetName());
        subtitleLabel.setText("Host: " + model.hostName() + "  •  " + model.classify().displayName());

        if (subScene == null) {
            return;
        }

        // Adjust star light tint from host Teff
        starLight.setColor(stellarColorFromTeff(model.stellarTeffK()));
        loadingOverlay.setVisible(true);

        ProceduralPlanetRenderer.GraphicsPreset preset = currentPreset;
        AstraTaskManager.getInstance().submitLatest(
                AstraTaskManager.Category.TEXTURE,
                textureSlotKey,
                "Generate " + model.planetName() + " (" + preset + ")",
                gen -> {
                    ProceduralPlanetRenderer.PlanetTextures textures =
                            ProceduralPlanetRenderer.generateTextures(model, preset);
                    lastTextureGenMs = textures.generationMs();
                    if (!AstraTaskManager.getInstance().isLatest(textureSlotKey, gen)) {
                        return;
                    }
                    Platform.runLater(() -> {
                        if (AstraTaskManager.getInstance().isLatest(textureSlotKey, gen)) {
                            applyTextures(model, preset, textures);
                        }
                    });
                });
    }

    private void applyTextures(OrbitalPlanetModel model,
                               ProceduralPlanetRenderer.GraphicsPreset preset,
                               ProceduralPlanetRenderer.PlanetTextures textures) {
        if (currentModel == null || !currentModel.planetName().equals(model.planetName())) {
            return;
        }
        planetAssembly.getChildren().clear();

        int divs = preset.sphereDivisions();
        planetSphere = new Sphere(88.0, divs);
        PhongMaterial mat = new PhongMaterial();
        mat.setDiffuseMap(textures.diffuseMap());
        mat.setBumpMap(textures.bumpMap());
        mat.setSpecularMap(textures.specularMap());
        mat.setSpecularColor(Color.rgb(140, 150, 165));
        mat.setSpecularPower(64.0);
        if (textures.selfIlluminationMap() != null) {
            mat.setSelfIlluminationMap(textures.selfIlluminationMap());
        }
        planetSphere.setMaterial(mat);
        planetAssembly.getChildren().add(planetSphere);

        cloudSphere = null;
        if (textures.cloudMap() != null) {
            cloudSphere = new Sphere(89.6, Math.max(64, divs));
            PhongMaterial cloudMat = new PhongMaterial();
            cloudMat.setDiffuseMap(textures.cloudMap());
            cloudMat.setSpecularColor(Color.TRANSPARENT);
            cloudSphere.setMaterial(cloudMat);
            planetAssembly.getChildren().add(cloudSphere);
        }

        atmosphereSphere = new Sphere(91.4, Math.max(64, divs));
        PhongMaterial atmoMat = new PhongMaterial(textures.atmosphereColor());
        atmoMat.setSpecularColor(Color.TRANSPARENT);
        atmosphereSphere.setMaterial(atmoMat);
        planetAssembly.getChildren().add(atmosphereSphere);

        Sphere outerGlow = new Sphere(93.8, Math.max(48, divs / 2));
        Color glowCol = new Color(
                textures.atmosphereColor().getRed(),
                textures.atmosphereColor().getGreen(),
                textures.atmosphereColor().getBlue(),
                Math.min(0.045, textures.atmosphereColor().getOpacity() * 0.48));
        PhongMaterial glowMat = new PhongMaterial(glowCol);
        glowMat.setSpecularColor(Color.TRANSPARENT);
        outerGlow.setMaterial(glowMat);
        planetAssembly.getChildren().add(outerGlow);

        currentHasRings = textures.hasRings();
        if (textures.hasRings()) {
            ringMesh = buildRingMesh(115.0f, 178.0f, 64);
            PhongMaterial ringMat = new PhongMaterial(Color.rgb(210, 192, 165, 0.65));
            ringMesh.setMaterial(ringMat);
            ringMesh.setRotationAxis(Rotate.X_AXIS);
            ringMesh.setRotate(76.0);
            planetAssembly.getChildren().add(ringMesh);
        }

        if (!userAdjustedZoom) {
            fitToView();
        }
        loadingOverlay.setVisible(false);
    }

    public static Color stellarColorFromTeff(double teffK) {
        if (!Double.isFinite(teffK) || teffK <= 0) {
            return Color.rgb(255, 246, 232);
        }
        if (teffK < 3800) {
            return Color.rgb(255, 184, 132);
        }
        if (teffK < 5200) {
            return Color.rgb(255, 222, 180);
        }
        if (teffK < 6500) {
            return Color.rgb(255, 248, 236);
        }
        return Color.rgb(206, 228, 255);
    }

    public boolean exportScreenshot(Path outputPath) throws IOException {
        if (outputPath == null) {
            return false;
        }
        WritableImage img = snapshot(new SnapshotParameters(), null);
        OrbitalSnapshotUtil.savePng(img, outputPath);
        return true;
    }

    public OrbitalPlanetModel getCurrentModel() {
        return currentModel;
    }

    private static MeshView buildRingMesh(float innerR, float outerR, int segments) {
        TriangleMesh mesh = new TriangleMesh();
        for (int i = 0; i <= segments; i++) {
            double ang = (2.0 * Math.PI * i) / segments;
            float cos = (float) Math.cos(ang);
            float sin = (float) Math.sin(ang);
            mesh.getPoints().addAll(innerR * cos, 0f, innerR * sin);
            mesh.getPoints().addAll(outerR * cos, 0f, outerR * sin);
            float u = (float) i / segments;
            mesh.getTexCoords().addAll(u, 0f, u, 1f);
        }
        for (int i = 0; i < segments; i++) {
            int p0 = i * 2;
            int p1 = p0 + 1;
            int p2 = p0 + 2;
            int p3 = p0 + 3;
            mesh.getFaces().addAll(p0, p0, p1, p1, p2, p2);
            mesh.getFaces().addAll(p2, p2, p1, p1, p3, p3);
            // Back faces so rings are visible from above and below
            mesh.getFaces().addAll(p2, p2, p1, p1, p0, p0);
            mesh.getFaces().addAll(p3, p3, p1, p1, p2, p2);
        }
        return new MeshView(mesh);
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
