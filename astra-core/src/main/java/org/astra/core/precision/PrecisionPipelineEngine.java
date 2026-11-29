package org.astra.core.precision;

import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.BlsConfig;
import org.astra.core.bls.BlsPeriodogram;
import org.astra.core.bls.BoxLeastSquaresAnalyzer;
import org.astra.core.characterization.StellarParameters;
import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.LightCurvePreprocessor;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.astra.core.preprocessing.PreprocessingConfig;
import org.astra.core.transit.PhysicalTransitFitter;
import org.astra.core.transit.TransitFitConfig;
import org.astra.core.transit.TransitFitResult;

import java.util.Objects;

/**
 * Phase 6B unified scientific analysis orchestrator supporting three execution modes:
 * RAPID_SCAN, PRECISION_ANALYSIS, and DEEP_RESEARCH.
 */
public final class PrecisionPipelineEngine {

    public record PrecisionAnalysisReport(
            String targetId,
            AnalysisMode mode,
            double bestPeriodDays,
            double epochBjd,
            double durationHours,
            double depthPpm,
            double blsSde,
            double tlsSde,
            double redNoiseBeta,
            double cdppPpm,
            int flaresMasked,
            double attenuationFraction,
            TransitFitResult physicalFit,
            BayesianTransitCharacterizer.PosteriorResult posterior,
            MlCandidateVettingModel.VettingPrediction mlVetting,
            long elapsedMillis
    ) {}

    private final LightCurvePreprocessor baselinePreprocessor = new LightCurvePreprocessor();
    private final AdaptiveLightCurvePreprocessor adaptivePreprocessor = new AdaptiveLightCurvePreprocessor();
    private final BoxLeastSquaresAnalyzer blsAnalyzer = new BoxLeastSquaresAnalyzer();
    private final TransitLeastSquaresAnalyzer tlsAnalyzer = new TransitLeastSquaresAnalyzer();
    private final PhysicalTransitFitter physicalFitter = new PhysicalTransitFitter();
    private final BayesianTransitCharacterizer bayesianCharacterizer = new BayesianTransitCharacterizer();

