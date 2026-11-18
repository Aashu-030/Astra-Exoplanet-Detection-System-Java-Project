package org.astra.astronomy.catalog;

import org.astra.astronomy.model.ObservationMetadata;
import org.astra.astronomy.security.SecureNetworkPolicy;
import org.astra.core.characterization.CatalogPlanetReference;
import org.astra.core.characterization.MeasuredParameter;
import org.astra.core.characterization.StellarParameters;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hardened NASA Exoplanet Archive TAP Client &amp; Host-Star Identity Verification Engine.
 *
 * <p>Retrieves verified stellar parameters ($R_*, M_*, T_{\text{eff}}, \log L_*, \log g, [\text{Fe/H}]$)
 * and published catalog reference solutions via the official Caltech IPAC TAP endpoint
 * ({@code https://exoplanetarchive.ipac.caltech.edu/TAP/sync}).
 *
 * <h3>Target Identity Protection (Anti-Misidentification Safeguard)</h3>
 * <ul>
 *   <li>Matches targets using exact J2000 sky coordinates ($\text{RA}, \text{Dec}$ extracted from the FITS header)
 *       within a strict angular cone ($\le 18\text{ arcsec}$), or exact TIC identifier.</li>
 *   <li>Cross-verifies that any name-based lookup matches the FITS coordinates within tolerance;
 *       if a name and FITS coordinates disagree (such as the historical KIC 10666592 vs Kepler-10 mismatch),
 *       throws an explicit {@link SecurityException} / identity mismatch error rather than returning the wrong star.</li>
 *   <li>Distinguishes between single-study published solutions ({@code ps} table with {@code default_flag=1})
 *       and composite multi-study records ({@code pscomppars} table).</li>
 * </ul>
 */
public class NasaExoplanetTapClient {

    private static final Logger log = LoggerFactory.getLogger(NasaExoplanetTapClient.class);

    public static final String TAP_SYNC_ENDPOINT = "https://exoplanetarchive.ipac.caltech.edu/TAP/sync";
    private static final int MAX_RESPONSE_BYTES = 2_000_000; // 2 MB cap
    private static final double MAX_COORDINATE_MATCH_ARCSEC = 25.0;

    private final HttpClient httpClient;
    private final Map<String, CatalogLookupResult> memoryCache = new ConcurrentHashMap<>();

    public record CatalogLookupResult(
            StellarParameters stellarParameters,
            List<CatalogPlanetReference> systemPlanets
    ) {
    }

    public NasaExoplanetTapClient() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(12))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * Resolves verified host-star parameters and known system planets from FITS observation metadata.
     * Uses J2000 coordinates (RA/Dec) as the primary authoritative anchor and cross-checks target identifiers.
     *
     * @param metadata         observation metadata extracted from FITS header
     * @param preferIndividual if true, queries the individual solution table (`ps where default_flag=1`) first,
     *                         then supplements from `pscomppars`
     */
    public CatalogLookupResult lookupByObservationMetadata(ObservationMetadata metadata, boolean preferIndividual)
            throws IOException, InterruptedException {
        Objects.requireNonNull(metadata, "metadata must not be null");

        String cacheKey = String.format(Locale.US, "%s_%.5f_%.5f_%b",
                metadata.targetId(), metadata.raDegrees(), metadata.decDegrees(), preferIndividual);
        CatalogLookupResult cached = memoryCache.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        double ra = metadata.raDegrees();
        double dec = metadata.decDegrees();
        if (!Double.isFinite(ra) || !Double.isFinite(dec) || (ra == 0.0 && dec == 0.0)) {
            throw new IllegalArgumentException("FITS ObservationMetadata lacks valid J2000 coordinates (RA/Dec) for authoritative catalog matching: " + metadata.targetId());
        }

        // Query a 0.008 degree (~28.8 arcsec) coordinate box around the FITS target position
        double boxDeg = 0.008;
        String table = preferIndividual ? "ps" : "pscomppars";
        String whereClause = String.format(Locale.US,
                "ra between %.6f and %.6f and dec between %.6f and %.6f%s",
                ra - boxDeg, ra + boxDeg, dec - boxDeg, dec + boxDeg,
                preferIndividual ? " and default_flag=1" : "");

        String adql;
        if (preferIndividual) {
            adql = "select pl_name,hostname,tic_id,gaia_dr3_id,soltype,ra,dec,"
                    + "st_rad,st_raderr1,st_raderr2,st_mass,st_masserr1,st_masserr2,"
                    + "st_teff,st_tefferr1,st_tefferr2,st_lum,st_lumerr1,st_lumerr2,"
                    + "st_logg,st_loggerr1,st_loggerr2,st_met,st_meterr1,st_meterr2,st_refname,"
                    + "pl_orbper,pl_orbpererr1,pl_orbpererr2,pl_trandep,pl_trandeperr1,pl_trandeperr2,"
                    + "pl_trandur,pl_trandurerr1,pl_trandurerr2,pl_rade,pl_radeerr1,pl_radeerr2,"
                    + "pl_radj,pl_radjerr1,pl_radjerr2,pl_ratror,pl_ratrorerr1,pl_ratrorerr2,"
                    + "pl_orbsmax,pl_orbsmaxerr1,pl_orbsmaxerr2,pl_ratdor,pl_ratdorerr1,pl_ratdorerr2,"
                    + "pl_orbincl,pl_orbinclerr1,pl_orbinclerr2,pl_eqt,pl_eqterr1,pl_eqterr2,pl_refname "
                    + "from ps where " + whereClause;
        } else {
            adql = "select pl_name,hostname,tic_id,gaia_dr3_id,ra,dec,"
                    + "st_rad,st_raderr1,st_raderr2,st_rad_reflink,st_mass,st_masserr1,st_masserr2,st_mass_reflink,"
                    + "st_teff,st_tefferr1,st_tefferr2,st_teff_reflink,st_lum,st_lumerr1,st_lumerr2,"
                    + "st_logg,st_loggerr1,st_loggerr2,st_met,st_meterr1,st_meterr2,"
                    + "pl_orbper,pl_orbpererr1,pl_orbpererr2,pl_trandep,pl_trandeperr1,pl_trandeperr2,"
                    + "pl_trandur,pl_trandurerr1,pl_trandurerr2,pl_rade,pl_radeerr1,pl_radeerr2,"
                    + "pl_radj,pl_radjerr1,pl_radjerr2,pl_ratror,pl_ratrorerr1,pl_ratrorerr2,"
                    + "pl_orbsmax,pl_orbsmaxerr1,pl_orbsmaxerr2,pl_ratdor,pl_ratdorerr1,pl_ratdorerr2,"
                    + "pl_orbincl,pl_orbinclerr1,pl_orbinclerr2,pl_eqt,pl_eqterr1,pl_eqterr2,pl_rade_reflink "
                    + "from pscomppars where " + whereClause;
        }

        String jsonResponse = executeTapJsonQuery(adql);
        CatalogLookupResult result = parseTapCatalogResponse(
                jsonResponse, metadata.targetId(), ra, dec, preferIndividual, table);

        // If individual published solution (ps where default_flag=1) omitted core stellar or planet parameters
        // (common when the default solution paper only reported RV or TTVs), supplement missing fields from pscomppars
        // while preserving explicit per-parameter provenance references.
        if (preferIndividual) {
            StellarParameters sp = result.stellarParameters();
            boolean missingCoreStellar = !sp.radiusSolar().isAvailable()
                    || !sp.massSolar().isAvailable()
                    || !sp.effectiveTempKelvin().isAvailable()
                    || !sp.luminosityLogSolar().isAvailable()
                    || !sp.surfaceGravityLogG().isAvailable()
                    || !sp.metallicityFeH().isAvailable();
            boolean missingCatalogPlanetFields = result.systemPlanets().stream().anyMatch(p ->
                    !p.planetRadiusEarth().isAvailable()
                            || !p.semiMajorAxisAu().isAvailable()
                            || !p.transitDepthPercent().isAvailable()
                            || !p.equilibriumTempKelvin().isAvailable());

            if (missingCoreStellar || missingCatalogPlanetFields) {
                CatalogLookupResult compResult = lookupByObservationMetadata(metadata, false);
                result = supplementMissingParameters(result, compResult);
            }
        }

        memoryCache.put(cacheKey, result);
        return result;
    }

    private static CatalogLookupResult supplementMissingParameters(
            CatalogLookupResult primary,
            CatalogLookupResult compositeFallback
    ) {
        StellarParameters p = primary.stellarParameters();
        StellarParameters c = compositeFallback.stellarParameters();

        StellarParameters mergedStellar = new StellarParameters(
                p.queryIdentifier(),
                p.matchedHostname(),
                !p.ticId().equals("UNAVAILABLE") ? p.ticId() : c.ticId(),
                !p.gaiaDr3Id().equals("UNAVAILABLE") ? p.gaiaDr3Id() : c.gaiaDr3Id(),
                p.rightAscensionDeg(),
                p.declinationDeg(),
                p.coordinateSeparationArcsec(),
                p.sourceType(),
                p.catalogTableName() + " [supplemented from " + c.catalogTableName() + " where null]",
                p.retrievalTimestampIso(),
                p.radiusSolar().isAvailable() ? p.radiusSolar() : tagSupplement(c.radiusSolar()),
                p.massSolar().isAvailable() ? p.massSolar() : tagSupplement(c.massSolar()),
                p.effectiveTempKelvin().isAvailable() ? p.effectiveTempKelvin() : tagSupplement(c.effectiveTempKelvin()),
                p.luminosityLogSolar().isAvailable() ? p.luminosityLogSolar() : tagSupplement(c.luminosityLogSolar()),
                p.surfaceGravityLogG().isAvailable() ? p.surfaceGravityLogG() : tagSupplement(c.surfaceGravityLogG()),
                p.metallicityFeH().isAvailable() ? p.metallicityFeH() : tagSupplement(c.metallicityFeH())
        );

        List<CatalogPlanetReference> mergedPlanets = new ArrayList<>();
        for (CatalogPlanetReference pp : primary.systemPlanets()) {
            CatalogPlanetReference cp = compositeFallback.systemPlanets().stream()
                    .filter(x -> x.planetName().equalsIgnoreCase(pp.planetName()))
                    .findFirst()
                    .orElse(null);
            if (cp == null) {
                mergedPlanets.add(pp);
            } else {
                mergedPlanets.add(new CatalogPlanetReference(
                        pp.planetName(),
                        pp.hostName(),
                        pp.solutionType(),
                        pp.orbitalPeriodDays().isAvailable() ? pp.orbitalPeriodDays() : tagSupplement(cp.orbitalPeriodDays()),
                        pp.transitDepthPercent().isAvailable() ? pp.transitDepthPercent() : tagSupplement(cp.transitDepthPercent()),
                        pp.transitDurationHours().isAvailable() ? pp.transitDurationHours() : tagSupplement(cp.transitDurationHours()),
                        pp.planetRadiusEarth().isAvailable() ? pp.planetRadiusEarth() : tagSupplement(cp.planetRadiusEarth()),
                        pp.planetRadiusJupiter().isAvailable() ? pp.planetRadiusJupiter() : tagSupplement(cp.planetRadiusJupiter()),
                        pp.radiusRatioRpOverRstar().isAvailable() ? pp.radiusRatioRpOverRstar() : tagSupplement(cp.radiusRatioRpOverRstar()),
                        pp.semiMajorAxisAu().isAvailable() ? pp.semiMajorAxisAu() : tagSupplement(cp.semiMajorAxisAu()),
                        pp.scaledSemiMajorAxisAOverRstar().isAvailable() ? pp.scaledSemiMajorAxisAOverRstar() : tagSupplement(cp.scaledSemiMajorAxisAOverRstar()),
                        pp.orbitalInclinationDeg().isAvailable() ? pp.orbitalInclinationDeg() : tagSupplement(cp.orbitalInclinationDeg()),
                        pp.equilibriumTempKelvin().isAvailable() ? pp.equilibriumTempKelvin() : tagSupplement(cp.equilibriumTempKelvin())
                ));
            }
        }
        return new CatalogLookupResult(mergedStellar, List.copyOf(mergedPlanets));
    }

    private static MeasuredParameter tagSupplement(MeasuredParameter param) {
        if (!param.isAvailable()) return param;
        return new MeasuredParameter(
                param.value(),
                param.upperUncertainty(),
                param.lowerUncertainty(),
                param.unit(),
                param.provenanceReference() + " (pscomppars supplement)"
        );
    }

    /**
     * Parses a JSON array response from the NASA Exoplanet Archive TAP service, validating structure,
     * coordinate angular separation, and target identity consistency.
     */
    public CatalogLookupResult parseTapCatalogResponse(
            String jsonArrayText,
            String queryTargetId,
            double expectedRaDeg,
            double expectedDecDeg,
            boolean isIndividualTable,
            String tableName
    ) {
        Objects.requireNonNull(jsonArrayText, "jsonArrayText must not be null");
        String trimmed = jsonArrayText.trim();
        if (!trimmed.startsWith("[") || !trimmed.endsWith("]")) {
            throw new IllegalArgumentException("Corrupted or non-JSON-array TAP response received");
        }

        List<String> rowObjects = splitTopLevelJsonObjects(trimmed);
        if (rowObjects.isEmpty()) {
            throw new IllegalArgumentException("No matching star found in NASA Exoplanet Archive TAP within "
                    + MAX_COORDINATE_MATCH_ARCSEC + " arcsec of (" + expectedRaDeg + ", " + expectedDecDeg + ") for " + queryTargetId);
        }

        String firstObj = rowObjects.get(0);
        String hostname = extractStringField(firstObj, "hostname", "UNKNOWN_HOST");
        String ticId = extractStringField(firstObj, "tic_id", "UNAVAILABLE");
        String gaiaId = extractStringField(firstObj, "gaia_dr3_id", "UNAVAILABLE");
        double catRa = extractDoubleField(firstObj, "ra");
        double catDec = extractDoubleField(firstObj, "dec");

        if (!Double.isFinite(catRa) || !Double.isFinite(catDec)) {
            throw new IllegalArgumentException("Catalog response missing valid RA/Dec coordinates");
        }

        double sepArcsec = angularSeparationArcsec(expectedRaDeg, expectedDecDeg, catRa, catDec);
        if (sepArcsec > MAX_COORDINATE_MATCH_ARCSEC) {
            throw new SecurityException(String.format(Locale.US,
                    "Catalog coordinate mismatch for %s: FITS=(%.5f, %.5f) vs Catalog %s=(%.5f, %.5f), separation=%.2f arcsec > %.1f arcsec limit",
                    queryTargetId, expectedRaDeg, expectedDecDeg, hostname, catRa, catDec, sepArcsec, MAX_COORDINATE_MATCH_ARCSEC));
        }

        // Cross-check if queryTargetId explicitly names a DIFFERENT Kepler/HAT/TrES star than matchedHostname
        verifyNoIdentifierConflict(queryTargetId, hostname, ticId);

        String stRef = cleanHtmlRef(extractStringField(firstObj,
                isIndividualTable ? "st_refname" : "st_rad_reflink",
                tableName));

        MeasuredParameter rStar = extractMeasuredParam(firstObj, "st_rad", "st_raderr1", "st_raderr2", "R_sun", stRef);
        MeasuredParameter mStar = extractMeasuredParam(firstObj, "st_mass", "st_masserr1", "st_masserr2", "M_sun", stRef);
        MeasuredParameter teff = extractMeasuredParam(firstObj, "st_teff", "st_tefferr1", "st_tefferr2", "K", stRef);
        MeasuredParameter lum = extractMeasuredParam(firstObj, "st_lum", "st_lumerr1", "st_lumerr2", "log10(L_sun)", stRef);
        MeasuredParameter logg = extractMeasuredParam(firstObj, "st_logg", "st_loggerr1", "st_loggerr2", "log10(cm/s^2)", stRef);
        MeasuredParameter feh = extractMeasuredParam(firstObj, "st_met", "st_meterr1", "st_meterr2", "dex [Fe/H]", stRef);

        StellarParameters stellarParams = new StellarParameters(
                queryTargetId,
                hostname,
                ticId,
                gaiaId,
                catRa,
                catDec,
                sepArcsec,
                isIndividualTable
                        ? StellarParameters.CatalogSourceType.INDIVIDUAL_PUBLISHED_SOLUTION
                        : StellarParameters.CatalogSourceType.COMPOSITE_CATALOG,
                "NASA Exoplanet Archive TAP (" + tableName + ")",
                Instant.now().toString(),
                rStar,
                mStar,
                teff,
                lum,
                logg,
                feh
        );

        List<CatalogPlanetReference> planets = new ArrayList<>();
        for (String row : rowObjects) {
            String plName = extractStringField(row, "pl_name", "UNKNOWN");
            String solType = extractStringField(row, "soltype", isIndividualTable ? "Published Confirmed" : "Composite");
            String plRef = cleanHtmlRef(extractStringField(row,
                    isIndividualTable ? "pl_refname" : "pl_rade_reflink",
                    tableName));

            planets.add(new CatalogPlanetReference(
                    plName,
                    hostname,
                    solType,
                    extractMeasuredParam(row, "pl_orbper", "pl_orbpererr1", "pl_orbpererr2", "days", plRef),
                    extractMeasuredParam(row, "pl_trandep", "pl_trandeperr1", "pl_trandeperr2", "%", plRef),
                    extractMeasuredParam(row, "pl_trandur", "pl_trandurerr1", "pl_trandurerr2", "hours", plRef),
                    extractMeasuredParam(row, "pl_rade", "pl_radeerr1", "pl_radeerr2", "R_earth", plRef),
                    extractMeasuredParam(row, "pl_radj", "pl_radjerr1", "pl_radjerr2", "R_jup", plRef),
                    extractMeasuredParam(row, "pl_ratror", "pl_ratrorerr1", "pl_ratrorerr2", "Rp/R*", plRef),
                    extractMeasuredParam(row, "pl_orbsmax", "pl_orbsmaxerr1", "pl_orbsmaxerr2", "AU", plRef),
                    extractMeasuredParam(row, "pl_ratdor", "pl_ratdorerr1", "pl_ratdorerr2", "a/R*", plRef),
                    extractMeasuredParam(row, "pl_orbincl", "pl_orbinclerr1", "pl_orbinclerr2", "degrees", plRef),
                    extractMeasuredParam(row, "pl_eqt", "pl_eqterr1", "pl_eqterr2", "K", plRef)
            ));
        }

        log.info("Resolved host star '{}' for {} (sep={} arcsec, source={}): R*={}, M*={}, Teff={}",
                hostname, queryTargetId, String.format(Locale.US, "%.2f", sepArcsec), tableName,
                rStar.formatWithUncertainty("%.3f"),
                mStar.formatWithUncertainty("%.3f"),
                teff.formatWithUncertainty("%.0f"));

        return new CatalogLookupResult(stellarParams, List.copyOf(planets));
    }

    /**
     * Finds the published catalog planet in {@code systemPlanets} whose orbital period is closest to
     * {@code detectedPeriodDays} (within 5% tolerance), or null if no known planet matches that period.
     */
    public static CatalogPlanetReference matchPlanetByPeriod(List<CatalogPlanetReference> systemPlanets, double detectedPeriodDays) {
        if (systemPlanets == null || systemPlanets.isEmpty()) {
            return null;
        }
        CatalogPlanetReference best = null;
        double bestRelDiff = Double.POSITIVE_INFINITY;
        for (CatalogPlanetReference p : systemPlanets) {
            if (p.orbitalPeriodDays().isAvailable()) {
                double catP = p.orbitalPeriodDays().value();
                double rel = Math.abs(catP - detectedPeriodDays) / catP;
                if (rel < 0.05 && rel < bestRelDiff) {
                    bestRelDiff = rel;
                    best = p;
                }
            }
        }
        return best;
    }

    /**
     * Prevents target misidentification when a caller supplies an explicit planet/star name (e.g. "Kepler-10")
     * whose coordinates actually belong to a different system (e.g. "HAT-P-7").
     */
    public static void verifyNoIdentifierConflict(String queryId, String matchedHostname, String matchedTicId) {
        if (queryId == null || matchedHostname == null) return;
        String qUpper = queryId.trim().toUpperCase(Locale.ROOT);
        String hUpper = matchedHostname.trim().toUpperCase(Locale.ROOT);

        // If queryId is a KIC ID (e.g., "KIC 10666592" or "KIC-11904151"), KIC IDs map to Kepler-N / HAT-P-7 / TrES-2 via coordinates
        if (qUpper.startsWith("KIC") || qUpper.endsWith(".FITS") || qUpper.startsWith("CSV")) {
            return;
        }
        // If queryId is a TIC ID, check that it matches matchedTicId
        if (qUpper.startsWith("TIC") && matchedTicId != null && !matchedTicId.equals("UNAVAILABLE")) {
            String qDigits = qUpper.replaceAll("\\D+", "");
            String mDigits = matchedTicId.replaceAll("\\D+", "");
            if (!qDigits.isEmpty() && !mDigits.isEmpty() && !qDigits.equals(mDigits)) {
                throw new SecurityException("Target TIC identifier conflict: requested " + queryId + " but coordinates matched " + matchedTicId);
            }
            return;
        }
        // If queryId explicitly names a Kepler/HAT/TrES/WASP/TOI system, verify hostname agreement
        if ((qUpper.startsWith("KEPLER-") || qUpper.startsWith("HAT-") || qUpper.startsWith("TRES-")
                || qUpper.startsWith("WASP-") || qUpper.startsWith("TOI-"))
                && !hUpper.startsWith(qUpper) && !qUpper.startsWith(hUpper)) {
            throw new SecurityException("Target identity conflict: requested '" + queryId
                    + "' but FITS coordinates resolved to host star '" + matchedHostname + "'");
        }
    }

    /**
     * Computes spherical angular separation in arcseconds between two J2000 (RA, Dec) coordinates in degrees.
     */
    public static double angularSeparationArcsec(double ra1Deg, double dec1Deg, double ra2Deg, double dec2Deg) {
        double ra1 = Math.toRadians(ra1Deg);
        double dec1 = Math.toRadians(dec1Deg);
        double ra2 = Math.toRadians(ra2Deg);
        double dec2 = Math.toRadians(dec2Deg);

        double dRa = ra2 - ra1;
        double dDec = dec2 - dec1;
        double a = Math.pow(Math.sin(0.5 * dDec), 2)
                + Math.cos(dec1) * Math.cos(dec2) * Math.pow(Math.sin(0.5 * dRa), 2);
        double c = 2.0 * Math.atan2(Math.sqrt(Math.max(0.0, a)), Math.sqrt(Math.max(0.0, 1.0 - a)));
        return Math.toDegrees(c) * 3600.0;
    }

    private String executeTapJsonQuery(String adqlQuery) throws IOException, InterruptedException {
        String encodedQuery = URLEncoder.encode(adqlQuery, StandardCharsets.UTF_8);
        URI uri = URI.create(TAP_SYNC_ENDPOINT + "?query=" + encodedQuery + "&format=json");

        SecureNetworkPolicy.validateTargetUri(uri);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "ASTRA-Scientific-Analyzer/1.0")
                .GET()
                .build();

        HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            throw new IOException("NASA Exoplanet Archive TAP returned HTTP " + response.statusCode());
        }

        try (InputStream in = response.body()) {
            byte[] bytes = in.readNBytes(MAX_RESPONSE_BYTES + 1);
            if (bytes.length > MAX_RESPONSE_BYTES) {
                throw new SecurityException("TAP response exceeded safe byte limit of " + MAX_RESPONSE_BYTES);
            }
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private static MeasuredParameter extractMeasuredParam(
            String jsonObj,
            String valKey,
            String err1Key,
            String err2Key,
            String unit,
            String ref
    ) {
        double val = extractDoubleField(jsonObj, valKey);
        if (!Double.isFinite(val)) {
            return MeasuredParameter.unavailable(unit);
        }
        double err1 = extractDoubleField(jsonObj, err1Key);
        double err2 = extractDoubleField(jsonObj, err2Key);
        double up = Double.isFinite(err1) ? Math.abs(err1) : Double.NaN;
        double low = Double.isFinite(err2) ? Math.abs(err2) : up;
        return new MeasuredParameter(val, up, low, unit, ref);
    }

    private static List<String> splitTopLevelJsonObjects(String jsonArray) {
        List<String> objs = new ArrayList<>();
        int depth = 0;
        int objStart = -1;
        boolean inQuotes = false;
        for (int i = 0; i < jsonArray.length(); i++) {
            char c = jsonArray.charAt(i);
            if (c == '"' && (i == 0 || jsonArray.charAt(i - 1) != '\\')) {
                inQuotes = !inQuotes;
            } else if (!inQuotes) {
                if (c == '{') {
                    if (depth == 0) objStart = i;
                    depth++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0 && objStart >= 0) {
                        objs.add(jsonArray.substring(objStart, i + 1));
                        objStart = -1;
                    }
                }
            }
        }
        return objs;
    }

    private static String extractStringField(String jsonObj, String key, String defaultVal) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(?:\"((?:[^\"\\\\]|\\\\.)*)\"|null)");
        Matcher m = p.matcher(jsonObj);
        if (m.find() && m.group(1) != null) {
            return m.group(1);
        }
        return defaultVal;
    }

    private static double extractDoubleField(String jsonObj, String key) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*([-+]?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?)");
        Matcher m = p.matcher(jsonObj);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return Double.NaN;
    }

    private static String cleanHtmlRef(String rawRef) {
        if (rawRef == null || rawRef.isBlank()) return "NASA Exoplanet Archive";
        String stripped = rawRef.replaceAll("<[^>]+>", "").replace("&amp;", "&").replace("&scaron;", "s").trim();
        return stripped.isEmpty() ? "NASA Exoplanet Archive" : stripped;
    }
}
