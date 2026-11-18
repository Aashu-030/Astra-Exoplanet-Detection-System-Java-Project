package org.astra.astronomy.skyvision;

import nom.tam.fits.Fits;
import nom.tam.fits.Header;
import nom.tam.fits.ImageHDU;
import org.astra.core.skyvision.ExoplanetHostSystem;
import org.astra.core.skyvision.SkyFootprint;
import org.astra.core.skyvision.SkyVisionAnalysisResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class SkyVisionValidationTest {

    @TempDir
    Path tempDir;

    private final SkyVisionService service = new SkyVisionService();

    @Test
    void realFieldKepler10IdentifiesKepler10System() throws Exception {
        Path fitsPath = Path.of("src/test/resources/skyvision/kepler10_dss2_red.fits");
        assertTrue(fitsPath.toFile().exists(), "Missing real DSS2 FITS fixture: " + fitsPath);

        TelescopeImageData img = service.loadImage(fitsPath);
        assertTrue(img.hasValidWcs(), "Kepler-10 DSS2 image must have valid WCS");
        assertEquals(512, img.width());
        assertEquals(512, img.height());

        SkyVisionAnalysisResult res = service.identifyExoplanetsInImage(img, 0.02, false);
        assertFalse(res.matchedSystems().isEmpty(), "Should find Kepler-10 in DSS2 field");

        ExoplanetHostSystem kepler10 = res.matchedSystems().stream()
                .filter(s -> "Kepler-10".equalsIgnoreCase(s.hostName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Kepler-10 not matched in Kepler-10 DSS2 field"));

        assertTrue(kepler10.inImageBounds());
        assertTrue(kepler10.planetCount() >= 2, "Kepler-10 should have >= 2 grouped planets (b, c, ...)");
        assertEquals(255.5, kepler10.pixelX(), 3.0);
        assertEquals(255.5, kepler10.pixelY(), 3.0);
    }

    @Test
    void realFieldHatP7IdentifiesHatP7System() throws Exception {
        Path fitsPath = Path.of("src/test/resources/skyvision/hatp7_dss2_red.fits");
        TelescopeImageData img = service.loadImage(fitsPath);
        assertTrue(img.hasValidWcs());

        SkyVisionAnalysisResult res = service.identifyExoplanetsInImage(img, 0.02, false);
        ExoplanetHostSystem hatp7 = res.matchedSystems().stream()
                .filter(s -> s.hostName().toUpperCase().contains("HAT-P-7")
                        || s.hostName().toUpperCase().contains("KEPLER-2"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("HAT-P-7 / Kepler-2 not matched in field"));

        assertTrue(hatp7.inImageBounds());
        assertTrue(hatp7.planetCount() >= 1);
    }

    @Test
    void realWideKepler11FieldIdentifiesMultipleHostSystems() throws Exception {
        Path fitsPath = Path.of("src/test/resources/skyvision/kepler11_field_dss2_red.fits");
        TelescopeImageData img = service.loadImage(fitsPath);
        assertTrue(img.hasValidWcs());

        SkyVisionAnalysisResult res = service.identifyExoplanetsInImage(img, 0.02, false);
        assertTrue(res.matchedSystems().size() >= 5,
                "1.5-deg Kepler-11 wide field should contain multiple exoplanet hosts, found: "
                        + res.matchedSystems().size());

        ExoplanetHostSystem kepler11 = res.matchedSystems().stream()
                .filter(s -> "Kepler-11".equalsIgnoreCase(s.hostName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Kepler-11 not matched in wide field"));

        assertEquals(6, kepler11.planetCount(), "Kepler-11 must group all 6 confirmed planets (b-g)");
    }

    @Test
    void emptyRegionReturnsHonestEmptyMatches() throws Exception {
        // Synthetic FITS centered at South Celestial Pole (RA=0, Dec=-89.95, tiny 0.05 deg FOV)
        Path emptyFits = createSyntheticFits(tempDir.resolve("empty_pole.fits"), 128, 128, 0.0, -89.95, 1.0 / 3600.0, true);
        TelescopeImageData img = service.loadImage(emptyFits);
        SkyVisionAnalysisResult res = service.identifyExoplanetsInImage(img, 0.0, false);
        assertTrue(res.matchedSystems().isEmpty(), "Tiny pole field should have 0 cataloged exoplanet hosts");
        assertEquals(0, res.totalPlanetsInField());
    }

    @Test
    void missingWcsAndLightCurveTableAndConsentAreSafelyHandled() throws Exception {
        // 1. FITS without WCS
        Path noWcsFits = createSyntheticFits(tempDir.resolve("no_wcs.fits"), 64, 64, 0.0, 0.0, 0.0, false);
        TelescopeImageData noWcs = service.loadImage(noWcsFits);
        assertFalse(noWcs.hasValidWcs());
        assertThrows(IllegalStateException.class, () -> service.identifyExoplanetsInImage(noWcs, 0.02, false));

        // 2. PNG without WCS + consent gate
        Path pngPath = tempDir.resolve("test_sky.png");
        BufferedImage bi = new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB);
        ImageIO.write(bi, "png", pngPath.toFile());
        TelescopeImageData pngData = service.loadImage(pngPath);
        assertFalse(pngData.hasValidWcs());
        assertThrows(SecurityException.class, () ->
                service.plateSolveImage(pngData, pngPath, "dummy-key", false, new AtomicBoolean(false)));

        // 3. Reject FITS light-curve table in Sky Vision image reader
        Path lcFits = Path.of("src/test/resources/fits/kplr011904151-2009259160929_llc.fits");
        assertThrows(IllegalArgumentException.class, () -> service.loadImage(lcFits));
    }

    @Test
    void spatialWhereClauseHandlesRaWraparound() {
        SkyFootprint wrapFp = new SkyFootprint(359.9, 15.0, 0.3, 0.4, 0.4, 1.0, 0.0, 359.7, 0.1, 14.8, 15.2, true);
        String where = SkyVisionCatalogClient.buildSpatialWhereClause(wrapFp, 0.05);
        assertTrue(where.contains("or ra <="), "RA wraparound query must use OR clause: " + where);
    }

    private Path createSyntheticFits(Path path, int w, int h, double ra, double dec, double scaleDeg, boolean withWcs) throws Exception {
        float[][] data = new float[h][w];
        try (Fits fits = new Fits()) {
            ImageHDU hdu = (ImageHDU) Fits.makeHDU(data);
            Header hdr = hdu.getHeader();
            if (withWcs) {
                hdr.addValue("CTYPE1", "RA---TAN", "");
                hdr.addValue("CTYPE2", "DEC--TAN", "");
                hdr.addValue("CRVAL1", ra, "");
                hdr.addValue("CRVAL2", dec, "");
                hdr.addValue("CRPIX1", (w + 1) * 0.5, "");
                hdr.addValue("CRPIX2", (h + 1) * 0.5, "");
                hdr.addValue("CDELT1", -scaleDeg, "");
                hdr.addValue("CDELT2", scaleDeg, "");
                hdr.addValue("EQUINOX", 2000.0, "");
            }
            fits.addHDU(hdu);
            fits.write(path.toFile());
        }
        return path;
    }
}
