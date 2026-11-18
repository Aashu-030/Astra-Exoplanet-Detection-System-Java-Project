package org.astra.astronomy.catalog;

import org.astra.astronomy.fits.FitsLightCurveReader;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.BlsConfig;
import org.astra.core.bls.BlsPeriodogram;
import org.astra.core.bls.BoxLeastSquaresAnalyzer;
import org.astra.core.characterization.CatalogPlanetReference;
import org.astra.core.characterization.CharacterizationAssumptions;
import org.astra.core.characterization.PlanetaryCharacterizationEngine;
import org.astra.core.characterization.PlanetaryCharacterizationResult;
import org.astra.core.characterization.StellarParameters;
import org.astra.core.preprocessing.LightCurvePreprocessor;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Security, Parsing, Anti-Misidentification, and End-to-End 3-System Real Scientific Validation Test Suite
 * for {@link NasaExoplanetTapClient} and {@link PlanetaryCharacterizationEngine}.
 */
class NasaExoplanetTapClientTest {

    @Test
    void testTargetIdentityConflictAndCoordinateMismatchRejected() {
        NasaExoplanetTapClient client = new NasaExoplanetTapClient();

        // 1. Historical KIC 10666592 (HAT-P-7) vs Kepler-10 misidentification safeguard:
        // If someone queries "Kepler-10" but provides HAT-P-7's JSON response or coordinates, it MUST fail with SecurityException.
        String hatP7Json = "[{\"pl_name\":\"HAT-P-7 b\",\"hostname\":\"HAT-P-7\",\"tic_id\":\"TIC 424865156\","
                + "\"gaia_dr3_id\":\"Gaia DR3 2129577\",\"ra\":292.2473072,\"dec\":47.9695035,"
                + "\"st_rad\":2.0,\"st_raderr1\":0.28,\"st_raderr2\":-0.28,\"st_mass\":1.56,\"st_teff\":6389.0}]";

        SecurityException conflictEx = assertThrows(SecurityException.class, () ->
                client.parseTapCatalogResponse(hatP7Json, "Kepler-10", 292.2473, 47.9695, true, "ps"));
        assertTrue(conflictEx.getMessage().contains("Target identity conflict"));

        // 2. Coordinate separation exceeding 25 arcsec must throw SecurityException
        assertThrows(SecurityException.class, () ->
                client.parseTapCatalogResponse(hatP7Json, "KIC 10666592", 292.2600, 47.9800, true, "ps"));

        // 3. Corrupted / malformed TAP response must be rejected cleanly
        assertThrows(IllegalArgumentException.class, () ->
                client.parseTapCatalogResponse("{\"error\":\"truncated\"", "KIC 10666592", 292.2473, 47.9695, true, "ps"));
        assertThrows(IllegalArgumentException.class, () ->
                client.parseTapCatalogResponse("[]", "KIC 10666592", 292.2473, 47.9695, true, "ps"));
    }

