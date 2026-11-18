package org.astra.core.characterization;

import org.astra.core.bls.BlsCandidate;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprehensive Scientific, Numerical, and Edge-Case Test Suite for {@link PlanetaryCharacterizationEngine}.
 */
class PlanetaryCharacterizationEngineTest {

    private static BlsCandidate makeCandidate(
            int rank,
            double periodDays,
            double t0Bjd,
            double durationHours,
            double depthFraction,
            double depthUncertainty,
            double depthSnr,
            int observedTransits,
            int inTransitPoints
    ) {
        return new BlsCandidate(
                rank,
                periodDays,
                t0Bjd,
                durationHours,
                (durationHours / 24.0) / periodDays,
                depthFraction,
                depthUncertainty,
                depthSnr,
                150.0,
                30.0,
                1.0,
                1.0 - depthFraction,
                observedTransits,
                inTransitPoints,
                400.0,
                "PRIMARY",
                List.of()
        );
    }

    /**
     * Exact Earth-Sun transit benchmark using IAU 2015 nominal solar/planetary constants.
     */
    @Test
    void testEarthSunAnalyticReferenceSystem() {
        double earthRadiusOverSolar = PlanetaryCharacterizationEngine.NOMINAL_EARTH_EQUATORIAL_RADIUS_M
                / PlanetaryCharacterizationEngine.NOMINAL_SOLAR_RADIUS_M;
        double trueDepthFraction = earthRadiusOverSolar * earthRadiusOverSolar; // ~8.4034e-5 (84.034 ppm)
        double siderealYearDays = 365.256363;

        BlsCandidate earthCandidate = makeCandidate(
                1,
                siderealYearDays,
                100.0,
                12.98,
                trueDepthFraction,
                0.005 * trueDepthFraction,
                200.0,
                4,
                48
        );

        StellarParameters nominalSun = StellarParameters.nominalSun();

        // 1. Test with Earth-like Bond albedo A_B = 0.30, full redistribution f = 0.25
        CharacterizationAssumptions earthLikeAssumptions = new CharacterizationAssumptions(
                0.30,
                CharacterizationAssumptions.REDISTRIBUTION_FULL_UNIFORM,
                "Full Uniform Redistribution (f = 1/4 = 0.25)",
                true,
                10_000,
                42L
        );

        PlanetaryCharacterizationResult resEarth = PlanetaryCharacterizationEngine.characterize(
                earthCandidate, nominalSun, earthLikeAssumptions, null);

        assertEquals(earthRadiusOverSolar, resEarth.radiusRatioRpOverRstar().value(), 1e-8);
        assertEquals(1.0000, resEarth.planetRadiusEarth().value(), 1e-4);
        assertEquals(PlanetaryCharacterizationEngine.NOMINAL_EARTH_EQUATORIAL_RADIUS_M
                        / PlanetaryCharacterizationEngine.NOMINAL_JUPITER_EQUATORIAL_RADIUS_M,
                resEarth.planetRadiusJupiter().value(), 1e-4);
        assertEquals(6378.1, resEarth.planetRadiusKm().value(), 5.0);

        assertEquals(1.0000, resEarth.semiMajorAxisAu().value(), 2e-4);
        assertEquals(PlanetaryCharacterizationEngine.ASTRONOMICAL_UNIT_M / 1000.0,
                resEarth.semiMajorAxisKm().value(), 50_000.0);
        assertEquals(215.032, resEarth.scaledSemiMajorAxisAOverRstar().value(), 0.05);

        // Earth equilibrium temperature with A_B = 0.30, f = 0.25, T_eff = 5772 K is ~254.6 K
        assertEquals(254.6, resEarth.equilibriumTempKelvin().value(), 0.3);
        assertEquals(12.98, resEarth.theoreticalCentralDurationHours().value(), 0.15);

        // 2. Test with zero albedo A_B = 0.00, full redistribution f = 0.25 -> ~278.5 K
        PlanetaryCharacterizationResult resZeroAlbedo = PlanetaryCharacterizationEngine.characterize(
                earthCandidate, nominalSun, CharacterizationAssumptions.standardZeroAlbedoFullRedistribution(), null);
        assertEquals(278.5, resZeroAlbedo.equilibriumTempKelvin().value(), 0.3);

        // 3. Verify explicit box-model degeneracy tags for impact parameter and inclination
        assertTrue(resEarth.impactParameterStatus().provenanceReference().contains("DEGENERATE_FROM_BOX_MODEL"));
        assertTrue(resEarth.orbitalInclinationStatus().provenanceReference().contains("DEGENERATE_FROM_BOX_MODEL"));
    }

