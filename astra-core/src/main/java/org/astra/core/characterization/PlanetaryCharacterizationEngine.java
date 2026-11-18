package org.astra.core.characterization;

import org.astra.core.bls.BlsCandidate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * Research-Grade Planetary Physical Characterization &amp; Uncertainty Propagation Engine.
 *
 * <h3>Physical Constants (IAU 2015 Resolution B2 / B3 &amp; CODATA)</h3>
 * <ul>
 *   <li>Nominal Solar Radius: R_sun = 695,700.0 km</li>
 *   <li>Nominal Equatorial Earth Radius: R_earth = 6,378.137 km (R_sun / R_earth = 109.07558)</li>
 *   <li>Nominal Equatorial Jupiter Radius: R_jup = 71,492.0 km (R_sun / R_jup = 9.7311587)</li>
 *   <li>Nominal Solar Mass Parameter: (GM)_sun = 1.3271244e20 m^3 s^-2</li>
 *   <li>Astronomical Unit (IAU 2012 exact): 1 AU = 149,597,870.700 km</li>
 *   <li>Julian Day: 1 d = 86,400.0 s</li>
 * </ul>
 */
public class PlanetaryCharacterizationEngine {

    private static final Logger log = LoggerFactory.getLogger(PlanetaryCharacterizationEngine.class);

    // IAU 2015 Resolution B3 Nominal Constants
    public static final double SOLAR_RADIUS_KM = 695_700.0;
    public static final double EARTH_EQUATORIAL_RADIUS_KM = 6_378.137;
    public static final double JUPITER_EQUATORIAL_RADIUS_KM = 71_492.0;
    public static final double AU_KM = 149_597_870.700;
    public static final double GM_SOLAR_M3_S2 = 1.3271244e20;
    public static final double SECONDS_PER_DAY = 86_400.0;

    public static final double NOMINAL_SOLAR_RADIUS_M = SOLAR_RADIUS_KM * 1000.0;
    public static final double NOMINAL_EARTH_EQUATORIAL_RADIUS_M = EARTH_EQUATORIAL_RADIUS_KM * 1000.0;
    public static final double NOMINAL_JUPITER_EQUATORIAL_RADIUS_M = JUPITER_EQUATORIAL_RADIUS_KM * 1000.0;
    public static final double ASTRONOMICAL_UNIT_M = AU_KM * 1000.0;

    public static final double SOLAR_TO_EARTH_RADII = SOLAR_RADIUS_KM / EARTH_EQUATORIAL_RADIUS_KM;   // 109.07558116
    public static final double SOLAR_TO_JUPITER_RADII = SOLAR_RADIUS_KM / JUPITER_EQUATORIAL_RADIUS_KM; // 9.73115873
    public static final double AU_TO_SOLAR_RADII = AU_KM / SOLAR_RADIUS_KM;                           // 215.03215567

    /**
     * Static convenience overload using {@code star.queryIdentifier()} as the targetId.
     */
    public static PlanetaryCharacterizationResult characterize(
            BlsCandidate candidate,
            StellarParameters star,
            CharacterizationAssumptions assumptions,
            CatalogPlanetReference catalogRef
    ) {
        return new PlanetaryCharacterizationEngine().characterize(
                star != null ? star.queryIdentifier() : "UNKNOWN",
                candidate,
                star,
                assumptions,
                catalogRef
        );
    }

