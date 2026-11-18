package org.astra.core.transit;

import java.util.Objects;

/**
 * Configuration for the Physical Transit Fitting Engine ({@link PhysicalTransitFitter}).
 *
 * @param exposureConfig            finite-exposure integration settings
 * @param limbDarkeningMode         whether $(u_1, u_2)$ are fixed to stellar priors, constrained with Gaussian priors, or fitted freely
 * @param fixedOrPriorU1            initial or prior value for $u_1$
 * @param fixedOrPriorU2            initial or prior value for $u_2$
 * @param limbDarkeningPriorSigma   1-sigma Gaussian prior width on $u_1, u_2$ when {@code CONSTRAINED_GAUSSIAN_PRIOR} is active
 * @param stellarDensityPriorAr     stellar-catalog prior on scaled semi-major axis $(a/R_*)_{\text{star}}$ (or {@code Double.NaN} if uninformative)
 * @param stellarDensityPriorSigma  1-sigma uncertainty on $(a/R_*)_{\text{star}}$ from $M_*, R_*$
 * @param thirdLightDilution        fixed third-light contamination fraction $L_3 \in [0, 0.99)$ (from FITS {@code 1 - CROWDSAP} or 0.0)
 * @param fitOrbitalPeriod          whether to refine the BLS orbital period $P$ locally
 * @param maxIterationsPerStart     bounded maximum objective evaluations per starting point
 * @param convergenceTolerance      relative $\chi^2$ and parameter step convergence threshold
 * @param phaseWindowDurationFactor local phase window around transit ($\pm \text{factor} \times T_{\text{dur}}$) included in fit for speed and local baseline fidelity
 */
public record TransitFitConfig(
        ExposureIntegrationConfig exposureConfig,
        LimbDarkeningFitMode limbDarkeningMode,
        double fixedOrPriorU1,
        double fixedOrPriorU2,
        double limbDarkeningPriorSigma,
        double stellarDensityPriorAr,
        double stellarDensityPriorSigma,
        double thirdLightDilution,
        boolean fitOrbitalPeriod,
        int maxIterationsPerStart,
        double convergenceTolerance,
        double phaseWindowDurationFactor
) {
    public static final int MAX_ALLOWED_ITERATIONS = 50_000;

    public enum LimbDarkeningFitMode {
        FIXED_STELLAR_PRIOR,
        CONSTRAINED_GAUSSIAN_PRIOR,
        FREE_KIPPING_BOUNDED
    }

    public TransitFitConfig {
        Objects.requireNonNull(exposureConfig, "exposureConfig must not be null");
        Objects.requireNonNull(limbDarkeningMode, "limbDarkeningMode must not be null");
        if (!TransitModelParameters.isPhysicallyValidLimbDarkening(fixedOrPriorU1, fixedOrPriorU2)) {
            throw new IllegalArgumentException("Invalid prior limb darkening (u1=" + fixedOrPriorU1 + ", u2=" + fixedOrPriorU2 + ")");
        }
        if (!Double.isFinite(limbDarkeningPriorSigma) || limbDarkeningPriorSigma <= 0.0) {
            throw new IllegalArgumentException("limbDarkeningPriorSigma must be positive");
        }
        if (!Double.isFinite(thirdLightDilution) || thirdLightDilution < 0.0 || thirdLightDilution >= 0.99) {
            throw new IllegalArgumentException("thirdLightDilution must be in [0.0, 0.99): " + thirdLightDilution);
        }
        if (maxIterationsPerStart < 20 || maxIterationsPerStart > MAX_ALLOWED_ITERATIONS) {
            throw new IllegalArgumentException("maxIterationsPerStart must be in [20, " + MAX_ALLOWED_ITERATIONS + "]");
        }
        if (!Double.isFinite(convergenceTolerance) || convergenceTolerance <= 0.0) {
            throw new IllegalArgumentException("convergenceTolerance must be positive");
        }
        if (!Double.isFinite(phaseWindowDurationFactor) || phaseWindowDurationFactor < 2.0) {
            throw new IllegalArgumentException("phaseWindowDurationFactor must be >= 2.0");
        }
    }

    /**
     * Standard Kepler Long-Cadence physical transit fit configuration with solar-type limb darkening
     * constrained by a $\sigma_u = 0.08$ Gaussian prior.
     */
    public static TransitFitConfig defaultKeplerLongCadence(double teffKelvin, double exposureSeconds, double arPrior, double arPriorSigma) {
        double[] u = TransitModelParameters.estimateKeplerQuadraticLimbDarkening(teffKelvin);
        return new TransitFitConfig(
                ExposureIntegrationConfig.forExposureSeconds(exposureSeconds),
                LimbDarkeningFitMode.CONSTRAINED_GAUSSIAN_PRIOR,
                u[0],
                u[1],
                0.08,
                arPrior,
                arPriorSigma,
                0.0,
                true,
                800,
                1e-6,
                3.5
        );
    }
}
