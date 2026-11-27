package org.astra.astronomy.skyvision;

import org.astra.astronomy.security.SecureNetworkPolicy;
import org.astra.core.security.SecurePathValidator;
import org.astra.core.skyvision.CatalogExoplanet;
import org.astra.core.skyvision.ExoplanetHostSystem;
import org.astra.core.skyvision.PixelCoordinate;
import org.astra.core.skyvision.SkyFootprint;
import org.astra.core.skyvision.WcsSolution;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Large-scale NASA Exoplanet Archive TAP client and indexed local cache for Sky Vision.
 * Queries {@code pscomppars} (thousands of confirmed exoplanets) spatially with full
 * Right Ascension {@code 0/360} wraparound support, grouping multiple planets per host star.
 */
public class SkyVisionCatalogClient {

    private static final Logger log = LoggerFactory.getLogger(SkyVisionCatalogClient.class);

    public static final String TAP_SYNC_ENDPOINT = "https://exoplanetarchive.ipac.caltech.edu/TAP/sync";
    private static final int MAX_RESPONSE_BYTES = 12_000_000; // 12 MB ceiling for full-catalog TSV sync
    private static final String CACHE_FILE_NAME = "skyvision_pscomppars_cache.tsv";

    private static final String SELECT_COLUMNS =
            "pl_name,hostname,ra,dec,pl_rade,pl_radeerr1,pl_radeerr2,"
                    + "pl_bmasse,pl_bmasseerr1,pl_bmasseerr2,"
                    + "pl_orbper,pl_orbpererr1,pl_orbpererr2,"
                    + "pl_orbsmax,pl_orbsmaxerr1,pl_orbsmaxerr2,"
                    + "pl_eqt,discoverymethod,disc_year,pl_rade_reflink,"
                    + "st_rad,st_mass,st_teff,sy_dist,tic_id,gaia_dr3_id";

    private final HttpClient httpClient;
    private final Path cacheDir;
    private volatile List<CatalogRow> cachedFullCatalog;
    private volatile Instant cacheLoadedAt;

    public record CatalogPlanetRecord(
            CatalogExoplanet planet,
            String ticId,
            String gaiaId,
            double stellarRadiusSolar,
            double stellarMassSolar,
            double stellarTeffK,
            double stellarDistancePc
    ) {
    }

    public record CatalogQueryOutcome(
            List<ExoplanetHostSystem> hostSystems,
            int totalPlanetsInField,
            String sourceDescription,
            Instant retrievedAt
    ) {
    }

    private record CatalogRow(
            CatalogExoplanet planet,
            String ticId,
            String gaiaId,
            double stellarRadiusSolar,
            double stellarMassSolar,
            double stellarTeffK,
            double stellarDistancePc
    ) {
    }

    public SkyVisionCatalogClient() {
        this(Path.of(System.getProperty("user.home", "."), ".astra", "cache"));
    }