    /**
     * Characterizes a physical limb-darkened transit fit result ({@link org.astra.core.transit.TransitFitResult})
     * using host-star parameters and explicit model assumptions.
     *
     * <p>Unlike a 1D rectangular box fit, the physical limb-darkened model provides a directly fitted
     * planet-to-star radius ratio $R_p/R_*$ (corrected for stellar limb darkening, grazing impact parameter $b$,
     * and finite-exposure integration smearing), as well as fitted impact parameter $b$ and derived orbital
     * inclination $i = \arccos(b / (a/R_*))$.
     */
    public PlanetaryCharacterizationResult characterizeFromPhysicalFit(
            String targetId,
            org.astra.core.transit.TransitFitResult physicalFit,
            StellarParameters star,
            CharacterizationAssumptions assumptions,
            CatalogPlanetReference catalogRef
    ) {
        Objects.requireNonNull(targetId, "targetId must not be null");
        Objects.requireNonNull(physicalFit, "physicalFit must not be null");
        Objects.requireNonNull(star, "star must not be null");
        Objects.requireNonNull(assumptions, "assumptions must not be null");

        double pDays = physicalFit.fittedPeriodDays().value();
        double pSigmaDays = physicalFit.fittedPeriodDays().symmetricSigma();
        double kVal = physicalFit.fittedRadiusRatioRpOverRs().value();
        double kSigma = physicalFit.fittedRadiusRatioRpOverRs().symmetricSigma();

        List<String> warnings = new ArrayList<>(physicalFit.warningFlags());
        List<String> limitations = new ArrayList<>(physicalFit.scientificNotes());
        limitations.add("Equilibrium temperature T_eq is a theoretical blackbody radiative-balance model estimate (Bond albedo A_B="
                + assumptions.bondAlbedo() + ", heat factor f=" + assumptions.heatRedistributionFactor()
                + "); it is NOT a directly measured atmospheric or surface temperature.");
        limitations.add("Transit photometry alone does not measure planetary mass, bulk density, atmospheric composition, or habitability.");

        boolean hasRStar = star.radiusSolar().isAvailable() && star.radiusSolar().value() > 0.0;
        boolean hasMStar = star.massSolar().isAvailable() && star.massSolar().value() > 0.0;
        boolean hasTeff = star.effectiveTempKelvin().isAvailable() && star.effectiveTempKelvin().value() > 0.0;

        MeasuredParameter kAnalytic = physicalFit.fittedRadiusRatioRpOverRs();

        // Analytical Planet Radius from physically fitted Rp/R*
        MeasuredParameter rpEarthAnalytic = MeasuredParameter.unavailable("R_earth");
        if (hasRStar) {
            double rStar = star.radiusSolar().value();
            double rStarUp = Double.isFinite(star.radiusSolar().upperUncertainty()) ? star.radiusSolar().upperUncertainty() : 0.0;
            double rStarLow = Double.isFinite(star.radiusSolar().lowerUncertainty()) ? star.radiusSolar().lowerUncertainty() : rStarUp;
            double rpEarth = kVal * rStar * SOLAR_TO_EARTH_RADII;
            double relVarUp = Math.pow(kSigma / kVal, 2) + Math.pow(rStarUp / rStar, 2);
            double relVarLow = Math.pow(kSigma / kVal, 2) + Math.pow(rStarLow / rStar, 2);
            rpEarthAnalytic = new MeasuredParameter(
                    rpEarth,
                    rpEarth * Math.sqrt(relVarUp),
                    rpEarth * Math.sqrt(relVarLow),
                    "R_earth",
                    "Physical Limb-Darkened Fit: (Rp/R*)_fit * R_*"
            );
        }

        // Analytical Semi-Major Axis
        MeasuredParameter aAuAnalytic = MeasuredParameter.unavailable("AU");
        if (hasMStar) {
            double mStar = star.massSolar().value();
            double mStarSig = star.massSolar().symmetricSigma();
            double aAu = computeSemiMajorAxisAu(pDays, mStar);
            double relVar = Math.pow((1.0 / 3.0) * (mStarSig / mStar), 2) + Math.pow((2.0 / 3.0) * (pSigmaDays / pDays), 2);
            aAuAnalytic = MeasuredParameter.ofSymmetric(aAu, aAu * Math.sqrt(relVar), "AU",
                    "Analytical Kepler's 3rd Law: ((G M_* P^2)/(4 pi^2))^(1/3)");
        }

        // Analytical Equilibrium Temperature
        MeasuredParameter tEqAnalytic = MeasuredParameter.unavailable("K");
        if (hasRStar && hasMStar && hasTeff) {
            double rStar = star.radiusSolar().value();
            double rStarSig = star.radiusSolar().symmetricSigma();
            double mStar = star.massSolar().value();
            double mStarSig = star.massSolar().symmetricSigma();
            double teff = star.effectiveTempKelvin().value();
            double teffSig = star.effectiveTempKelvin().symmetricSigma();
            double aAu = computeSemiMajorAxisAu(pDays, mStar);
            double teq = computeEquilibriumTempK(teff, rStar, aAu, assumptions.bondAlbedo(), assumptions.heatRedistributionFactor());
            double relVar = Math.pow(teffSig / teff, 2)
                    + Math.pow(0.5 * (rStarSig / rStar), 2)
                    + Math.pow((1.0 / 6.0) * (mStarSig / mStar), 2)
                    + Math.pow((1.0 / 3.0) * (pSigmaDays / pDays), 2);
            tEqAnalytic = MeasuredParameter.ofSymmetric(teq, teq * Math.sqrt(relVar), "K",
                    "Analytical Radiative Balance (A_B=" + assumptions.bondAlbedo() + ", f=" + assumptions.heatRedistributionFactor() + ")");
        }

        // Monte Carlo Uncertainty Propagation on physically fitted Rp/R*
        int nMc = assumptions.monteCarloSamples();
        Random rng = new Random(assumptions.randomSeed());
        double[] mcK = new double[nMc];
        double[] mcRpEarth = hasRStar ? new double[nMc] : null;
        double[] mcRpJup = hasRStar ? new double[nMc] : null;
        double[] mcRpKm = hasRStar ? new double[nMc] : null;
        double[] mcAAu = hasMStar ? new double[nMc] : null;
        double[] mcAKm = hasMStar ? new double[nMc] : null;
        double[] mcAr = (hasRStar && hasMStar) ? new double[nMc] : null;
        double[] mcTeq = (hasRStar && hasMStar && hasTeff) ? new double[nMc] : null;

        for (int i = 0; i < nMc; i++) {
            double kSample = drawPositiveTruncatedSplitNormal(rng, kVal, kSigma, kSigma, 1e-5);
            double pSample = drawPositiveTruncatedSplitNormal(rng, pDays, pSigmaDays, pSigmaDays, 1e-5);
            mcK[i] = kSample;

            double rStarSample = Double.NaN;
            if (hasRStar) {
                rStarSample = drawPositiveTruncatedSplitNormal(rng,
                        star.radiusSolar().value(),
                        star.radiusSolar().upperUncertainty(),
                        star.radiusSolar().lowerUncertainty(),
                        0.01);
                mcRpEarth[i] = kSample * rStarSample * SOLAR_TO_EARTH_RADII;
                mcRpJup[i] = kSample * rStarSample * SOLAR_TO_JUPITER_RADII;
                mcRpKm[i] = kSample * rStarSample * SOLAR_RADIUS_KM;
            }

            double aAuSample = Double.NaN;
            if (hasMStar) {
                double mStarSample = drawPositiveTruncatedSplitNormal(rng,
                        star.massSolar().value(),
                        star.massSolar().upperUncertainty(),
                        star.massSolar().lowerUncertainty(),
                        0.01);
                aAuSample = computeSemiMajorAxisAu(pSample, mStarSample);
                mcAAu[i] = aAuSample;
                mcAKm[i] = aAuSample * AU_KM;
                if (hasRStar) {
                    mcAr[i] = (aAuSample * AU_TO_SOLAR_RADII) / rStarSample;
                }
            }

            if (hasRStar && hasMStar && hasTeff) {
                double teffSample = drawPositiveTruncatedSplitNormal(rng,
                        star.effectiveTempKelvin().value(),
                        star.effectiveTempKelvin().upperUncertainty(),
                        star.effectiveTempKelvin().lowerUncertainty(),
                        500.0);
                mcTeq[i] = computeEquilibriumTempK(teffSample, rStarSample, aAuSample,
                        assumptions.bondAlbedo(), assumptions.heatRedistributionFactor());
            }
        }

        MeasuredParameter kMc = percentilesToParameter(mcK, "dimensionless (Rp/R*)", "Physical Model Monte Carlo (16th/50th/84th pct)");
        MeasuredParameter rpEarthMc = hasRStar
                ? percentilesToParameter(mcRpEarth, "R_earth", "Physical Model Monte Carlo (16th/50th/84th pct)")
                : MeasuredParameter.unavailable("R_earth");
        MeasuredParameter rpJupMc = hasRStar
                ? percentilesToParameter(mcRpJup, "R_jup", "Physical Model Monte Carlo (16th/50th/84th pct)")
                : MeasuredParameter.unavailable("R_jup");
        MeasuredParameter rpKmMc = hasRStar
                ? percentilesToParameter(mcRpKm, "km", "Physical Model Monte Carlo (16th/50th/84th pct)")
                : MeasuredParameter.unavailable("km");
        MeasuredParameter aAuMc = hasMStar
                ? percentilesToParameter(mcAAu, "AU", "Physical Model Monte Carlo (16th/50th/84th pct)")
                : MeasuredParameter.unavailable("AU");
        MeasuredParameter aKmMc = hasMStar
                ? percentilesToParameter(mcAKm, "km", "Physical Model Monte Carlo (16th/50th/84th pct)")
                : MeasuredParameter.unavailable("km");
        MeasuredParameter arMc = (hasRStar && hasMStar)
                ? percentilesToParameter(mcAr, "R_* (a/R*)", "Physical Model Monte Carlo (16th/50th/84th pct)")
                : physicalFit.fittedScaledSemiMajorAxisAr();
        MeasuredParameter tEqMc = (hasRStar && hasMStar && hasTeff)
                ? percentilesToParameter(mcTeq, "K", "Physical Model Monte Carlo (16th/50th/84th pct)")
                : MeasuredParameter.unavailable("K");

        return new PlanetaryCharacterizationResult(
                targetId,
                star,
                assumptions,
                physicalFit.fittedPeriodDays(),
                physicalFit.fittedEpochBjd(),
                physicalFit.derivedTotalDurationT14Hours(),
                physicalFit.derivedModelPeakDepthPpm(),
                kAnalytic,
                kMc,
                rpEarthAnalytic,
                rpEarthMc,
                rpJupMc,
                rpKmMc,
                aAuAnalytic,
                aAuMc,
                aKmMc,
                arMc,
                tEqAnalytic,
                tEqMc,
                physicalFit.derivedTotalDurationT14Hours(),
                physicalFit.fittedImpactParameterB(),
                physicalFit.derivedOrbitalInclinationDeg(),
                catalogRef,
                warnings,
                limitations
        );
    }

