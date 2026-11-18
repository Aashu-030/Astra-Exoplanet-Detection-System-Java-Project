package org.astra.validation.vetting;

import org.astra.astronomy.catalog.NasaExoplanetTapClient;
import org.astra.astronomy.fits.FitsLightCurveReader;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.model.Mission;
import org.astra.astronomy.model.ObservationMetadata;
import org.astra.core.bls.*;
import org.astra.core.characterization.*;
import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.LightCurvePreprocessor;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.astra.core.transit.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ASTRA Phase 4B — Realistic Transit Modeling, Independent Python Numerical Reference Verification,
 * 3-System Real NASA Kepler Physical Fitting, and False-Positive Vetting Sensitivity Test Suite.
 */
@DisplayName("Phase 4B: Realistic Transit Modeling & False-Positive Vetting Validation Suite")
class TransitModelingAndVettingValidationTest {

    private static final Path PYTHON_VENV_EXE = Path.of("C:\\astra\\.venv-validation\\Scripts\\python.exe");
    private static final Path MANDEL_AGOL_REF_SCRIPT = Path.of("C:\\astra\\astra-validation\\scripts\\mandel_agol_reference.py");

    @Test
    @DisplayName("1. Independent numerical comparison of LimbDarkenedTransitModel against Python/NumPy 4001-node Simpson reference")
    void testIndependentNumericalComparisonWithPythonReference(@TempDir Path tempDir) throws Exception {
        assertTrue(Files.exists(PYTHON_VENV_EXE), "Validation Python venv must exist");
        assertTrue(Files.exists(MANDEL_AGOL_REF_SCRIPT), "Reference script must exist");

        double p = 0.125;
        double u1 = 0.40;
        double u2 = 0.26;
        double[] zGrid = {0.0, 0.05, 0.25, 0.50, 0.75, 0.875, 0.92, 1.00, 1.08, 1.124, 1.125, 1.20};

        double period = 2.47063;
        double t0 = 2455000.0;
        double ar = 7.60;
        double b = 0.85;
        double expSec = 1625.3468;
        double expDays = expSec / 86_400.0;

        double[] times = new double[25];
        for (int i = 0; i < times.length; i++) {
            times[i] = t0 - 0.08 + i * (0.16 / 24.0);
        }

        // Write request JSON
        Path reqJson = tempDir.resolve("ma_req.json");
        Path respJson = tempDir.resolve("ma_resp.json");
        StringBuilder sb = new StringBuilder("{\n");
        sb.append(String.format(Locale.US, "  \"p\": %.6f, \"u1\": %.4f, \"u2\": %.4f,\n", p, u1, u2));
        sb.append(String.format(Locale.US, "  \"periodDays\": %.6f, \"t0Bjd\": %.6f, \"ar\": %.4f, \"b\": %.4f, \"exposureDays\": %.8f,\n",
                period, t0, ar, b, expDays));
        sb.append("  \"zValues\": [");
        for (int i = 0; i < zGrid.length; i++) {
            sb.append(String.format(Locale.US, "%.6f%s", zGrid[i], i < zGrid.length - 1 ? ", " : ""));
        }
        sb.append("],\n  \"timesBjd\": [");
        for (int i = 0; i < times.length; i++) {
            sb.append(String.format(Locale.US, "%.8f%s", times[i], i < times.length - 1 ? ", " : ""));
        }
        sb.append("]\n}\n");
        Files.writeString(reqJson, sb.toString());

        ProcessBuilder pb = new ProcessBuilder(
                PYTHON_VENV_EXE.toString(),
                MANDEL_AGOL_REF_SCRIPT.toString(),
                reqJson.toString(),
                respJson.toString()
        );
        pb.redirectErrorStream(true);
        Process proc = pb.start();
        String out;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
            out = r.lines().reduce("", (a, c) -> a + "\n" + c);
        }
        assertEquals(0, proc.waitFor(), "Python Mandel-Agol reference failed: " + out);

