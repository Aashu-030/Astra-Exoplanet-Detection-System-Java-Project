package org.astra.astronomy.survey;

import org.astra.astronomy.mast.MastObservationFinder;
import org.astra.astronomy.security.SecureNetworkPolicy;
import org.astra.astronomy.skyvision.SkyVisionCatalogClient;
import org.astra.core.skyvision.CatalogExoplanet;
import org.astra.core.survey.SurveyConfig;
import org.astra.core.survey.SurveyTarget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;

/**
 * Wide-field astronomical target discovery service using official MAST APIs.
 * Discovers all observable stars in a sky region (not restricted to known exoplanet hosts),
 * retrieves mission availability/baseline/cadence metadata, and enriches post-hoc with
 * catalog host status without biasing blind target selection.
 */
public final class WideFieldTargetDiscoveryService {

    private static final Logger log = LoggerFactory.getLogger(WideFieldTargetDiscoveryService.class);
    private static final String MAST_INVOKE_URL = "https://mast.stsci.edu/api/v0/invoke";
    private static final int MAX_CAOM_ROWS = 150;
    private static final int MAX_TIC_ROWS = 100;

    private final HttpClient httpClient;
    private final SkyVisionCatalogClient catalogClient;

    public WideFieldTargetDiscoveryService() {
        this(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build(),
                new SkyVisionCatalogClient());
    }