    /**
     * Characterizes a BLS transit candidate using host-star parameters and default model assumptions.
     */
    public PlanetaryCharacterizationResult characterize(
            String targetId,
            BlsCandidate candidate,
            StellarParameters star,
            CatalogPlanetReference catalogRef
    ) {
        return characterize(targetId, candidate, star,
                CharacterizationAssumptions.standardZeroAlbedoGlobalRedistribution(), catalogRef);
    }

    /**
     * Characterizes a BLS transit candidate using host-star parameters and explicit model assumptions.
     */
    public PlanetaryCharacterizationResult characterize(
            String targetId,
            BlsCandidate candidate,
            StellarParameters star,
            CharacterizationAssumptions assumptions,
            CatalogPlanetReference catalogRef
    ) {
        Objects.requireNonNull(targetId, "targetId must not be null");
        Objects.requireNonNull(candidate, "candidate must not be null");
        Objects.requireNonNull(star, "star must not be null");
        Objects.requireNonNull(assumptions, "assumptions must not be null");

        double pDays = candidate.periodDays();
        double depth = candidate.transitDepth();
        double depthSigma = candidate.transitDepthUncertainty();
        double durHours = candidate.durationHours();

        if (!Double.isFinite(pDays) || pDays <= 0.0) {
            throw new IllegalArgumentException("Orbital period must be finite and positive: " + pDays);
        }
        if (!Double.isFinite(depth) || depth <= 0.0 || depth >= 1.0) {
            throw new IllegalArgumentException("Transit depth must be finite and in (0.0, 1.0): " + depth);
        }
        if (!Double.isFinite(depthSigma) || depthSigma < 0.0) {
            throw new IllegalArgumentException("Transit depth uncertainty must be finite and non-negative: " + depthSigma);
        }

        List<String> warnings = new ArrayList<>(candidate.warningFlags());
        List<String> limitations = new ArrayList<>();

        // Document mandatory scientific limitations
        limitations.add("Approximate radius ratio Rp/Rs = sqrt(depth) assumes an undiluted box transit and neglects stellar limb-darkening and grazing impact parameter geometry.");
        limitations.add("Semi-major axis calculation via Kepler's Third Law assumes M_p << M_* and circular orbit (e = 0).");
        limitations.add("Equilibrium temperature T_eq is a theoretical blackbody radiative-balance model estimate (Bond albedo A_B="
                + assumptions.bondAlbedo() + ", heat factor f=" + assumptions.heatRedistributionFactor()
                + "); it is NOT a directly measured atmospheric or surface temperature.");
        limitations.add("Orbital inclination (i) and impact parameter (b) cannot be uniquely constrained from a 1D rectangular box-model fit without limb-darkened ingress/egress durations (T14 vs T23).");
        limitations.add("Transit photometry alone does not measure planetary mass, bulk density, atmospheric composition, or habitability.");

        if (star.sourceType() == StellarParameters.CatalogSourceType.COMPOSITE_CATALOG) {
            warnings.add("COMPOSITE_STELLAR_CATALOG_PARAMETERS");
        }
        if (star.angularSeparationArcsec() > 2.0) {
            warnings.add("LARGE_COORDINATE_SEPARATION_CHECK_HOST_IDENTITY");
        }

        // Formal period uncertainty estimate from BLS frequency peak width (~0.5 * durDays / (N_transits * SNR_depth))
        double nTransits = Math.max(1, candidate.observedTransitCount());
        double pSigmaDays = (durHours / 24.0) * pDays / Math.max(1.0, pDays * nTransits * Math.max(1.0, candidate.depthSnr()));
        double t0SigmaDays = (durHours / 24.0) / Math.max(2.0, candidate.depthSnr());
        double durSigmaHours = 0.5 * (29.4244 / 60.0); // ~half a long cadence (0.245 h) quantization floor

        MeasuredParameter obsPeriod = MeasuredParameter.ofSymmetric(pDays, pSigmaDays, "days", "ASTRA BLS Fit");
        MeasuredParameter obsEpoch = MeasuredParameter.ofSymmetric(candidate.transitEpochBjd(), t0SigmaDays, "BJD", "ASTRA BLS Fit");
        MeasuredParameter obsDuration = MeasuredParameter.ofSymmetric(durHours, durSigmaHours, "hours", "ASTRA BLS Box Fit");
        MeasuredParameter obsDepth = MeasuredParameter.ofSymmetric(depth * 1e6, depthSigma * 1e6, "ppm", "ASTRA BLS Weighted Fit");

        // 1. Analytical First-Order Radius Ratio: k = sqrt(depth), sigma_k = sigma_depth / (2 * sqrt(depth))
        double kVal = Math.sqrt(depth);
        double kSigAnalytic = depthSigma / (2.0 * kVal);
        MeasuredParameter kAnalytic = MeasuredParameter.ofSymmetric(kVal, kSigAnalytic, "dimensionless (Rp/R*)",
                "Analytical First-Order: sqrt(depth)");

        // Check availability of R*, M*, Teff
        boolean hasRStar = star.radiusSolar().isAvailable() && star.radiusSolar().value() > 0.0;
        boolean hasMStar = star.massSolar().isAvailable() && star.massSolar().value() > 0.0;
        boolean hasTeff = star.effectiveTempKelvin().isAvailable() && star.effectiveTempKelvin().value() > 0.0;

        if (!hasRStar) {
            warnings.add("MISSING_STELLAR_RADIUS_CANNOT_DERIVE_PLANET_RADIUS");
        } else if (!star.radiusSolar().hasUncertainty()) {
            warnings.add("MISSING_STELLAR_RADIUS_UNCERTAINTY");
        }
        if (!hasMStar) {
            warnings.add("MISSING_STELLAR_MASS_CANNOT_DERIVE_SEMI_MAJOR_AXIS");
        } else if (!star.massSolar().hasUncertainty()) {
            warnings.add("MISSING_STELLAR_MASS_UNCERTAINTY");
        }
        if (!hasTeff) {
            warnings.add("MISSING_STELLAR_TEFF_CANNOT_DERIVE_EQUILIBRIUM_TEMP");
        } else if (!star.effectiveTempKelvin().hasUncertainty()) {
            warnings.add("MISSING_STELLAR_TEFF_UNCERTAINTY");
        }

        // 2. Analytical Planetary Radius (if R* is available)
        MeasuredParameter rpEarthAnalytic = MeasuredParameter.unavailable("R_earth");
        if (hasRStar) {
            double rStar = star.radiusSolar().value();
            double rStarUp = Double.isFinite(star.radiusSolar().upperUncertainty()) ? star.radiusSolar().upperUncertainty() : 0.0;
            double rStarLow = Double.isFinite(star.radiusSolar().lowerUncertainty()) ? star.radiusSolar().lowerUncertainty() : rStarUp;
            double rpEarth = kVal * rStar * SOLAR_TO_EARTH_RADII;
            double relVarUp = Math.pow(kSigAnalytic / kVal, 2) + Math.pow(rStarUp / rStar, 2);
            double relVarLow = Math.pow(kSigAnalytic / kVal, 2) + Math.pow(rStarLow / rStar, 2);
            rpEarthAnalytic = new MeasuredParameter(
                    rpEarth,
                    rpEarth * Math.sqrt(relVarUp),
                    rpEarth * Math.sqrt(relVarLow),
                    "R_earth",
                    "Analytical First-Order: sqrt(depth) * R_*"
            );
        }

        // 3. Analytical Semi-Major Axis via Kepler's Third Law (if M* is available)
        MeasuredParameter aAuAnalytic = MeasuredParameter.unavailable("AU");
        if (hasMStar) {
            double mStar = star.massSolar().value();
            double mStarSig = star.massSolar().symmetricSigma();
            double aAu = computeSemiMajorAxisAu(pDays, mStar);
            double relVar = Math.pow((1.0 / 3.0) * (mStarSig / mStar), 2) + Math.pow((2.0 / 3.0) * (pSigmaDays / pDays), 2);
            double aAuSig = aAu * Math.sqrt(relVar);
            aAuAnalytic = MeasuredParameter.ofSymmetric(aAu, aAuSig, "AU",
                    "Analytical Kepler's 3rd Law: ((G M_* P^2)/(4 pi^2))^(1/3)");
        }

        // 4. Analytical Equilibrium Temperature (if R*, M*, and Teff are all available)
        MeasuredParameter tEqAnalytic = MeasuredParameter.unavailable("K");
        if (hasRStar && hasMStar && hasTeff) {
            double rStar = star.radiusSolar().value();
            double rStarSig = star.radiusSolar().symmetricSigma();
            double mStar = star.massSolar().value();
            double mStarSig = star.massSolar().symmetricSigma();
            double teff = star.effectiveTempKelvin().value();
            double teffSig = star.effectiveTempKelvin().symmetricSigma();
            double aAu = computeSemiMajorAxisAu(pDays, mStar);

            double teq = computeEquilibriumTempK(teff, rStar, aAu, assumptions.bondAlbedo(), assumptions.heatRedistributionFactor());
            double relVar = Math.pow(teffSig / teff, 2)
                    + Math.pow(0.5 * (rStarSig / rStar), 2)
                    + Math.pow((1.0 / 6.0) * (mStarSig / mStar), 2)
                    + Math.pow((1.0 / 3.0) * (pSigmaDays / pDays), 2);
            double teqSig = teq * Math.sqrt(relVar);
            tEqAnalytic = MeasuredParameter.ofSymmetric(teq, teqSig, "K",
                    "Analytical Radiative Balance (A_B=" + assumptions.bondAlbedo() + ", f=" + assumptions.heatRedistributionFactor() + ")");
        }

        // 5. Monte Carlo Uncertainty Propagation (handles asymmetric stellar error bars + nonlinear transformations)
        int nMc = assumptions.monteCarloSamples();
        Random rng = new Random(assumptions.randomSeed());

        double[] mcK = new double[nMc];
        double[] mcRpEarth = hasRStar ? new double[nMc] : null;
        double[] mcRpJup = hasRStar ? new double[nMc] : null;
        double[] mcRpKm = hasRStar ? new double[nMc] : null;
        double[] mcAAu = hasMStar ? new double[nMc] : null;
        double[] mcAKm = hasMStar ? new double[nMc] : null;
        double[] mcAr = (hasRStar && hasMStar) ? new double[nMc] : null;
        double[] mcTeq = (hasRStar && hasMStar && hasTeff) ? new double[nMc] : null;

        for (int i = 0; i < nMc; i++) {
            double dSample = drawPositiveTruncatedSplitNormal(rng, depth, depthSigma, depthSigma, 1e-9);
            double pSample = drawPositiveTruncatedSplitNormal(rng, pDays, pSigmaDays, pSigmaDays, 1e-5);
            double kSample = Math.sqrt(dSample);
            mcK[i] = kSample;

            double rStarSample = Double.NaN;
            if (hasRStar) {
                rStarSample = drawPositiveTruncatedSplitNormal(rng,
                        star.radiusSolar().value(),
                        star.radiusSolar().upperUncertainty(),
                        star.radiusSolar().lowerUncertainty(),
                        0.01);
                mcRpEarth[i] = kSample * rStarSample * SOLAR_TO_EARTH_RADII;
                mcRpJup[i] = kSample * rStarSample * SOLAR_TO_JUPITER_RADII;
                mcRpKm[i] = kSample * rStarSample * SOLAR_RADIUS_KM;
            }

            double aAuSample = Double.NaN;
            if (hasMStar) {
                double mStarSample = drawPositiveTruncatedSplitNormal(rng,
                        star.massSolar().value(),
                        star.massSolar().upperUncertainty(),
                        star.massSolar().lowerUncertainty(),
                        0.01);
                aAuSample = computeSemiMajorAxisAu(pSample, mStarSample);
                mcAAu[i] = aAuSample;
                mcAKm[i] = aAuSample * AU_KM;
                if (hasRStar) {
                    mcAr[i] = (aAuSample * AU_TO_SOLAR_RADII) / rStarSample;
                }
            }

            if (hasRStar && hasMStar && hasTeff) {
                double teffSample = drawPositiveTruncatedSplitNormal(rng,
                        star.effectiveTempKelvin().value(),
                        star.effectiveTempKelvin().upperUncertainty(),
                        star.effectiveTempKelvin().lowerUncertainty(),
                        500.0);
                mcTeq[i] = computeEquilibriumTempK(teffSample, rStarSample, aAuSample,
                        assumptions.bondAlbedo(), assumptions.heatRedistributionFactor());
            }
        }

        MeasuredParameter kMc = percentilesToParameter(mcK, "dimensionless (Rp/R*)", "Monte Carlo (16th/50th/84th pct)");
        MeasuredParameter rpEarthMc = hasRStar
                ? percentilesToParameter(mcRpEarth, "R_earth", "Monte Carlo (16th/50th/84th pct)")
                : MeasuredParameter.unavailable("R_earth");
        MeasuredParameter rpJupMc = hasRStar
                ? percentilesToParameter(mcRpJup, "R_jup", "Monte Carlo (16th/50th/84th pct)")
                : MeasuredParameter.unavailable("R_jup");
        MeasuredParameter rpKmMc = hasRStar
                ? percentilesToParameter(mcRpKm, "km", "Monte Carlo (16th/50th/84th pct)")
                : MeasuredParameter.unavailable("km");

        MeasuredParameter aAuMc = hasMStar
                ? percentilesToParameter(mcAAu, "AU", "Monte Carlo (16th/50th/84th pct)")
                : MeasuredParameter.unavailable("AU");
        MeasuredParameter aKmMc = hasMStar
                ? percentilesToParameter(mcAKm, "km", "Monte Carlo (16th/50th/84th pct)")
                : MeasuredParameter.unavailable("km");
        MeasuredParameter arMc = (hasRStar && hasMStar)
                ? percentilesToParameter(mcAr, "R_* (a/R*)", "Monte Carlo (16th/50th/84th pct)")
                : MeasuredParameter.unavailable("R_* (a/R*)");

        MeasuredParameter tEqMc = (hasRStar && hasMStar && hasTeff)
                ? percentilesToParameter(mcTeq, "K", "Monte Carlo (16th/50th/84th pct)")
                : MeasuredParameter.unavailable("K");

        // 6. Transit Geometry Diagnostics (central chord duration T_dur,max vs observed T_dur)
        MeasuredParameter centralDurParam = MeasuredParameter.unavailable("hours");
        if (arMc.isAvailable() && arMc.value() > (1.0 + kVal)) {
            double ar = arMc.value();
            double sinArg = Math.min(1.0, (1.0 + kVal) / ar);
            double tMaxHours = (pDays * 24.0 / Math.PI) * Math.asin(sinArg);
            centralDurParam = MeasuredParameter.ofSymmetric(tMaxHours, 0.0, "hours",
                    "Theoretical Central Transit Chord (b = 0, e = 0)");

            if (durHours > 1.25 * tMaxHours) {
                warnings.add("OBSERVED_DURATION_EXCEEDS_CENTRAL_CIRCULAR_LIMIT");
            } else if (durHours < 0.78 * tMaxHours) {
                warnings.add("GRAZING_OR_HIGH_IMPACT_DURATION");
            }
        }

        // Explicitly mark impact parameter (b) and inclination (i) as degenerate from a 1D box fit
        MeasuredParameter bStatus = new MeasuredParameter(Double.NaN, Double.NaN, Double.NaN, "dimensionless",
                "DEGENERATE_FROM_BOX_MODEL (Requires limb-darkened ingress/egress fit)");
        MeasuredParameter incStatus = new MeasuredParameter(Double.NaN, Double.NaN, Double.NaN, "degrees",
                "DEGENERATE_FROM_BOX_MODEL (Constrained only to transiting cone |cos i| <= (1 + Rp/R*)/(a/R*))");

        log.info("Characterized candidate on {}: Rp = {}, a = {}, Teq = {}",
                targetId,
                rpEarthMc.formatWithUncertainty("%.3f"),
                aAuMc.formatWithUncertainty("%.5f"),
                tEqMc.formatWithUncertainty("%.0f"));

        return new PlanetaryCharacterizationResult(
                targetId,
                star,
                assumptions,
                obsPeriod,
                obsEpoch,
                obsDuration,
                obsDepth,
                kAnalytic,
                kMc,
                rpEarthAnalytic,
                rpEarthMc,
                rpJupMc,
                rpKmMc,
                aAuAnalytic,
                aAuMc,
                aKmMc,
                arMc,
                tEqAnalytic,
                tEqMc,
                centralDurParam,
                bStatus,
                incStatus,
                catalogRef,
                warnings,
                limitations
        );
    }

