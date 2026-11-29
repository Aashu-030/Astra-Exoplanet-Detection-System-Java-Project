package org.astra.desktop.orbital;

import org.astra.astronomy.skyvision.SkyVisionCatalogClient;
import org.astra.core.skyvision.CatalogExoplanet;

import java.time.Instant;
import java.util.Objects;

/**
 * Unified immutable descriptor for a planetary body rendered or inspected in ASTRA ORBITAL.
 * Missing physical values are always kept as {@code Double.NaN} and never fabricated.
 */
public record OrbitalPlanetModel(
        String planetName,
        String hostName,
        double raDeg,
        double decDeg,
        double planetRadiusEarth,
        double planetRadiusErr,
        double planetMassEarth,
        double planetMassErr,
        double orbitalPeriodDays,
        double orbitalPeriodErr,
        double semiMajorAxisAu,
        double semiMajorAxisErr,
        double equilibriumTempK,
        String discoveryMethod,
        Integer discoveryYear,
        String confirmationStatus,
        String reference,
        String ticId,
        String gaiaId,
        double stellarRadiusSolar,
        double stellarMassSolar,
        double stellarTeffK,
        double stellarDistancePc,
        String provenance
) {
    public enum PlanetClass {
        LAVA_WORLD("Lava World (Artistic)"),
        ROCKY_TERRESTRIAL("Rocky Terrestrial (Artistic)"),
        SUPER_EARTH("Super-Earth (Artistic)"),
        SUB_NEPTUNE("Sub-Neptune (Artistic)"),
        NEPTUNE_LIKE("Neptune-like (Artistic)"),
        GAS_GIANT("Gas Giant (Artistic)"),
        HOT_GIANT("Hot Giant (Artistic)"),
        UNKNOWN_NEUTRAL("Unclassified / Neutral");

        private final String displayName;

        PlanetClass(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }
    }

    public OrbitalPlanetModel {
        Objects.requireNonNull(planetName, "planetName must not be null");
        hostName = hostName != null ? hostName : "Unknown Host";
        provenance = provenance != null ? provenance : "Cataloged";
    }

    /**
     * Classifies the planet strictly from finite physical parameters without inventing missing values.
     */
    public PlanetClass classify() {
        double r = planetRadiusEarth;
        double teq = equilibriumTempK;
        if (!Double.isFinite(r) || r <= 0) {
            if (Double.isFinite(planetMassEarth) && planetMassEarth > 0) {
                if (planetMassEarth > 60.0) {
                    return Double.isFinite(teq) && teq >= 1000.0 ? PlanetClass.HOT_GIANT : PlanetClass.GAS_GIANT;
                }
                if (planetMassEarth > 10.0) {
                    return PlanetClass.NEPTUNE_LIKE;
                }
                if (planetMassEarth > 2.5) {
                    return PlanetClass.SUPER_EARTH;
                }
                return Double.isFinite(teq) && teq >= 1200.0 ? PlanetClass.LAVA_WORLD : PlanetClass.ROCKY_TERRESTRIAL;
            }
            return PlanetClass.UNKNOWN_NEUTRAL;
        }
        if (r <= 1.6) {
            if (Double.isFinite(teq) && teq >= 1200.0) {
                return PlanetClass.LAVA_WORLD;
            }
            return PlanetClass.ROCKY_TERRESTRIAL;
        }
        if (r <= 2.2) {
            if (Double.isFinite(teq) && teq >= 1300.0) {
                return PlanetClass.LAVA_WORLD;
            }
            return PlanetClass.SUPER_EARTH;
        }
        if (r <= 3.8) {
            return PlanetClass.SUB_NEPTUNE;
        }
        if (r <= 6.5) {
            return PlanetClass.NEPTUNE_LIKE;
        }
        if (Double.isFinite(teq) && teq >= 1000.0) {
            return PlanetClass.HOT_GIANT;
        }
        return PlanetClass.GAS_GIANT;
    }

    public long seed() {
        long h = 1125899906842597L;
        String key = planetName + "|" + hostName;
        for (int i = 0; i < key.length(); i++) {
            h = 31L * h + key.charAt(i);
        }
        return h;
    }

    public static OrbitalPlanetModel fromCatalogRecord(SkyVisionCatalogClient.CatalogPlanetRecord rec) {
        CatalogExoplanet p = rec.planet();
        return new OrbitalPlanetModel(
                p.planetName(),
                p.hostName(),
                p.raDeg(),
                p.decDeg(),
                p.planetRadiusEarth(),
                p.planetRadiusErr(),
                p.planetMassEarth(),
                p.planetMassErr(),
                p.orbitalPeriodDays(),
                p.orbitalPeriodErr(),
                p.semiMajorAxisAu(),
                p.semiMajorAxisErr(),
                p.equilibriumTempK(),
                p.discoveryMethod(),
                p.discoveryYear(),
                p.confirmationStatus(),
                p.reference(),
                rec.ticId(),
                rec.gaiaId(),
                rec.stellarRadiusSolar(),
                rec.stellarMassSolar(),
                rec.stellarTeffK(),
                rec.stellarDistancePc(),
                "Cataloged"
        );
    }

    public static OrbitalPlanetModel fromCatalogExoplanet(CatalogExoplanet p, String ticId, String gaiaId,
                                                         double rStar, double mStar, double teff, double distPc) {
        return new OrbitalPlanetModel(
                p.planetName(), p.hostName(), p.raDeg(), p.decDeg(),
                p.planetRadiusEarth(), p.planetRadiusErr(),
                p.planetMassEarth(), p.planetMassErr(),
                p.orbitalPeriodDays(), p.orbitalPeriodErr(),
                p.semiMajorAxisAu(), p.semiMajorAxisErr(),
                p.equilibriumTempK(), p.discoveryMethod(), p.discoveryYear(),
                p.confirmationStatus(), p.reference(),
                ticId, gaiaId, rStar, mStar, teff, distPc, "Cataloged"
        );
    }

    public static OrbitalPlanetModel fromDetectedCandidate(String name, String host, double rpEarth,
                                                           double periodDays, double aAu, double teqK,
                                                           double rStarSolar, double mStarSolar, double teffK,
                                                           String provenance) {
        return new OrbitalPlanetModel(
                name, host, Double.NaN, Double.NaN,
                rpEarth, Double.NaN, Double.NaN, Double.NaN,
                periodDays, Double.NaN, aAu, Double.NaN,
                teqK, "Transit (ASTRA)", null, "Candidate",
                "ASTRA Transit Pipeline (" + Instant.now().toString().substring(0, 10) + ")",
                null, null, rStarSolar, mStarSolar, teffK, Double.NaN,
                provenance != null ? provenance : "Fitted"
        );
    }

    public static OrbitalPlanetModel earthReference() {
        return new OrbitalPlanetModel(
                "Earth (Reference)", "Sun", 0.0, 0.0,
                1.0, 0.0, 1.0, 0.0,
                365.256, 0.0, 1.0, 0.0,
                255.0, "Solar System Reference", null, "Reference",
                "IAU / NASA Solar System Fact Sheet",
                null, null, 1.0, 1.0, 5772.0, 0.0, "Measured"
        );
    }

    public static OrbitalPlanetModel jupiterReference() {
        return new OrbitalPlanetModel(
                "Jupiter (Reference)", "Sun", 0.0, 0.0,
                11.209, 0.0, 317.8, 0.0,
                4332.59, 0.0, 5.204, 0.0,
                110.0, "Solar System Reference", null, "Reference",
                "IAU / NASA Solar System Fact Sheet",
                null, null, 1.0, 1.0, 5772.0, 0.0, "Measured"
        );
    }
}
