package org.astra.core.transit;

import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.BlsConfig;
import org.astra.core.bls.BlsPeriodogram;
import org.astra.core.bls.BoxLeastSquaresAnalyzer;
import org.astra.core.model.LightCurve;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Phase 4B: LimbDarkenedTransitModel & PhysicalTransitFitter Unit Tests")
class LimbDarkenedTransitModelTest {

    @Test
    @DisplayName("1. Exact uniform-disk (u1=0, u2=0) and concentric (z=0) limb-darkened analytical checks")
    void testAnalyticalUniformAndConcentricLimits() {
        double p = 0.10; // Rp/R* = 0.10 -> uniform transit depth = p^2 = 0.0100 (10,000 ppm)

        // Uniform disk at center z = 0
        double fUniformCenter = LimbDarkenedTransitModel.evaluateOccultedRelativeFluxFromZ(0.0, p, 0.0, 0.0);
        assertEquals(1.0 - p * p, fUniformCenter, 1e-12);

        // Uniform disk at interior point z = 0.5 (completely inside star since 0.5 <= 1 - 0.1)
        double fUniformInterior = LimbDarkenedTransitModel.evaluateOccultedRelativeFluxFromZ(0.5, p, 0.0, 0.0);
        assertEquals(1.0 - p * p, fUniformInterior, 1e-12);

        // Continuity between z = 0 and z = 1e-6 for quadratic limb darkening (u1=0.40, u2=0.26)
        double fLdZ0 = LimbDarkenedTransitModel.evaluateOccultedRelativeFluxFromZ(0.0, p, 0.40, 0.26);
        double fLdZSmall = LimbDarkenedTransitModel.evaluateOccultedRelativeFluxFromZ(1e-5, p, 0.40, 0.26);
        assertEquals(fLdZ0, fLdZSmall, 1e-7, "Quadrature near z->0 must match exact closed-form z=0 integral to < 0.1 ppm");

        // Because the center of a limb-darkened star is brighter than the disk average,
        // a central transit (z=0) MUST be deeper than p^2 = 0.01, whereas a limb grazing transit (z=0.95) MUST be shallower!
        double centralDepth = 1.0 - fLdZ0;
        assertTrue(centralDepth > p * p * 1.15, "Central limb-darkened depth must exceed uniform p^2: " + centralDepth);

        double fLdLimb = LimbDarkenedTransitModel.evaluateOccultedRelativeFluxFromZ(0.95, p, 0.40, 0.26);
        double limbDepth = 1.0 - fLdLimb;
        assertTrue(limbDepth < p * p * 0.60, "Grazing limb depth must be shallower than uniform p^2: " + limbDepth);

        // Out of transit (z >= 1 + p) must be exactly 1.0
        assertEquals(1.0, LimbDarkenedTransitModel.evaluateOccultedRelativeFluxFromZ(1.10001, p, 0.40, 0.26), 1e-15);
    }

    @Test
    @DisplayName("2. Finite-exposure integration (Kepler 27.1-min active exposure) vs instantaneous sampling")
    void testFiniteExposureIntegrationEffect() {
        // Short-period planet with a narrow transit chord (P = 0.8375 d, a/R* = 3.40, b = 0.82 grazing)
        TransitModelParameters grazingParams = new TransitModelParameters(
                0.8375,
                2455000.0,
                0.10,
                6.50,
                0.85,
                0.40,
                0.26,
                1.0,
                0.0,
                TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF
        );

        ExposureIntegrationConfig instCfg = ExposureIntegrationConfig.instantaneous();
        ExposureIntegrationConfig keplerLcCfg = ExposureIntegrationConfig.keplerLongCadenceDefault();

        // At mid-transit (t = T0), 27.1-minute integration averages over ingress/egress slopes, making the
        // observed mid-transit flux shallower than the instantaneous vertex depth!
        double fluxInstMid = LimbDarkenedTransitModel.evaluateAtTime(2455000.0, grazingParams, instCfg);
        double fluxKeplerMid = LimbDarkenedTransitModel.evaluateAtTime(2455000.0, grazingParams, keplerLcCfg);

        double depthInstPpm = (1.0 - fluxInstMid) * 1e6;
        double depthKeplerPpm = (1.0 - fluxKeplerMid) * 1e6;
        assertTrue(depthInstPpm > depthKeplerPpm + 200.0,
                "Instantaneous grazing vertex depth (" + depthInstPpm + " ppm) must exceed 27.1-min integrated depth (" + depthKeplerPpm + " ppm)");

        // Conversely, just outside instantaneous first contact (T0 - 0.52 * T14), finite exposure catches the start of ingress
        double t14Days = grazingParams.theoreticalTotalDurationT14Hours() / 24.0;
        double tShoulder = 2455000.0 - 0.52 * t14Days;
        double fluxInstShoulder = LimbDarkenedTransitModel.evaluateAtTime(tShoulder, grazingParams, instCfg);
        double fluxKeplerShoulder = LimbDarkenedTransitModel.evaluateAtTime(tShoulder, grazingParams, keplerLcCfg);
        assertEquals(1.0, fluxInstShoulder, 1e-9);
        assertTrue(fluxKeplerShoulder < 0.9999, "Finite exposure must smear ingress beyond instantaneous T14");
    }

