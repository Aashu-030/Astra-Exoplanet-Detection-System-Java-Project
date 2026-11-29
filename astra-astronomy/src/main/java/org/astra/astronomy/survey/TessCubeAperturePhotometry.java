package org.astra.astronomy.survey;

import nom.tam.fits.BasicHDU;
import nom.tam.fits.BinaryTableHDU;
import nom.tam.fits.Fits;
import nom.tam.fits.Header;
import nom.tam.fits.ImageHDU;
import org.astra.astronomy.security.SecureNetworkPolicy;
import org.astra.core.model.LightCurve;
import org.astra.core.security.SecurePathValidator;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Experimental FITS time-series image-cube (TESSCut / Target Pixel File) aperture photometry extractor.
 * Maps target celestial coordinates to pixel coordinates via WCS, extracts circular aperture + annulus
 * background-subtracted flux, filters pixel quality flags, propagates flux uncertainties, and flags
 * nearby crowding. Results are explicitly tagged as {@code EXPERIMENTAL_TPF_APERTURE_PHOTOMETRY}.
 */
public final class TessCubeAperturePhotometry {

    public static final String PROVENANCE_LABEL = "EXPERIMENTAL_TPF_APERTURE_PHOTOMETRY";
    private static final long MAX_CUBE_BYTES = 25L * 1024 * 1024;
    private static final double DEFAULT_APERTURE_RADIUS_PX = 1.8;
    private static final double DEFAULT_BG_INNER_RADIUS_PX = 3.2;
    private static final double DEFAULT_BG_OUTER_RADIUS_PX = 5.2;

    public record AperturePhotometryResult(
            LightCurve lightCurve,
            String provenanceLabel,
            int totalFrames,
            int validFrames,
            double targetPixelX,
            double targetPixelY,
            double medianBackgroundPerPixel,
            boolean crowdingWarning,
            String crowdingDetails
    ) {}

    private TessCubeAperturePhotometry() {}

    /**
     * Downloads a bounded TESSCut FITS cutout from MAST into {@code destDir} (validated via SecurePathValidator).
     */
    public static Path downloadTessCutCube(
            double raDeg,
            double decDeg,
            int cutoutSizePx,
            Integer sector,
            Path destDir,
            AtomicBoolean cancelFlag) throws IOException {
        Objects.requireNonNull(destDir, "destDir");
        int clampedSize = Math.max(7, Math.min(21, cutoutSizePx));
        Files.createDirectories(destDir);

        StringBuilder url = new StringBuilder(String.format(Locale.US,
                "https://mast.stsci.edu/tesscut/api/v0.1/astrocut?ra=%.6f&dec=%.6f&y=%d&x=%d",
                raDeg, decDeg, clampedSize, clampedSize));
        if (sector != null && sector > 0) {
            url.append("&sector=").append(sector);
        }

        URI uri = SecureNetworkPolicy.validateTargetUri(URI.create(url.toString()));
        if (cancelFlag != null && cancelFlag.get()) {
            throw new IOException("TessCut download cancelled");
        }

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(45))
                .header("User-Agent", "ASTRA-TessCut/1.0")
                .GET()
                .build();

        Path outFile = SecurePathValidator.resolveSecureChild(destDir,
                String.format(Locale.US, "tesscut_%.4f_%.4f.zip", raDeg, decDeg));