    /**
     * End-to-end characterization of all three authentic Kepler FITS light curves:
     * <ol>
     *   <li>{@code Kepler-10 b} (KIC 11904151, Q2 long cadence) — rocky ultra-short-period super-Earth</li>
     *   <li>{@code HAT-P-7 b} (KIC 10666592, Q0 long cadence) — hot Jupiter around an evolved F6 star</li>
     *   <li>{@code TrES-2 b / Kepler-1 b} (KIC 11446443, Q0 long cadence) — grazing hot Jupiter ($b \approx 0.85$)</li>
     * </ol>
     */
    @Test
    void testRealThreeSystemCharacterizationAgainstNasaExoplanetArchive() throws Exception {
        NasaExoplanetTapClient tapClient = new NasaExoplanetTapClient();

        // -----------------------------------------------------------------------------------------
        // SYSTEM 1: Kepler-10 b (KIC 11904151, Quarter 2 FITS)
        // -----------------------------------------------------------------------------------------
        PlanetaryCharacterizationResult kepler10 = runEndToEndCharacterization(
                tapClient,
                Path.of("src/test/resources/fits/kplr011904151-2009259160929_llc.fits")
        );
        printCharacterizationSummary("Kepler-10 b (KIC 11904151)", kepler10);

        assertEquals("Kepler-10", kepler10.stellarParameters().matchedHostname());
        assertNotNull(kepler10.catalogPlanetReference());
        assertEquals("Kepler-10 b", kepler10.catalogPlanetReference().planetName());
        assertEquals(0.8375, kepler10.fittedPeriodDays().value(), 0.002);
        // Kepler-10 b derived planetary radius should be in the rocky super-Earth regime (~1.30 - 1.55 R_earth)
        assertTrue(kepler10.planetRadiusEarth().value() > 1.25 && kepler10.planetRadiusEarth().value() < 1.60,
                "Expected Kepler-10 b radius ~1.43 R_earth, got " + kepler10.planetRadiusEarth().value());
        assertEquals(0.01685, kepler10.semiMajorAxisAu().value(), 0.0005);

        // -----------------------------------------------------------------------------------------
        // SYSTEM 2: HAT-P-7 b (KIC 10666592, Quarter 0 FITS)
        // -----------------------------------------------------------------------------------------
        PlanetaryCharacterizationResult hatP7 = runEndToEndCharacterization(
                tapClient,
                Path.of("src/test/resources/fits/kplr010666592-2009131105131_llc.fits")
        );
        printCharacterizationSummary("HAT-P-7 b (KIC 10666592)", hatP7);

        assertEquals("HAT-P-7", hatP7.stellarParameters().matchedHostname());
        assertNotNull(hatP7.catalogPlanetReference());
        assertEquals("HAT-P-7 b", hatP7.catalogPlanetReference().planetName());
        assertEquals(2.2047, hatP7.fittedPeriodDays().value(), 0.005);
        // HAT-P-7 b is an inflated hot Jupiter (~1.4 - 1.65 R_Jup, ~15 - 18.5 R_earth)
        assertTrue(hatP7.planetRadiusJupiter().value() > 1.30 && hatP7.planetRadiusJupiter().value() < 1.75,
                "Expected HAT-P-7 b radius ~1.5 R_jup, got " + hatP7.planetRadiusJupiter().value());
        assertEquals(0.0368, hatP7.semiMajorAxisAu().value(), 0.003);

        // -----------------------------------------------------------------------------------------
        // SYSTEM 3: TrES-2 b / Kepler-1 b (KIC 11446443, Quarter 0 FITS)
        // -----------------------------------------------------------------------------------------
        PlanetaryCharacterizationResult tres2 = runEndToEndCharacterization(
                tapClient,
                Path.of("src/test/resources/fits/kplr011446443-2009131105131_llc.fits")
        );
        printCharacterizationSummary("TrES-2 b (KIC 11446443)", tres2);

        assertEquals("TrES-2", tres2.stellarParameters().matchedHostname());
        assertNotNull(tres2.catalogPlanetReference());
        assertEquals("TrES-2 b", tres2.catalogPlanetReference().planetName());
        assertEquals(2.4706, tres2.fittedPeriodDays().value(), 0.005);
        // TrES-2 b is a known high-impact-parameter grazing hot Jupiter (i ~ 83.87 deg, b ~ 0.85),
        // so its observed duration (~1.72 h) is significantly shorter than the central (b=0) duration (~2.80 h).
        // Verify that ASTRA's physical characterization engine automatically flags GRAZING_OR_HIGH_IMPACT_DURATION!
        assertTrue(tres2.warningFlags().stream().anyMatch(w -> w.contains("GRAZING_OR_HIGH_IMPACT_DURATION")),
                "Expected GRAZING_OR_HIGH_IMPACT_DURATION warning for high-b grazing hot Jupiter TrES-2 b");
    }

    private static PlanetaryCharacterizationResult runEndToEndCharacterization(
            NasaExoplanetTapClient tapClient,
            Path fitsPath
    ) throws Exception {
        FitsLightCurveReader reader = new FitsLightCurveReader();
        AstronomicalDataSet dataset = reader.read(fitsPath);
        LightCurvePreprocessor preprocessor = new LightCurvePreprocessor();
        PreprocessedLightCurve prep = preprocessor.process(dataset.getLightCurve());

        BlsConfig blindConfig = BlsConfig.defaultShortPeriodSearch();
        BoxLeastSquaresAnalyzer blsAnalyzer = new BoxLeastSquaresAnalyzer();
        BlsPeriodogram bls = blsAnalyzer.analyze(prep.getDetrendedLightCurve(), blindConfig, null, null);
        BlsCandidate topCandidate = bls.getTopCandidate();

        NasaExoplanetTapClient.CatalogLookupResult catalogLookup =
                tapClient.lookupByObservationMetadata(dataset.getMetadata(), true);
        StellarParameters star = catalogLookup.stellarParameters();
        CatalogPlanetReference matchedPlanet = NasaExoplanetTapClient.matchPlanetByPeriod(
                catalogLookup.systemPlanets(), topCandidate.periodDays());

        return PlanetaryCharacterizationEngine.characterize(
                topCandidate,
                star,
                CharacterizationAssumptions.standardZeroAlbedoFullRedistribution(),
                matchedPlanet
        );
    }

