package org.astra.desktop.orbital;

import org.astra.astronomy.skyvision.SkyVisionCatalogClient;
import org.astra.storage.DbConfig;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Unified astronomical search &amp; navigation service across local cataloged exoplanets
 * (~6,470 NASA Exoplanet Archive records) and PostgreSQL HORIZON {@code stellar_sources}
 * + {@code stellar_aliases} (Gaia DR3, TIC, KIC, EPIC, host names).
 */
public class GlobalAstronomicalSearchService {

    public record SearchResultItem(
            String displayName,
            String subtitle,
            String category,
            OrbitalPlanetModel planetModel,
            double raDeg,
            double decDeg
    ) {}

    private volatile List<SkyVisionCatalogClient.CatalogPlanetRecord> localCatalog = List.of();
    private final Deque<String> recentQueries = new ArrayDeque<>(12);
    private final Set<String> favorites = new LinkedHashSet<>();

    public void setLocalCatalog(List<SkyVisionCatalogClient.CatalogPlanetRecord> records) {
        this.localCatalog = records != null ? List.copyOf(records) : List.of();
    }

    public List<SkyVisionCatalogClient.CatalogPlanetRecord> getLocalCatalog() {
        return localCatalog;
    }

    public void recordRecentQuery(String q) {
        if (q == null || q.isBlank()) {
            return;
        }
        String trimmed = q.trim();
        recentQueries.remove(trimmed);
        recentQueries.addFirst(trimmed);
        while (recentQueries.size() > 10) {
            recentQueries.removeLast();
        }
    }

    public List<String> getRecentQueries() {
        return List.copyOf(recentQueries);
    }

    public synchronized void setFavorite(String planetName, boolean fav) {
        if (planetName == null || planetName.isBlank()) {
            return;
        }
        if (fav) {
            favorites.add(planetName);
        } else {
            favorites.remove(planetName);
        }
    }

    public synchronized boolean isFavorite(String planetName) {
        return planetName != null && favorites.contains(planetName);
    }

    public synchronized Set<String> getFavorites() {
        return Set.copyOf(favorites);
    }

    public synchronized void loadFavorites(Collection<String> names) {
        favorites.clear();
        if (names != null) {
            for (String n : names) {
                if (n != null && !n.isBlank()) {
                    favorites.add(n.trim());
                }
            }
        }
    }

    public Optional<OrbitalPlanetModel> findExactPlanet(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        String needle = name.trim().toLowerCase(Locale.ROOT);
        for (SkyVisionCatalogClient.CatalogPlanetRecord r : localCatalog) {
            if (r.planet().planetName().toLowerCase(Locale.ROOT).equals(needle)) {
                return Optional.of(OrbitalPlanetModel.fromCatalogRecord(r));
            }
        }
        return Optional.empty();
    }

    public List<OrbitalPlanetModel> findSiblingsByHost(String hostName) {
        if (hostName == null || hostName.isBlank()) {
            return List.of();
        }
        String needle = hostName.trim().toLowerCase(Locale.ROOT);
        List<OrbitalPlanetModel> out = new ArrayList<>();
        for (SkyVisionCatalogClient.CatalogPlanetRecord r : localCatalog) {
            if (r.planet().hostName().toLowerCase(Locale.ROOT).equals(needle)) {
                out.add(OrbitalPlanetModel.fromCatalogRecord(r));
            }
        }
        out.sort(Comparator.comparingDouble(p -> Double.isFinite(p.orbitalPeriodDays()) ? p.orbitalPeriodDays() : Double.MAX_VALUE));
        return out;
    }

    public CompletableFuture<List<SearchResultItem>> searchAsync(String query, int limit) {
        return CompletableFuture.supplyAsync(() -> searchSync(query, limit));
    }

    public List<SearchResultItem> searchSync(String query, int limit) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<SearchResultItem> exact = new ArrayList<>();
        List<SearchResultItem> prefix = new ArrayList<>();
        List<SearchResultItem> contains = new ArrayList<>();

