package org.astra.astronomy.skyvision;

import nom.tam.fits.BasicHDU;
import nom.tam.fits.Fits;
import nom.tam.fits.FitsException;
import nom.tam.fits.Header;
import nom.tam.fits.ImageHDU;
import nom.tam.fits.TableHDU;
import org.astra.core.security.SecurePathValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Array;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Hardened astronomical telescope image reader for Sky Vision.
 * Supports 2D FITS images (with WCS header extraction) as well as PNG and JPEG images
 * with strict file-size, pixel-count, and bounded-decoding security controls.
 */
public class TelescopeImageReader {

    private static final Logger log = LoggerFactory.getLogger(TelescopeImageReader.class);

    public static final long MAX_IMAGE_FILE_BYTES = 100_000_000L; // 100 MB
    public static final int MAX_IMAGE_DIMENSION = 16_384;
    public static final long MAX_TOTAL_PIXELS = 64_000_000L; // 64 MP

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            "fits", "fit", "fts", "gz", "png", "jpg", "jpeg"
    );

    public TelescopeImageData read(Path imagePath) throws IOException {
        SecurePathValidator.validateInputFile(imagePath, MAX_IMAGE_FILE_BYTES);
        String fileName = imagePath.getFileName().toString();
        SecurePathValidator.validateFileName(fileName, ALLOWED_EXTENSIONS);

        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".fits") || lower.endsWith(".fit") || lower.endsWith(".fts") || lower.endsWith(".fits.gz")) {
            return readFitsImage(imagePath, fileName);
        } else if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            String fmt = lower.endsWith(".png") ? "PNG" : "JPEG";
            return readRasterImage(imagePath, fileName, fmt);
        }
        throw new SecurityException("Unsupported telescope image extension: " + fileName);
    }

    private TelescopeImageData readFitsImage(Path path, String fileName) throws IOException {
        try (Fits fits = new Fits(path.toFile())) {
            BasicHDU<?>[] hdus = fits.read();
            ImageHDU selectedImage = null;
            boolean sawTable = false;
            boolean sawLightCurveExt = false;

            for (BasicHDU<?> hdu : hdus) {
                if (hdu instanceof ImageHDU img) {
                    int[] axes = img.getAxes();
                    if (axes != null && axes.length >= 2) {
                        if (selectedImage == null) {
                            selectedImage = img;
                        }
                    }
                } else if (hdu instanceof TableHDU<?> tbl) {
                    sawTable = true;
                    String extname = tbl.getHeader().getStringValue("EXTNAME");
                    if (extname != null && extname.trim().equalsIgnoreCase("LIGHTCURVE")) {
                        sawLightCurveExt = true;
                    }
                }
            }

            if (selectedImage == null) {
                if (sawTable) {
                    throw new IllegalArgumentException(
                            "This FITS file contains tabular light-curve/event data rather than a 2D telescope image. "
                                    + "Please open it in the Dashboard or Data Explorer workspace instead.");
                }
                throw new IllegalArgumentException("FITS file contains no 2D image HDU: " + fileName);
            }

            Header header = selectedImage.getHeader();
            int[] axes = selectedImage.getAxes();
            // nom-tam-fits orders axes as [..., NAXIS2 (height), NAXIS1 (width)]
            int height = axes[axes.length - 2];
            int width = axes[axes.length - 1];
            if (sawLightCurveExt && width <= 32 && height <= 32) {
                throw new IllegalArgumentException(
                        "This FITS file is a Kepler/TESS light-curve table (with a " + width + "x" + height
                                + " aperture mask) rather than a 2D telescope sky image. "
                                + "Please open it in the Dashboard or Data Explorer workspace instead.");
            }
            validateDimensions(width, height);

            double bscale = header.getDoubleValue("BSCALE", 1.0);
            double bzero = header.getDoubleValue("BZERO", 0.0);
            if (!Double.isFinite(bscale) || !Double.isFinite(bzero)) {
                bscale = 1.0;
                bzero = 0.0;
            }
            boolean hasBlank = header.containsKey("BLANK");
            long blankVal = hasBlank ? header.getLongValue("BLANK", Long.MIN_VALUE) : Long.MIN_VALUE;

            Object dataObj = selectedImage.getKernel();
            // If 3D+ cube, take first 2D slice
            while (dataObj != null && Array.getLength(dataObj) > 0 && Array.get(dataObj, 0).getClass().isArray()
                    && Array.get(Array.get(dataObj, 0), 0) != null
                    && Array.get(Array.get(dataObj, 0), 0).getClass().isArray()) {
                dataObj = Array.get(dataObj, 0);
            }

            double[] pixels = new double[width * height];
            extractFits2DRows(dataObj, pixels, width, height, bscale, bzero, hasBlank, blankVal);

            double[] stats = computeIntensityStats(pixels);
            Map<String, String> meta = extractHeaderSummary(header);
            FitsWcsExtractor.ExtractionOutcome wcsOutcome = FitsWcsExtractor.extract(header, width, height);

            log.info("Loaded FITS telescope image '{}': {}x{}, WCS={}",
                    fileName, width, height, wcsOutcome.status());

            return new TelescopeImageData(
                    fileName, "FITS", width, height, pixels, null,
                    stats[0], stats[1], stats[2], stats[3],
                    meta, wcsOutcome.wcsSolution().orElse(null), wcsOutcome.message()
            );
        } catch (FitsException e) {
            throw new IOException("Failed to parse FITS image '" + fileName + "': " + e.getMessage(), e);
        }
    }

    private TelescopeImageData readRasterImage(Path path, String fileName, String format) throws IOException {
        try (ImageInputStream iis = ImageIO.createImageInputStream(path.toFile())) {
            if (iis == null) {
                throw new IOException("Unsupported or corrupted image stream: " + fileName);
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                throw new IOException("No ImageIO decoder available for " + fileName);
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                validateDimensions(width, height);

                BufferedImage bi = reader.read(0);
                if (bi == null) {
                    throw new IOException("Failed to decode image raster: " + fileName);
                }

                int[] topDownRgb = new int[width * height];
                bi.getRGB(0, 0, width, height, topDownRgb, 0, width);

                // Store luminance in FITS bottom-up convention (y=0 at bottom)
                double[] pixels = new double[width * height];
                for (int rowTop = 0; rowTop < height; rowTop++) {
                    int yFits = height - 1 - rowTop;
                    int srcOff = rowTop * width;
                    int dstOff = yFits * width;
                    for (int x = 0; x < width; x++) {
                        int argb = topDownRgb[srcOff + x];
                        int r = (argb >> 16) & 0xFF;
                        int g = (argb >> 8) & 0xFF;
                        int b = argb & 0xFF;
                        pixels[dstOff + x] = 0.2126 * r + 0.7152 * g + 0.0722 * b;
                    }
                }

                double[] stats = computeIntensityStats(pixels);
                Map<String, String> meta = new LinkedHashMap<>();
                meta.put("FORMAT", format);
                meta.put("DIMENSIONS", width + " x " + height);

                return new TelescopeImageData(
                        fileName, format, width, height, pixels, topDownRgb,
                        stats[0], stats[1], stats[2], stats[3],
                        meta, null,
                        "No celestial WCS metadata in " + format + " image. Consent-gated plate solving required."
                );
            } finally {
                reader.dispose();
            }
        }
    }

    private static void validateDimensions(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Image dimensions must be positive: " + width + "x" + height);
        }
        if (width > MAX_IMAGE_DIMENSION || height > MAX_IMAGE_DIMENSION) {
            throw new SecurityException("Image dimensions (" + width + "x" + height
                    + ") exceed maximum allowed dimension of " + MAX_IMAGE_DIMENSION + " px.");
        }
        long total = (long) width * (long) height;
        if (total > MAX_TOTAL_PIXELS) {
            throw new SecurityException("Image pixel count (" + total
                    + ") exceeds maximum safe memory limit of " + MAX_TOTAL_PIXELS + " pixels.");
        }
    }

    private static void extractFits2DRows(Object dataObj, double[] out, int width, int height,
                                          double bscale, double bzero, boolean hasBlank, long blankVal) {
        for (int y = 0; y < height; y++) {
            Object rowObj = Array.get(dataObj, y);
            int dstOff = y * width;
            if (rowObj instanceof float[] fRow) {
                for (int x = 0; x < width; x++) {
                    double v = fRow[x];
                    out[dstOff + x] = Double.isFinite(v) ? v * bscale + bzero : Double.NaN;
                }
            } else if (rowObj instanceof double[] dRow) {
                for (int x = 0; x < width; x++) {
                    double v = dRow[x];
                    out[dstOff + x] = Double.isFinite(v) ? v * bscale + bzero : Double.NaN;
                }
            } else if (rowObj instanceof short[] sRow) {
                for (int x = 0; x < width; x++) {
                    out[dstOff + x] = (hasBlank && sRow[x] == blankVal) ? Double.NaN : sRow[x] * bscale + bzero;
                }
            } else if (rowObj instanceof int[] iRow) {
                for (int x = 0; x < width; x++) {
                    out[dstOff + x] = (hasBlank && iRow[x] == blankVal) ? Double.NaN : iRow[x] * bscale + bzero;
                }
            } else if (rowObj instanceof byte[] bRow) {
                for (int x = 0; x < width; x++) {
                    int unsigned = bRow[x] & 0xFF;
                    out[dstOff + x] = (hasBlank && unsigned == blankVal) ? Double.NaN : unsigned * bscale + bzero;
                }
            } else {
                throw new IllegalArgumentException("Unsupported FITS image pixel array type: "
                        + (rowObj == null ? "null" : rowObj.getClass().getName()));
            }
        }
    }

    private static double[] computeIntensityStats(double[] pixels) {
        int step = Math.max(1, pixels.length / 250_000);
        double[] sample = new double[(pixels.length + step - 1) / step];
        int count = 0;
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < pixels.length; i += step) {
            double v = pixels[i];
            if (Double.isFinite(v)) {
                sample[count++] = v;
                if (v < min) min = v;
                if (v > max) max = v;
            }
        }
        if (count == 0) {
            return new double[]{0.0, 1.0, 0.0, 1.0};
        }
        Arrays.sort(sample, 0, count);
        double p01 = sample[Math.min(count - 1, (int) (0.01 * count))];
        double p995 = sample[Math.min(count - 1, (int) (0.995 * count))];
        return new double[]{min, max, p01, p995};
    }

    private static Map<String, String> extractHeaderSummary(Header header) {
        Map<String, String> meta = new LinkedHashMap<>();
        String[] keys = {"OBJECT", "TELESCOP", "INSTRUME", "FILTER", "DATE-OBS", "EXPTIME", "RADESYS", "CTYPE1", "CTYPE2"};
        for (String k : keys) {
            if (header.containsKey(k)) {
                String v = header.getStringValue(k);
                if (v != null && !v.isBlank()) {
                    meta.put(k, v.trim());
                } else {
                    meta.put(k, String.valueOf(header.getDoubleValue(k, 0.0)));
                }
            }
        }
        return meta;
    }
}
