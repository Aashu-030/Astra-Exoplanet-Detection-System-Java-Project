package org.astra.desktop.orbital;

import javafx.animation.AnimationTimer;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.*;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.Sphere;
import org.astra.core.transit.ExposureIntegrationConfig;
import org.astra.core.transit.LimbDarkenedTransitModel;
import org.astra.core.transit.TransitModelParameters;
import org.astra.desktop.state.AstraState;

import java.util.Locale;

/**
 * Interactive 3D &amp; Light-Curve Transit Simulation linked directly to
 * {@link LimbDarkenedTransitModel} in {@code astra-core}.
 * Clearly distinguishes simulated model curves from any loaded observed light curve.
 */
public class InteractiveTransitSimulatorView extends BorderPane {

    private final Slider rpRsSlider = new Slider(0.02, 0.22, 0.10);
    private final Slider impactBSlider = new Slider(0.0, 0.92, 0.25);
    private final Slider periodSlider = new Slider(0.8, 25.0, 3.5);
    private final Slider speedSlider = new Slider(0.2, 4.0, 1.0);
    private final ToggleButton playBtn = new ToggleButton("Pause");
    private final CheckBox showObservedCheck = new CheckBox("Overlay Observed Curve (if loaded)");

    private final Label liveFluxLabel = new Label("Relative Flux: 1.000000");
    private final Label depthLabel = new Label("Transit Depth: ~1.00%");
    private final Label modeLabel = new Label("SIMULATED MODEL (LimbDarkenedTransitModel)");

    private final NumberAxis xAxis = new NumberAxis("Phase (hours from mid-transit)", -3.5, 3.5, 1.0);
    private final NumberAxis yAxis = new NumberAxis("Normalized Flux", 0.94, 1.005, 0.01);
    private final LineChart<Number, Number> lightCurveChart = new LineChart<>(xAxis, yAxis);
    private final XYChart.Series<Number, Number> simSeries = new XYChart.Series<>();
    private final XYChart.Series<Number, Number> markerSeries = new XYChart.Series<>();
    private final XYChart.Series<Number, Number> obsSeries = new XYChart.Series<>();

