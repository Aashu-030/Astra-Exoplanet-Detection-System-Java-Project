package org.astra.desktop.orbital;

import org.astra.astronomy.skyvision.SkyVisionCatalogClient;
import org.astra.core.skyvision.CatalogExoplanet;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class OrbitalPhase6DTest {

    @Test
    void classificationRespectsMissingValuesWithoutFabrication() {
        OrbitalPlanetModel unknown = new OrbitalPlanetModel(
                "Mystery-1 b", "Mystery-1", Double.NaN, Double.NaN,
                Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                Double.NaN, null, null, null, null, null, null,
                Double.NaN, Double.NaN, Double.NaN, Double.NaN, "Cataloged"
        );
        assertEquals(OrbitalPlanetModel.PlanetClass.UNKNOWN_NEUTRAL, unknown.classify());

        OrbitalPlanetModel lava = OrbitalPlanetModel.fromDetectedCandidate(
                "Kepler-10 b", "Kepler-10", 1.47, 0.837, 0.0168, 2100.0, 1.06, 0.91, 5708.0, "Cataloged");
        assertEquals(OrbitalPlanetModel.PlanetClass.LAVA_WORLD, lava.classify());

        OrbitalPlanetModel hotGiant = OrbitalPlanetModel.fromDetectedCandidate(
                "HD 209458 b", "HD 209458", 15.2, 3.524, 0.047, 1450.0, 1.16, 1.15, 6065.0, "Cataloged");
        assertEquals(OrbitalPlanetModel.PlanetClass.HOT_GIANT, hotGiant.classify());
    }

    @Test
    void proceduralRendererIsDeterministicAndRespectsCacheBudget() {
        ProceduralPlanetRenderer.clearCache();
        OrbitalPlanetModel earth = OrbitalPlanetModel.earthReference();
        ProceduralPlanetRenderer.PlanetTextures t1 =
                ProceduralPlanetRenderer.generateTextures(earth, ProceduralPlanetRenderer.GraphicsPreset.LOW);
        ProceduralPlanetRenderer.PlanetTextures t2 =
                ProceduralPlanetRenderer.generateTextures(earth, ProceduralPlanetRenderer.GraphicsPreset.LOW);

        assertSame(t1, t2);
        assertTrue(ProceduralPlanetRenderer.getCachedBytes() > 0);
        assertTrue(ProceduralPlanetRenderer.getCachedBytes() <= ProceduralPlanetRenderer.MAX_CACHE_BYTES);
        assertEquals(512, (int) t1.diffuseMap().getWidth());
        assertEquals(256, (int) t1.diffuseMap().getHeight());
    }

    @Test
    void randomWorldDiscoveryFiltersOfflineCatalog() {
        CatalogExoplanet p1 = new CatalogExoplanet(
                "TRAPPIST-1 e", "TRAPPIST-1", 346.62, -5.04,
                0.92, 0.01, 0.69, 0.02, 6.10, 0.001, 0.029, 0.001, 251.0,
                "Transit", 2017, "Confirmed", "Gillon+2017", "pscomppars", Instant.now());
        CatalogExoplanet p2 = new CatalogExoplanet(
                "WASP-12 b", "WASP-12", 97.63, 29.67,
                21.3, 0.5, 467.0, 12.0, 1.09, 0.0001, 0.023, 0.001, 2580.0,
                "Transit", 2008, "Confirmed", "Hebb+2009", "pscomppars", Instant.now());

        List<SkyVisionCatalogClient.CatalogPlanetRecord> list = List.of(
                new SkyVisionCatalogClient.CatalogPlanetRecord(p1, "TIC 278892590", "Gaia DR3 2635476908753563008", 0.12, 0.09, 2566, 12.4),
                new SkyVisionCatalogClient.CatalogPlanetRecord(p2, "TIC 86396382", "Gaia DR3 3435282862461427072", 1.66, 1.43, 6360, 427.0)
        );

        Optional<OrbitalPlanetModel> pickTemp = RandomWorldDiscovery.pickRandom(list, RandomWorldDiscovery.FilterPreset.HABITABLE_ZONE_TEMP);
        assertTrue(pickTemp.isPresent());
        assertEquals("TRAPPIST-1 e", pickTemp.get().planetName());

        Optional<OrbitalPlanetModel> pickHot = RandomWorldDiscovery.pickRandom(list, RandomWorldDiscovery.FilterPreset.HOT_WORLD);
        assertTrue(pickHot.isPresent());
        assertEquals("WASP-12 b", pickHot.get().planetName());
    }
}