        for (SkyVisionCatalogClient.CatalogPlanetRecord r : localCatalog) {
            String pName = r.planet().planetName();
            String hName = r.planet().hostName();
            String tic = r.ticId() != null ? r.ticId() : "";
            String gaia = r.gaiaId() != null ? r.gaiaId() : "";

            String pLow = pName.toLowerCase(Locale.ROOT);
            String hLow = hName.toLowerCase(Locale.ROOT);
            String ticLow = tic.toLowerCase(Locale.ROOT);
            String gaiaLow = gaia.toLowerCase(Locale.ROOT);

            boolean matched = pLow.contains(q) || hLow.contains(q) || ticLow.contains(q) || gaiaLow.contains(q);
            if (!matched) {
                continue;
            }
            OrbitalPlanetModel model = OrbitalPlanetModel.fromCatalogRecord(r);
            String sub = String.format(Locale.US, "Host: %s • %s%s",
                    hName,
                    Double.isFinite(r.planet().planetRadiusEarth())
                            ? String.format(Locale.US, "%.2f R⊕", r.planet().planetRadiusEarth())
                            : "R: N/A",
                    Double.isFinite(r.planet().orbitalPeriodDays())
                            ? String.format(Locale.US, " • P=%.2f d", r.planet().orbitalPeriodDays())
                            : "");
            SearchResultItem item = new SearchResultItem(pName, sub, "Exoplanet", model, r.planet().raDeg(), r.planet().decDeg());
            if (pLow.equals(q) || hLow.equals(q)) {
                exact.add(item);
            } else if (pLow.startsWith(q) || hLow.startsWith(q)) {
                prefix.add(item);
            } else {
                contains.add(item);
            }
            if (exact.size() + prefix.size() + contains.size() >= limit * 2) {
                break;
            }
        }

        List<SearchResultItem> merged = new ArrayList<>(limit);
        merged.addAll(exact);
        merged.addAll(prefix);
        merged.addAll(contains);

        if (merged.size() < limit) {
            queryPostgresAliases(q, limit - merged.size(), merged);
        }
        return merged.size() > limit ? merged.subList(0, limit) : merged;
    }

    private void queryPostgresAliases(String qLower, int remaining, List<SearchResultItem> out) {
        if (remaining <= 0) {
            return;
        }
        try {
            DbConfig cfg = DbConfig.fromEnvironment();
            if (!cfg.isConfigured()) {
                return;
            }
            String sql = """
                    SELECT s.canonical_name, s.source_type, s.ra_deg, s.dec_deg,
                           s.distance_pc, s.teff_k, s.radius_solar, s.mass_solar,
                           s.gaia_dr3_id, s.tic_id, s.known_planet_count
                    FROM stellar_sources s
                    WHERE LOWER(s.canonical_name) LIKE ?
                       OR LOWER(COALESCE(s.gaia_dr3_id, '')) LIKE ?
                       OR LOWER(COALESCE(s.tic_id, '')) LIKE ?
                       OR LOWER(COALESCE(s.kic_id, '')) LIKE ?
                       OR LOWER(COALESCE(s.epic_id, '')) LIKE ?
                    LIMIT ?
                    """;
            try (Connection conn = cfg.openConnection()) {
                conn.setReadOnly(true);
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setQueryTimeout(5);
                String pat = qLower + "%";
                for (int i = 1; i <= 5; i++) {
                    ps.setString(i, pat);
                }
                ps.setInt(6, remaining);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String cname = rs.getString("canonical_name");
                        double ra = rs.getDouble("ra_deg");
                        double dec = rs.getDouble("dec_deg");
                        double dist = rs.getObject("distance_pc") != null ? rs.getDouble("distance_pc") : Double.NaN;
                        double teff = rs.getObject("teff_k") != null ? rs.getDouble("teff_k") : Double.NaN;
                        double rStar = rs.getObject("radius_solar") != null ? rs.getDouble("radius_solar") : Double.NaN;
                        double mStar = rs.getObject("mass_solar") != null ? rs.getDouble("mass_solar") : Double.NaN;
                        String gaia = rs.getString("gaia_dr3_id");
                        String tic = rs.getString("tic_id");
                        int planets = rs.getInt("known_planet_count");

                        OrbitalPlanetModel starStub = new OrbitalPlanetModel(
                                cname + " (Host Star)", cname, ra, dec,
                                Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                                Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                                Double.NaN, "HORIZON Star Catalog", null,
                                planets > 0 ? "Confirmed Host (" + planets + ")" : "Stellar Target",
                                "PostgreSQL stellar_sources", tic, gaia, rStar, mStar, teff, dist, "Cataloged"
                        );
                        String sub = String.format(Locale.US, "RA %.3f° Dec %.3f°%s",
                                ra, dec, Double.isFinite(dist) ? String.format(Locale.US, " • %.1f pc", dist) : "");
                        out.add(new SearchResultItem(cname, sub, "HORIZON Star", starStub, ra, dec));
                    }
                }
                }
            }
        } catch (Exception ignored) {
            // Offline or DB unavailable: silently degrade to local catalog
        }
    }
}
