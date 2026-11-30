package org.astra.desktop.ui;

import javafx.animation.AnimationTimer;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import org.astra.desktop.runtime.WorkspaceLifecycle;

import java.util.Random;

/**
 * ASTRA NOCTIS — True Midnight-Black Three-Dimensional Starfield Engine (Phase 6H).
 * Renders deterministic 3D stellar coordinates using perspective projection onto a single
 * shared Canvas with zero per-frame allocations, depth-dependent brightness and size,
 * natural white/silver/subtle-warm/cool stellar variation, and zero blue/purple fog.
 *
 * <p>Background stars are purely decorative and never represent Gaia catalog objects.
 */
public class CosmicBackgroundPane extends StackPane implements WorkspaceLifecycle {

    public enum BackgroundMode {
        STATIC_SKY("Static Sky"),
        DEPTH_SKY("Depth Sky (3D)"),
        CINEMATIC_SKY("Cinematic Sky"),
        PURE_MIDNIGHT("Pure Midnight");

        private final String label;

        BackgroundMode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static final int MAX_STARS = 560;
    private static final double MIN_Z = 0.25;
    private static final double MAX_Z = 4.20;

    private final Canvas canvas = new Canvas(1440, 900);
    // Flat primitive arrays for zero GC pressure during projection
    private final double[] starX = new double[MAX_STARS];
    private final double[] starY = new double[MAX_STARS];
    private final double[] starZ = new double[MAX_STARS];
    private final double[] starBaseSize = new double[MAX_STARS];
    private final double[] starBaseAlpha = new double[MAX_STARS];
    private final double[] starPhase = new double[MAX_STARS];
    private final Color[] starColor = new Color[MAX_STARS];

    private BackgroundMode mode = BackgroundMode.DEPTH_SKY;
    private double intensity = 0.85;
    private double densityScale = 1.0; // 0.3 .. 1.0
    private boolean reducedMotion = false;
    private boolean paused = false;
    private double cameraDriftZ = 0.0;
    private double cameraParallaxX = 0.0;
    private double cameraParallaxY = 0.0;
    private double targetParallaxX = 0.0;
    private double targetParallaxY = 0.0;
    private long lastRedrawNs = 0L;
    private volatile double lastRenderDurationMs = 0.0;

    private final AnimationTimer timer = new AnimationTimer() {
        private long prevNs = 0L;

        @Override
        public void handle(long now) {
            if (paused || reducedMotion || mode != BackgroundMode.CINEMATIC_SKY || !isVisible()) {
                return;
            }
            // Bounded ~15 Hz redraw for smooth, ultra-low-overhead subtle drift
            if (now - lastRedrawNs < 66_000_000L) {
                return;
            }
            double dt = prevNs == 0L ? 0.066 : Math.min(0.25, (now - prevNs) / 1_000_000_000.0);
            prevNs = now;
            lastRedrawNs = now;

            // Nearly imperceptible deep-space camera drift
            cameraDriftZ = (cameraDriftZ + dt * 0.014) % (MAX_Z - MIN_Z);
            cameraParallaxX += (targetParallaxX - cameraParallaxX) * Math.min(1.0, dt * 1.5);
            cameraParallaxY += (targetParallaxY - cameraParallaxY) * Math.min(1.0, dt * 1.5);
            draw();
        }
    };

    public CosmicBackgroundPane() {
        setMouseTransparent(true);
        setStyle("-fx-background-color: #05070D;");
        initDeterministic3DStars();

        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        widthProperty().addListener((o, a, b) -> draw());
        heightProperty().addListener((o, a, b) -> draw());
        getChildren().add(canvas);
        draw();
    }

    private void initDeterministic3DStars() {
        Random rng = new Random(20261201L);
        // Predominantly white & silver with subtle natural blackbody warm/cool tints
        Color[] naturalPalette = {
                Color.rgb(245, 247, 252), // pure white
                Color.rgb(232, 238, 248), // silver-white
                Color.rgb(220, 228, 240), // soft silver
                Color.rgb(255, 244, 228), // subtle warm F/G star
                Color.rgb(218, 232, 255), // subtle cool A/B star
                Color.rgb(255, 234, 210)  // subtle K giant tint
        };
        for (int i = 0; i < MAX_STARS; i++) {
            // Non-grid 3D distribution across frustum
            double layer = rng.nextDouble();
            double z;
            double baseSize;
            double baseAlpha;
            if (layer < 0.72) {
                // Distant pinprick stars
                z = 2.0 + rng.nextDouble() * (MAX_Z - 2.0);
                baseSize = 0.55 + rng.nextDouble() * 0.45;
                baseAlpha = 0.28 + rng.nextDouble() * 0.38;
            } else if (layer < 0.94) {
                // Mid-depth stars
                z = 0.9 + rng.nextDouble() * 1.2;
                baseSize = 0.85 + rng.nextDouble() * 0.55;
                baseAlpha = 0.52 + rng.nextDouble() * 0.32;
            } else {
                // Rare slightly brighter foreground stars
                z = MIN_Z + rng.nextDouble() * 0.75;
                baseSize = 1.15 + rng.nextDouble() * 0.60;
                baseAlpha = 0.76 + rng.nextDouble() * 0.22;
            }
            // Spread X/Y proportionally to Z so the screen stays evenly populated at all depths
            starX[i] = (rng.nextDouble() * 2.0 - 1.0) * 1.45 * z;
            starY[i] = (rng.nextDouble() * 2.0 - 1.0) * 1.15 * z;
            starZ[i] = z;
            starBaseSize[i] = baseSize;
            starBaseAlpha[i] = baseAlpha;
            starPhase[i] = rng.nextDouble() * Math.PI * 2.0;
            int ci = rng.nextDouble() < 0.65 ? (i % 3) : (3 + (i % 3));
            starColor[i] = naturalPalette[ci];
        }
    }

