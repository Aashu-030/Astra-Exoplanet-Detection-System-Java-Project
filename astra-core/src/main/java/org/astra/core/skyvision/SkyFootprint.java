package org.astra.core.skyvision;

/**
 * Astronomical sky footprint and geometric metadata derived from a verified {@link WcsSolution}.
 */
public record SkyFootprint(
        double centerRaDeg,
        double centerDecDeg,
        double radiusDeg,
        double fovWidthDeg,
        double fovHeightDeg,
        double pixelScaleArcsecPerPx,
        double orientationDeg,
        double minRaDeg,
        double maxRaDeg,
        double minDecDeg,
        double maxDecDeg,
        boolean crossesRaZero
) {
}
