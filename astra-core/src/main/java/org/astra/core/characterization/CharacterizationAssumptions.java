package org.astra.core.characterization;

import java.util.Objects;

/**
 * Explicit physical model assumptions used when deriving planetary quantities from transit photometry.
 *
 * @param bondAlbedo                 assumed planetary Bond albedo A_B in [0.0, 1.0)
 * @param heatRedistributionFactor   heat redistribution factor f in T_eq = T_eff * sqrt(R_star / a) * [f * (1 - A_B)]^(1/4):
 *                                   e.g., f = 0.25 for uniform full-planet redistribution, f = 0.50 for uniform dayside-only,
 *                                   f = 2/3 for instant reradiation (zero atmospheric circulation)
 * @param heatRedistributionRegime   human-readable label for the selected heat redistribution model
 * @param circularOrbitAssumed       whether orbital eccentricity e = 0 is assumed for Kepler's Third Law and transit chord geometry
 * @param monteCarloSamples          number of deterministic Monte Carlo samples for nonlinear / asymmetric uncertainty propagation
 * @param randomSeed                 deterministic RNG seed for Monte Carlo uncertainty sampling
 */
public record CharacterizationAssumptions(
        double bondAlbedo,
        double heatRedistributionFactor,
        String heatRedistributionRegime,
        boolean circularOrbitAssumed,
        int monteCarloSamples,
        long randomSeed
) {
    public static final int MAX_MONTE_CARLO_SAMPLES = 250_000;
    public static final double REDISTRIBUTION_FULL_UNIFORM = 0.25;
    public static final double REDISTRIBUTION_DAYSIDE_UNIFORM = 0.50;
    public static final double REDISTRIBUTION_INSTANT_RERADIATION = 2.0 / 3.0;

    public CharacterizationAssumptions {
        if (!Double.isFinite(bondAlbedo) || bondAlbedo < 0.0 || bondAlbedo >= 1.0) {
            throw new IllegalArgumentException("bondAlbedo must be finite and in [0.0, 1.0): " + bondAlbedo);
        }
        if (!Double.isFinite(heatRedistributionFactor) || heatRedistributionFactor < 0.20 || heatRedistributionFactor > 1.0) {
            throw new IllegalArgumentException("heatRedistributionFactor must be finite and in [0.20, 1.0]: " + heatRedistributionFactor);
        }
        Objects.requireNonNull(heatRedistributionRegime, "heatRedistributionRegime must not be null");
        if (monteCarloSamples < 100 || monteCarloSamples > MAX_MONTE_CARLO_SAMPLES) {
            throw new IllegalArgumentException("monteCarloSamples must be in [100, " + MAX_MONTE_CARLO_SAMPLES + "]: " + monteCarloSamples);
        }
    }

    /**
     * Standard zero-albedo (A_B = 0.0), uniform global heat redistribution (f = 1/4) convention
     * used by the NASA Exoplanet Archive (pl_eqt) and standard literature baselines.
     */
    public static CharacterizationAssumptions standardZeroAlbedoFullRedistribution() {
        return new CharacterizationAssumptions(
                0.0,
                REDISTRIBUTION_FULL_UNIFORM,
                "Uniform Global Redistribution (f = 1/4 = 0.25, isotropic 4pi reradiation)",
                true,
                20_000,
                20260401L
        );
    }

    /**
     * Alias for {@link #standardZeroAlbedoFullRedistribution()}.
     */
    public static CharacterizationAssumptions standardZeroAlbedoGlobalRedistribution() {
        return standardZeroAlbedoFullRedistribution();
    }

    /**
     * Earth-like Bond albedo ($A_B = 0.30$) with uniform global redistribution ($f = 1/4$).
     */
    public static CharacterizationAssumptions earthLikeAlbedoGlobalRedistribution() {
        return new CharacterizationAssumptions(
                0.30,
                0.25,
                "Uniform Global Redistribution (f = 1/4, Earth-like Bond albedo A_B = 0.30)",
                true,
                20_000,
                20260401L
        );
    }
}