    /**
     * Computes orbital semi-major axis in AU from orbital period (days) and stellar mass ($M_\odot$)
     * using Kepler's Third Law: $a = \left(\frac{G M_* P^2}{4 \pi^2}\right)^{1/3}$.
     */
    public static double computeSemiMajorAxisAu(double periodDays, double massSolar) {
        if (periodDays <= 0.0 || massSolar <= 0.0 || !Double.isFinite(periodDays) || !Double.isFinite(massSolar)) {
            throw new IllegalArgumentException("periodDays and massSolar must be finite and positive");
        }
        double pSec = periodDays * SECONDS_PER_DAY;
        double gm = massSolar * GM_SOLAR_M3_S2;
        double aMeters = Math.cbrt((gm * pSec * pSec) / (4.0 * Math.PI * Math.PI));
        return (aMeters / 1000.0) / AU_KM;
    }

    /**
     * Computes model-dependent planetary equilibrium temperature in Kelvin:
     * $$T_{\text{eq}} = T_{\text{eff}} \sqrt{\frac{R_*}{a}} \left[ f (1 - A_B) \right]^{1/4}$$
     * where $f = 1/4$ corresponds to isotropic $4\pi$ heat redistribution.
     */
    public static double computeEquilibriumTempK(
            double teffKelvin,
            double radiusSolar,
            double semiMajorAxisAu,
            double bondAlbedo,
            double heatRedistributionFactor
    ) {
        if (teffKelvin <= 0.0 || radiusSolar <= 0.0 || semiMajorAxisAu <= 0.0) {
            throw new IllegalArgumentException("Stellar Teff, radius, and semi-major axis must be positive");
        }
        double rMeters = radiusSolar * SOLAR_RADIUS_KM * 1000.0;
        double aMeters = semiMajorAxisAu * AU_KM * 1000.0;
        double geomFactor = Math.sqrt(rMeters / aMeters);
        double radFactor = Math.pow(heatRedistributionFactor * (1.0 - bondAlbedo), 0.25);
        return teffKelvin * geomFactor * radFactor;
    }