    @Test
    void testMissingStellarParametersHandledWithoutFabrication() {
        BlsCandidate candidate = makeCandidate(1, 3.5, 10.0, 2.4, 0.01, 0.0002, 50.0, 10, 80);

        // Case A: Missing stellar radius, but stellar mass present
        StellarParameters noRadiusStar = new StellarParameters(
                "TEST-NO-RAD", "TestStar-A", "TIC 1", "GAIA 1", 10.0, 20.0, 0.1,
                StellarParameters.CatalogSourceType.USER_OR_SYNTHETIC, "Synthetic", "2026-04-01T00:00:00Z",
                MeasuredParameter.unavailable("R_sun"),
                MeasuredParameter.ofSymmetric(1.0, 0.05, "M_sun", "Synthetic"),
                MeasuredParameter.ofSymmetric(5800.0, 50.0, "K", "Synthetic"),
                MeasuredParameter.unavailable("log10(L_sun)"),
                MeasuredParameter.unavailable("log10(cm/s^2)"),
                MeasuredParameter.unavailable("dex [Fe/H]")
        );

        PlanetaryCharacterizationResult resNoRadius = PlanetaryCharacterizationEngine.characterize(
                candidate, noRadiusStar, CharacterizationAssumptions.standardZeroAlbedoFullRedistribution(), null);

        // Rp/R* and semi-major axis in AU must still be computed
        assertTrue(resNoRadius.radiusRatioRpOverRstar().isAvailable());
        assertEquals(0.1, resNoRadius.radiusRatioRpOverRstar().value(), 1e-6);
        assertTrue(resNoRadius.semiMajorAxisAu().isAvailable());

        // Absolute planet radius, a/R*, and Teq must be marked unavailable (NaN), NEVER fabricated
        assertFalse(resNoRadius.planetRadiusEarth().isAvailable());
        assertFalse(resNoRadius.planetRadiusJupiter().isAvailable());
        assertFalse(resNoRadius.planetRadiusKm().isAvailable());
        assertFalse(resNoRadius.scaledSemiMajorAxisAOverRstar().isAvailable());
        assertFalse(resNoRadius.equilibriumTempKelvin().isAvailable());
        assertTrue(resNoRadius.warningFlags().stream().anyMatch(w -> w.contains("MISSING_STELLAR_RADIUS")));

        // Case B: Missing stellar mass, but radius and Teff present
        StellarParameters noMassStar = new StellarParameters(
                "TEST-NO-MASS", "TestStar-B", "TIC 2", "GAIA 2", 10.0, 20.0, 0.1,
                StellarParameters.CatalogSourceType.USER_OR_SYNTHETIC, "Synthetic", "2026-04-01T00:00:00Z",
                MeasuredParameter.ofSymmetric(1.0, 0.05, "R_sun", "Synthetic"),
                MeasuredParameter.unavailable("M_sun"),
                MeasuredParameter.ofSymmetric(5800.0, 50.0, "K", "Synthetic"),
                MeasuredParameter.unavailable("log10(L_sun)"),
                MeasuredParameter.unavailable("log10(cm/s^2)"),
                MeasuredParameter.unavailable("dex [Fe/H]")
        );

        PlanetaryCharacterizationResult resNoMass = PlanetaryCharacterizationEngine.characterize(
                candidate, noMassStar, CharacterizationAssumptions.standardZeroAlbedoFullRedistribution(), null);

        assertTrue(resNoMass.planetRadiusEarth().isAvailable());
        assertFalse(resNoMass.semiMajorAxisAu().isAvailable());
        assertFalse(resNoMass.equilibriumTempKelvin().isAvailable());
        assertTrue(resNoMass.warningFlags().stream().anyMatch(w -> w.contains("MISSING_STELLAR_MASS")));
    }

