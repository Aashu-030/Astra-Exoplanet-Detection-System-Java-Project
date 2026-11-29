package org.astra.astronomy.mast;

import org.astra.astronomy.security.SecureNetworkPolicy;
import org.astra.core.security.SecurePathValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Queries the official NASA MAST CAOM API ({@code https://mast.stsci.edu/api/v0/invoke})
 * for Kepler, K2, and TESS time-series light-curve observations around an exoplanet host star,
 * and securely downloads compatible FITS light curves for ASTRA's Transit Detection pipeline.
 */
public class MastObservationFinder {

    private static final Logger log = LoggerFactory.getLogger(MastObservationFinder.class);

    public static final String MAST_INVOKE_ENDPOINT = "https://mast.stsci.edu/api/v0/invoke";
    public static final String MAST_DOWNLOAD_ENDPOINT = "https://mast.stsci.edu/api/v0.1/Download/file?uri=";
    private static final int MAX_JSON_BYTES = 2_000_000;

    public record MastTimeSeriesObservation(
            String obsCollection,
            String obsId,
            String targetName,
            String dataUri,
            String suggestedFileName,
            double tExptimeSeconds,
            double durationDays,
            String sectorOrQuarter
    ) {
        public MastTimeSeriesObservation(
                String obsCollection,
                String obsId,
                String targetName,
                String dataUri,
                String suggestedFileName
        ) {
            this(obsCollection, obsId, targetName, dataUri, suggestedFileName, Double.NaN, Double.NaN, "—");
        }

        @Override
        public String toString() {
            String dur = Double.isFinite(durationDays) ? String.format(Locale.US, " | %.1fd", durationDays) : "";
            String exp = Double.isFinite(tExptimeSeconds) ? String.format(Locale.US, " | %.0fs", tExptimeSeconds) : "";
            return obsCollection + " (" + sectorOrQuarter + ") | " + targetName + dur + exp + " | " + suggestedFileName;
        }
    }

    private final HttpClient httpClient;

    public MastObservationFinder() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * Searches MAST CAOM within {@code 0.008 deg (~28.8 arcsec)} of {@code (raDeg, decDeg)}
     * for Kepler/K2/TESS {@code timeseries} FITS products.
     */
    public List<MastTimeSeriesObservation> findTimeSeriesObservations(double raDeg, double decDeg)
            throws IOException, InterruptedException {
        return findTimeSeriesObservations(raDeg, decDeg, null);
    }

    /**
     * Searches MAST CAOM within {@code 0.008 deg (~28.8 arcsec)} of {@code (raDeg, decDeg)}
     * for Kepler/K2/TESS {@code timeseries} FITS products, with cancellation support.
     */
    public List<MastTimeSeriesObservation> findTimeSeriesObservations(
            double raDeg, double decDeg, AtomicBoolean cancelFlag)
            throws IOException, InterruptedException {
        if (cancelFlag != null && cancelFlag.get()) {
            throw new InterruptedException("MAST search cancelled by user.");
        }
        String requestJson = String.format(Locale.US,
                "{\"service\":\"Mast.Caom.Cone\",\"params\":{\"ra\":%.6f,\"dec\":%.6f,\"radius\":0.008},"
                        + "\"format\":\"json\",\"pagesize\":30,\"page\":1}",
                raDeg, decDeg);
        String body = "request=" + URLEncoder.encode(requestJson, StandardCharsets.UTF_8);

        URI uri = SecureNetworkPolicy.validateTargetUri(URI.create(MAST_INVOKE_ENDPOINT));
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("User-Agent", "ASTRA-SkyVision/1.0")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        String json = sendWithBoundedRetry(httpClient, req, cancelFlag, 1);

        List<MastTimeSeriesObservation> results = new ArrayList<>();
        // Parse object blocks in "data": [ {...}, {...} ]
        Matcher objMatcher = Pattern.compile("\\{[^{}]*\"obs_collection\"[^{}]*\\}").matcher(json);
        while (objMatcher.find()) {
            String obj = objMatcher.group();
            String collection = extractField(obj, "obs_collection");
            String prodType = extractField(obj, "dataproduct_type");
            String dataUrl = extractField(obj, "dataURL");
            String obsId = extractField(obj, "obs_id");
            String target = extractField(obj, "target_name");

            if (collection == null || dataUrl == null || prodType == null) {
                continue;
            }
            if (!"timeseries".equalsIgnoreCase(prodType)) {
                continue;
            }
            if (!("KEPLER".equalsIgnoreCase(collection) || "TESS".equalsIgnoreCase(collection) || "K2".equalsIgnoreCase(collection))) {
                continue;
            }
            String lowerUrl = dataUrl.toLowerCase(Locale.ROOT);
            if (!lowerUrl.endsWith(".fits") && !lowerUrl.endsWith(".fits.gz")) {
                continue;
            }
            // Reject Data Validation Time Series (_dvt.fits), Target Pixel Files (_tp.fits / _lpd-targ.fits), and collateral products
            if (lowerUrl.contains("_dvt.fits") || lowerUrl.contains("_tp.fits")
                    || lowerUrl.contains("_targ.fits") || lowerUrl.contains("_cbv")) {
                continue;
            }
            int slash = dataUrl.lastIndexOf('/');
            String rawName = slash >= 0 ? dataUrl.substring(slash + 1) : (obsId + ".fits");
            String safeName = SecurePathValidator.validateFileName(rawName, Set.of("fits", "gz"));
            double exptime = extractNumber(obj, "t_exptime");
            double tMin = extractNumber(obj, "t_min");
            double tMax = extractNumber(obj, "t_max");
            double durDays = (Double.isFinite(tMin) && Double.isFinite(tMax) && tMax > tMin) ? (tMax - tMin) : Double.NaN;
            String secQ = inferSectorOrQuarter(collection, obsId, safeName);
            results.add(new MastTimeSeriesObservation(
                    collection, obsId, target != null ? target : obsId, dataUrl, safeName, exptime, durDays, secQ));
        }

        log.info("MAST CAOM cone search at ({}, {}) found {} compatible time-series FITS products.", raDeg, decDeg, results.size());
        return results;
    }

    /**
     * Downloads a MAST {@code dataURI} product securely into {@code destinationDirectory},
     * reusing a previously cached valid file if present.
     */
    public Path downloadProduct(MastTimeSeriesObservation obs, Path destinationDirectory)
            throws IOException, InterruptedException {
        return downloadProduct(obs, destinationDirectory, null);
    }

    public Path downloadProduct(MastTimeSeriesObservation obs, Path destinationDirectory, AtomicBoolean cancelFlag)
            throws IOException, InterruptedException {
        if (cancelFlag != null && cancelFlag.get()) {
            throw new InterruptedException("MAST download cancelled by user.");
        }
        Files.createDirectories(destinationDirectory);
        String safeFile = SecurePathValidator.validateFileName(obs.suggestedFileName(), Set.of("fits", "gz"));
        Path destPath = SecurePathValidator.resolveSecureChild(destinationDirectory, safeFile);
        if (Files.isRegularFile(destPath) && isValidCachedFits(destPath)) {
            log.info("Using cached MAST time-series FITS: {}", destPath);
            return destPath;
        }

        String encodedUri = URLEncoder.encode(obs.dataUri(), StandardCharsets.UTF_8);
        URI downloadUri = SecureNetworkPolicy.validateTargetUri(URI.create(MAST_DOWNLOAD_ENDPOINT + encodedUri));

        HttpClient redirectSafeClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        IOException lastIo = null;
        for (int attempt = 0; attempt <= 2; attempt++) {
            if (cancelFlag != null && cancelFlag.get()) {
                throw new InterruptedException("MAST download cancelled by user.");
            }
            try {
                HttpRequest req = HttpRequest.newBuilder(downloadUri)
                        .timeout(Duration.ofSeconds(60))
                        .header("User-Agent", "ASTRA-SkyVision/1.0")
                        .GET()
                        .build();

                HttpResponse<InputStream> resp = redirectSafeClient.send(req, HttpResponse.BodyHandlers.ofInputStream());
                if (resp.statusCode() == 301 || resp.statusCode() == 302 || resp.statusCode() == 303) {
                    String loc = resp.headers().firstValue("Location").orElseThrow(() ->
                            new IOException("Redirect without Location header from MAST"));
                    URI next = SecureNetworkPolicy.validateRedirect(downloadUri, URI.create(loc));
                    resp = redirectSafeClient.send(
                            HttpRequest.newBuilder(next).timeout(Duration.ofSeconds(60)).GET().build(),
                            HttpResponse.BodyHandlers.ofInputStream());
                }
                if (resp.statusCode() == 429 || resp.statusCode() == 503) {
                    long retryMs = parseRetryAfterMs(resp, 1500L * (attempt + 1));
                    resp.body().close();
                    if (attempt < 2) {
                        Thread.sleep(retryMs);
                        continue;
                    }
                    throw new IOException("MAST rate-limited/unavailable (HTTP " + resp.statusCode() + ")");
                }
                if (resp.statusCode() == 400 || resp.statusCode() == 404) {
                    resp.body().close();
                    throw new IOException("MAST permanent product error HTTP " + resp.statusCode());
                }
                if (resp.statusCode() != 200) {
                    resp.body().close();
                    throw new IOException("MAST download failed with HTTP " + resp.statusCode());
                }

                Path tmp = Files.createTempFile(destinationDirectory, "mast_dl_", ".tmp");
                try (InputStream in = resp.body()) {
                    byte[] bytes = in.readNBytes((int) Math.min(Integer.MAX_VALUE, SecureNetworkPolicy.MAX_DOWNLOAD_BYTES));
                    if (bytes.length < 2880 || !hasValidFitsOrGzipMagic(bytes)) {
                        throw new IOException("Downloaded FITS product invalid/truncated (" + bytes.length + " bytes)");
                    }
                    Files.write(tmp, bytes);
                }
                Files.move(tmp, destPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                log.info("Downloaded MAST time-series FITS to {}", destPath);
                return destPath;
            } catch (IOException ex) {
                lastIo = ex;
                if (ex.getMessage() != null && ex.getMessage().contains("permanent product error")) {
                    throw ex;
                }
                if (attempt < 2) {
                    long jitter = java.util.concurrent.ThreadLocalRandom.current().nextLong(150, 450);
                    log.warn("Transient MAST download error for {} (attempt {}/3): {}; retrying...",
                            obs.suggestedFileName(), attempt + 1, ex.getMessage());
                    Thread.sleep(600L * (attempt + 1) + jitter);
                }
            }
        }
        throw lastIo != null ? lastIo : new IOException("MAST download failed for " + obs.suggestedFileName());
    }

    private static boolean isValidCachedFits(Path path) {
        try {
            if (Files.size(path) < 2880) return false;
            byte[] head = new byte[10];
            try (InputStream in = Files.newInputStream(path)) {
                if (in.read(head) < 9) return false;
            }
            return hasValidFitsOrGzipMagic(head);
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean hasValidFitsOrGzipMagic(byte[] bytes) {
        if (bytes == null || bytes.length < 9) return false;
        if ((bytes[0] & 0xFF) == 0x1F && (bytes[1] & 0xFF) == 0x8B) return true; // gzip
        String header = new String(bytes, 0, 9, StandardCharsets.US_ASCII);
        return header.startsWith("SIMPLE  =");
    }

    private static long parseRetryAfterMs(HttpResponse<?> resp, long defaultMs) {
        return resp.headers().firstValue("Retry-After")
                .map(v -> {
                    try {
                        return Math.min(10_000L, Math.max(500L, Long.parseLong(v.trim()) * 1000L));
                    } catch (NumberFormatException e) {
                        return defaultMs;
                    }
                })
                .orElse(defaultMs);
    }

    private static String sendWithBoundedRetry(
            HttpClient client, HttpRequest req, AtomicBoolean cancelFlag, int maxRetries)
            throws IOException, InterruptedException {
        IOException lastIo = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            if (cancelFlag != null && cancelFlag.get()) {
                throw new InterruptedException("MAST search cancelled by user.");
            }
            try {
                HttpResponse<InputStream> resp = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
                if (resp.statusCode() == 429 || resp.statusCode() == 503) {
                    long retryMs = parseRetryAfterMs(resp, 1500L * (attempt + 1));
                    resp.body().close();
                    if (attempt < maxRetries) {
                        Thread.sleep(retryMs);
                        continue;
                    }
                    throw new IOException("NASA MAST API rate-limited/unavailable: HTTP " + resp.statusCode());
                }
                if (resp.statusCode() >= 400 && resp.statusCode() < 500) {
                    resp.body().close();
                    throw new IOException("NASA MAST API client error HTTP " + resp.statusCode());
                }
                if (resp.statusCode() != 200) {
                    resp.body().close();
                    throw new IOException("NASA MAST API returned HTTP " + resp.statusCode());
                }
                try (InputStream in = resp.body()) {
                    return new String(in.readNBytes(MAX_JSON_BYTES), StandardCharsets.UTF_8);
                }
            } catch (IOException ex) {
                lastIo = ex;
                if (ex.getMessage() != null && ex.getMessage().contains("client error HTTP")) {
                    throw ex;
                }
                if (attempt < maxRetries) {
                    long jitter = java.util.concurrent.ThreadLocalRandom.current().nextLong(150, 450);
                    Thread.sleep(700L * (attempt + 1) + jitter);
                }
            }
        }
        throw lastIo != null ? lastIo : new IOException("MAST request failed");
    }

    private static String extractField(String jsonObj, String field) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(jsonObj);
        return m.find() ? m.group(1) : null;
    }

    private static double extractNumber(String jsonObj, String field) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*([0-9eE.+\\-]+)").matcher(jsonObj);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return Double.NaN;
    }

    private static String inferSectorOrQuarter(String collection, String obsId, String fileName) {
        String s = (obsId != null ? obsId : "") + " " + (fileName != null ? fileName : "");
        Matcher mTess = Pattern.compile("(?i)s0*(\\d{1,4})").matcher(s);
        if ("TESS".equalsIgnoreCase(collection) && mTess.find()) {
            return "Sector " + mTess.group(1);
        }
        Matcher mKep = Pattern.compile("(\\d{9,13})_llc").matcher(s);
        if ("KEPLER".equalsIgnoreCase(collection) && mKep.find()) {
            return "Kepler LC";
        }
        if ("K2".equalsIgnoreCase(collection)) {
            return "K2 Campaign";
        }
        return collection;
    }
}
