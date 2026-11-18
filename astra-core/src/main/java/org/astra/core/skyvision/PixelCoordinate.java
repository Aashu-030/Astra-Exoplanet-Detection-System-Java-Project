package org.astra.core.skyvision;

/**
 * 0-based image pixel coordinate {@code (x, y)}.
 * Follows FITS pixel-center convention where 0-based {@code (0.0, 0.0)} corresponds to FITS 1-based {@code (1.0, 1.0)}.
 */
public record PixelCoordinate(double x, double y) {

    public PixelCoordinate {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Pixel coordinates must be finite: x=" + x + ", y=" + y);
        }
    }

    /**
     * Checks whether this pixel coordinate lies within {@code [-marginPx, width - 1 + marginPx]}
     * and {@code [-marginPx, height - 1 + marginPx]}.
     */
    public boolean isWithinBounds(int width, int height, double marginPx) {
        return x >= -0.5 - marginPx && x <= (width - 0.5) + marginPx
                && y >= -0.5 - marginPx && y <= (height - 0.5) + marginPx;
    }
}
