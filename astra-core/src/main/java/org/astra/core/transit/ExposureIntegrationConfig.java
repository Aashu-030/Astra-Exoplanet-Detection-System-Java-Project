package org.astra.core.transit;

/**
 * Configuration for finite-exposure telescope integration (cadence smearing).
 *
 * <h3>Why Finite-Exposure Integration Is Mandatory for Kepler Long-Cadence Data</h3>
 * <p>Kepler long-cadence observations co-add 270 frames of 6.0198 s each ($\Delta t_{\text{exp}} \approx 1625.35\text{ s} = 27.09\text{ min}$
 * active photon integration across a $29.4244\text{ min}$ cadence interval). Evaluating an instantaneous transit model
 * only at the cadence mid-point $t_i$ ignores the boxcar time-averaging:
 * $$\bar{F}(t_i) = \frac{1}{\Delta t_{\text{exp}}} \int_{t_i - \Delta t_{\text{exp}}/2}^{t_i + \Delta t_{\text{exp}}/2} F(t)\,dt$$
 * For short-duration or high-impact-parameter transits (such as {@code Kepler-10 b} with $T_{\text{dur}} \approx 1.8\text{ h}$
 * or grazing {@code TrES-2 b} with $T_{\text{dur}} \approx 1.7\text{ h}$), finite exposure integration smooths the
 * ingress/egress shoulders, lengthens $T_{14}$ by $\sim \Delta t_{\text{exp}}$, shortens $T_{23}$ by $\sim \Delta t_{\text{exp}}$,
 * and reduces the apparent mid-transit vertex depth.
 */
public record ExposureIntegrationConfig(
        double exposureDurationSeconds,
        int supersampleNodes,
        boolean adaptiveConvergenceCheck,
        double convergenceTolerancePpm
) {
    public static final int MAX_SUPERSAMPLE_NODES = 65;

    public ExposureIntegrationConfig {
        if (!Double.isFinite(exposureDurationSeconds) || exposureDurationSeconds < 0.0 || exposureDurationSeconds > 86_400.0) {
            throw new IllegalArgumentException("exposureDurationSeconds must be in [0.0, 86400.0]: " + exposureDurationSeconds);
        }
        if (supersampleNodes < 1 || supersampleNodes > MAX_SUPERSAMPLE_NODES) {
            throw new IllegalArgumentException("supersampleNodes must be in [1, " + MAX_SUPERSAMPLE_NODES + "]: " + supersampleNodes);
        }
        if (!Double.isFinite(convergenceTolerancePpm) || convergenceTolerancePpm <= 0.0) {
            throw new IllegalArgumentException("convergenceTolerancePpm must be positive: " + convergenceTolerancePpm);
        }
    }

    public double exposureDurationDays() {
        return exposureDurationSeconds / 86_400.0;
    }

    public double exposureDurationMinutes() {
        return exposureDurationSeconds / 60.0;
    }

    /**
     * Instantaneous evaluation (zero exposure smearing, 1 node).
     */
    public static ExposureIntegrationConfig instantaneous() {
        return new ExposureIntegrationConfig(0.0, 1, false, 1.0);
    }

    /**
     * Default NASA Kepler Long Cadence active integration ($1625.3468\text{ s} \approx 27.09\text{ min}$,
     * 11-node Gauss-Legendre / midpoint quadrature with adaptive 21-node convergence verification).
     */
    public static ExposureIntegrationConfig keplerLongCadenceDefault() {
        return new ExposureIntegrationConfig(1625.3468, 11, true, 0.5);
    }

    /**
     * Creates an exposure integration configuration from extracted FITS exposure duration in seconds.
     */
    public static ExposureIntegrationConfig forExposureSeconds(double exposureSeconds) {
        if (exposureSeconds <= 5.0) {
            return instantaneous();
        }
        int nodes = (exposureSeconds >= 600.0) ? 11 : 5;
        return new ExposureIntegrationConfig(exposureSeconds, nodes, true, 0.5);
    }
}
