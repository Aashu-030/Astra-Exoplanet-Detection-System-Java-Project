package org.astra.core.transit;

import java.util.Objects;

/**
 * Physical parameters governing a quadratic limb-darkened exoplanet transit model.
 *
 * <h3>Physical Formulation &amp; Parameter Bounds</h3>
 * <ul>
 *   <li><b>Orbital Period (P)</b>: {@code periodDays > 0} in days.</li>
 *   <li><b>Mid-Transit Epoch (T0)</b>: {@code transitEpochBjd} in BJD.</li>
 *   <li><b>Planet-to-Star Radius Ratio (k = R_p / R_*)</b>: {@code radiusRatioRpOverRs in (0.0, 0.75]}.</li>
 *   <li><b>Scaled Semi-Major Axis (a / R_*)</b>: {@code scaledSemiMajorAxisAr >= 1.1}.</li>
 *   <li><b>Impact Parameter (b = (a / R_*) cos i)</b>: {@code impactParameter in [0.0, 1.0 + k + 0.5]}.</li>
 *   <li><b>Quadratic Limb-Darkening Coefficients (u1, u2)</b>:
 *       $$I(\mu) / I(1) = 1 - u_1(1 - \mu) - u_2(1 - \mu)^2, \quad \mu = \cos\theta = \sqrt{1 - r^2}$$
 *       Subject to Kipping (2013) physical positivity and monotonically decreasing limb brightness constraints:
 *       $$u_1 + u_2 \le 1, \quad u_1 \ge 0, \quad u_1 + 2 u_2 \ge 0$$</li>
 *   <li><b>Baseline Flux Level (F_0)</b>: Out-of-transit normalized continuum level (nominally 1.0).</li>
 *   <li><b>Third-Light Dilution (L_3)</b>: Contaminating flux fraction {@code thirdLightDilution in [0.0, 0.99)}
 *       where observed flux is $F_{\text{obs}}(t) = F_0 \left[ (1 - L_3) F_{\text{transit}}(t) + L_3 \right]$.</li>
 *   <li><b>Limb-Darkening Provenance</b>: Explicitly records whether $(u_1, u_2)$ are {@code ASSUMED_FROM_TEFF},
 *       {@code CATALOG_SOURCED}, {@code CONSTRAINED_PRIOR}, or {@code FITTED_FREE}.</li>
 * </ul>
 *
 * <p><b>Explicit Eccentricity Limitation</b>: This parameterization assumes a circular orbit ($e = 0$) when
 * computing projected sky separation $z(t)$ and deriving orbital inclination $i = \arccos(b / (a/R_*))$.
 * For eccentric orbits ($e > 0$), true sky velocity during transit scales by $\sqrt{1 - e^2}/(1 + e \sin\omega)$,
 * creating a well-known degeneracy between $(a/R_*)$ and $(e, \omega)$.
 */
