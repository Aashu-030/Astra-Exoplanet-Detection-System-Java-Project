package org.astra.core.transit;

import org.astra.core.characterization.MeasuredParameter;

import java.util.List;
import java.util.Objects;

/**
 * Complete result of fitting a physically realistic limb-darkened transit model to an observed light curve.
 *
 * <p>Includes best-fit parameters, formal uncertainties from the inverse Hessian curvature at the optimum,
 * parameter correlation diagnostics (specifically $\rho(R_p/R_*, b)$ and $\rho(a/R_*, b)$), fit-quality
 * statistics ($\chi^2, \chi^2_\nu, \Delta\text{BIC}$ vs flat and vs BLS box model), residual time-series
 * diagnostics, and explicit degeneracy/convergence flags.
 */
public record TransitFitResult(
        String targetId,
        TransitModelParameters bestFitParameters,
        ExposureIntegrationConfig exposureConfig,

        // Fitted Parameters with 1-sigma Uncertainties
        MeasuredParameter fittedPeriodDays,
        MeasuredParameter fittedEpochBjd,
        MeasuredParameter fittedRadiusRatioRpOverRs,
        MeasuredParameter fittedScaledSemiMajorAxisAr,
        MeasuredParameter fittedImpactParameterB,
        MeasuredParameter derivedOrbitalInclinationDeg,
        MeasuredParameter derivedTotalDurationT14Hours,
        MeasuredParameter derivedFullDurationT23Hours,
        MeasuredParameter derivedModelPeakDepthPpm,
        MeasuredParameter limbDarkeningU1,
        MeasuredParameter limbDarkeningU2,

        // Parameter Correlations & Degeneracy Diagnostics
        double correlationRpRsWithImpactB,
        double correlationArWithImpactB,
        boolean impactParameterWellConstrained,
        boolean grazingGeometryDetected,

        // Fit-Quality & Residual Statistics
        boolean converged,
        int totalObjectiveEvaluations,
        int multiStartTrialsRun,
        long executionTimeMs,
        int fittedDataPointCount,
        int degreesOfFreedom,
        double chiSquaredPhysicalModel,
        double reducedChiSquaredPhysicalModel,
        double chiSquaredBlsBoxModel,
        double chiSquaredFlatModel,
        double deltaBicVsFlat,
        double deltaBicVsBlsBox,
        double residualRmsPpm,
        double residualLag1Autocorrelation,

        // Phase-Folded Window Data for Plotting & Residual Inspection
        double[] windowTimestampsBjd,
        double[] windowPhaseHours,
        double[] windowObservedFlux,
        double[] windowPhysicalModelFlux,
        double[] windowBlsBoxModelFlux,
        double[] windowResidualsPpm,

        List<String> warningFlags,
        List<String> scientificNotes
) {
    public TransitFitResult {
        Objects.requireNonNull(targetId, "targetId must not be null");
        Objects.requireNonNull(bestFitParameters, "bestFitParameters must not be null");
        Objects.requireNonNull(exposureConfig, "exposureConfig must not be null");
        warningFlags = List.copyOf(Objects.requireNonNull(warningFlags));
        scientificNotes = List.copyOf(Objects.requireNonNull(scientificNotes));
    }
}
