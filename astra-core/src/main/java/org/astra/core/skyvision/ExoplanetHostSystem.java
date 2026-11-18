package org.astra.core.skyvision;

import java.util.List;
import java.util.Objects;

/**
 * Exoplanet-hosting stellar system matched positionally within a Sky Vision telescope image.
 * Groups all known cataloged exoplanets orbiting the same host star.
 */
public record ExoplanetHostSystem(
        String hostName,
        String ticId,
        String gaiaId,
        double raDeg,
        double decDeg,
        double stellarRadiusSolar,
        double stellarMassSolar,
        double stellarTeffK,
        double stellarDistancePc,
        double pixelX,
        double pixelY,
        boolean inImageBounds,
        double positionalUncertaintyArcsec,
        String matchConfidence,
        String matchNotes,
        List<CatalogExoplanet> planets
) {
    public ExoplanetHostSystem {
        Objects.requireNonNull(hostName, "hostName must not be null");
        planets = planets != null ? List.copyOf(planets) : List.of();
        raDeg = SkyCoordinate.normalizeRa(raDeg);
    }

    public int planetCount() {
        return planets.size();
    }
}