    public SkyVisionCatalogClient(Path cacheDir) {
        this.cacheDir = Objects.requireNonNull(cacheDir, "cacheDir must not be null");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * Queries NASA Exoplanet Archive TAP spatially for the given {@link SkyFootprint}
     * (or uses the local indexed cache when {@code useLocalCacheOnly} is true).
     */
    public CatalogQueryOutcome findExoplanetHostsInField(
            WcsSolution wcs,
            SkyFootprint footprint,
            double searchMarginDeg,
            boolean useLocalCacheIfAvailable
    ) throws IOException, InterruptedException {
        Objects.requireNonNull(wcs, "wcs must not be null");
        Objects.requireNonNull(footprint, "footprint must not be null");

        List<CatalogRow> candidateRows;
        String sourceDesc;
        Instant retrievedAt = Instant.now();

        if (useLocalCacheIfAvailable && loadLocalCacheIfPresent()) {
            candidateRows = filterRowsSpatially(cachedFullCatalog, footprint, searchMarginDeg);
            sourceDesc = "Local Indexed NASA Exoplanet Archive Cache (pscomppars, "
                    + cachedFullCatalog.size() + " records)";
            if (cacheLoadedAt != null) {
                retrievedAt = cacheLoadedAt;
            }
        } else {
            String where = buildSpatialWhereClause(footprint, searchMarginDeg);
            String adql = "select " + SELECT_COLUMNS + " from pscomppars where " + where;
            String tsv = executeTapTsvQuery(adql);
            candidateRows = parseTsvRows(tsv, retrievedAt);
            sourceDesc = "NASA Exoplanet Archive Live TAP (pscomppars)";
        }

        return groupAndProjectHosts(wcs, candidateRows, searchMarginDeg, sourceDesc, retrievedAt);
    }

    /**
     * Downloads the full {@code pscomppars} confirmed exoplanet catalog (5,700+ records)
     * from NASA Exoplanet Archive TAP and writes it to the local cache.
     */
    public int syncFullCatalogCache() throws IOException, InterruptedException {
        String adql = "select " + SELECT_COLUMNS + " from pscomppars where ra is not null and dec is not null";
        String tsv = executeTapTsvQuery(adql);
        Instant now = Instant.now();
        List<CatalogRow> rows = parseTsvRows(tsv, now);
        if (rows.isEmpty()) {
            throw new IOException("NASA TAP returned 0 rows during full catalog sync.");
        }

        Files.createDirectories(cacheDir);
        Path target = SecurePathValidator.resolveSecureChild(cacheDir, CACHE_FILE_NAME);
        Files.writeString(target, tsv, StandardCharsets.UTF_8);
        this.cachedFullCatalog = List.copyOf(rows);
        this.cacheLoadedAt = now;
        log.info("Synced {} exoplanet records from NASA Exoplanet Archive into {}", rows.size(), target);
        return rows.size();
    }

    public boolean loadLocalCacheIfPresent() {
        if (cachedFullCatalog != null && !cachedFullCatalog.isEmpty()) {
            return true;
        }
        try {
            Path target = SecurePathValidator.resolveSecureChild(cacheDir, CACHE_FILE_NAME);
            if (!Files.isRegularFile(target)) {
                return false;
            }
            SecurePathValidator.validateInputFile(target, MAX_RESPONSE_BYTES);
            Instant mtime = Files.getLastModifiedTime(target).toInstant();
            try (BufferedReader reader = Files.newBufferedReader(target, StandardCharsets.UTF_8)) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
                List<CatalogRow> rows = parseTsvRows(sb.toString(), mtime);
                if (!rows.isEmpty()) {
                    this.cachedFullCatalog = List.copyOf(rows);
                    this.cacheLoadedAt = mtime;
                    return true;
                }
            }
        } catch (Exception e) {
            log.warn("Failed to load local Sky Vision catalog cache: {}", e.getMessage());
        }
        return false;
    }

    public int getCachedRecordCount() {
        return cachedFullCatalog != null ? cachedFullCatalog.size() : 0;
    }

    public Instant getCacheLastSyncedAt() {
        return cacheLoadedAt;
    }

    /**
     * Returns all cataloged exoplanets from the local cache (or syncs from NASA TAP if {@code syncIfMissing} is true).
     */
    public List<CatalogPlanetRecord> getAllCatalogRecords(boolean syncIfMissing)
            throws IOException, InterruptedException {
        if (!loadLocalCacheIfPresent() && syncIfMissing) {
            syncFullCatalogCache();
        }
        List<CatalogRow> rows = cachedFullCatalog;
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<CatalogPlanetRecord> out = new ArrayList<>(rows.size());
        for (CatalogRow r : rows) {
            out.add(new CatalogPlanetRecord(
                    r.planet(), r.ticId(), r.gaiaId(),
                    r.stellarRadiusSolar(), r.stellarMassSolar(),
                    r.stellarTeffK(), r.stellarDistancePc()
            ));
        }
        return List.copyOf(out);
    }

