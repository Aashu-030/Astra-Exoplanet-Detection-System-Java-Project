package org.astra.core.bls;

import java.util.List;

/**
 * Ranked candidate periodic transit signal identified by the Box Least Squares (BLS) engine.
 *
 * @param rank                      1-based candidate rank ordered by descending BLS power (SR)
 * @param periodDays                best-fit orbital period P in days
 * @param transitEpochBjd           mid-transit epoch T0 in BJD (first transit after start of observations)
 * @param durationHours             best-fit transit duration T_dur in hours
 * @param durationFractionQ         fractional transit duration q = T_dur / P
 * @param transitDepth              estimated fractional transit depth delta = H - L (dimensionless, e.g. 0.000152 = 152 ppm)
 * @param transitDepthUncertainty   formal 1-sigma uncertainty on transitDepth propagated from measurement errors
 * @param depthSnr                  transit depth signal-to-noise ratio (transitDepth / transitDepthUncertainty)
 * @param blsPowerSr                weighted Box Least Squares Signal Residue power SR = s^2 / (r * (1 - r))
 * @param sde                       Signal Detection Efficiency: (SR - median(SR)) / (1.4826 * MAD(SR))
 * @param highLevelFlux             estimated out-of-transit relative flux H
 * @param lowLevelFlux              estimated in-transit relative flux L
 * @param observedTransitCount      number of distinct transit windows with >= 1 valid in-transit observation
 * @param inTransitPointCount       total number of valid observations falling inside the transit box
 * @param chiSquaredReduction       weighted chi-squared improvement over a flat constant-flux model
 * @param harmonicRelation          if this candidate is a harmonic or sub-harmonic of a higher-ranked candidate (e.g. "2:1 harmonic of Rank #1"), or "PRIMARY"
 * @param warningFlags              list of diagnostic or physical warning flags (e.g. "LOW_SDE", "FEW_TRANSITS", "GRAZING_OR_WIDE_DUTY_CYCLE")
 */
public record BlsCandidate(
        int rank,
        double periodDays,
        double transitEpochBjd,
        double durationHours,
        double durationFractionQ,
        double transitDepth,
        double transitDepthUncertainty,
        double depthSnr,
        double blsPowerSr,
        double sde,
        double highLevelFlux,
        double lowLevelFlux,
        int observedTransitCount,
        int inTransitPointCount,
        double chiSquaredReduction,
        String harmonicRelation,
        List<String> warningFlags
) {
    public double transitDepthPpm() {
        return transitDepth * 1_000_000.0;
    }

    public double transitDepthUncertaintyPpm() {
        return transitDepthUncertainty * 1_000_000.0;
    }

    public double durationDays() {
        return durationHours / 24.0;
    }
}