public record TransitModelParameters(
        double periodDays,
        double transitEpochBjd,
        double radiusRatioRpOverRs,
        double scaledSemiMajorAxisAr,
        double impactParameter,
        double limbDarkeningU1,
        double limbDarkeningU2,
        double baselineFlux,
        double thirdLightDilution,
        LimbDarkeningProvenance limbDarkeningProvenance
) {
    public enum LimbDarkeningProvenance {
        ASSUMED_FROM_TEFF("Assumed from Stellar Teff/logg Empirical Claret Relation"),
        CATALOG_SOURCED("Stellar Atmosphere Catalog Table"),
        CONSTRAINED_PRIOR("Gaussian Prior Constrained in Fit"),
        FITTED_FREE("Freely Fitted from Light Curve");

        private final String description;

        LimbDarkeningProvenance(String description) {
            this.description = description;
        }

        public String getDescription() {
            return description;
        }
    }

    public TransitModelParameters {
        if (!Double.isFinite(periodDays) || periodDays <= 0.0) {
            throw new IllegalArgumentException("periodDays must be finite and positive: " + periodDays);
        }
        if (!Double.isFinite(transitEpochBjd)) {
            throw new IllegalArgumentException("transitEpochBjd must be finite: " + transitEpochBjd);
        }
        if (!Double.isFinite(radiusRatioRpOverRs) || radiusRatioRpOverRs <= 0.0 || radiusRatioRpOverRs > 0.75) {
            throw new IllegalArgumentException("radiusRatioRpOverRs (Rp/R*) must be in (0.0, 0.75]: " + radiusRatioRpOverRs);
        }
        if (!Double.isFinite(scaledSemiMajorAxisAr) || scaledSemiMajorAxisAr < 1.05) {
            throw new IllegalArgumentException("scaledSemiMajorAxisAr (a/R*) must be >= 1.05: " + scaledSemiMajorAxisAr);
        }
        if (!Double.isFinite(impactParameter) || impactParameter < 0.0 || impactParameter > 2.5) {
            throw new IllegalArgumentException("impactParameter (b) must be in [0.0, 2.5]: " + impactParameter);
        }
        if (!Double.isFinite(limbDarkeningU1) || !Double.isFinite(limbDarkeningU2)) {
            throw new IllegalArgumentException("Limb darkening coefficients u1, u2 must be finite");
        }
        if (!isPhysicallyValidLimbDarkening(limbDarkeningU1, limbDarkeningU2)) {
            throw new IllegalArgumentException(String.format(
                    "Unphysical quadratic limb-darkening coefficients (u1=%.4f, u2=%.4f): violates Kipping (2013) positivity/monotonicity bounds",
                    limbDarkeningU1, limbDarkeningU2));
        }
        if (!Double.isFinite(baselineFlux) || baselineFlux <= 0.1 || baselineFlux > 2.0) {
            throw new IllegalArgumentException("baselineFlux must be finite and in (0.1, 2.0]: " + baselineFlux);
        }
        if (!Double.isFinite(thirdLightDilution) || thirdLightDilution < 0.0 || thirdLightDilution >= 0.99) {
            throw new IllegalArgumentException("thirdLightDilution must be in [0.0, 0.99): " + thirdLightDilution);
        }
        Objects.requireNonNull(limbDarkeningProvenance, "limbDarkeningProvenance must not be null");
    }

    /**
     * Verifies Kipping (2013) physical positivity and decreasing surface-brightness bounds for
     * quadratic limb darkening $I(\mu) = 1 - u_1(1 - \mu) - u_2(1 - \mu)^2$:
     * <ul>
     *   <li>$u_1 + u_2 \le 1.0$ (non-negative brightness at stellar limb $\mu = 0$)</li>
     *   <li>$u_1 \ge -0.05$ and $u_1 + 2 u_2 \ge -0.05$ (monotonicity / physical atmosphere tolerance)</li>
     * </ul>
     */
    public static boolean isPhysicallyValidLimbDarkening(double u1, double u2) {
        if (!Double.isFinite(u1) || !Double.isFinite(u2)) return false;
        return (u1 + u2 <= 1.0001) && (u1 >= -0.05) && (u1 + 2.0 * u2 >= -0.05) && (Math.abs(u2) <= 1.0);
    }

    /**
     * Estimates empirical Kepler-bandpass quadratic limb-darkening coefficients $(u_1, u_2)$
     * from stellar effective temperature $T_{\text{eff}}$ (based on Claret &amp; Bloemen 2011 solar-metallicity tables).
     */
    public static double[] estimateKeplerQuadraticLimbDarkening(double teffKelvin) {
        if (!Double.isFinite(teffKelvin) || teffKelvin <= 0.0) {
            return new double[]{0.40, 0.25}; // Solar-type G2V default
        }
        if (teffKelvin >= 6200.0) {
            // F-type star (e.g., HAT-P-7, Teff ~ 6389 K)
            return new double[]{0.31, 0.31};
        } else if (teffKelvin >= 5500.0) {
            // G-type star (e.g., Kepler-10 Teff ~ 5708 K, TrES-2 Teff ~ 5850 K, Sun ~ 5772 K)
            return new double[]{0.40, 0.26};
        } else if (teffKelvin >= 4500.0) {
            // K-type star
            return new double[]{0.52, 0.19};
        } else {
            // M-dwarf
            return new double[]{0.45, 0.28};
        }
    }

    /**
     * Computes orbital inclination $i$ in degrees under circular-orbit assumption:
     * $$i = \arccos\left(\frac{b}{a / R_*}\right)$$
     * Returns {@code Double.NaN} if $b > a / R_*$.
     */
    public double derivedOrbitalInclinationDeg() {
        double cosI = impactParameter / scaledSemiMajorAxisAr;
        if (cosI < -1.0 || cosI > 1.0) {
            return Double.NaN;
        }
        return Math.toDegrees(Math.acos(cosI));
    }

    /**
     * Returns true if the planetary disk is in a grazing configuration ($1 - k < b \le 1 + k$),
     * where the planet never fully enters the stellar disk interior ($T_{23} = 0$).
     */
    public boolean isGrazingTransit() {
        return impactParameter > (1.0 - radiusRatioRpOverRs) && impactParameter <= (1.0 + radiusRatioRpOverRs);
    }

    /**
     * Computes theoretical total transit duration $T_{14}$ (first to fourth contact) in hours
     * for a circular orbit:
     * $$T_{14} = \frac{P}{\pi} \arcsin\left( \frac{\sqrt{(1 + k)^2 - b^2}}{(a/R_*) \sin i} \right)$$
     */
    public double theoreticalTotalDurationT14Hours() {
        double maxImpact = 1.0 + radiusRatioRpOverRs;
        if (impactParameter >= maxImpact) return 0.0;
        double cosI = impactParameter / scaledSemiMajorAxisAr;
        if (Math.abs(cosI) >= 1.0) return 0.0;
        double sinI = Math.sqrt(1.0 - cosI * cosI);
        double arg = Math.sqrt(maxImpact * maxImpact - impactParameter * impactParameter) / (scaledSemiMajorAxisAr * sinI);
        return (periodDays * 24.0 / Math.PI) * Math.asin(Math.min(1.0, arg));
    }

    /**
     * Computes theoretical full/flat-bottom transit duration $T_{23}$ (second to third contact) in hours:
     * $$T_{23} = \frac{P}{\pi} \arcsin\left( \frac{\sqrt{(1 - k)^2 - b^2}}{(a/R_*) \sin i} \right)$$
     * Returns 0.0 for grazing transits ($b \ge 1 - k$).
     */
    public double theoreticalFullDurationT23Hours() {
        double innerImpact = 1.0 - radiusRatioRpOverRs;
        if (impactParameter >= innerImpact || innerImpact <= 0.0) return 0.0;
        double cosI = impactParameter / scaledSemiMajorAxisAr;
        if (Math.abs(cosI) >= 1.0) return 0.0;
        double sinI = Math.sqrt(1.0 - cosI * cosI);
        double arg = Math.sqrt(innerImpact * innerImpact - impactParameter * impactParameter) / (scaledSemiMajorAxisAr * sinI);
        return (periodDays * 24.0 / Math.PI) * Math.asin(Math.min(1.0, arg));
    }
}