    /**
     * Filters catalog records by text query (planet, host, TIC, Gaia, method) and optional physical bounds.
     */
    public static List<CatalogPlanetRecord> filterCatalogRecords(
            List<CatalogPlanetRecord> records,
            String query,
            String methodFilter,
            Double minRadiusEarth,
            Double maxRadiusEarth,
            Double minMassEarth,
            Double maxMassEarth,
            Double minPeriodDays,
            Double maxPeriodDays,
            Integer minYear,
            Integer maxYear,
            Double minTeqK,
            Double maxTeqK
    ) {
        if (records == null || records.isEmpty()) {
            return List.of();
        }
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String mf = (methodFilter == null || methodFilter.isBlank() || "All Methods".equalsIgnoreCase(methodFilter))
                ? "" : methodFilter.trim().toLowerCase(Locale.ROOT);

        List<CatalogPlanetRecord> out = new ArrayList<>();
        for (CatalogPlanetRecord rec : records) {
            CatalogExoplanet p = rec.planet();
            if (!q.isEmpty()) {
                boolean textMatch = p.planetName().toLowerCase(Locale.ROOT).contains(q)
                        || p.hostName().toLowerCase(Locale.ROOT).contains(q)
                        || (rec.ticId() != null && rec.ticId().toLowerCase(Locale.ROOT).contains(q))
                        || (rec.gaiaId() != null && rec.gaiaId().toLowerCase(Locale.ROOT).contains(q))
                        || (p.discoveryMethod() != null && p.discoveryMethod().toLowerCase(Locale.ROOT).contains(q));
                if (!textMatch) continue;
            }
            if (!mf.isEmpty() && (p.discoveryMethod() == null || !p.discoveryMethod().toLowerCase(Locale.ROOT).equals(mf))) {
                continue;
            }
            if (!inRange(p.planetRadiusEarth(), minRadiusEarth, maxRadiusEarth)) continue;
            if (!inRange(p.planetMassEarth(), minMassEarth, maxMassEarth)) continue;
            if (!inRange(p.orbitalPeriodDays(), minPeriodDays, maxPeriodDays)) continue;
            if (!inRange(p.equilibriumTempK(), minTeqK, maxTeqK)) continue;
            if (minYear != null && (p.discoveryYear() == null || p.discoveryYear() < minYear)) continue;
            if (maxYear != null && (p.discoveryYear() == null || p.discoveryYear() > maxYear)) continue;
            out.add(rec);
        }
        return out;
    }

    private static boolean inRange(double val, Double min, Double max) {
        if (min == null && max == null) return true;
        if (!Double.isFinite(val)) return false;
        if (min != null && val < min) return false;
        if (max != null && val > max) return false;
        return true;
    }

    static String buildSpatialWhereClause(SkyFootprint fp, double marginDeg) {
        double decMin = Math.max(-90.0, fp.minDecDeg() - marginDeg);
        double decMax = Math.min(90.0, fp.maxDecDeg() + marginDeg);

        // Near celestial poles, RA spans full [0, 360)
        if (Math.abs(fp.centerDecDeg()) + fp.radiusDeg() + marginDeg >= 88.0) {
            return String.format(Locale.US, "dec between %.6f and %.6f", decMin, decMax);
        }

        double cosDec = Math.max(0.1, Math.cos(Math.toRadians(fp.centerDecDeg())));
        double raPad = marginDeg / cosDec;
        double minRa = fp.minRaDeg() - raPad;
        double maxRa = fp.maxRaDeg() + raPad;

        if (fp.crossesRaZero() || minRa < 0.0 || maxRa >= 360.0) {
            double normMin = ((minRa % 360.0) + 360.0) % 360.0;
            double normMax = ((maxRa % 360.0) + 360.0) % 360.0;
            return String.format(Locale.US,
                    "(ra >= %.6f or ra <= %.6f) and dec between %.6f and %.6f",
                    normMin, normMax, decMin, decMax);
        }

        return String.format(Locale.US,
                "ra between %.6f and %.6f and dec between %.6f and %.6f",
                minRa, maxRa, decMin, decMax);
    }

    private List<CatalogRow> filterRowsSpatially(List<CatalogRow> allRows, SkyFootprint fp, double marginDeg) {
        double maxSepArcsec = (fp.radiusDeg() + marginDeg) * 3600.0;
        List<CatalogRow> matches = new ArrayList<>();
        for (CatalogRow row : allRows) {
            double sep = WcsSolution.angularSeparationArcsec(
                    fp.centerRaDeg(), fp.centerDecDeg(),
                    row.planet().raDeg(), row.planet().decDeg());
            if (sep <= maxSepArcsec) {
                matches.add(row);
            }
        }
        return matches;
    }