    private Sphere starSphere;
    private Sphere planetSphere;
    private double phaseHours = -3.0;
    private boolean reducedMotion = false;
    private AstraState astraState;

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
            if (!reducedMotion && playBtn.isSelected()) {
                phaseHours += dt * speedSlider.getValue() * 1.1;
                if (phaseHours > 3.5) {
                    phaseHours = -3.5;
                }
                updateLiveFrame();
            }
        }
    };

    public InteractiveTransitSimulatorView(AstraState state) {
        this.astraState = state;
        setStyle("-fx-background-color: #05070D;");

        buildTopControls();
        buildCenterSplit();
        recomputeModelCurve();
        // Lifecycle-managed: timer starts only when activated (Phase 6H NOCTIS)
    }

    public void setActive(boolean active) {
        if (active && !reducedMotion) {
            timer.start();
        } else {
            timer.stop();
        }
    }

    public void setReducedMotion(boolean reducedMotion) {
        this.reducedMotion = reducedMotion;
        if (reducedMotion) {
            playBtn.setSelected(false);
        }
    }

    public void loadFromPlanet(OrbitalPlanetModel planet) {
        if (planet == null) {
            return;
        }
        if (Double.isFinite(planet.planetRadiusEarth()) && Double.isFinite(planet.stellarRadiusSolar())
                && planet.stellarRadiusSolar() > 0) {
            double rpRs = (planet.planetRadiusEarth() / 109.076) / planet.stellarRadiusSolar();
            rpRsSlider.setValue(Math.max(0.02, Math.min(0.22, rpRs)));
        }
        if (Double.isFinite(planet.orbitalPeriodDays()) && planet.orbitalPeriodDays() > 0) {
            periodSlider.setValue(Math.max(0.8, Math.min(25.0, planet.orbitalPeriodDays())));
        }
        recomputeModelCurve();
    }

    private void buildTopControls() {
        rpRsSlider.valueProperty().addListener((o, a, b) -> recomputeModelCurve());
        impactBSlider.valueProperty().addListener((o, a, b) -> recomputeModelCurve());
        periodSlider.valueProperty().addListener((o, a, b) -> recomputeModelCurve());

        playBtn.setSelected(true);
        playBtn.getStyleClass().add("btn-secondary");
        playBtn.selectedProperty().addListener((o, a, sel) -> playBtn.setText(sel ? "Pause" : "Play"));
        showObservedCheck.setOnAction(e -> recomputeModelCurve());

        modeLabel.setStyle("-fx-text-fill: #38bdf8; -fx-font-weight: bold; -fx-font-size: 11px;");
        liveFluxLabel.setStyle("-fx-text-fill: #34d399; -fx-font-weight: bold; -fx-font-size: 12px;");
        depthLabel.setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 12px;");

        FlowPane top = new FlowPane(10, 6,
                modeLabel,
                new Label("Rp/R*:"), rpRsSlider,
                new Label("Impact b:"), impactBSlider,
                new Label("Period (d):"), periodSlider,
                new Label("Speed:"), speedSlider,
                playBtn, showObservedCheck, liveFluxLabel, depthLabel
        );
        top.setPadding(new Insets(10, 12, 10, 12));
        top.setAlignment(Pos.CENTER_LEFT);
        top.setStyle("-fx-background-color: rgba(12,18,36,0.92); -fx-border-color: rgba(88,180,255,0.2); -fx-border-width: 0 0 1 0;");
        setTop(top);
    }

    private void buildCenterSplit() {
        StackPane viewport3D = new StackPane();
        viewport3D.setMinHeight(240);
        if (Platform.isSupported(ConditionalFeature.SCENE3D)) {
            PerspectiveCamera cam = new PerspectiveCamera(true);
            cam.setTranslateZ(-480);
            cam.setNearClip(1);
            cam.setFarClip(2000);

            starSphere = new Sphere(105, 42);
            starSphere.setMaterial(new PhongMaterial(Color.rgb(255, 224, 152)));

            planetSphere = new Sphere(12, 24);
            planetSphere.setMaterial(new PhongMaterial(Color.rgb(24, 30, 48)));
            planetSphere.setTranslateZ(-125);

            PointLight light = new PointLight(Color.rgb(255, 245, 225));
            light.setTranslateZ(-420);
            AmbientLight amb = new AmbientLight(Color.rgb(180, 160, 130));

            Group root3D = new Group(starSphere, planetSphere, light, amb);
            SubScene sub = new SubScene(root3D, 500, 280, true, SceneAntialiasing.BALANCED);
            sub.setFill(Color.web("#05070D"));
            sub.setCamera(cam);
            ResponsiveSubSceneHost host = new ResponsiveSubSceneHost(sub);
            host.setOnResizeCallback(() -> cam.setTranslateZ(Math.min(-320, host.computeFitZ(160.0, cam.getFieldOfView(), 1.25))));
            viewport3D.setMinSize(0, 0);
            viewport3D.getChildren().add(host);
        } else {
            viewport3D.getChildren().add(new Label("3D transit view unavailable in headless mode."));
        }

        simSeries.setName("Simulated Transit (LimbDarkenedTransitModel)");
        markerSeries.setName("Current Planet Position");
        obsSeries.setName("Observed Light Curve");

        lightCurveChart.setCreateSymbols(false);
        lightCurveChart.setAnimated(false);
        lightCurveChart.getData().addAll(simSeries, markerSeries, obsSeries);
        yAxis.setAutoRanging(false);

        SplitPane split = new SplitPane(viewport3D, lightCurveChart);
        split.setOrientation(javafx.geometry.Orientation.VERTICAL);
        split.setDividerPositions(0.46);
        setCenter(split);
    }

    private void recomputeModelCurve() {
        double rpRs = rpRsSlider.getValue();
        double b = impactBSlider.getValue();
        double period = periodSlider.getValue();
        double aRs = Math.max(2.5, 4.2 * Math.pow(period, 2.0 / 3.0));

        TransitModelParameters params = new TransitModelParameters(
                period, 0.0, rpRs, aRs, b, 0.35, 0.25, 1.0, 0.0,
                TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF);
        ExposureIntegrationConfig exp = ExposureIntegrationConfig.instantaneous();

        simSeries.getData().clear();
        double minFlux = 1.0;
        for (int i = -70; i <= 70; i++) {
            double hr = i * 0.05;
            double flux = LimbDarkenedTransitModel.evaluateAtTime(hr / 24.0, params, exp);
            minFlux = Math.min(minFlux, flux);
            simSeries.getData().add(new XYChart.Data<>(hr, flux));
        }

        yAxis.setLowerBound(Math.min(0.995, minFlux - 0.004));
        yAxis.setUpperBound(1.003);
        yAxis.setTickUnit(Math.max(0.002, (1.003 - yAxis.getLowerBound()) / 5.0));

        depthLabel.setText(String.format(Locale.US, "Transit Depth: %.3f%%", (1.0 - minFlux) * 100.0));

        obsSeries.getData().clear();
        if (showObservedCheck.isSelected() && astraState != null && astraState.getPreprocessed() != null) {
            double[] t = astraState.getPreprocessed().getFullTimestamps();
            double[] f = astraState.getPreprocessed().getFullNormalizedFlux();
            double t0 = astraState.getSelectedCandidate() != null ? astraState.getSelectedCandidate().transitEpochBjd() : t[0];
            int step = Math.max(1, t.length / 180);
            for (int i = 0; i < t.length; i += step) {
                double phaseD = ((t[i] - t0) % period + period) % period;
                if (phaseD > period / 2.0) {
                    phaseD -= period;
                }
                double hr = phaseD * 24.0;
                if (hr >= -3.5 && hr <= 3.5) {
                    obsSeries.getData().add(new XYChart.Data<>(hr, f[i]));
                }
            }
        }
        updateLiveFrame();
    }

    private void updateLiveFrame() {
        double rpRs = rpRsSlider.getValue();
        double b = impactBSlider.getValue();
        double period = periodSlider.getValue();
        double aRs = Math.max(2.5, 4.2 * Math.pow(period, 2.0 / 3.0));

        TransitModelParameters params = new TransitModelParameters(
                period, 0.0, rpRs, aRs, b, 0.35, 0.25, 1.0, 0.0,
                TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF);
        double flux = LimbDarkenedTransitModel.evaluateAtTime(phaseHours / 24.0, params, ExposureIntegrationConfig.instantaneous());
        liveFluxLabel.setText(String.format(Locale.US, "Relative Flux: %.6f", flux));

        markerSeries.getData().clear();
        markerSeries.getData().add(new XYChart.Data<>(phaseHours, flux));

        if (planetSphere != null && starSphere != null) {
            double rStarPx = starSphere.getRadius();
            planetSphere.setRadius(Math.max(3.0, rStarPx * rpRs));
            planetSphere.setTranslateX(phaseHours * 58.0);
            planetSphere.setTranslateY(-b * rStarPx);
        }
    }
}
