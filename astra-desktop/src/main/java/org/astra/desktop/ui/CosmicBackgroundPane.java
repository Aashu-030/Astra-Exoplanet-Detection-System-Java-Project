package org.astra.desktop.ui;

import javafx.animation.AnimationTimer;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;

import java.util.Random;

/**
 * Layered procedural deep-space nebula &amp; starfield backdrop for ASTRA COSMOS.
 * Sits behind workspace panels with {@code mouseTransparent=true} and supports
 * Cinematic, Simplified, and Reduced-Motion modes plus adjustable intensity.
 */
public class CosmicBackgroundPane extends StackPane {

    public enum BackgroundMode {
        CINEMATIC("Cinematic Nebula"),
        SIMPLIFIED("Simplified Gradient"),
        REDUCED_MOTION("Reduced Motion");

        private final String label;

        BackgroundMode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private record Star(double nx, double ny, double radius, double phase, double speed, Color color) {}

    private final Canvas canvas = new Canvas(1440, 900);
    private final Star[] stars = new Star[140];
    private BackgroundMode mode = BackgroundMode.SIMPLIFIED;
    private double intensity = 0.72;
    private Color accentA = Color.web("#8B5CF6"); // Nebula Purple
    private Color accentB = Color.web("#2DD4BF"); // Aurora Teal
    private Color accentC = Color.web("#F5C76B"); // Stellar Gold
    private double elapsedSec = 0.0;
    private long lastRedrawNs = 0L;

    private final AnimationTimer timer = new AnimationTimer() {
        private long prevNs = 0L;

        @Override
        public void handle(long now) {
            if (prevNs == 0L) {
                prevNs = now;
                draw();
                return;
            }
            if (mode != BackgroundMode.CINEMATIC) {
                return;
            }
            // Cap backdrop redraw to ~20 Hz so 3D SubScenes & charts retain full 60 FPS budget
            if (now - lastRedrawNs < 50_000_000L) {
                return;
            }
            double dt = (now - prevNs) / 1_000_000_000.0;
            prevNs = now;
            lastRedrawNs = now;
            elapsedSec += dt;
            draw();
        }
    };

    public CosmicBackgroundPane() {
        setMouseTransparent(true);
        setStyle("-fx-background-color: #090B19;");
        Random rng = new Random(654321L);
        Color[] palette = {
                Color.web("#F1F5F9"),
                Color.web("#7DD3FC"),
                Color.web("#A78BFA"),
                Color.web("#F5C76B"),
                Color.web("#F472B6")
        };
        for (int i = 0; i < stars.length; i++) {
            stars[i] = new Star(
                    rng.nextDouble(),
                    rng.nextDouble(),
                    0.7 + rng.nextDouble() * 1.45,
                    rng.nextDouble() * Math.PI * 2.0,
                    0.5 + rng.nextDouble() * 1.6,
                    palette[i % palette.length]
            );
        }
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        widthProperty().addListener((o, a, b) -> draw());
        heightProperty().addListener((o, a, b) -> draw());
        getChildren().add(canvas);
        timer.start();
    }

    public void setMode(BackgroundMode mode) {
        this.mode = mode != null ? mode : BackgroundMode.CINEMATIC;
        draw();
    }

    public BackgroundMode getMode() {
        return mode;
    }

    public void setIntensity(double intensity) {
        this.intensity = Math.max(0.15, Math.min(1.0, intensity));
        draw();
    }

    public double getIntensity() {
        return intensity;
    }

    public void setWorkspacePalette(Color primary, Color secondary, Color tertiary) {
        if (primary != null) this.accentA = primary;
        if (secondary != null) this.accentB = secondary;
        if (tertiary != null) this.accentC = tertiary;
        draw();
    }

    private void draw() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        if (w <= 2 || h <= 2) {
            return;
        }
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setFill(Color.web("#05070D"));
        gc.fillRect(0, 0, w, h);

        if (mode == BackgroundMode.SIMPLIFIED) {
            return;
        }

        double k = intensity;
        // Layered radial nebula blooms
        gc.setFill(new RadialGradient(0, 0, w * 0.78, h * 0.16, Math.max(w, h) * 0.52, false, CycleMethod.NO_CYCLE,
                new Stop(0, new Color(accentA.getRed(), accentA.getGreen(), accentA.getBlue(), 0.18 * k)),
                new Stop(0.55, new Color(0.07, 0.08, 0.17, 0.08 * k)),
                new Stop(1, Color.TRANSPARENT)));
        gc.fillRect(0, 0, w, h);

        gc.setFill(new RadialGradient(0, 0, w * 0.18, h * 0.82, Math.max(w, h) * 0.48, false, CycleMethod.NO_CYCLE,
                new Stop(0, new Color(accentB.getRed(), accentB.getGreen(), accentB.getBlue(), 0.13 * k)),
                new Stop(1, Color.TRANSPARENT)));
        gc.fillRect(0, 0, w, h);

        if (mode != BackgroundMode.SIMPLIFIED) {
            gc.setFill(new RadialGradient(0, 0, w * 0.52, h * 0.45, Math.max(w, h) * 0.36, false, CycleMethod.NO_CYCLE,
                    new Stop(0, new Color(accentC.getRed(), accentC.getGreen(), accentC.getBlue(), 0.065 * k)),
                    new Stop(1, Color.TRANSPARENT)));
            gc.fillRect(0, 0, w, h);

            for (Star s : stars) {
                double twinkle = (mode == BackgroundMode.CINEMATIC)
                        ? 0.45 + 0.55 * Math.sin(elapsedSec * s.speed() + s.phase())
                        : 0.75;
                double alpha = Math.min(0.85, (0.22 + 0.55 * twinkle) * k);
                gc.setFill(new Color(s.color().getRed(), s.color().getGreen(), s.color().getBlue(), alpha));
                gc.fillOval(s.nx() * w, s.ny() * h, s.radius(), s.radius());
            }
        }
    }
}