    /**
     * Draws a sample from a split-normal distribution (handling asymmetric upper/lower uncertainties)
     * truncated strictly above {@code minFloor} via rejection sampling.
     */
    private static double drawPositiveTruncatedSplitNormal(
            Random rng,
            double mode,
            double upperSigma,
            double lowerSigma,
            double minFloor
    ) {
        double sigPlus = (Double.isFinite(upperSigma) && upperSigma > 0.0) ? upperSigma : 0.0;
        double sigMinus = (Double.isFinite(lowerSigma) && lowerSigma > 0.0) ? Math.abs(lowerSigma) : sigPlus;
        if (sigPlus == 0.0 && sigMinus == 0.0) {
            return Math.max(minFloor, mode);
        }

        for (int attempt = 0; attempt < 50; attempt++) {
            double z = rng.nextGaussian();
            double val = (z >= 0.0) ? (mode + z * sigPlus) : (mode + z * sigMinus);
            if (val >= minFloor) {
                return val;
            }
        }
        return Math.max(minFloor, mode);
    }

    /**
     * Summarizes a Monte Carlo sample array using the 50th percentile (median) and
     * 16th/84th percentiles ($68.27\%$ credible interval).
     */
    private static MeasuredParameter percentilesToParameter(double[] samples, String unit, String provenance) {
        double[] sorted = Arrays.copyOf(samples, samples.length);
        Arrays.sort(sorted);
        int n = sorted.length;
        double p16 = sorted[(int) Math.floor(0.158655 * (n - 1))];
        double p50 = sorted[n / 2];
        double p84 = sorted[(int) Math.ceil(0.841345 * (n - 1))];
        return new MeasuredParameter(p50, Math.max(0.0, p84 - p50), Math.max(0.0, p50 - p16), unit, provenance);
    }
}
