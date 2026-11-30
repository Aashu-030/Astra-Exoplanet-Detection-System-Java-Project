package org.astra.desktop.orbital;

import javafx.scene.SubScene;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;

/**
 * Responsive, clipped container for a JavaFX 3D {@link SubScene} (Phase 6F ELYSIAN).
 *
 * <p>Solves the JavaFX {@code SubScene} positive-feedback sizing latch by keeping
 * {@code minSize(0, 0)}, clipping strictly to layout bounds, and pushing computed
 * dimensions down to {@code SubScene.setWidth/setHeight} during {@link #layoutChildren()}
 * rather than binding {@code SubScene} size to parent properties.
 */
public class ResponsiveSubSceneHost extends Pane {

    private final SubScene subScene;
    private final Rectangle clipRect = new Rectangle();
    private Runnable onResizeCallback;

    public ResponsiveSubSceneHost(SubScene subScene) {
        this.subScene = subScene;
        setMinSize(0, 0);
        setPrefSize(Region.USE_COMPUTED_SIZE, Region.USE_COMPUTED_SIZE);
        setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);

        clipRect.widthProperty().bind(widthProperty());
        clipRect.heightProperty().bind(heightProperty());
        setClip(clipRect);

        getChildren().add(subScene);
    }

    public void setOnResizeCallback(Runnable callback) {
        this.onResizeCallback = callback;
    }

    @Override
    protected void layoutChildren() {
        double w = Math.max(1.0, getWidth());
        double h = Math.max(1.0, getHeight());
        boolean changed = Math.abs(subScene.getWidth() - w) > 0.5 || Math.abs(subScene.getHeight() - h) > 0.5;
        subScene.setWidth(w);
        subScene.setHeight(h);
        subScene.relocate(0, 0);
        if (changed && onResizeCallback != null) {
            onResizeCallback.run();
        }
    }

    /**
     * Computes an aspect-ratio-aware camera Z distance (negative) so a sphere of
     * {@code boundingRadius} fits comfortably inside the current viewport.
     */
    public double computeFitZ(double boundingRadius, double verticalFovDeg, double paddingFactor) {
        double w = Math.max(120.0, getWidth());
        double h = Math.max(120.0, getHeight());
        double aspect = w / h;
        double halfFovV = Math.toRadians(Math.max(15.0, Math.min(80.0, verticalFovDeg)) * 0.5);
        double tanV = Math.tan(halfFovV);
        double tanH = tanV * aspect;
        double distV = boundingRadius / Math.max(1e-4, tanV);
        double distH = boundingRadius / Math.max(1e-4, tanH);
        return -Math.max(distV, distH) * Math.max(1.05, paddingFactor);
    }
}