        String respText = Files.readString(respJson);
        double[] pyFluxZ = parseJsonArray(respText, "referenceFluxByZ");
        double[] pyFluxTime = parseJsonArray(respText, "referenceFluxByTime");

        double maxErrZ_Ppm = 0.0;
        for (int i = 0; i < zGrid.length; i++) {
            double astraF = LimbDarkenedTransitModel.evaluateOccultedRelativeFluxFromZ(zGrid[i], p, u1, u2);
            double errPpm = Math.abs(astraF - pyFluxZ[i]) * 1e6;
            maxErrZ_Ppm = Math.max(maxErrZ_Ppm, errPpm);
        }

        TransitModelParameters params = new TransitModelParameters(
                period, t0, p, ar, b, u1, u2, 1.0, 0.0,
                TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF);
        ExposureIntegrationConfig expCfg = ExposureIntegrationConfig.keplerLongCadenceDefault();
        double[] astraFluxTime = LimbDarkenedTransitModel.evaluateLightCurve(times, params, expCfg);

        double maxErrTime_Ppm = 0.0;
        for (int i = 0; i < times.length; i++) {
            double errPpm = Math.abs(astraFluxTime[i] - pyFluxTime[i]) * 1e6;
            maxErrTime_Ppm = Math.max(maxErrTime_Ppm, errPpm);
        }

        System.out.printf(Locale.US,
                "[INDEPENDENT PYTHON LIMB-DARKENED REFERENCE] Max Instantaneous Occultation Discrepancy = %.4f ppm | Max Finite-Exposure (27.1 min) Discrepancy = %.4f ppm%n",
                maxErrZ_Ppm, maxErrTime_Ppm);

