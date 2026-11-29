package org.astra.desktop.orbital;

import org.astra.astronomy.fits.FitsLightCurveReader;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.skyvision.SkyVisionCatalogClient;
import org.astra.astronomy.skyvision.TelescopeImageData;
import org.astra.astronomy.skyvision.TelescopeImageReader;
import org.astra.desktop.export.AstraPdfReportGenerator;
import org.astra.desktop.state.AstraState;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class Phase6DGraphicsAndOfflineBenchTest {

    @Test
    void benchmarkProceduralPresetsAndOfflineWorkflows() throws Exception {
        ProceduralPlanetRenderer.clearCache();
        OrbitalPlanetModel trappist = OrbitalPlanetModel.fromDetectedCandidate(
                "TRAPPIST-1 e", "TRAPPIST-1", 0.92, 6.101, 0.029, 250.0, 0.12, 0.09, 2566.0, "Cataloged");

        long tLow0 = System.nanoTime();
        ProceduralPlanetRenderer.generateTextures(trappist, ProceduralPlanetRenderer.GraphicsPreset.LOW);
        double lowMs = (System.nanoTime() - tLow0) / 1e6;

        long tMed0 = System.nanoTime();
        ProceduralPlanetRenderer.generateTextures(trappist, ProceduralPlanetRenderer.GraphicsPreset.MEDIUM);
        double medMs = (System.nanoTime() - tMed0) / 1e6;

        long tHigh0 = System.nanoTime();
        ProceduralPlanetRenderer.generateTextures(trappist, ProceduralPlanetRenderer.GraphicsPreset.HIGH);
        double highMs = (System.nanoTime() - tHigh0) / 1e6;

        long cacheBytes = ProceduralPlanetRenderer.getCachedBytes();
        double cacheMb = cacheBytes / (1024.0 * 1024.0);
        assertTrue(cacheBytes > 0 && cacheBytes <= ProceduralPlanetRenderer.MAX_CACHE_BYTES);

        // Offline Global Search over cached NASA catalog
        SkyVisionCatalogClient catalogClient = new SkyVisionCatalogClient();
        List<SkyVisionCatalogClient.CatalogPlanetRecord> records = catalogClient.getAllCatalogRecords(false);
        assertFalse(records.isEmpty(), "Cached exoplanet catalog must be available offline");

        GlobalAstronomicalSearchService search = new GlobalAstronomicalSearchService();
        search.setLocalCatalog(records);
        List<GlobalAstronomicalSearchService.SearchResultItem> hits = search.searchSync("TRAPPIST-1 e", 5);
        assertFalse(hits.isEmpty(), "Offline global search should find TRAPPIST-1 e");

        // Offline FITS Sky Vision WCS verification
        Path svFits = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\skyvision\\kepler90_field_dss2_red.fits");
        assertTrue(Files.exists(svFits));
        TelescopeImageData field = new TelescopeImageReader().read(svFits);
        assertTrue(field.width() > 0 && field.height() > 0);

        // Offline FITS Light Curve + PDF Export verification
        Path lcFits = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits");
        assertTrue(Files.exists(lcFits));
        AstronomicalDataSet ds = new FitsLightCurveReader().read(lcFits);
        assertTrue(ds.getLightCurve().size() > 1000);

        Path pdfOut = Files.createTempFile("astra-orbital-offline-", ".pdf");
        try {
            AstraState st = new AstraState();
            st.setDataset(ds);
            AstraPdfReportGenerator.exportIndividualAnalysisPdf(st, pdfOut);
            assertTrue(Files.size(pdfOut) > 1000, "Offline PDF export should produce non-empty PDF");
        } finally {
            Files.deleteIfExists(pdfOut);
        }

        Runtime rt = Runtime.getRuntime();
        double usedRamMb = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0);
        System.out.printf(Locale.US,
                "PHASE6D_OFFLINE_AND_TEXTURE_BENCH: lowMs=%.1f medMs=%.1f highMs=%.1f cacheMB=%.2f catalog=%d usedRamMB=%.1f%n",
                lowMs, medMs, highMs, cacheMb, records.size(), usedRamMb);
    }
}