    static CatalogQueryOutcome groupAndProjectHosts(
            WcsSolution wcs,
            List<CatalogRow> rows,
            double marginDeg,
            String sourceDesc,
            Instant retrievedAt
    ) {
        Map<String, List<CatalogRow>> byHost = new LinkedHashMap<>();
        for (CatalogRow row : rows) {
            byHost.computeIfAbsent(row.planet().hostName(), k -> new ArrayList<>()).add(row);
        }

        double marginPx = marginDeg * 3600.0 / Math.max(0.01, wcs.computeFootprint().pixelScaleArcsecPerPx());
        List<ExoplanetHostSystem> systems = new ArrayList<>();
        int totalPlanets = 0;

        for (Map.Entry<String, List<CatalogRow>> entry : byHost.entrySet()) {
            List<CatalogRow> hostRows = entry.getValue();
            CatalogRow rep = hostRows.get(0);
            double ra = rep.planet().raDeg();
            double dec = rep.planet().decDeg();

            PixelCoordinate px;
            try {
                px = wcs.skyToPixel(ra, dec);
            } catch (IllegalArgumentException e) {
                continue;
            }

            boolean strictBounds = px.isWithinBounds(wcs.imageWidth(), wcs.imageHeight(), 0.0);
            boolean nearBounds = px.isWithinBounds(wcs.imageWidth(), wcs.imageHeight(), Math.min(25.0, marginPx));
            if (!strictBounds && !nearBounds) {
                continue;
            }

            List<CatalogExoplanet> planets = hostRows.stream()
                    .map(CatalogRow::planet)
                    .sorted(Comparator.comparing(CatalogExoplanet::planetName))
                    .toList();
            totalPlanets += planets.size();

            String confidence = strictBounds ? "IN_FIELD_CATALOG_MATCH" : "EDGE_MARGIN_MATCH";
            String notes = strictBounds
                    ? "Positional catalog match inside image footprint (WCS provenance: " + wcs.provenance()
                            + "). Single-image match does not imply resolved planet or active transit."
                    : "Host lies just outside image boundary within search margin; verify edge cropping.";

            systems.add(new ExoplanetHostSystem(
                    entry.getKey(),
                    rep.ticId(),
                    rep.gaiaId(),
                    ra,
                    dec,
                    rep.stellarRadiusSolar(),
                    rep.stellarMassSolar(),
                    rep.stellarTeffK(),
                    rep.stellarDistancePc(),
                    px.x(),
                    px.y(),
                    strictBounds,
                    1.5, // Nominal archival astrometric + epoch proper-motion tolerance (arcsec)
                    confidence,
                    notes,
                    planets
            ));
        }

        systems.sort(Comparator
                .comparing(ExoplanetHostSystem::inImageBounds).reversed()
                .thenComparing(Comparator.comparingInt(ExoplanetHostSystem::planetCount).reversed())
                .thenComparing(ExoplanetHostSystem::hostName));

        return new CatalogQueryOutcome(systems, totalPlanets, sourceDesc, retrievedAt);
    }

    private String executeTapTsvQuery(String adql) throws IOException, InterruptedException {
        String encodedQuery = URLEncoder.encode(adql, StandardCharsets.UTF_8);
        String urlStr = TAP_SYNC_ENDPOINT + "?query=" + encodedQuery + "&format=tsv";
        URI uri = SecureNetworkPolicy.validateTargetUri(URI.create(urlStr));

        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "text/tab-separated-values, text/plain")
                .header("User-Agent", "ASTRA-SkyVision/1.0")
                .GET()
                .build();

        HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            throw new IOException("NASA Exoplanet Archive TAP returned HTTP " + response.statusCode());
        }
        try (InputStream in = response.body()) {
            byte[] bytes = in.readNBytes(MAX_RESPONSE_BYTES);
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    static List<CatalogRow> parseTsvRows(String tsv, Instant retrievedAt) {
        List<CatalogRow> rows = new ArrayList<>();
        if (tsv == null || tsv.isBlank()) {
            return rows;
        }
        String[] lines = tsv.split("\\r?\\n");
        if (lines.length < 2) {
            return rows;
        }
        String[] headers = lines[0].split("\t", -1);
        Map<String, Integer> colIdx = new LinkedHashMap<>();
        for (int i = 0; i < headers.length; i++) {
            colIdx.put(headers[i].trim(), i);
        }

        for (int r = 1; r < lines.length; r++) {
            String line = lines[r];
            if (line.isBlank()) {
                continue;
            }
            String[] cols = line.split("\t", -1);
            String plName = getStr(cols, colIdx, "pl_name");
            String hostName = getStr(cols, colIdx, "hostname");
            double ra = getDbl(cols, colIdx, "ra");
            double dec = getDbl(cols, colIdx, "dec");
            if (plName == null || hostName == null || !Double.isFinite(ra) || !Double.isFinite(dec)) {
                continue;
            }

            double rErr = meanSymmetricErr(getDbl(cols, colIdx, "pl_radeerr1"), getDbl(cols, colIdx, "pl_radeerr2"));
            double mErr = meanSymmetricErr(getDbl(cols, colIdx, "pl_bmasseerr1"), getDbl(cols, colIdx, "pl_bmasseerr2"));
            double pErr = meanSymmetricErr(getDbl(cols, colIdx, "pl_orbpererr1"), getDbl(cols, colIdx, "pl_orbpererr2"));
            double aErr = meanSymmetricErr(getDbl(cols, colIdx, "pl_orbsmaxerr1"), getDbl(cols, colIdx, "pl_orbsmaxerr2"));

            Integer discYear = null;
            double dy = getDbl(cols, colIdx, "disc_year");
            if (Double.isFinite(dy)) {
                discYear = (int) Math.round(dy);
            }

            String refRaw = getStr(cols, colIdx, "pl_rade_reflink");
            String refClean = cleanHtmlRef(refRaw);

            CatalogExoplanet planet = new CatalogExoplanet(
                    plName,
                    hostName,
                    ra,
                    dec,
                    getDbl(cols, colIdx, "pl_rade"),
                    rErr,
                    getDbl(cols, colIdx, "pl_bmasse"),
                    mErr,
                    getDbl(cols, colIdx, "pl_orbper"),
                    pErr,
                    getDbl(cols, colIdx, "pl_orbsmax"),
                    aErr,
                    getDbl(cols, colIdx, "pl_eqt"),
                    getStr(cols, colIdx, "discoverymethod"),
                    discYear,
                    "Confirmed (NASA Exoplanet Archive)",
                    refClean,
                    "pscomppars",
                    retrievedAt
            );

            rows.add(new CatalogRow(
                    planet,
                    getStr(cols, colIdx, "tic_id"),
                    getStr(cols, colIdx, "gaia_dr3_id"),
                    getDbl(cols, colIdx, "st_rad"),
                    getDbl(cols, colIdx, "st_mass"),
                    getDbl(cols, colIdx, "st_teff"),
                    getDbl(cols, colIdx, "sy_dist")
            ));
        }
        return rows;
    }

    private static String getStr(String[] cols, Map<String, Integer> idx, String key) {
        Integer i = idx.get(key);
        if (i == null || i >= cols.length) {
            return null;
        }
        String v = cols[i].trim();
        return v.isEmpty() || "null".equalsIgnoreCase(v) ? null : v;
    }

    private static double getDbl(String[] cols, Map<String, Integer> idx, String key) {
        String s = getStr(cols, idx, key);
        if (s == null) {
            return Double.NaN;
        }
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static double meanSymmetricErr(double e1, double e2) {
        if (Double.isFinite(e1) && Double.isFinite(e2)) {
            return 0.5 * (Math.abs(e1) + Math.abs(e2));
        }
        if (Double.isFinite(e1)) return Math.abs(e1);
        if (Double.isFinite(e2)) return Math.abs(e2);
        return Double.NaN;
    }

    private static String cleanHtmlRef(String raw) {
        if (raw == null) {
            return "NASA Exoplanet Archive (pscomppars)";
        }
        String stripped = raw.replaceAll("<[^>]+>", "").trim();
        return stripped.isEmpty() ? "NASA Exoplanet Archive (pscomppars)" : stripped;
    }
}