        assertTrue(maxErrZ_Ppm < 0.5, "Instantaneous occultation model must agree with Python Simpson reference within 0.5 ppm, got " + maxErrZ_Ppm);
        assertTrue(maxErrTime_Ppm < 2.5, "Finite-exposure integrated curve must agree with 51-node Simpson reference within 2.5 ppm, got " + maxErrTime_Ppm);
    }

    @Test
    @DisplayName("2. Real 3-System Physical Transit Fitting, Characterization Comparison & Vetting (Kepler-10 b, HAT-P-7 b, TrES-2 b)")
    void testRealThreeSystemPhysicalModelingAndVetting(@TempDir Path tempDir) throws Exception {
        NasaExoplanetTapClient tapClient = new NasaExoplanetTapClient();

        // 1. Kepler-10 b (KIC 11904151, Q2 FITS)
        RealSystemAnalysis k10 = analyzeRealFitsSystem(
                tapClient,
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits"),
                tempDir
        );
        assertEquals("Kepler-10", k10.star.matchedHostname());
        assertEquals(TransitVettingReport.CandidateAssessmentCategory.PLANETARY_INTERPRETATION_PLAUSIBLE,
                k10.vetting.assessmentCategory());
        assertTrue(k10.vetting.oddEvenConsistent());
        assertFalse(k10.vetting.significantSecondaryEclipseDetected());
        assertEquals(1.47, k10.physChar.planetRadiusEarthAnalytical().value(), 0.12);

        // 2. HAT-P-7 b (KIC 10666592, Q0 FITS)
        RealSystemAnalysis hatP7 = analyzeRealFitsSystem(
                tapClient,
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr010666592-2009131105131_llc.fits"),
                tempDir
        );
        assertEquals("HAT-P-7", hatP7.star.matchedHostname());
        assertEquals(TransitVettingReport.CandidateAssessmentCategory.PLANETARY_INTERPRETATION_PLAUSIBLE,
                hatP7.vetting.assessmentCategory());
        assertTrue(hatP7.vetting.oddEvenConsistent());
        assertFalse(hatP7.vetting.significantSecondaryEclipseDetected());
        assertEquals(16.93, hatP7.physChar.planetRadiusEarthAnalytical().value(), 1.50);

        // 3. TrES-2 b / Kepler-1 b (KIC 11446443, Q0 FITS) — High-impact grazing hot Jupiter (b ~ 0.85)
        RealSystemAnalysis tres2 = analyzeRealFitsSystem(
                tapClient,
                Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011446443-2009131105131_llc.fits"),
                tempDir
        );
        assertEquals("TrES-2", tres2.star.matchedHostname());
        assertTrue(tres2.vetting.oddEvenConsistent());
        assertFalse(tres2.vetting.significantSecondaryEclipseDetected());
        // Physical limb-darkened + finite-exposure model MUST improve the radius estimate of grazing TrES-2 b
        // closer to the published 15.244 R_earth (1.36 R_Jup) than the Phase 4A box model (13.247 R_earth)!
        double boxRadiusErr = Math.abs(tres2.boxChar.planetRadiusEarthAnalytical().value() - 15.244);
        double physRadiusErr = Math.abs(tres2.physChar.planetRadiusEarthAnalytical().value() - 15.244);
        assertTrue(physRadiusErr < boxRadiusErr,
                "Physical limb-darkened model must reduce TrES-2 b grazing radius discrepancy compared to BLS box model: box="
                        + tres2.boxChar.planetRadiusEarthAnalytical().value()
                        + " R_earth vs phys=" + tres2.physChar.planetRadiusEarthAnalytical().value() + " R_earth");
        assertTrue(tres2.fit.deltaBicVsBlsBox() > 100.0,
                "Physical V-shaped grazing model must achieve decisive Delta-BIC > 100 over rectangular box on TrES-2 b");
        // And because TrES-2 b is grazing (b > 0.78), vetting must classify it as ADDITIONAL_VERIFICATION_REQUIRED (NOT a false positive!)
        assertEquals(TransitVettingReport.CandidateAssessmentCategory.ADDITIONAL_VERIFICATION_REQUIRED,
                tres2.vetting.assessmentCategory());
    }

    @Test
    @DisplayName("3. False-Positive Vetting Sensitivity Matrix: Positive Planetary Controls vs EBs & Noise")
    void testFalsePositiveVettingSensitivityMatrix() {
        BoxLeastSquaresAnalyzer bls = new BoxLeastSquaresAnalyzer();
        PhysicalTransitFitter fitter = new PhysicalTransitFitter();
        TransitVettingEngine vetter = new TransitVettingEngine();
        PlanetaryCharacterizationEngine charEngine = new PlanetaryCharacterizationEngine();
        StellarParameters sun = StellarParameters.nominalSun();
        ObservationMetadata synthMeta = new ObservationMetadata(
                "SYNTH", Mission.KEPLER, "SYNTH", 0.0, 0.0, 11.0, "PDCSAP", "e-/s", "BJD", 2455000.0, 2455020.0, 1000, 1000);

        int n = 1000;
        double dt = 0.020434;
        double[] t = new double[n];
        double[] e = new double[n];
        for (int i = 0; i < n; i++) {
            t[i] = 2455000.0 + i * dt;
            e[i] = 0.000080;
        }

        // Case A: True Positive Central Hot Jupiter (Rp/R* = 0.10, b = 0.25, no secondary, equal odd-even)
        TransitModelParameters tpParams = new TransitModelParameters(
                2.15, 2455000.80, 0.10, 6.8, 0.25, 0.40, 0.26, 1.0, 0.0,
                TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF);
        double[] fTp = LimbDarkenedTransitModel.evaluateLightCurve(t, tpParams, ExposureIntegrationConfig.keplerLongCadenceDefault());
        Random rng = new Random(777L);
        for (int i = 0; i < n; i++) fTp[i] += rng.nextGaussian() * 0.000080;
        LightCurve lcTp = new LightCurve("CONTROL-TRUE-PLANET", t, fTp, e);
        BlsCandidate candTp = bls.analyze(lcTp, BlsConfig.defaultShortPeriodSearch(), null, null).getTopCandidate();
        TransitFitResult fitTp = fitter.fit(lcTp, candTp, TransitFitConfig.defaultKeplerLongCadence(5772, 1625.35, 6.8, 0.5), null, null);
        PlanetaryCharacterizationResult charTp = charEngine.characterizeFromPhysicalFit(
                "CONTROL-TRUE-PLANET", fitTp, sun, CharacterizationAssumptions.standardZeroAlbedoFullRedistribution(), null);
        TransitVettingReport vetTp = vetter.vetCandidate(lcTp, synthMeta, candTp, fitTp, charTp);
        assertEquals(TransitVettingReport.CandidateAssessmentCategory.PLANETARY_INTERPRETATION_PLAUSIBLE, vetTp.assessmentCategory());

        // Case B: False Positive Eclipsing Binary detected at Half-Period (Odd depth = 1.2%, Even depth = 0.5%)
        double[] fEbOddEven = new double[n];
        double pHalf = 1.60;
        double t0Eb = 2455000.50;
        for (int i = 0; i < n; i++) {
            long trNum = Math.round((t[i] - t0Eb) / pHalf);
            double dist = Math.abs(t[i] - (t0Eb + trNum * pHalf));
            double depth = (Math.abs(trNum) % 2L == 1L) ? 0.0120 : 0.0050;
            fEbOddEven[i] = (dist <= 0.05 ? (1.0 - depth) : 1.0) + rng.nextGaussian() * 0.000100;
        }
        LightCurve lcEbOe = new LightCurve("CONTROL-EB-ODD-EVEN", t, fEbOddEven, e);
        BlsCandidate candEbOe = bls.analyze(lcEbOe, BlsConfig.defaultShortPeriodSearch(), null, null).getTopCandidate();
        TransitFitResult fitEbOe = fitter.fit(lcEbOe, candEbOe, TransitFitConfig.defaultKeplerLongCadence(5772, 1625.35, Double.NaN, Double.NaN), null, null);
        PlanetaryCharacterizationResult charEbOe = charEngine.characterizeFromPhysicalFit(
                "CONTROL-EB-ODD-EVEN", fitEbOe, sun, CharacterizationAssumptions.standardZeroAlbedoFullRedistribution(), null);
        TransitVettingReport vetEbOe = vetter.vetCandidate(lcEbOe, synthMeta, candEbOe, fitEbOe, charEbOe);
        assertEquals(TransitVettingReport.CandidateAssessmentCategory.SIGNIFICANT_FALSE_POSITIVE_WARNING, vetEbOe.assessmentCategory());
        assertFalse(vetEbOe.oddEvenConsistent());
        assertTrue(vetEbOe.warningFlags().contains("ODD_EVEN_DEPTH_MISMATCH_SUSPECTED_EB"));

        // Case C: False Positive Eclipsing Binary detected at True Period with 1,500 ppm Secondary Eclipse at Phase 0.50
        double[] fEbSec = new double[n];
        double pFull = 2.20;
        for (int i = 0; i < n; i++) {
            double dtPri = Math.abs(LimbDarkenedTransitModel.foldedPhaseTimeDays(t[i], t0Eb, pFull));
            double dtSec = Math.abs(LimbDarkenedTransitModel.foldedPhaseTimeDays(t[i], t0Eb + 0.5 * pFull, pFull));
            double val = 1.0;
            if (dtPri <= 0.05) val -= 0.0150;
            else if (dtSec <= 0.05) val -= 0.0018; // 1800 ppm secondary eclipse at phase 0.50
            fEbSec[i] = val + rng.nextGaussian() * 0.000080;
        }
        LightCurve lcEbSec = new LightCurve("CONTROL-EB-SECONDARY", t, fEbSec, e);
        BlsCandidate candEbSec = bls.analyze(lcEbSec, BlsConfig.defaultShortPeriodSearch(), null, null).getTopCandidate();
        TransitFitResult fitEbSec = fitter.fit(lcEbSec, candEbSec, TransitFitConfig.defaultKeplerLongCadence(5772, 1625.35, Double.NaN, Double.NaN), null, null);
        PlanetaryCharacterizationResult charEbSec = charEngine.characterizeFromPhysicalFit(
                "CONTROL-EB-SECONDARY", fitEbSec, sun, CharacterizationAssumptions.standardZeroAlbedoFullRedistribution(), null);
        TransitVettingReport vetEbSec = vetter.vetCandidate(lcEbSec, synthMeta, candEbSec, fitEbSec, charEbSec);
        assertEquals(TransitVettingReport.CandidateAssessmentCategory.SIGNIFICANT_FALSE_POSITIVE_WARNING, vetEbSec.assessmentCategory());
        assertTrue(vetEbSec.significantSecondaryEclipseDetected() || !vetEbSec.oddEvenConsistent());

        // Case D: False Positive Stellar-Size Companion (Rp/R* = 0.35 -> Rp ~ 3.4 R_Jup > 2.2 R_Jup planetary limit)
        TransitModelParameters largeEbParams = new TransitModelParameters(
                1.90, 2455000.60, 0.35, 6.0, 0.20, 0.40, 0.26, 1.0, 0.0,
                TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF);
        double[] fLarge = LimbDarkenedTransitModel.evaluateLightCurve(t, largeEbParams, ExposureIntegrationConfig.keplerLongCadenceDefault());
        for (int i = 0; i < n; i++) fLarge[i] += rng.nextGaussian() * 0.000100;
        LightCurve lcLarge = new LightCurve("CONTROL-LARGE-COMPANION-EB", t, fLarge, e);
        BlsCandidate candLarge = bls.analyze(lcLarge, BlsConfig.defaultShortPeriodSearch(), null, null).getTopCandidate();
        TransitFitResult fitLarge = fitter.fit(lcLarge, candLarge, TransitFitConfig.defaultKeplerLongCadence(5772, 1625.35, 6.0, 0.5), null, null);
        PlanetaryCharacterizationResult charLarge = charEngine.characterizeFromPhysicalFit(
                "CONTROL-LARGE-COMPANION-EB", fitLarge, sun, CharacterizationAssumptions.standardZeroAlbedoFullRedistribution(), null);
        TransitVettingReport vetLarge = vetter.vetCandidate(lcLarge, synthMeta, candLarge, fitLarge, charLarge);
        assertEquals(TransitVettingReport.CandidateAssessmentCategory.SIGNIFICANT_FALSE_POSITIVE_WARNING, vetLarge.assessmentCategory());
        assertTrue(vetLarge.eclipseDepthExceedsPlanetaryRegime());

        // Case E: Negative Control Pure White Noise -> INSUFFICIENT_EVIDENCE
        double[] fNoise = new double[n];
        for (int i = 0; i < n; i++) fNoise[i] = 1.0 + rng.nextGaussian() * 0.000080;
        LightCurve lcNoise = new LightCurve("CONTROL-NO-TRANSIT-NOISE", t, fNoise, e);
        BlsCandidate candNoise = bls.analyze(lcNoise, BlsConfig.defaultShortPeriodSearch(), null, null).getTopCandidate();
        TransitFitResult fitNoise = fitter.fit(lcNoise, candNoise, TransitFitConfig.defaultKeplerLongCadence(5772, 1625.35, Double.NaN, Double.NaN), null, null);
        PlanetaryCharacterizationResult charNoise = charEngine.characterizeFromPhysicalFit(
                "CONTROL-NO-TRANSIT-NOISE", fitNoise, sun, CharacterizationAssumptions.standardZeroAlbedoFullRedistribution(), null);
        TransitVettingReport vetNoise = vetter.vetCandidate(lcNoise, synthMeta, candNoise, fitNoise, charNoise);
        assertEquals(TransitVettingReport.CandidateAssessmentCategory.INSUFFICIENT_EVIDENCE, vetNoise.assessmentCategory());
    }

    private record RealSystemAnalysis(
            StellarParameters star,
            BlsCandidate blsTop,
            TransitFitResult fit,
            PlanetaryCharacterizationResult boxChar,
            PlanetaryCharacterizationResult physChar,
            TransitVettingReport vetting
    ) {
    }

    private static RealSystemAnalysis analyzeRealFitsSystem(
            NasaExoplanetTapClient tapClient,
            Path fitsPath,
            Path tempDir
    ) throws Exception {
        AstronomicalDataSet ds = new FitsLightCurveReader().read(fitsPath);
        ObservationMetadata meta = ds.getMetadata();
        PreprocessedLightCurve prep = new LightCurvePreprocessor().process(ds.getLightCurve());
        BlsPeriodogram pgram = new BoxLeastSquaresAnalyzer().analyze(
                prep.getDetrendedLightCurve(), BlsConfig.defaultShortPeriodSearch(), null, null);
        BlsCandidate top = pgram.getTopCandidate();

        NasaExoplanetTapClient.CatalogLookupResult lookup = tapClient.lookupByObservationMetadata(meta, true);
        StellarParameters star = lookup.stellarParameters();
        CatalogPlanetReference catRef = NasaExoplanetTapClient.matchPlanetByPeriod(lookup.systemPlanets(), top.periodDays());

        PlanetaryCharacterizationEngine charEngine = new PlanetaryCharacterizationEngine();
        CharacterizationAssumptions assumptions = CharacterizationAssumptions.standardZeroAlbedoFullRedistribution();
        PlanetaryCharacterizationResult boxChar = charEngine.characterize(meta.targetId(), top, star, assumptions, catRef);

        double arPrior = boxChar.scaledSemiMajorAxisArMonteCarlo().isAvailable()
                ? boxChar.scaledSemiMajorAxisArMonteCarlo().value() : Double.NaN;
        double arSig = boxChar.scaledSemiMajorAxisArMonteCarlo().isAvailable()
                ? Math.max(0.15, boxChar.scaledSemiMajorAxisArMonteCarlo().symmetricSigma()) : Double.NaN;
        double teff = star.effectiveTempKelvin().isAvailable() ? star.effectiveTempKelvin().value() : 5772.0;

        TransitFitConfig fitCfg = new TransitFitConfig(
                ExposureIntegrationConfig.forExposureSeconds(meta.exposureDurationSeconds()),
                TransitFitConfig.LimbDarkeningFitMode.CONSTRAINED_GAUSSIAN_PRIOR,
                TransitModelParameters.estimateKeplerQuadraticLimbDarkening(teff)[0],
                TransitModelParameters.estimateKeplerQuadraticLimbDarkening(teff)[1],
                0.08,
                arPrior,
                arSig,
                meta.estimatedThirdLightDilution(),
                true,
                800,
                1e-6,
                3.5
        );

        TransitFitResult fit = new PhysicalTransitFitter().fit(prep.getDetrendedLightCurve(), top, fitCfg, null, null);
        PlanetaryCharacterizationResult physChar = charEngine.characterizeFromPhysicalFit(
                meta.targetId(), fit, star, assumptions, catRef);
        TransitVettingReport vetting = new TransitVettingEngine().vetCandidate(
                prep.getDetrendedLightCurve(), meta, top, fit, physChar);

        // Verify JSON & CSV exporters
        Path jsonOut = tempDir.resolve(star.matchedHostname().replace(' ', '_') + "_phase4b.json");
        Path csvOut = tempDir.resolve(star.matchedHostname().replace(' ', '_') + "_phase4b_window.csv");
        TransitVettingExporter.exportJson(fit, boxChar, physChar, vetting, jsonOut);
        TransitVettingExporter.exportPhaseWindowCsv(fit, csvOut);
        assertTrue(Files.exists(jsonOut));
        assertTrue(Files.exists(csvOut));

        System.out.println("==========================================================================================");
        System.out.println("PHASE 4B PHYSICAL MODEL & VETTING SUMMARY: " + star.matchedHostname() + " (" + meta.targetId() + ")");
        System.out.printf(Locale.US, "  Exposure Metadata   : active=%.2f s (%.2f min) | cadence spacing=%.2f s (%.2f min) | CROWDSAP=%.4f%n",
                meta.exposureDurationSeconds(), meta.exposureDurationMinutes(),
                meta.medianCadenceSpacingSeconds(), meta.medianCadenceSpacingMinutes(), meta.crowdingFraction());
        System.out.printf(Locale.US, "  1. BLS Box Model    : Rp/R* = %.5f | Rp = %s | Dur = %.2f h%n",
                boxChar.radiusRatioAnalytical().value(),
                boxChar.planetRadiusEarthAnalytical().formatWithUncertainty("%.3f"),
                top.durationHours());
        System.out.printf(Locale.US, "  2. Physical Model   : Rp/R* = %s | Rp = %s (%s)%n",
                fit.fittedRadiusRatioRpOverRs().formatWithUncertainty("%.5f"),
                physChar.planetRadiusEarthAnalytical().formatWithUncertainty("%.3f"),
                physChar.planetRadiusJupiterMonteCarlo().formatWithUncertainty("%.3f"));
        System.out.printf(Locale.US, "     Geometry & LD    : b = %s | a/R* = %s | i = %s | T14 = %.2f h, T23 = %.2f h | u1=%.3f, u2=%.3f%n",
                fit.fittedImpactParameterB().formatWithUncertainty("%.3f"),
                fit.fittedScaledSemiMajorAxisAr().formatWithUncertainty("%.2f"),
                fit.derivedOrbitalInclinationDeg().formatWithUncertainty("%.2f"),
                fit.derivedTotalDurationT14Hours().value(),
                fit.derivedFullDurationT23Hours().value(),
                fit.limbDarkeningU1().value(), fit.limbDarkeningU2().value());
        System.out.printf(Locale.US, "     Fit Statistics   : chi2_red = %.3f | Delta-BIC vs Flat = %+.1f | Delta-BIC vs Box = %+.1f | corr(Rp/R*,b) = %+.3f%n",
                fit.reducedChiSquaredPhysicalModel(), fit.deltaBicVsFlat(), fit.deltaBicVsBlsBox(), fit.correlationRpRsWithImpactB());
        if (catRef != null) {
            System.out.printf(Locale.US, "  3. Published Catalog: %s | Rp_cat = %s (%s) | a/R*_cat = %s | i_cat = %s%n",
                    catRef.planetName(),
                    catRef.planetRadiusEarth().formatWithUncertainty("%.3f"),
                    catRef.planetRadiusJupiter().formatWithUncertainty("%.3f"),
                    catRef.scaledSemiMajorAxisAOverRstar().formatWithUncertainty("%.2f"),
                    catRef.orbitalInclinationDeg().formatWithUncertainty("%.2f"));
        }
        System.out.printf(Locale.US, "  4. Vetting Report   : [%s] %s%n",
                vetting.assessmentCategory().getDisplayName(), vetting.assessmentSummary());
        System.out.printf(Locale.US, "     Odd-Even Check   : Odd = %s (%d) vs Even = %s (%d) -> %.2f sigma (pass=%b)%n",
                vetting.oddTransitDepthPpm().formatWithUncertainty("%.1f"), vetting.oddTransitCount(),
                vetting.evenTransitDepthPpm().formatWithUncertainty("%.1f"), vetting.evenTransitCount(),
                vetting.oddEvenSignificanceSigma(), vetting.oddEvenConsistent());
        System.out.printf(Locale.US, "     Secondary Check  : Phase 0.50 = %s (SNR=%.2f) | Max Non-Primary Phase %.2f = %s (SNR=%.2f)%n",
                vetting.phase05SecondaryDepthPpm().formatWithUncertainty("%.1f"), vetting.phase05SecondarySnr(),
                vetting.maxSecondaryPhase(), vetting.maxSecondaryDepthPpm().formatWithUncertainty("%.1f"), vetting.maxSecondarySnr());
        System.out.println("==========================================================================================");

        return new RealSystemAnalysis(star, top, fit, boxChar, physChar, vetting);
    }

    private static double[] parseJsonArray(String json, String key) {
        int idx = json.indexOf("\"" + key + "\"");
        int start = json.indexOf("[", idx) + 1;
        int end = json.indexOf("]", start);
        String[] parts = json.substring(start, end).split(",");
        double[] res = new double[parts.length];
        for (int i = 0; i < parts.length; i++) {
            res[i] = Double.parseDouble(parts[i].trim());
        }
        return res;
    }
}