    @Test
    void testUncertaintyPropagationAnalyticalAndMonteCarloReproducibility() {
        BlsCandidate candidate = makeCandidate(1, 2.2047, 55.0, 3.84, 0.0068, 0.00015, 45.0, 12, 180);

        StellarParameters asymmetricStar = new StellarParameters(
                "KIC 10666592", "HAT-P-7", "TIC 424865156", "Gaia DR3", 292.247, 47.969, 0.24,
                StellarParameters.CatalogSourceType.INDIVIDUAL_PUBLISHED_SOLUTION, "ps", "2026-04-01T00:00:00Z",
                new MeasuredParameter(2.00, 0.28, 0.15, "R_sun", "TestAsym"),
                new MeasuredParameter(1.56, 0.20, 0.12, "M_sun", "TestAsym"),
                new MeasuredParameter(6389.0, 50.0, 50.0, "K", "TestAsym"),
                MeasuredParameter.unavailable("log10(L_sun)"),
                MeasuredParameter.unavailable("log10(cm/s^2)"),
                MeasuredParameter.unavailable("dex [Fe/H]")
        );

        CharacterizationAssumptions assumptions = new CharacterizationAssumptions(
                0.0, 0.25, "Full redistribution", true, 15_000, 20260401L);

        PlanetaryCharacterizationResult run1 = PlanetaryCharacterizationEngine.characterize(
                candidate, asymmetricStar, assumptions, null);
        PlanetaryCharacterizationResult run2 = PlanetaryCharacterizationEngine.characterize(
                candidate, asymmetricStar, assumptions, null);

        // Deterministic seed must yield bit-identical Monte Carlo medians and 16th/84th intervals
        assertEquals(run1.planetRadiusEarthMonteCarlo().value(), run2.planetRadiusEarthMonteCarlo().value(), 1e-12);
        assertEquals(run1.planetRadiusEarthMonteCarlo().upperUncertainty(), run2.planetRadiusEarthMonteCarlo().upperUncertainty(), 1e-12);
        assertEquals(run1.planetRadiusEarthMonteCarlo().lowerUncertainty(), run2.planetRadiusEarthMonteCarlo().lowerUncertainty(), 1e-12);

        // Analytical and Monte Carlo central values must agree closely, and asymmetric upper > lower uncertainty must be preserved
        assertEquals(run1.planetRadiusEarth().value(), run1.planetRadiusEarthMonteCarlo().value(), 0.25);
        assertTrue(run1.planetRadiusEarth().upperUncertainty() > run1.planetRadiusEarth().lowerUncertainty(),
                "Asymmetric upper uncertainty on R* (+0.28/-0.15) should produce larger upper uncertainty on Rp");
        assertTrue(run1.planetRadiusEarthMonteCarlo().upperUncertainty() > run1.planetRadiusEarthMonteCarlo().lowerUncertainty());
    }

    @Test
    void testNumericalEdgeCasesAndInvalidInputs() throws Exception {
        StellarParameters sun = StellarParameters.nominalSun();
        CharacterizationAssumptions assumptions = CharacterizationAssumptions.standardZeroAlbedoFullRedistribution();

        // 1. Extremely small transit depth (10 ppm = 1e-5) and ultra-short period (0.2 days)
        BlsCandidate smallDepthShortPeriod = makeCandidate(1, 0.2, 1.0, 0.96, 1.0e-5, 1.0e-6, 10.0, 20, 40);
        PlanetaryCharacterizationResult smallRes = PlanetaryCharacterizationEngine.characterize(
                smallDepthShortPeriod, sun, assumptions, null);
        assertEquals(Math.sqrt(1.0e-5), smallRes.radiusRatioRpOverRstar().value(), 1e-9);
        assertTrue(smallRes.planetRadiusEarth().value() > 0.3 && smallRes.planetRadiusEarth().value() < 0.4);

        // 2. Long orbital period (5,000 days)
        BlsCandidate longPeriod = makeCandidate(1, 5000.0, 1.0, 19.2, 0.01, 0.0005, 20.0, 2, 30);
        PlanetaryCharacterizationResult longRes = PlanetaryCharacterizationEngine.characterize(
                longPeriod, sun, assumptions, null);
        assertTrue(longRes.semiMajorAxisAu().value() > 5.0);

        // 3. Invalid negative/NaN assumptions must be rejected
        assertThrows(IllegalArgumentException.class, () ->
                new CharacterizationAssumptions(-0.1, 0.25, "Invalid Albedo", true, 5000, 1L));
        assertThrows(IllegalArgumentException.class, () ->
                new CharacterizationAssumptions(1.0, 0.25, "Albedo 1.0", true, 5000, 1L));
        assertThrows(IllegalArgumentException.class, () ->
                new CharacterizationAssumptions(0.0, 0.10, "Invalid Redistribution", true, 5000, 1L));

        // 4. Test JSON and CSV exporter round-trip
        Path tempJson = Files.createTempFile("astra-char-test-", ".json");
        Path tempCsv = Files.createTempFile("astra-char-test-", ".csv");
        try {
            CharacterizationResultExporter.exportJson(smallRes, tempJson);
            CharacterizationResultExporter.exportCsv(smallRes, tempCsv);
            String jsonText = Files.readString(tempJson);
            String csvText = Files.readString(tempCsv);
            assertTrue(jsonText.contains("\"planetRadiusEarthAnalytical\""));
            assertTrue(jsonText.contains("DEGENERATE_FROM_BOX_MODEL"));
            assertTrue(csvText.contains("DERIVED,planet_radius_earth"));
            assertTrue(csvText.contains("ASSUMED,bond_albedo"));
        } finally {
            Files.deleteIfExists(tempJson);
            Files.deleteIfExists(tempCsv);
        }
    }
}
