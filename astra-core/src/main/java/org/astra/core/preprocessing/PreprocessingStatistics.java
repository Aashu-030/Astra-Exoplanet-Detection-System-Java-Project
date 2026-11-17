package org.astra.core.preprocessing;

/**
 * Quantitative summary statistics computed before and after light-curve preprocessing.
 *
 * @param inputEpochCount         total epochs in raw LightCurve
 * @param validEpochCount         epochs remaining after outlier rejection
 * @param rejectedOutlierCount    epochs masked as anomalous outliers
 * @param segmentCount            number of contiguous observational segments separated by gaps
 * @param medianCadenceDays       median time step between consecutive observations (in days)
 * @param rawMedianFlux           robust median of raw input flux (e.g., e-/s)
 * @param rawMadFlux              Median Absolute Deviation of raw input flux
 * @param rawRobustSigmaFlux      1.4826 * MAD of raw input flux
 * @param normalizedMedianFlux    median of normalized flux (~1.0)
 * @param normalizedRobustSigma   1.4826 * MAD of normalized flux (dimensionless relative units)
 * @param detrendedMedianFlux     median of final detrended flux (~1.0)
 * @param detrendedMadFlux        MAD of final detrended flux
 * @param detrendedRobustSigma    1.4826 * MAD of final detrended flux
 * @param detrendedStdDev         standard deviation of final detrended flux
 * @param pointToPointSigmaPpm    high-frequency white-noise scatter in parts-per-million (ppm)
 */
public record PreprocessingStatistics(
        int inputEpochCount,
        int validEpochCount,
        int rejectedOutlierCount,
        int segmentCount,
        double medianCadenceDays,
        double rawMedianFlux,
        double rawMadFlux,
        double rawRobustSigmaFlux,
        double normalizedMedianFlux,
        double normalizedRobustSigma,
        double detrendedMedianFlux,
        double detrendedMadFlux,
        double detrendedRobustSigma,
        double detrendedStdDev,
        double pointToPointSigmaPpm
) {
}