    public PrecisionAnalysisReport analyze(
            LightCurve rawCurve,
            StellarParameters star,
            AnalysisMode mode,
            BlsConfig blsConfig,
            MlCandidateVettingModel mlModel) {
        Objects.requireNonNull(rawCurve, "rawCurve");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(blsConfig, "blsConfig");
        long t0 = System.currentTimeMillis();

        // 1. Preprocessing
        LightCurve cleaned;
        double redNoiseBeta = 1.0;
        double cdppPpm = 0.0;
        int flaresMasked = 0;
        double attenuation = 0.0;

        if (mode == AnalysisMode.RAPID_SCAN) {
            PreprocessedLightCurve pre = baselinePreprocessor.process(rawCurve, PreprocessingConfig.defaultTransitPreserving());
            cleaned = pre.getDetrendedLightCurve();
            cdppPpm = pre.getStatistics().pointToPointSigmaPpm();
        } else {
            double winHours = (mode == AnalysisMode.DEEP_RESEARCH) ? 24.0 : 18.0;
            AdaptiveLightCurvePreprocessor.AdaptiveResult ar = adaptivePreprocessor.preprocess(rawCurve, winHours);
            cleaned = ar.detrendedCurve();
            redNoiseBeta = ar.redNoiseBeta();
            cdppPpm = ar.cdppPpm();
            flaresMasked = ar.flaresMasked();
        }

        // 2. BLS search (always run for baseline comparison and rapid screening)
        BlsPeriodogram bls = blsAnalyzer.analyze(cleaned, blsConfig, null, null);
        BlsCandidate topBls = bls.getCandidates().isEmpty() ? null : bls.getCandidates().get(0);

        double bestPeriod = topBls != null ? topBls.periodDays() : Double.NaN;
        double epoch = topBls != null ? topBls.transitEpochBjd() : Double.NaN;
        double durHrs = topBls != null ? topBls.durationHours() : Double.NaN;
        double depthPpm = topBls != null ? topBls.transitDepth() * 1e6 : 0.0;
        double blsSde = topBls != null ? topBls.sde() : 0.0;
        double tlsSde = 0.0;
        double oddEvenSig = 0.0;
        double secSig = 0.0;
        double deltaBic = 0.0;
        double snr = topBls != null ? topBls.depthSnr() : 0.0;

        // 3. TLS search + iterative transit-masked continuum refinement for PRECISION_ANALYSIS & DEEP_RESEARCH
        if (mode != AnalysisMode.RAPID_SCAN) {
            if (Double.isFinite(bestPeriod) && Double.isFinite(epoch) && Double.isFinite(durHrs)) {
                AdaptiveLightCurvePreprocessor.AdaptiveResult refined = adaptivePreprocessor.preprocess(
                        rawCurve, (mode == AnalysisMode.DEEP_RESEARCH) ? 24.0 : 18.0, bestPeriod, epoch, durHrs);
                cleaned = refined.detrendedCurve();
                redNoiseBeta = refined.redNoiseBeta();
                cdppPpm = refined.cdppPpm();
                flaresMasked = refined.flaresMasked();
                attenuation = refined.attenuationFraction();
            }

            TransitLeastSquaresAnalyzer.TlsResult tls = tlsAnalyzer.search(cleaned, star, blsConfig);
            if (!tls.topCandidates().isEmpty()) {
                TransitLeastSquaresAnalyzer.TlsCandidate topTls = tls.topCandidates().get(0);
                tlsSde = topTls.tlsSde();
                oddEvenSig = topTls.oddEvenSigma();
                secSig = topTls.secondaryEclipseSigma();
                deltaBic = topTls.deltaBicVsBox();
                if (tlsSde >= blsSde * 0.9 || !Double.isFinite(bestPeriod)) {
                    bestPeriod = topTls.periodDays();
                    epoch = topTls.epochBjd();
                    durHrs = topTls.durationHours();
                    depthPpm = topTls.depthPpm();
                    snr = topTls.snr();
                }
            }
        }

        // 4. Physical limb-darkened fit & optional MCMC posterior sampling
        TransitFitResult fit = null;
        BayesianTransitCharacterizer.PosteriorResult posterior = null;
        if (mode != AnalysisMode.RAPID_SCAN && Double.isFinite(bestPeriod) && bestPeriod > 0 && depthPpm > 0) {
            try {
                double q = (durHrs / 24.0) / bestPeriod;
                double dFrac = depthPpm * 1e-6;
                BlsCandidate fitSeed = new BlsCandidate(
                        1, bestPeriod, epoch, durHrs, q, dFrac, dFrac / Math.max(1.0, snr),
                        snr, snr, Math.max(blsSde, tlsSde), 1.0, 1.0 - dFrac,
                        3, 20, snr * snr, "PRIMARY", java.util.List.of());
                double teffK = (star != null && star.effectiveTempKelvin() != null && star.effectiveTempKelvin().isAvailable())
                        ? star.effectiveTempKelvin().value() : 5778.0;
                double rhoRatio = 1.0;
                if (star != null && star.massSolar() != null && star.radiusSolar() != null
                        && star.massSolar().isAvailable() && star.radiusSolar().isAvailable()
                        && star.massSolar().value() > 0.05 && star.radiusSolar().value() > 0.05) {
                    rhoRatio = star.massSolar().value() / Math.pow(star.radiusSolar().value(), 3.0);
                }
                double arPrior = 4.21 * Math.cbrt(rhoRatio) * Math.pow(bestPeriod, 2.0 / 3.0);
                TransitFitConfig fitCfg = TransitFitConfig.defaultKeplerLongCadence(teffK, 1625.35, arPrior, arPrior * 0.25);
                fit = physicalFitter.fit(cleaned, fitSeed, fitCfg, null, null);
                if (mode == AnalysisMode.DEEP_RESEARCH) {
                    posterior = bayesianCharacterizer.samplePosterior(
                            cleaned, fit, star, redNoiseBeta, 4, 1200, 42L);
                }
            } catch (Exception ignored) {
                // Keep detection metrics even if physical optimization cannot converge on weak noise
            }
        }

        // 5. ML Candidate Vetting
        MlCandidateVettingModel.VettingPrediction mlPred = null;
        if (mlModel != null) {
            double teffK = (star != null && star.effectiveTempKelvin() != null && star.effectiveTempKelvin().isAvailable())
                    ? star.effectiveTempKelvin().value() : 5778.0;
            double rStar = (star != null && star.radiusSolar() != null && star.radiusSolar().isAvailable())
                    ? star.radiusSolar().value() : 1.0;
            double logg = (star != null && star.surfaceGravityLogG() != null && star.surfaceGravityLogG().isAvailable())
                    ? star.surfaceGravityLogG().value() : 4.44;
            double safeDur = (Double.isFinite(durHrs) && durHrs > 0) ? durHrs : 2.5;
            double expectedDurHrs = (Double.isFinite(bestPeriod) && bestPeriod > 0)
                    ? 13.0 * Math.cbrt(bestPeriod / 365.25) * Math.max(0.1, rStar) : 3.0;
            double durRatio = Math.min(10.0, safeDur / Math.max(0.2, expectedDurHrs));
            double log10Depth = Math.log10(Math.max(1.0, depthPpm));
            double[] features = new double[]{
                    Math.min(500.0, Math.max(0.0, snr)),
                    log10Depth,
                    Math.min(50.0, safeDur),
                    durRatio,
                    teffK,
                    rStar,
                    logg,
                    snr / Math.sqrt(Math.max(0.5, safeDur))
            };
            mlPred = mlModel.predict(features);
        }

        long elapsed = System.currentTimeMillis() - t0;
        return new PrecisionAnalysisReport(
                rawCurve.getTargetId(),
                mode,
                bestPeriod,
                epoch,
                durHrs,
                depthPpm,
                blsSde,
                tlsSde,
                redNoiseBeta,
                cdppPpm,
                flaresMasked,
                attenuation,
                fit,
                posterior,
                mlPred,
                elapsed
        );
    }
}