    public WideFieldTargetDiscoveryService(HttpClient httpClient, SkyVisionCatalogClient catalogClient) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.catalogClient = Objects.requireNonNull(catalogClient, "catalogClient");
    }

    public List<SurveyTarget> discoverTargets(
            SurveyConfig config,
            AtomicBoolean cancelFlag,
            BiConsumer<Integer, String> progressCallback) throws IOException {
        Objects.requireNonNull(config, "config");
        if (cancelFlag != null && cancelFlag.get()) {
            return List.of();
        }

        report(progressCallback, 5, "Querying MAST wide-field archives...");
        List<CaomRow> caomRows = List.of();
        try {
            caomRows = queryCaomTimeseries(config, cancelFlag);
        } catch (IOException ex) {
            log.warn("Wide-field CAOM query timed out/failed ({}); falling back to TIC + per-star MAST lookup", ex.getMessage());
        }

        if (cancelFlag != null && cancelFlag.get()) {
            return List.of();
        }

        report(progressCallback, 12, "Querying MAST TIC catalog for stellar targets...");
        List<TicRow> ticRows = queryTicCatalogSafe(config, cancelFlag);

        if (caomRows.isEmpty() && !ticRows.isEmpty()) {
            report(progressCallback, 16, "Resolving MAST timeseries for bright TIC stars in field...");
            caomRows = resolveTimeseriesForBrightTicStars(ticRows, config, cancelFlag);
        }

        // Load local NASA Exoplanet Archive catalog ONLY for post-hoc host tagging
        List<CatalogExoplanet> catalogRecords = List.of();
        try {
            catalogRecords = catalogClient.getAllCatalogRecords(false).stream()
                    .map(SkyVisionCatalogClient.CatalogPlanetRecord::planet)
                    .toList();
        } catch (Exception e) {
            log.warn("Could not load local catalog for post-hoc host tagging: {}", e.getMessage());
        }

        // Group CAOM timeseries rows by target_name (or close coordinates)
        Map<String, TargetAccumulator> grouped = new LinkedHashMap<>();
        for (CaomRow row : caomRows) {
            if (!Double.isFinite(row.ra) || !Double.isFinite(row.dec)) {
                continue;
            }
            String key = normalizeTargetKey(row.targetName, row.ra, row.dec);
            TargetAccumulator acc = grouped.computeIfAbsent(key, k -> new TargetAccumulator(row.targetName, row.ra, row.dec));
            acc.addCaomRow(row);
        }

        // Match TIC magnitudes onto CAOM targets, and optionally record TIC-only bright stars as NO_TIMESERIES
        for (TicRow tic : ticRows) {
            TargetAccumulator match = findNearestAccumulator(grouped.values(), tic.ra, tic.dec, 10.0 / 3600.0);
            if (match != null) {
                if (match.tmag == null && Double.isFinite(tic.tmag)) {
                    match.tmag = tic.tmag;
                }
            } else if (Double.isFinite(tic.tmag) && tic.tmag <= 14.5 && grouped.size() < config.getMaxTargets() * 3) {
                String ticName = "TIC " + tic.id;
                TargetAccumulator acc = new TargetAccumulator(ticName, tic.ra, tic.dec);
                acc.tmag = tic.tmag;
                acc.ticOnly = true;
                grouped.put("TIC:" + tic.id, acc);
            }
        }

        List<SurveyTarget> allTargets = new ArrayList<>(grouped.size());
        for (TargetAccumulator acc : grouped.values()) {
            double sepArcmin = angularSeparationArcsec(
                    config.getCenterRaDeg(), config.getCenterDecDeg(), acc.ra, acc.dec) / 60.0;

            int catalogCount = countCatalogPlanetsNear(catalogRecords, acc.ra, acc.dec, 15.0);
            boolean knownHost = catalogCount > 0;

            SurveyTarget.EligibilityStatus status;
            String reason;
            if (acc.ticOnly || acc.obsIds.isEmpty()) {
                status = config.isEnableTessCutExperimental()
                        ? SurveyTarget.EligibilityStatus.ELIGIBLE
                        : SurveyTarget.EligibilityStatus.NO_TIMESERIES;
                reason = config.isEnableTessCutExperimental()
                        ? "No pipeline light curve; eligible for experimental TessCut photometry"
                        : "No MAST pipeline time-series product available";
            } else if (acc.baselineDays < 5.0) {
                status = SurveyTarget.EligibilityStatus.FILTERED_OUT;
                reason = String.format(Locale.US, "Baseline too short (%.1f d < 5.0 d)", acc.baselineDays);
            } else {
                status = SurveyTarget.EligibilityStatus.ELIGIBLE;
                reason = String.format(Locale.US, "%d %s obs (%.1f d baseline)",
                        acc.obsIds.size(), acc.primaryMission(), acc.baselineDays);
            }

            allTargets.add(new SurveyTarget(
                    UUID.randomUUID().toString(),
                    acc.targetName,
                    acc.ra,
                    acc.dec,
                    sepArcmin,
                    acc.tmag,
                    acc.primaryMission(),
                    acc.obsIds.size(),
                    acc.baselineDays,
                    acc.minCadenceSec > 0 ? acc.minCadenceSec : 1800.0,
                    acc.obsIds,
                    acc.dataUrls,
                    status,
                    reason,
                    knownHost,
                    catalogCount));
        }

        // Rank: eligible first, then observation count & baseline, then angular proximity
        allTargets.sort(Comparator
                .comparing((SurveyTarget t) -> t.getEligibilityStatus() == SurveyTarget.EligibilityStatus.ELIGIBLE ? 0 : 1)
                .thenComparing(Comparator.comparingInt(SurveyTarget::getObservationCount).reversed())
                .thenComparing(Comparator.comparingDouble(SurveyTarget::getEstimatedBaselineDays).reversed())
                .thenComparingDouble(SurveyTarget::getAngularSeparationArcmin));

        // Enforce target cap on ELIGIBLE targets while preserving discovered list metadata
        int eligibleKept = 0;
        List<SurveyTarget> bounded = new ArrayList<>(allTargets.size());
        for (SurveyTarget t : allTargets) {
            if (t.getEligibilityStatus() == SurveyTarget.EligibilityStatus.ELIGIBLE) {
                if (eligibleKept < config.getMaxTargets()) {
                    bounded.add(t);
                    eligibleKept++;
                } else {
                    bounded.add(new SurveyTarget(
                            t.getTargetId(), t.getTargetName(), t.getRaDeg(), t.getDecDeg(),
                            t.getAngularSeparationArcmin(), t.getApparentMagnitude(), t.getPrimaryMission(),
                            t.getObservationCount(), t.getEstimatedBaselineDays(), t.getMinCadenceSeconds(),
                            t.getObservationIds(), t.getDataUrls(),
                            SurveyTarget.EligibilityStatus.FILTERED_OUT,
                            "Deferred by survey maxTargets=" + config.getMaxTargets() + " cap",
                            t.isKnownCatalogHost(), t.getKnownCatalogPlanetCount()));
                }
            } else {
                bounded.add(t);
            }
        }

        report(progressCallback, 22, String.format(Locale.US,
                "Discovered %d stars in field (%d eligible for blind transit search)",
                bounded.size(), eligibleKept));
        return bounded;
    }

    private List<CaomRow> queryCaomTimeseries(SurveyConfig config, AtomicBoolean cancelFlag) throws IOException {
        URI uri = SecureNetworkPolicy.validateTargetUri(URI.create(MAST_INVOKE_URL));
        String collectionsJson = switch (config.getMissionFilter()) {
            case "KEPLER" -> "[\"KEPLER\"]";
            case "K2" -> "[\"K2\"]";
            case "TESS" -> "[\"TESS\"]";
            default -> "[\"KEPLER\",\"K2\",\"TESS\"]";
        };

        String position = String.format(Locale.US, "%.6f, %.6f, %.4f",
                config.getCenterRaDeg(), config.getCenterDecDeg(), config.getRadiusDeg());

        String requestJson = "{"
                + "\"service\":\"Mast.Caom.Filtered.Position\","
                + "\"format\":\"json\","
                + "\"params\":{"
                + "\"columns\":\"obs_collection,target_name,s_ra,s_dec,t_exptime,t_min,t_max,obs_id,dataURL,dataproduct_type\","
                + "\"position\":\"" + position + "\","
                + "\"filters\":["
                + "{\"paramName\":\"dataproduct_type\",\"values\":[\"timeseries\"]},"
                + "{\"paramName\":\"obs_collection\",\"values\":" + collectionsJson + "}"
                + "]"
                + "},"
                + "\"pagesize\":" + MAX_CAOM_ROWS + ","
                + "\"page\":1,"
                + "\"removenullcolumns\":true"
                + "}";

        String body = "request=" + URLEncoder.encode(requestJson, StandardCharsets.UTF_8);
        String json = postForm(uri, body, Duration.ofSeconds(60), cancelFlag);
        List<Map<String, String>> rows = parseMastDataArray(json);
        List<CaomRow> out = new ArrayList<>(rows.size());
        for (Map<String, String> r : rows) {
            String targetName = r.getOrDefault("target_name", "");
            if (targetName.isBlank()) {
                continue;
            }
            CaomRow row = new CaomRow();
            row.obsCollection = r.getOrDefault("obs_collection", "UNKNOWN").toUpperCase(Locale.ROOT);
            row.targetName = targetName.trim();
            row.ra = parseDouble(r.get("s_ra"));
            row.dec = parseDouble(r.get("s_dec"));
            row.tExptime = parseDouble(r.get("t_exptime"));
            row.tMin = parseDouble(r.get("t_min"));
            row.tMax = parseDouble(r.get("t_max"));
            row.obsId = r.getOrDefault("obs_id", "");
            row.dataUrl = r.getOrDefault("dataURL", "");
            out.add(row);
        }
        return out;
    }

    private List<CaomRow> resolveTimeseriesForBrightTicStars(
            List<TicRow> ticRows, SurveyConfig config, AtomicBoolean cancelFlag) {
        MastObservationFinder obsFinder = new MastObservationFinder();
        List<TicRow> sorted = ticRows.stream()
                .filter(t -> Double.isFinite(t.tmag) && t.tmag <= 15.0)
                .sorted(Comparator.comparingDouble(t -> t.tmag))
                .limit(Math.min(20, config.getMaxTargets() + 6))
                .toList();
        if (sorted.isEmpty()) {
            sorted = ticRows.stream().limit(Math.min(15, config.getMaxTargets() + 4)).toList();
        }

        List<CaomRow> resolved = new ArrayList<>();
        for (TicRow tic : sorted) {
            if (cancelFlag != null && cancelFlag.get()) break;
            try {
                List<MastObservationFinder.MastTimeSeriesObservation> obsList =
                        obsFinder.findTimeSeriesObservations(tic.ra, tic.dec, cancelFlag);
                for (var obs : obsList) {
                    if (!"ALL".equals(config.getMissionFilter())
                            && !obs.obsCollection().equalsIgnoreCase(config.getMissionFilter())) {
                        continue;
                    }
                    CaomRow row = new CaomRow();
                    row.obsCollection = obs.obsCollection();
                    row.targetName = (obs.targetName() != null && !obs.targetName().isBlank())
                            ? obs.targetName() : ("TIC " + tic.id);
                    row.ra = tic.ra;
                    row.dec = tic.dec;
                    row.tExptime = obs.tExptimeSeconds();
                    row.tMin = 0.0;
                    row.tMax = obs.durationDays();
                    row.obsId = obs.obsId();
                    row.dataUrl = obs.dataUri();
                    resolved.add(row);
                }
            } catch (Exception e) {
                log.debug("Per-star MAST lookup skipped for TIC {}: {}", tic.id, e.getMessage());
            }
        }
        return resolved;
    }

    private List<TicRow> queryTicCatalogSafe(SurveyConfig config, AtomicBoolean cancelFlag) {
        try {
            URI uri = SecureNetworkPolicy.validateTargetUri(URI.create(MAST_INVOKE_URL));
            String requestJson = String.format(Locale.US,
                    "{\"service\":\"Mast.Catalogs.Tic.Cone\",\"format\":\"json\","
                            + "\"params\":{\"ra\":%.6f,\"dec\":%.6f,\"radius\":%.4f},"
                            + "\"pagesize\":%d,\"page\":1,\"removenullcolumns\":true}",
                    config.getCenterRaDeg(), config.getCenterDecDeg(),
                    Math.min(0.5, config.getRadiusDeg()), MAX_TIC_ROWS);
            String body = "request=" + URLEncoder.encode(requestJson, StandardCharsets.UTF_8);
            String json = postForm(uri, body, Duration.ofSeconds(20), cancelFlag);
            List<Map<String, String>> rows = parseMastDataArray(json);
            List<TicRow> out = new ArrayList<>(rows.size());
            for (Map<String, String> r : rows) {
                String id = r.get("ID");
                double ra = parseDouble(r.get("ra"));
                double dec = parseDouble(r.get("dec"));
                double tmag = parseDouble(r.get("Tmag"));
                if (id != null && Double.isFinite(ra) && Double.isFinite(dec)) {
                    TicRow tr = new TicRow();
                    tr.id = id;
                    tr.ra = ra;
                    tr.dec = dec;
                    tr.tmag = tmag;
                    out.add(tr);
                }
            }
            return out;
        } catch (Exception e) {
            log.debug("TIC enrichment skipped: {}", e.getMessage());
            return List.of();
        }
    }

    private String postForm(URI uri, String formBody, Duration timeout, AtomicBoolean cancelFlag) throws IOException {
        if (cancelFlag != null && cancelFlag.get()) {
            throw new IOException("Survey cancelled");
        }
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .header("Accept", "application/json")
                .header("User-Agent", "ASTRA-Survey/1.0")
                .POST(HttpRequest.BodyPublishers.ofString(formBody, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                throw new IOException("MAST HTTP " + resp.statusCode());
            }
            return resp.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("MAST request interrupted", e);
        }
    }

    private static int countCatalogPlanetsNear(List<CatalogExoplanet> catalog, double raDeg, double decDeg, double maxArcsec) {
        if (catalog == null || catalog.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (CatalogExoplanet p : catalog) {
            if (!Double.isFinite(p.raDeg()) || !Double.isFinite(p.decDeg())) {
                continue;
            }
            if (Math.abs(p.decDeg() - decDeg) > 0.05) {
                continue;
            }
            if (angularSeparationArcsec(raDeg, decDeg, p.raDeg(), p.decDeg()) <= maxArcsec) {
                count++;
            }
        }
        return count;
    }

    public static double angularSeparationArcsec(double ra1Deg, double dec1Deg, double ra2Deg, double dec2Deg) {
        double dRa = Math.toRadians(ra2Deg - ra1Deg);
        double dec1 = Math.toRadians(dec1Deg);
        double dec2 = Math.toRadians(dec2Deg);
        double dDec = dec2 - dec1;
        double a = Math.sin(dDec / 2.0) * Math.sin(dDec / 2.0)
                + Math.cos(dec1) * Math.cos(dec2) * Math.sin(dRa / 2.0) * Math.sin(dRa / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
        return Math.toDegrees(c) * 3600.0;
    }

    private static TargetAccumulator findNearestAccumulator(
            Iterable<TargetAccumulator> accs, double ra, double dec, double maxDeg) {
        TargetAccumulator best = null;
        double bestSep = maxDeg * 3600.0;
        for (TargetAccumulator acc : accs) {
            double sep = angularSeparationArcsec(acc.ra, acc.dec, ra, dec);
            if (sep <= bestSep) {
                bestSep = sep;
                best = acc;
            }
        }
        return best;
    }

    private static String normalizeTargetKey(String targetName, double ra, double dec) {
        String clean = targetName == null ? "" : targetName.trim().toLowerCase(Locale.ROOT);
        if (!clean.isEmpty()) {
            return clean;
        }
        return String.format(Locale.US, "%.4f_%.4f", ra, dec);
    }

    private static double parseDouble(String s) {
        if (s == null || s.isBlank() || "null".equalsIgnoreCase(s)) {
            return Double.NaN;
        }
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static void report(BiConsumer<Integer, String> cb, int pct, String msg) {
        if (cb != null) {
            cb.accept(pct, msg);
        }
    }

    /**
     * Minimal zero-dependency parser for MAST JSON response `"data":[{...},{...}]`.
     */
    static List<Map<String, String>> parseMastDataArray(String json) {
        List<Map<String, String>> result = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return result;
        }
        int dataIdx = json.indexOf("\"data\"");
        if (dataIdx < 0) {
            return result;
        }
        int arrStart = json.indexOf('[', dataIdx);
        if (arrStart < 0) {
            return result;
        }

        int i = arrStart + 1;
        int n = json.length();
        while (i < n) {
            char c = json.charAt(i);
            if (c == ']') {
                break;
            }
            if (c == '{') {
                int[] nextIdx = new int[1];
                Map<String, String> obj = parseFlatJsonObject(json, i, nextIdx);
                if (!obj.isEmpty()) {
                    result.add(obj);
                }
                i = nextIdx[0];
            } else {
                i++;
            }
        }
        return result;
    }

    private static Map<String, String> parseFlatJsonObject(String json, int startBrace, int[] outNextIdx) {
        Map<String, String> map = new LinkedHashMap<>();
        int i = startBrace + 1;
        int n = json.length();
        while (i < n) {
            char c = json.charAt(i);
            if (Character.isWhitespace(c) || c == ',') {
                i++;
                continue;
            }
            if (c == '}') {
                outNextIdx[0] = i + 1;
                return map;
            }
            if (c != '"') {
                i++;
                continue;
            }
            int[] keyEnd = new int[1];
            String key = readJsonString(json, i, keyEnd);
            i = keyEnd[0];
            while (i < n && (Character.isWhitespace(json.charAt(i)) || json.charAt(i) == ':')) {
                i++;
            }
            if (i >= n) break;
            char vc = json.charAt(i);
            String val;
            if (vc == '"') {
                int[] valEnd = new int[1];
                val = readJsonString(json, i, valEnd);
                i = valEnd[0];
            } else if (vc == '{' || vc == '[') {
                i = skipNested(json, i);
                val = "";
            } else {
                int start = i;
                while (i < n && json.charAt(i) != ',' && json.charAt(i) != '}' && !Character.isWhitespace(json.charAt(i))) {
                    i++;
                }
                val = json.substring(start, i);
                if ("null".equals(val)) {
                    val = null;
                }
            }
            if (val != null) {
                map.put(key, val);
            }
        }
        outNextIdx[0] = n;
        return map;
    }

    private static String readJsonString(String json, int openQuote, int[] outNextIdx) {
        StringBuilder sb = new StringBuilder();
        int i = openQuote + 1;
        int n = json.length();
        while (i < n) {
            char c = json.charAt(i);
            if (c == '\\' && i + 1 < n) {
                char esc = json.charAt(i + 1);
                switch (esc) {
                    case '"', '\\', '/' -> sb.append(esc);
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    default -> sb.append(esc);
                }
                i += 2;
            } else if (c == '"') {
                outNextIdx[0] = i + 1;
                return sb.toString();
            } else {
                sb.append(c);
                i++;
            }
        }
        outNextIdx[0] = n;
        return sb.toString();
    }

    private static int skipNested(String json, int start) {
        char open = json.charAt(start);
        char close = open == '{' ? '}' : ']';
        int depth = 0;
        boolean inStr = false;
        for (int i = start; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '"' && (i == 0 || json.charAt(i - 1) != '\\')) {
                inStr = !inStr;
            } else if (!inStr) {
                if (c == open) depth++;
                else if (c == close) {
                    depth--;
                    if (depth == 0) return i + 1;
                }
            }
        }
        return json.length();
    }

    private static final class CaomRow {
        String obsCollection;
        String targetName;
        double ra;
        double dec;
        double tExptime;
        double tMin;
        double tMax;
        String obsId;
        String dataUrl;
    }

    private static final class TicRow {
        String id;
        double ra;
        double dec;
        double tmag;
    }

    private static final class TargetAccumulator {
        final String targetName;
        final double ra;
        final double dec;
        Double tmag;
        boolean ticOnly = false;
        final Map<String, Integer> missionCounts = new LinkedHashMap<>();
        final List<String> obsIds = new ArrayList<>();
        final List<String> dataUrls = new ArrayList<>();
        double baselineDays = 0.0;
        double minCadenceSec = Double.POSITIVE_INFINITY;

        TargetAccumulator(String targetName, double ra, double dec) {
            this.targetName = targetName;
            this.ra = ra;
            this.dec = dec;
        }

        void addCaomRow(CaomRow r) {
            missionCounts.merge(r.obsCollection, 1, Integer::sum);
            if (!r.obsId.isBlank() && !obsIds.contains(r.obsId)) {
                obsIds.add(r.obsId);
            }
            if (!r.dataUrl.isBlank() && !dataUrls.contains(r.dataUrl)) {
                dataUrls.add(r.dataUrl);
            }
            if (Double.isFinite(r.tMin) && Double.isFinite(r.tMax) && r.tMax > r.tMin) {
                baselineDays += (r.tMax - r.tMin);
            }
            if (Double.isFinite(r.tExptime) && r.tExptime > 0) {
                minCadenceSec = Math.min(minCadenceSec, r.tExptime);
            }
        }

        String primaryMission() {
            return missionCounts.entrySet().stream()
                    .max(Map.Entry.comparingByValue())
                    .map(Map.Entry::getKey)
                    .orElse("TESS");
        }
    }
}
