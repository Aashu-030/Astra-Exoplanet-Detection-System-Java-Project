package org.astra.astronomy.observatory;

import org.astra.astronomy.skyvision.TelescopeImageData;
import org.astra.astronomy.skyvision.TelescopeImageReader;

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
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Generalized multi-observatory archive discovery and retrieval service (Phase 6E).
 * Supports Kepler/K2, TESS, Gaia, JWST (NIRCam, NIRSpec, NIRISS, MIRI),
 * Hubble (WFC3, STIS, COS, ACS), and DSS2 via official MAST CAOM interfaces
 * with strict SSRF host allowlisting, path-traversal guards, and offline fallback.
 */
public class ObservatoryArchiveService {

    public record ObservatoryObservation(
            String obsId,
            String observatory,
            String instrument,
            String detector,
            String proposalId,
            String targetName,
            double raDeg,
            double decDeg,
            String obsDate,
            String filter,
            String wavelengthRange,
            double exposureSec,
            int calibLevel,
            String productType,
            long estimatedBytes,
            boolean publicAvailable,
            boolean supportedForProcessing,
            String dataUri,
            String provenance
    ) {}

    public record TargetResolution(
            String query,
            String resolvedName,
            double raDeg,
            double decDeg,
            String source,
            boolean resolved
    ) {}

    private static final Set<String> ALLOWED_HOSTS = Set.of(
            "mast.stsci.edu",
            "exoplanetarchive.ipac.caltech.edu",
            "vizier.cds.unistra.fr"
    );

    private static final long MAX_DOWNLOAD_BYTES = 250L * 1024L * 1024L;
    private static final Path DOWNLOAD_DIR = Path.of(System.getProperty("user.home"), ".astra", "downloads", "observatory");

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private volatile boolean offlineMode = false;

    public void setOfflineMode(boolean offlineMode) {
        this.offlineMode = offlineMode;
    }

    public boolean isOfflineMode() {
        return offlineMode;
    }