    @Test
    @DisplayName("3. PhysicalTransitFitter recovery on synthetic central and grazing transits")
    void testPhysicalTransitFitterOnSyntheticSignals() {
        // Generate a synthetic grazing hot Jupiter (analogous to TrES-2 b: P=2.47d, Rp/R*=0.125, a/R*=7.6, b=0.84)
        TransitModelParameters trueParams = new TransitModelParameters(
                2.4706,
                2455001.20,
                0.1250,
                7.60,
                0.84,
                0.40,
                0.26,
                1.0,
                0.0,
                TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF
        );
        ExposureIntegrationConfig expCfg = ExposureIntegrationConfig.keplerLongCadenceDefault();

        int n = 600;
        double dt = 0.020434; // 29.42 min cadence spacing
        double[] t = new double[n];
        double[] f = new double[n];
        double[] e = new double[n];
        Random rng = new Random(12345L);
        double sigma = 0.000080; // 80 ppm noise

        for (int i = 0; i < n; i++) {
            t[i] = 2455000.0 + i * dt;
            double modelF = LimbDarkenedTransitModel.evaluateAtTime(t[i], trueParams, expCfg);
            f[i] = modelF + rng.nextGaussian() * sigma;
            e[i] = sigma;
        }

        LightCurve lc = new LightCurve("SYNTHETIC-GRAZING-HJ", t, f, e);
        BlsPeriodogram pgram = new BoxLeastSquaresAnalyzer().analyze(
                lc, BlsConfig.defaultShortPeriodSearch(), null, null);
        BlsCandidate topBls = pgram.getTopCandidate();
        assertNotNull(topBls);

        // Note that BLS box-model depth underestimates true Rp/R* = 0.125 because the transit is V-shaped grazing!
        double kBls = Math.sqrt(topBls.transitDepth());
        assertTrue(kBls < 0.115, "BLS box model should underestimate Rp/R* on grazing V-shaped transit: got " + kBls);

        // Fit with PhysicalTransitFitter
        TransitFitConfig fitCfg = TransitFitConfig.defaultKeplerLongCadence(5850.0, 1625.35, 7.60, 0.40);
        TransitFitResult fitRes = new PhysicalTransitFitter().fit(lc, topBls, fitCfg, null, null);

        double kFit = fitRes.fittedRadiusRatioRpOverRs().value();
        double bFit = fitRes.fittedImpactParameterB().value();
        System.out.printf("Synthetic Grazing Fit: True Rp/R*=0.1250 | BLS sqrt(depth)=%.4f | Physical Fit Rp/R*=%.4f +/- %.4f | b=%.3f | DeltaBIC_vs_Box=%+.1f%n",
                kBls, kFit, fitRes.fittedRadiusRatioRpOverRs().symmetricSigma(), bFit, fitRes.deltaBicVsBlsBox());

        // Physical model must substantially reduce the BLS box-model underestimation and prefer the limb-darkened fit (DeltaBIC > 0)
        assertTrue(Math.abs(kFit - 0.1250) < Math.abs(kBls - 0.1250),
                "Physical limb-darkened fit Rp/R* (" + kFit + ") must be closer to true 0.1250 than BLS box (" + kBls + ")");
        assertTrue(bFit > 0.70, "Physical fit must identify high impact parameter b > 0.70, got " + bFit);
        assertTrue(fitRes.deltaBicVsBlsBox() > 20.0, "Physical model must strongly improve BIC over rectangular box on V-shaped grazing transit");
    }

    @Test
    @DisplayName("4. Rejects unphysical parameter bounds and Kipping limb-darkening violations")
    void testParameterValidationBounds() {
        assertThrows(IllegalArgumentException.class, () -> new TransitModelParameters(
                -1.0, 2455000.0, 0.1, 5.0, 0.2, 0.4, 0.2, 1.0, 0.0,
                TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF));
        assertThrows(IllegalArgumentException.class, () -> new TransitModelParameters(
                1.0, 2455000.0, 0.1, 5.0, 0.2, 0.8, 0.5, 1.0, 0.0, // u1 + u2 = 1.3 > 1.0!
                TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF));
        assertThrows(IllegalArgumentException.class, () -> new TransitModelParameters(
                1.0, 2455000.0, 0.1, 0.8, 0.2, 0.4, 0.2, 1.0, 0.0, // a/R* = 0.8 < 1.05!
                TransitModelParameters.LimbDarkeningProvenance.ASSUMED_FROM_TEFF));
    }
}