    public void setMode(BackgroundMode mode) {
        this.mode = mode != null ? mode : BackgroundMode.DEPTH_SKY;
        if (this.mode == BackgroundMode.CINEMATIC_SKY && !reducedMotion && !paused) {
            timer.start();
        } else {
            timer.stop();
        }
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

    public void setDensityScale(double densityScale) {
        this.densityScale = Math.max(0.25, Math.min(1.0, densityScale));
        draw();
    }

    public double getDensityScale() {
        return densityScale;
    }

    public void setReducedMotion(boolean reducedMotion) {
        this.reducedMotion = reducedMotion;
        if (reducedMotion) {
            timer.stop();
        } else if (mode == BackgroundMode.CINEMATIC_SKY && !paused) {
            timer.start();
        }
        draw();
    }

    public void nudgeWorkspaceParallax(int workspaceIndex) {
        if (mode == BackgroundMode.PURE_MIDNIGHT || mode == BackgroundMode.STATIC_SKY) {
            return;
        }
        double angle = workspaceIndex * 0.65;
        targetParallaxX = Math.cos(angle) * 0.035;
        targetParallaxY = Math.sin(angle) * 0.025;
        if (mode == BackgroundMode.DEPTH_SKY) {
            cameraParallaxX = targetParallaxX;
            cameraParallaxY = targetParallaxY;
            draw();
        }
    }

    public void setWorkspacePalette(Color a, Color b, Color c) {
        // Intentionally preserve pure Midnight Black (#05070D) without blue/purple full-screen fog
    }

    public double getLastRenderDurationMs() {
        return lastRenderDurationMs;
    }

    public String describeState() {
        int activeStars = mode == BackgroundMode.PURE_MIDNIGHT ? 0 : (int) Math.round(MAX_STARS * densityScale);
        return mode.label() + " (" + activeStars + " stars, " + (paused ? "Paused" : "Active") + ")";
    }

    @Override
    public void onPause() {
        paused = true;
        timer.stop();
    }

    @Override
    public void onResume() {
        paused = false;
        if (mode == BackgroundMode.CINEMATIC_SKY && !reducedMotion) {
            timer.start();
        }
        draw();
    }

    @Override
    public void dispose() {
        timer.stop();
    }

    public void draw() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        if (w <= 2 || h <= 2) return;

        long t0 = System.nanoTime();
        GraphicsContext g = canvas.getGraphicsContext2D();

        // True Midnight-Black space canvas (#05070D — zero blue fog)
        g.setFill(Color.web("#05070D"));
        g.fillRect(0, 0, w, h);

        if (mode == BackgroundMode.PURE_MIDNIGHT) {
            lastRenderDurationMs = (System.nanoTime() - t0) / 1_000_000.0;
            return;
        }

        double cx = w * 0.5;
        double cy = h * 0.5;
        double focal = Math.min(w, h) * 0.88;
        int count = Math.max(40, Math.min(MAX_STARS, (int) Math.round(MAX_STARS * densityScale)));
        double zSpan = MAX_Z - MIN_Z;

        for (int i = 0; i < count; i++) {
            double z = starZ[i];
            if (mode == BackgroundMode.CINEMATIC_SKY) {
                z = z - cameraDriftZ;
                if (z < MIN_Z) z += zSpan;
            }
            double px = cx + ((starX[i] - cameraParallaxX) / z) * focal;
            double py = cy + ((starY[i] - cameraParallaxY) / z) * focal;
            if (px < -4 || px > w + 4 || py < -4 || py > h + 4) continue;

            // Perspective depth attenuation (closer stars slightly brighter & sharper)
            double depthFactor = 1.0 - ((z - MIN_Z) / zSpan) * 0.62;
            double alpha = Math.max(0.08, Math.min(0.95, starBaseAlpha[i] * depthFactor * intensity));
            double r = Math.max(0.55, Math.min(1.95, starBaseSize[i] * (0.65 + 0.55 * depthFactor)));

            Color c = starColor[i];
            // Ultra-subtle pinpoint core
            g.setFill(Color.color(c.getRed(), c.getGreen(), c.getBlue(), alpha));
            g.fillOval(px - r * 0.5, py - r * 0.5, r, r);

            // Delicate atmospheric halo ONLY for the rare brightest foreground stars
            if (r > 1.45 && alpha > 0.65) {
                g.setFill(Color.color(c.getRed(), c.getGreen(), c.getBlue(), alpha * 0.16));
                double hr = r * 2.6;
                g.fillOval(px - hr * 0.5, py - hr * 0.5, hr, hr);
            }
        }
        lastRenderDurationMs = (System.nanoTime() - t0) / 1_000_000.0;
    }
}
