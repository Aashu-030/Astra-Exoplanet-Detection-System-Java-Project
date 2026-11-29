package org.astra.desktop.orbital;

import org.astra.astronomy.skyvision.SkyVisionCatalogClient;

import java.util.List;
import java.util.Optional;
import java.util.Random;

/**
 * Filtered Random World Discovery helper that works cleanly offline using the cached catalog.
 */
public final class RandomWorldDiscovery {

    public enum FilterPreset {
        ANY("Any World"),
        TERRESTRIAL("Rocky / Terrestrial (≤ 1.6 R⊕)"),
        SUPER_EARTH("Super-Earth (1.6–2.2 R⊕)"),
        GAS_GIANT("Gas Giant (> 6.5 R⊕)"),
        HOT_WORLD("Hot World (Teq ≥ 1000 K)"),
        HABITABLE_ZONE_TEMP("Temperate (200–330 K)");

        private final String label;

        FilterPreset(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private static final Random RNG = new Random();

    private RandomWorldDiscovery() {
    }

    public static Optional<OrbitalPlanetModel> pickRandom(List<SkyVisionCatalogClient.CatalogPlanetRecord> catalog,
                                                          FilterPreset filter) {
        if (catalog == null || catalog.isEmpty()) {
            return Optional.empty();
        }
        List<SkyVisionCatalogClient.CatalogPlanetRecord> filtered = catalog.stream()
                .filter(r -> matches(r, filter))
                .toList();
        if (filtered.isEmpty()) {
            filtered = catalog;
        }
        SkyVisionCatalogClient.CatalogPlanetRecord pick = filtered.get(RNG.nextInt(filtered.size()));
        return Optional.of(OrbitalPlanetModel.fromCatalogRecord(pick));
    }

    private static boolean matches(SkyVisionCatalogClient.CatalogPlanetRecord r, FilterPreset filter) {
        if (filter == null || filter == FilterPreset.ANY) {
            return true;
        }
        double re = r.planet().planetRadiusEarth();
        double teq = r.planet().equilibriumTempK();
        return switch (filter) {
            case TERRESTRIAL -> Double.isFinite(re) && re > 0 && re <= 1.6;
            case SUPER_EARTH -> Double.isFinite(re) && re > 1.6 && re <= 2.2;
            case GAS_GIANT -> Double.isFinite(re) && re > 6.5;
            case HOT_WORLD -> Double.isFinite(teq) && teq >= 1000.0;
            case HABITABLE_ZONE_TEMP -> Double.isFinite(teq) && teq >= 200.0 && teq <= 330.0;
            default -> true;
        };
    }
}