    private static void printCharacterizationSummary(String title, PlanetaryCharacterizationResult res) {
        StellarParameters sp = res.stellarParameters();
        CatalogPlanetReference cat = res.catalogPlanetReference();
        System.out.println("====================================================================================");
        System.out.println("ASTRA PHASE 4A SCIENTIFIC CHARACTERIZATION: " + title);
        System.out.println("  Matched Host Star : " + sp.matchedHostname() + " (" + sp.ticId() + ", sep="
                + String.format(Locale.US, "%.2f\"", sp.coordinateSeparationArcsec()) + ")");
        System.out.println("  Catalog Provenance: " + sp.catalogTableName());
        System.out.println("  [OBSERVED STAR]   : R* = " + sp.radiusSolar().formatWithUncertainty("%.3f")
                + " | M* = " + sp.massSolar().formatWithUncertainty("%.3f")
                + " | Teff = " + sp.effectiveTempKelvin().formatWithUncertainty("%.0f"));
        System.out.println("  [FITTED BLS]      : P = " + String.format(Locale.US, "%.6f d", res.fittedPeriodDays().value())
                + " | Depth = " + String.format(Locale.US, "%.1f +/- %.1f ppm",
                res.fittedTransitDepthPpm().value(), res.fittedTransitDepthPpm().upperUncertainty())
                + " | Dur = " + String.format(Locale.US, "%.3f h (central b=0: %.3f h)",
                res.fittedTransitDurationHours().value(), res.theoreticalCentralDurationHours().value()));
        System.out.println("  [DERIVED PLANET]  : Rp/R* = " + res.radiusRatioRpOverRstar().formatWithUncertainty("%.5f"));
        System.out.println("                    : Rp (Analytic) = " + res.planetRadiusEarth().formatWithUncertainty("%.3f")
                + " (" + res.planetRadiusJupiter().formatWithUncertainty("%.3f") + ", "
                + res.planetRadiusKm().formatWithUncertainty("%.0f") + ")");
        System.out.println("                    : Rp (MonteCarlo)= " + res.planetRadiusEarthMonteCarlo().formatWithUncertainty("%.3f"));
        System.out.println("                    : a (Analytic)  = " + res.semiMajorAxisAu().formatWithUncertainty("%.5f")
                + " (a/R* = " + res.scaledSemiMajorAxisAOverRstar().formatWithUncertainty("%.2f") + ")");
        System.out.println("                    : Teq (A_B=0,f=0.25) = " + res.equilibriumTempKelvin().formatWithUncertainty("%.0f")
                + " | MC = " + res.equilibriumTempKelvinMonteCarlo().formatWithUncertainty("%.0f"));
        if (cat != null) {
            System.out.println("  [CATALOG REF]     : " + cat.planetName()
                    + " | P_cat = " + cat.orbitalPeriodDays().formatWithUncertainty("%.6f")
                    + " | Depth_cat = " + cat.transitDepthPercent().formatWithUncertainty("%.4f")
                    + " | Rp_cat = " + cat.planetRadiusEarth().formatWithUncertainty("%.3f")
                    + " (" + cat.planetRadiusJupiter().formatWithUncertainty("%.3f") + ")"
                    + " | a_cat = " + cat.semiMajorAxisAu().formatWithUncertainty("%.5f")
                    + " | Teq_cat = " + cat.equilibriumTempKelvin().formatWithUncertainty("%.0f"));
        }
        System.out.println("  [WARNINGS]        : " + res.warningFlags());
        System.out.println("====================================================================================");
    }
}