        try {
            HttpResponse<InputStream> resp = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                throw new IOException("TessCut HTTP " + resp.statusCode());
            }
            try (InputStream in = resp.body()) {
                byte[] buf = new byte[16384];
                long total = 0;
                Path tmp = Files.createTempFile(destDir, "tesscut_", ".tmp");
                try (var out = Files.newOutputStream(tmp)) {
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        if (cancelFlag != null && cancelFlag.get()) {
                            throw new IOException("TessCut download cancelled");
                        }
                        total += n;
                        if (total > MAX_CUBE_BYTES) {
                            throw new IOException("TessCut archive exceeds 25 MB safety limit");
                        }
                        out.write(buf, 0, n);
                    }
                }
                Files.move(tmp, outFile, StandardCopyOption.REPLACE_EXISTING);
            }
            return outFile;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("TessCut download interrupted", e);
        }
    }

    /**
     * Extracts a background-subtracted aperture light curve from a FITS Target Pixel File / TESSCut cube.
     * Supports standard Kepler/TESS BinaryTable TPF cubes (TIME, FLUX, FLUX_ERR, QUALITY) and 3D ImageHDU cubes.
     */
    public static AperturePhotometryResult extractApertureLightCurve(
            Path fitsCubePath,
            String targetId,
            double targetRaDeg,
            double targetDecDeg) throws IOException {
        Objects.requireNonNull(fitsCubePath, "fitsCubePath");
        Objects.requireNonNull(targetId, "targetId");
        SecurePathValidator.validateInputFile(fitsCubePath, MAX_CUBE_BYTES);

        try (Fits fits = new Fits(fitsCubePath.toFile())) {
            BasicHDU<?>[] hdus = fits.read();
            for (BasicHDU<?> hdu : hdus) {
                if (hdu instanceof BinaryTableHDU table && hasTpfColumns(table)) {
                    return extractFromBinaryTableTpf(table, hdus, targetId, targetRaDeg, targetDecDeg);
                }
            }
            for (BasicHDU<?> hdu : hdus) {
                if (hdu instanceof ImageHDU img && img.getAxes() != null && img.getAxes().length == 3) {
                    return extractFrom3DImageCube(img, targetId, targetRaDeg, targetDecDeg);
                }
            }
            throw new IOException("No supported time-series image cube (TPF BinaryTable or 3D ImageHDU) found in "
                    + fitsCubePath.getFileName());
        } catch (Exception e) {
            if (e instanceof IOException io) throw io;
            throw new IOException("Failed to read FITS image cube: " + e.getMessage(), e);
        }
    }

    private static boolean hasTpfColumns(BinaryTableHDU table) {
        return table.findColumn("TIME") >= 0 && table.findColumn("FLUX") >= 0;
    }

    private static AperturePhotometryResult extractFromBinaryTableTpf(
            BinaryTableHDU table,
            BasicHDU<?>[] allHdus,
            String targetId,
            double targetRaDeg,
            double targetDecDeg) throws Exception {

        int timeCol = table.findColumn("TIME");
        int fluxCol = table.findColumn("FLUX");
        int errCol = table.findColumn("FLUX_ERR");
        int qualCol = table.findColumn("QUALITY");

        int nRows = table.getNRows();
        if (nRows < 10) {
            throw new IOException("TPF cube has fewer than 10 frames: " + nRows);
        }

        double[] rawTime = toDoubleArray(table.getColumn(timeCol));
        int[] rawQuality = qualCol >= 0 ? toIntArray(table.getColumn(qualCol)) : new int[nRows];
        Object fluxColObj = table.getColumn(fluxCol);
        Object errColObj = errCol >= 0 ? table.getColumn(errCol) : null;

        // Infer 2D frame dimensions from first row
        double[][] firstFrame = extractFrame2D(fluxColObj, 0);
        int height = firstFrame.length;
        int width = firstFrame[0].length;

        // Resolve target pixel coordinate from WCS header (either table header or aperture HDU)
        Header wcsHeader = findWcsHeader(table.getHeader(), allHdus);
        double[] targetPx = resolveTargetPixel(wcsHeader, targetRaDeg, targetDecDeg, width, height);
        double cx = targetPx[0];
        double cy = targetPx[1];

        return performAperturePhotometry(
                nRows, height, width,
                idx -> rawTime[idx],
                idx -> rawQuality[idx],
                idx -> extractFrame2D(fluxColObj, idx),
                errColObj != null ? idx -> extractFrame2D(errColObj, idx) : null,
                targetId, cx, cy);
    }

    private static AperturePhotometryResult extractFrom3DImageCube(
            ImageHDU img,
            String targetId,
            double targetRaDeg,
            double targetDecDeg) throws Exception {

        int[] axes = img.getAxes(); // FITS axes in nom-tam-fits: [nFrames, height, width]
        int nFrames = axes[0];
        int height = axes[1];
        int width = axes[2];
        if (nFrames < 10) {
            throw new IOException("3D FITS image cube has fewer than 10 frames: " + nFrames);
        }

        Object kernel = img.getKernel();
        Header h = img.getHeader();
        double dtDays = h.getDoubleValue("TIMEDEL", 1800.0 / 86400.0);
        double t0 = h.getDoubleValue("BJDREFI", 2457000.0) + h.getDoubleValue("BJDREFF", 0.0)
                + h.getDoubleValue("TSTART", 0.0);

        double[] targetPx = resolveTargetPixel(h, targetRaDeg, targetDecDeg, width, height);

        return performAperturePhotometry(
                nFrames, height, width,
                idx -> t0 + idx * dtDays,
                idx -> 0,
                idx -> slice3DFrame(kernel, idx, height, width),
                null,
                targetId, targetPx[0], targetPx[1]);
    }

    @FunctionalInterface
    private interface FrameProvider {
        double[][] getFrame(int idx) throws Exception;
    }

    private static AperturePhotometryResult performAperturePhotometry(
            int nFrames,
            int height,
            int width,
            java.util.function.IntToDoubleFunction timeProvider,
            java.util.function.IntUnaryOperator qualityProvider,
            FrameProvider fluxFrames,
            FrameProvider errFrames,
            String targetId,
            double cx,
            double cy) throws Exception {

        List<Double> times = new ArrayList<>(nFrames);
        List<Double> fluxes = new ArrayList<>(nFrames);
        List<Double> errs = new ArrayList<>(nFrames);
        List<Double> bgMedians = new ArrayList<>(nFrames);

        double[][] meanImage = new double[height][width];
        int meanCount = 0;

        for (int i = 0; i < nFrames; i++) {
            double t = timeProvider.applyAsDouble(i);
            int q = qualityProvider.applyAsInt(i);
            if (!Double.isFinite(t) || q != 0) {
                continue;
            }
            double[][] frame = fluxFrames.getFrame(i);
            double[][] errFrame = errFrames != null ? errFrames.getFrame(i) : null;

            // Collect background annulus pixels
            double[] bgPixels = new double[width * height];
            int bgN = 0;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    double v = frame[y][x];
                    if (!Double.isFinite(v)) continue;
                    double r = Math.hypot(x - cx, y - cy);
                    if (r >= DEFAULT_BG_INNER_RADIUS_PX && r <= DEFAULT_BG_OUTER_RADIUS_PX) {
                        bgPixels[bgN++] = v;
                    }
                }
            }
            // Fallback to outer border pixels if cutout is smaller than annulus
            if (bgN < 4) {
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        double v = frame[y][x];
                        if (!Double.isFinite(v)) continue;
                        if (Math.hypot(x - cx, y - cy) > DEFAULT_APERTURE_RADIUS_PX + 0.5) {
                            bgPixels[bgN++] = v;
                        }
                    }
                }
            }

            double bgMedian = bgN > 0 ? median(bgPixels, bgN) : 0.0;
            double bgMad = bgN > 2 ? mad(bgPixels, bgN, bgMedian) : 1.0;

            double apSum = 0.0;
            double varSum = 0.0;
            int apCount = 0;
            boolean badApPixel = false;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    double r = Math.hypot(x - cx, y - cy);
                    if (r <= DEFAULT_APERTURE_RADIUS_PX) {
                        double v = frame[y][x];
                        if (!Double.isFinite(v)) {
                            badApPixel = true;
                            break;
                        }
                        apSum += (v - bgMedian);
                        double pixErr = (errFrame != null && Double.isFinite(errFrame[y][x]) && errFrame[y][x] > 0)
                                ? errFrame[y][x]
                                : Math.sqrt(Math.max(1.0, Math.abs(v)) + bgMad * bgMad);
                        varSum += pixErr * pixErr;
                        apCount++;
                    }
                }
                if (badApPixel) break;
            }

            if (badApPixel || apCount == 0 || !Double.isFinite(apSum)) {
                continue;
            }

            times.add(t);
            fluxes.add(apSum);
            errs.add(Math.sqrt(Math.max(1e-6, varSum)));
            bgMedians.add(bgMedian);

            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    if (Double.isFinite(frame[y][x])) {
                        meanImage[y][x] += (frame[y][x] - bgMedian);
                    }
                }
            }
            meanCount++;
        }

        if (times.size() < 10) {
            throw new IOException("Too few valid frames after quality & aperture filtering: " + times.size());
        }

        // Crowding check: compare peak flux inside aperture vs bright secondary pixels outside aperture
        boolean crowdingWarning = false;
        String crowdingDetails = "Low crowding risk inside cutout";
        if (meanCount > 0) {
            double apMean = 0.0;
            double outsideMax = 0.0;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    double val = meanImage[y][x] / meanCount;
                    double r = Math.hypot(x - cx, y - cy);
                    if (r <= DEFAULT_APERTURE_RADIUS_PX) {
                        apMean = Math.max(apMean, val);
                    } else if (r <= DEFAULT_APERTURE_RADIUS_PX + 2.2) {
                        outsideMax = Math.max(outsideMax, val);
                    }
                }
            }
            if (apMean > 0 && outsideMax > 0.35 * apMean) {
                crowdingWarning = true;
                crowdingDetails = String.format(Locale.US,
                        "Adjacent source flux %.0f%% of peak within 2.2 px; possible blending/dilution",
                        100.0 * outsideMax / apMean);
            }
        }

        double[] tArr = times.stream().mapToDouble(Double::doubleValue).toArray();
        double[] fArr = fluxes.stream().mapToDouble(Double::doubleValue).toArray();
        double[] eArr = errs.stream().mapToDouble(Double::doubleValue).toArray();
        double medianBg = bgMedians.stream().mapToDouble(Double::doubleValue).sorted()
                .skip(bgMedians.size() / 2).findFirst().orElse(0.0);

        LightCurve lc = new LightCurve(targetId, tArr, fArr, eArr);
        return new AperturePhotometryResult(
                lc,
                PROVENANCE_LABEL,
                nFrames,
                times.size(),
                cx,
                cy,
                medianBg,
                crowdingWarning,
                crowdingDetails);
    }

    private static Header findWcsHeader(Header primary, BasicHDU<?>[] allHdus) {
        if (primary.containsKey("CRVAL1") && primary.containsKey("CRVAL2")) {
            return primary;
        }
        for (BasicHDU<?> hdu : allHdus) {
            Header h = hdu.getHeader();
            if (h.containsKey("CRVAL1") && h.containsKey("CRVAL2")) {
                return h;
            }
        }
        return primary;
    }

    /**
     * Inverse TAN WCS projection from (RA, Dec) to 0-based pixel coordinates, falling back to cutout center.
     */
    static double[] resolveTargetPixel(Header h, double raDeg, double decDeg, int width, int height) {
        double fallbackX = (width - 1) / 2.0;
        double fallbackY = (height - 1) / 2.0;
        if (!Double.isFinite(raDeg) || !Double.isFinite(decDeg)
                || !h.containsKey("CRVAL1") || !h.containsKey("CRVAL2")) {
            return new double[]{fallbackX, fallbackY};
        }

        double crval1 = h.getDoubleValue("CRVAL1", raDeg);
        double crval2 = h.getDoubleValue("CRVAL2", decDeg);
        double crpix1 = h.getDoubleValue("CRPIX1", fallbackX + 1.0) - 1.0;
        double crpix2 = h.getDoubleValue("CRPIX2", fallbackY + 1.0) - 1.0;

        double cd11 = h.getDoubleValue("CD1_1", Double.NaN);
        double cd12 = h.getDoubleValue("CD1_2", 0.0);
        double cd21 = h.getDoubleValue("CD2_1", 0.0);
        double cd22 = h.getDoubleValue("CD2_2", Double.NaN);
        if (!Double.isFinite(cd11) || !Double.isFinite(cd22)) {
            double cdelt1 = h.getDoubleValue("CDELT1", -21.0 / 3600.0);
            double cdelt2 = h.getDoubleValue("CDELT2", 21.0 / 3600.0);
            cd11 = h.getDoubleValue("PC1_1", 1.0) * cdelt1;
            cd12 = h.getDoubleValue("PC1_2", 0.0) * cdelt1;
            cd21 = h.getDoubleValue("PC2_1", 0.0) * cdelt2;
            cd22 = h.getDoubleValue("PC2_2", 1.0) * cdelt2;
        }

        double det = cd11 * cd22 - cd12 * cd21;
        if (Math.abs(det) < 1e-18) {
            return new double[]{fallbackX, fallbackY};
        }

        double dRa = ((raDeg - crval1 + 540.0) % 360.0 - 180.0) * Math.cos(Math.toRadians(crval2));
        double dDec = decDeg - crval2;
        double dx = (cd22 * dRa - cd12 * dDec) / det;
        double dy = (-cd21 * dRa + cd11 * dDec) / det;
        double px = crpix1 + dx;
        double py = crpix2 + dy;

        if (!Double.isFinite(px) || !Double.isFinite(py)
                || px < -0.5 || px > width - 0.5 || py < -0.5 || py > height - 0.5) {
            return new double[]{fallbackX, fallbackY};
        }
        return new double[]{px, py};
    }

    private static double[][] extractFrame2D(Object colObj, int row) throws IOException {
        if (colObj instanceof float[][][] f3) {
            return toDouble2D(f3[row]);
        }
        if (colObj instanceof double[][][] d3) {
            return d3[row];
        }
        if (colObj instanceof Object[] arr && row < arr.length) {
            Object elem = arr[row];
            if (elem instanceof float[][] f2) return toDouble2D(f2);
            if (elem instanceof double[][] d2) return d2;
        }
        throw new IOException("Unsupported TPF FLUX column array type: " + colObj.getClass().getSimpleName());
    }

    private static double[][] slice3DFrame(Object kernel, int frameIdx, int h, int w) throws IOException {
        if (kernel instanceof float[][][] f3) return toDouble2D(f3[frameIdx]);
        if (kernel instanceof double[][][] d3) return d3[frameIdx];
        throw new IOException("Unsupported 3D FITS image kernel type: " + kernel.getClass().getSimpleName());
    }

    private static double[][] toDouble2D(float[][] f) {
        double[][] out = new double[f.length][];
        for (int i = 0; i < f.length; i++) {
            out[i] = new double[f[i].length];
            for (int j = 0; j < f[i].length; j++) {
                out[i][j] = f[i][j];
            }
        }
        return out;
    }

    private static double[] toDoubleArray(Object col) throws IOException {
        if (col instanceof double[] d) return d;
        if (col instanceof float[] f) {
            double[] d = new double[f.length];
            for (int i = 0; i < f.length; i++) d[i] = f[i];
            return d;
        }
        throw new IOException("Unsupported TIME column type");
    }

    private static int[] toIntArray(Object col) {
        if (col instanceof int[] a) return a;
        if (col instanceof short[] s) {
            int[] a = new int[s.length];
            for (int i = 0; i < s.length; i++) a[i] = s[i];
            return a;
        }
        return new int[0];
    }

    private static double median(double[] arr, int len) {
        double[] copy = Arrays.copyOf(arr, len);
        Arrays.sort(copy);
        int mid = len / 2;
        return (len % 2 == 0) ? 0.5 * (copy[mid - 1] + copy[mid]) : copy[mid];
    }

    private static double mad(double[] arr, int len, double med) {
        double[] dev = new double[len];
        for (int i = 0; i < len; i++) {
            dev[i] = Math.abs(arr[i] - med);
        }
        return 1.4826 * median(dev, len);
    }
}
