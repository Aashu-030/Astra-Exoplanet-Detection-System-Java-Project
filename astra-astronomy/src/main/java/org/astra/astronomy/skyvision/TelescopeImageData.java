package org.astra.astronomy.skyvision;

import org.astra.core.skyvision.WcsSolution;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Loaded astronomical telescope image (FITS 2D image HDU or calibrated/uncalibrated PNG/JPEG).
 *
 * <p>Pixel array {@code intensityPixels} is stored in FITS row-major order {@code y * width + x}
 * where {@code y = 0} is the bottom row and {@code y = height - 1} is the top row.
 * {@link #renderArgb(StretchMode, boolean)} returns top-down ARGB pixels suitable for JavaFX/AWT display.
 */
public final class TelescopeImageData {

    public enum StretchMode {
        ASINH("Asinh (Astronomical)"),
        LOG("Logarithmic"),
        SQRT("Square Root"),
        LINEAR("Linear");

        private final String label;

        StretchMode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final String fileName;
    private final String format;
    private final int width;
    private final int height;
    private final double[] intensityPixels;
    private final int[] originalTopDownRgb; // non-null for RGB PNG/JPEG
    private final double minVal;
    private final double maxVal;
    private final double p01;
    private final double p995;
    private final Map<String, String> headerMetadata;
    private final WcsSolution wcsSolution;
    private final String wcsStatusMessage;

    public TelescopeImageData(
            String fileName,
            String format,
            int width,
            int height,
            double[] intensityPixels,
            int[] originalTopDownRgb,
            double minVal,
            double maxVal,
            double p01,
            double p995,
            Map<String, String> headerMetadata,
            WcsSolution wcsSolution,
            String wcsStatusMessage
    ) {
        this.fileName = Objects.requireNonNull(fileName, "fileName must not be null");
        this.format = Objects.requireNonNull(format, "format must not be null");
        this.width = width;
        this.height = height;
        this.intensityPixels = Objects.requireNonNull(intensityPixels, "intensityPixels must not be null");
        this.originalTopDownRgb = originalTopDownRgb;
        this.minVal = minVal;
        this.maxVal = maxVal;
        this.p01 = p01;
        this.p995 = p995;
        this.headerMetadata = headerMetadata != null
                ? Collections.unmodifiableMap(new LinkedHashMap<>(headerMetadata))
                : Map.of();
        this.wcsSolution = wcsSolution;
        this.wcsStatusMessage = wcsStatusMessage != null ? wcsStatusMessage : "";
    }

    public TelescopeImageData withWcsSolution(WcsSolution newWcs, String newStatusMessage) {
        return new TelescopeImageData(
                fileName, format, width, height, intensityPixels, originalTopDownRgb,
                minVal, maxVal, p01, p995, headerMetadata, newWcs, newStatusMessage
        );
    }

    public String fileName() { return fileName; }
    public String format() { return format; }
    public int width() { return width; }
    public int height() { return height; }
    public double minVal() { return minVal; }
    public double maxVal() { return maxVal; }
    public double p01() { return p01; }
    public double p995() { return p995; }
    public Map<String, String> headerMetadata() { return headerMetadata; }
    public WcsSolution wcsSolution() { return wcsSolution; }
    public String wcsStatusMessage() { return wcsStatusMessage; }
    public boolean hasValidWcs() { return wcsSolution != null; }

    /**
     * Returns raw intensity at FITS 0-based pixel {@code (x, y)} where {@code y = 0} is bottom.
     */
    public double getPixelIntensity(int x, int y) {
        if (x < 0 || x >= width || y < 0 || y >= height) {
            return Double.NaN;
        }
        return intensityPixels[y * width + x];
    }

    /**
     * Renders top-down ARGB buffer ({@code row = 0} is top) using astronomical intensity scaling.
     */
    public int[] renderArgb(StretchMode mode, boolean invert) {
        int[] out = new int[width * height];
        if (originalTopDownRgb != null && mode == StretchMode.LINEAR && !invert) {
            System.arraycopy(originalTopDownRgb, 0, out, 0, out.length);
            return out;
        }

        double low = Double.isFinite(p01) ? p01 : minVal;
        double high = Double.isFinite(p995) && p995 > low ? p995 : (maxVal > low ? maxVal : low + 1.0);
        double span = high - low;
        if (span <= 0 || !Double.isFinite(span)) {
            span = 1.0;
        }

        for (int rowTop = 0; rowTop < height; rowTop++) {
            int yFits = height - 1 - rowTop;
            int srcOffset = yFits * width;
            int dstOffset = rowTop * width;
            for (int x = 0; x < width; x++) {
                double val = intensityPixels[srcOffset + x];
                double norm;
                if (!Double.isFinite(val)) {
                    norm = 0.0;
                } else {
                    norm = Math.max(0.0, Math.min(1.0, (val - low) / span));
                }

                double stretched = switch (mode) {
                    case ASINH -> asinh(norm * 10.0) / asinh(10.0);
                    case LOG -> Math.log10(1.0 + 99.0 * norm) / 2.0;
                    case SQRT -> Math.sqrt(norm);
                    case LINEAR -> norm;
                };

                if (invert) {
                    stretched = 1.0 - stretched;
                }
                int g = (int) Math.round(Math.max(0.0, Math.min(1.0, stretched)) * 255.0);
                out[dstOffset + x] = (0xFF << 24) | (g << 16) | (g << 8) | g;
            }
        }
        return out;
    }

    private static double asinh(double x) {
        return Math.log(x + Math.sqrt(x * x + 1.0));
    }
}