    public TargetResolution resolveTarget(String targetName) {
        if (targetName == null || targetName.isBlank()) {
            return new TargetResolution("", "", Double.NaN, Double.NaN, "Empty query", false);
        }
        String q = targetName.trim();
        if (!offlineMode) {
            try {
                String escaped = q.replace("\\", "\\\\").replace("\"", "\\\"");
                String payload = "{\"service\":\"Mast.Name.Lookup\",\"params\":{\"input\":\"" + escaped + "\",\"format\":\"json\"}}";
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create("https://mast.stsci.edu/api/v0/invoke"))
                        .timeout(Duration.ofSeconds(12))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("request=" + URLEncoder.encode(payload, StandardCharsets.UTF_8)))
                        .build();
                HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() == 200) {
                    String body = resp.body();
                    double ra = extractDouble(body, "ra", Double.NaN);
                    double dec = extractDouble(body, "decl", Double.NaN);
                    String cname = extractString(body, "canonicalName", q);
                    if (Double.isFinite(ra) && Double.isFinite(dec)) {
                        return new TargetResolution(q, cname, ra, dec, "MAST Name Resolver", true);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return offlineFallbackResolve(q);
    }

    public CompletableFuture<List<ObservatoryObservation>> searchObservationsAsync(
            String targetOrCoords, String observatoryFilter, String instrumentFilter, int maxRows) {
        return CompletableFuture.supplyAsync(() -> searchObservations(targetOrCoords, observatoryFilter, instrumentFilter, maxRows));
    }

    public List<ObservatoryObservation> searchObservations(
            String targetOrCoords, String observatoryFilter, String instrumentFilter, int maxRows) {
        int limit = Math.max(10, Math.min(200, maxRows));
        double ra = Double.NaN;
        double dec = Double.NaN;
        String resolvedTarget = targetOrCoords != null ? targetOrCoords.trim() : "";

        if (resolvedTarget.contains(",")) {
            String[] parts = resolvedTarget.split(",");
            if (parts.length == 2) {
                try {
                    ra = Double.parseDouble(parts[0].trim());
                    dec = Double.parseDouble(parts[1].trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        if (!Double.isFinite(ra) && !resolvedTarget.isBlank()) {
            TargetResolution tr = resolveTarget(resolvedTarget);
            if (tr.resolved()) {
                ra = tr.raDeg();
                dec = tr.decDeg();
                resolvedTarget = tr.resolvedName();
            }
        }

        List<ObservatoryObservation> results = new ArrayList<>();
        if (!offlineMode && Double.isFinite(ra) && Double.isFinite(dec)) {
            results.addAll(queryMastCaom(ra, dec, observatoryFilter, instrumentFilter, limit));
        }
        if (results.isEmpty()) {
            results.addAll(getCuratedOfflineObservations(resolvedTarget, observatoryFilter, instrumentFilter));
        }
        return results;
    }

    private List<ObservatoryObservation> queryMastCaom(
            double raDeg, double decDeg, String observatoryFilter, String instrumentFilter, int limit) {
        List<ObservatoryObservation> out = new ArrayList<>();
        try {
            List<String> filterClauses = new ArrayList<>();
            if (observatoryFilter != null && !"ALL".equalsIgnoreCase(observatoryFilter) && !observatoryFilter.isBlank()) {
                filterClauses.add("{\"paramName\":\"obs_collection\",\"values\":[\""
                        + observatoryFilter.toUpperCase(Locale.ROOT).replace("\"", "") + "\"]}");
            }
            if (instrumentFilter != null && !"ALL".equalsIgnoreCase(instrumentFilter) && !instrumentFilter.isBlank()) {
                filterClauses.add("{\"paramName\":\"instrument_name\",\"values\":[\""
                        + instrumentFilter.replace("\"", "") + "\"]}");
            }
            String payload = String.format(Locale.US,
                    "{\"service\":\"Mast.Caom.Filtered.Position\",\"format\":\"json\","
                            + "\"params\":{\"columns\":\"*\",\"filters\":[%s],\"position\":\"%.6f, %.6f, 0.12\"},"
                            + "\"pagesize\":%d,\"page\":1}",
                    String.join(",", filterClauses), raDeg, decDeg, limit);

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("https://mast.stsci.edu/api/v0/invoke"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("request=" + URLEncoder.encode(payload, StandardCharsets.UTF_8)))
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                return out;
            }
            String body = resp.body();
            int dataIdx = body.indexOf("\"data\"");
            if (dataIdx < 0) return out;
            int arrStart = body.indexOf('[', dataIdx);
            if (arrStart < 0) return out;

            // Split top-level JSON objects in data array
            int depth = 0;
            int objStart = -1;
            for (int i = arrStart; i < body.length(); i++) {
                char c = body.charAt(i);
                if (c == '{') {
                    if (depth == 0) objStart = i;
                    depth++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0 && objStart >= 0) {
                        String obj = body.substring(objStart, i + 1);
                        ObservatoryObservation obs = parseObservationObject(obj, raDeg, decDeg);
                        if (obs != null) out.add(obs);
                        objStart = -1;
                    }
                } else if (c == ']' && depth == 0) {
                    break;
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static ObservatoryObservation parseObservationObject(String obj, double defRa, double defDec) {
        String obsCol = extractString(obj, "obs_collection", "");
        String obsId = extractString(obj, "obs_id", "");
        if (obsId.isBlank()) return null;
        String inst = extractString(obj, "instrument_name", "");
        String det = extractString(obj, "detector", "—");
        String prop = extractString(obj, "proposal_id", "—");
        String target = extractString(obj, "target_name", "");
        double ra = extractDouble(obj, "s_ra", defRa);
        double dec = extractDouble(obj, "s_dec", defDec);
        String rel = extractString(obj, "t_obs_release", "—");
        String filt = extractString(obj, "filters", "");
        String prodType = extractString(obj, "dataproduct_type", "");
        int calib = (int) Math.round(extractDouble(obj, "calib_level", 0));
        double tExp = extractDouble(obj, "t_exptime", Double.NaN);
        String rights = extractString(obj, "dataRights", "PUBLIC");
        String dataUri = extractString(obj, "dataURL", "");
        double emMin = extractDouble(obj, "em_min", 0.0) * 1e6;
        double emMax = extractDouble(obj, "em_max", 0.0) * 1e6;
        String wave = String.format(Locale.US, "%.3f–%.3f μm", emMin, emMax);

        boolean isPublic = "PUBLIC".equalsIgnoreCase(rights);
        boolean supported = isSupportedProduct(obsCol, inst, prodType, calib);
        return new ObservatoryObservation(obsId, obsCol, inst, det, prop, target, ra, dec,
                rel, filt, wave, tExp, calib, prodType, 0L, isPublic, supported, dataUri, "MAST CAOM (" + obsCol + ")");
    }

    private static String extractString(String json, String key, String fallback) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : fallback;
    }

    private static double extractDouble(String json, String key, double fallback) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*([-0-9.eE+]+)").matcher(json);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }

    public static boolean isSupportedProduct(String obs, String inst, String prodType, int calibLevel) {
        if (calibLevel < 2) return false;
        String o = obs != null ? obs.toUpperCase(Locale.ROOT) : "";
        String p = prodType != null ? prodType.toLowerCase(Locale.ROOT) : "";
        if (o.contains("JWST") || o.contains("HST") || o.contains("TESS") || o.contains("KEPLER") || o.contains("K2")) {
            return p.contains("image") || p.contains("spectrum") || p.contains("timeseries");
        }
        return p.contains("image");
    }

    public Path downloadPublicProduct(ObservatoryObservation obs, DoubleConsumer progress) throws IOException, InterruptedException {
        if (obs == null || !obs.publicAvailable() || obs.dataUri() == null || obs.dataUri().isBlank()) {
            throw new IOException("Observation is not publicly downloadable or has no dataURL.");
        }
        String rawUri = obs.dataUri().startsWith("mast:")
                ? "https://mast.stsci.edu/api/v0.1/Download/file?uri=" + URLEncoder.encode(obs.dataUri(), StandardCharsets.UTF_8)
                : obs.dataUri();
        URI uri = URI.create(rawUri);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || !ALLOWED_HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT))) {
            throw new SecurityException("Blocked non-allowlisted observatory host: " + uri.getHost());
        }

        Files.createDirectories(DOWNLOAD_DIR);
        String safeName = (obs.obsId() + "_" + obs.observatory() + ".fits").replaceAll("[^a-zA-Z0-9._-]", "_");
        Path dest = DOWNLOAD_DIR.resolve(safeName).normalize();
        if (!dest.startsWith(DOWNLOAD_DIR)) {
            throw new SecurityException("Path traversal blocked.");
        }
        if (Files.exists(dest) && Files.size(dest) > 1024) {
            if (progress != null) progress.accept(1.0);
            return dest;
        }

        HttpRequest req = HttpRequest.newBuilder().uri(uri).timeout(Duration.ofSeconds(60)).GET().build();
        HttpResponse<InputStream> resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() != 200) {
            throw new IOException("MAST download failed with HTTP " + resp.statusCode());
        }
        long expected = resp.headers().firstValueAsLong("Content-Length").orElse(-1L);
        if (expected > MAX_DOWNLOAD_BYTES) {
            throw new IOException("Product exceeds 250 MB safety download cap.");
        }

        Path tmp = Files.createTempFile(DOWNLOAD_DIR, "dl-", ".part");
        try (InputStream in = resp.body()) {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            if (Files.size(tmp) > MAX_DOWNLOAD_BYTES) {
                Files.deleteIfExists(tmp);
                throw new IOException("Downloaded file exceeded 250 MB safety cap.");
            }
            Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
        if (progress != null) progress.accept(1.0);
        return dest;
    }

    public TelescopeImageData readLocalFitsImage(Path fitsPath) throws IOException {
        return new TelescopeImageReader().read(fitsPath);
    }

    private static TargetResolution offlineFallbackResolve(String q) {
        String low = q.toLowerCase(Locale.ROOT);
        if (low.contains("wasp-39")) return new TargetResolution(q, "WASP-39", 217.3267, -3.4445, "Offline Reference", true);
        if (low.contains("trappist")) return new TargetResolution(q, "TRAPPIST-1", 346.6223, -5.0414, "Offline Reference", true);
        if (low.contains("hip 65426")) return new TargetResolution(q, "HIP 65426", 201.1520, -51.5044, "Offline Reference", true);
        if (low.contains("hr 8799")) return new TargetResolution(q, "HR 8799", 346.8696, 21.1342, "Offline Reference", true);
        if (low.contains("kepler-90")) return new TargetResolution(q, "Kepler-90", 284.4335, 49.3051, "Offline Reference", true);
        if (low.contains("kepler-11")) return new TargetResolution(q, "Kepler-11", 297.1151, 41.9091, "Offline Reference", true);
        if (low.contains("m42") || low.contains("orion")) return new TargetResolution(q, "M42 (Orion Nebula)", 83.8221, -5.3911, "Offline Reference", true);
        if (low.contains("m31") || low.contains("andromeda")) return new TargetResolution(q, "M31 (Andromeda)", 10.6847, 41.2687, "Offline Reference", true);
        return new TargetResolution(q, q, Double.NaN, Double.NaN, "Offline (Unresolved)", false);
    }

    private static List<ObservatoryObservation> getCuratedOfflineObservations(
            String target, String obsFilter, String instFilter) {
        List<ObservatoryObservation> all = List.of(
                new ObservatoryObservation("jw01366-o004_t001_nirspec", "JWST", "NIRSpec", "NRS1", "1366",
                        "WASP-39", 217.3267, -3.4445, "2022-07-30", "G395H/F290LP", "2.87–5.14 μm",
                        15400.0, 3, "spectrum", 18_400_000L, true, true, "", "Offline Cached Reference (JWST ERS 1366)"),
                new ObservatoryObservation("jw01366-o002_t001_niriss", "JWST", "NIRISS", "NIS", "1366",
                        "WASP-39", 217.3267, -3.4445, "2022-07-10", "SOSS/GR700XD", "0.60–2.80 μm",
                        19200.0, 3, "spectrum", 22_100_000L, true, true, "", "Offline Cached Reference (JWST ERS 1366)"),
                new ObservatoryObservation("jw01386-o001_t001_nircam", "JWST", "NIRCam", "NRCALONG", "1386",
                        "HIP 65426", 201.1520, -51.5044, "2022-07-30", "F444W", "3.88–4.98 μm",
                        1240.0, 3, "image", 48_000_000L, true, true, "", "Offline Cached Reference (JWST Direct Imaging ERS 1386)"),
                new ObservatoryObservation("hst_14260_wfc3_wasp39", "HST", "WFC3", "IR", "14260",
                        "WASP-39", 217.3267, -3.4445, "2016-08-29", "G141", "1.10–1.70 μm",
                        4200.0, 3, "spectrum", 9_200_000L, true, true, "", "Offline Cached Reference (HST WFC3)"),
                new ObservatoryObservation("hst_13855_stis_wasp39", "HST", "STIS", "CCD", "13855",
                        "WASP-39", 217.3267, -3.4445, "2016-03-14", "G430L/G750L", "0.29–1.02 μm",
                        8600.0, 3, "spectrum", 7_100_000L, true, true, "", "Offline Cached Reference (HST STIS)"),
                new ObservatoryObservation("kepler90_dss2_red_local", "DSS2", "DSS2-Red", "Plate", "DSS2",
                        "Kepler-90", 284.4335, 49.3051, "1991-07-14", "RG610", "0.60–0.69 μm",
                        3600.0, 3, "image", 1_440_000L, true, true, "", "Local Bundled FITS (kepler90_field_dss2_red.fits)")
        );
        return all.stream().filter(o -> {
            if (obsFilter != null && !"ALL".equalsIgnoreCase(obsFilter) && !o.observatory().equalsIgnoreCase(obsFilter)) {
                return false;
            }
            if (instFilter != null && !"ALL".equalsIgnoreCase(instFilter) && !o.instrument().equalsIgnoreCase(instFilter)) {
                return false;
            }
            if (target != null && !target.isBlank()) {
                String t = target.toLowerCase(Locale.ROOT);
                return o.targetName().toLowerCase(Locale.ROOT).contains(t)
                        || o.observatory().toLowerCase(Locale.ROOT).contains(t)
                        || o.instrument().toLowerCase(Locale.ROOT).contains(t);
            }
            return true;
        }).toList();
    }
}
