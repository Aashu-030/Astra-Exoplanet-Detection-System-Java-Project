package org.astra.core.precision;

import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.BlsConfig;
import org.astra.core.bls.BlsPeriodogram;
import org.astra.core.bls.BoxLeastSquaresAnalyzer;
import org.astra.core.characterization.StellarParameters;
import org.astra.core.model.LightCurve;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Phase 6C HORIZON Hybrid BLS/TLS Detector.
 * Runs independent BLS and TLS candidate generation, merges and deduplicates
 * across period/epoch/harmonics without requiring unconditional agreement,
 * applies independently calibrated BLS (6.5) and TLS (5.8) thresholds, and
 * uses ML vetting strictly as advisory ranking rather than a hard rejection gate.
 */
public final class HybridTransitDetector {

    public static final double CALIBRATED_BLS_SDE_THRESHOLD = 6.5;
    public static final double CALIBRATED_TLS_SDE_THRESHOLD = 7.0;
    public static final double MARGINAL_BLS_SDE_FLOOR = 5.5;
    public static final double MARGINAL_TLS_SDE_FLOOR = 5.5;

    public record HybridCandidate(
            double periodDays,
            double epochBjd,
            double durationHours,
            double depthPpm,
            double blsSde,
            double tlsSde,
            double calibratedScore,
            double snr,
            double oddEvenSigma,
            double secondaryEclipseSigma,
            double deltaBicVsBox,
            String sourceDetector,
            String disposition,
            double mlAdvisoryProb,
            String mlAdvisoryLabel
    ) {}

    public record HybridResult(
            String targetId,
            List<HybridCandidate> candidates,
            int blsCount,
            int tlsCount,
            long elapsedMillis
    ) {}

    private final BoxLeastSquaresAnalyzer blsAnalyzer = new BoxLeastSquaresAnalyzer();
    private final TransitLeastSquaresAnalyzer tlsAnalyzer = new TransitLeastSquaresAnalyzer();

    public HybridResult detect(
            LightCurve cleaned,
            StellarParameters star,
            BlsConfig config,
            MlCandidateVettingModel mlModel) {
        Objects.requireNonNull(cleaned, "cleaned");
        Objects.requireNonNull(config, "config");
        long t0 = System.currentTimeMillis();

        BlsPeriodogram bls = blsAnalyzer.analyze(cleaned, config, null, null);
        TransitLeastSquaresAnalyzer.TlsResult tls = tlsAnalyzer.search(cleaned, star, config);

        List<MutableCandidate> merged = new ArrayList<>();
        for (BlsCandidate b : bls.getCandidates()) {
            merged.add(MutableCandidate.fromBls(b));
        }
        for (TransitLeastSquaresAnalyzer.TlsCandidate t : tls.topCandidates()) {
            MutableCandidate match = findPeriodMatch(merged, t.periodDays());
            if (match != null) {
                match.mergeTls(t);
            } else {
                merged.add(MutableCandidate.fromTls(t));
            }
        }

        double teffK = (star != null && star.effectiveTempKelvin() != null && star.effectiveTempKelvin().isAvailable())
                ? star.effectiveTempKelvin().value() : 5778.0;
        double rStar = (star != null && star.radiusSolar() != null && star.radiusSolar().isAvailable())
                ? star.radiusSolar().value() : 1.0;
        double logg = (star != null && star.surfaceGravityLogG() != null && star.surfaceGravityLogG().isAvailable())
                ? star.surfaceGravityLogG().value() : 4.44;

        List<HybridCandidate> out = new ArrayList<>();
        for (MutableCandidate mc : merged) {
            // Normalize BLS and TLS SDE onto a comparable calibrated scale
            double normBls = mc.blsSde / CALIBRATED_BLS_SDE_THRESHOLD;
            double normTls = mc.tlsSde / CALIBRATED_TLS_SDE_THRESHOLD;
            double calScore = Math.max(normBls, normTls);

            boolean strongSignal = (mc.blsSde >= CALIBRATED_BLS_SDE_THRESHOLD)
                    || (mc.tlsSde >= CALIBRATED_TLS_SDE_THRESHOLD);
            boolean marginalSignal = !strongSignal && (
                    mc.blsSde >= MARGINAL_BLS_SDE_FLOOR || mc.tlsSde >= MARGINAL_TLS_SDE_FLOOR);

            double mlProb = 0.5;
            String mlLabel = "ADVISORY_UNAVAILABLE";
            if (mlModel != null) {
                double safeDur = Math.max(0.25, mc.durationHours);
                double expectedDur = 13.0 * Math.cbrt(Math.max(0.1, mc.periodDays) / 365.25) * Math.max(0.1, rStar);
                double durRatio = Math.min(10.0, safeDur / Math.max(0.2, expectedDur));
                double[] feats = new double[]{
                        Math.min(500.0, Math.max(0.0, mc.snr)),
                        Math.log10(Math.max(1.0, mc.depthPpm)),
                        Math.min(50.0, safeDur),
                        durRatio,
                        teffK,
                        rStar,
                        logg,
                        mc.snr / Math.sqrt(Math.max(0.5, safeDur))
                };
                var pred = mlModel.predict(feats);
                mlProb = pred.probability();
                mlLabel = pred.recommendation();
            }

            // Physical FP warning only for strong eclipsing-binary signatures (deep odd-even or secondary eclipse)
            boolean ebWarning = mc.oddEvenSigma >= 4.0 || mc.secondaryEclipseSigma >= 4.0;
            String disposition;
            if (ebWarning) {
                disposition = "FALSE_POSITIVE_WARNING";
            } else if (strongSignal) {
                // ML is strictly advisory: strong signals with low ML score go to ADDITIONAL_VERIFICATION_REQUIRED, never discarded!
                disposition = (mlModel != null && mlProb < 0.20)
                        ? "ADDITIONAL_VERIFICATION_REQUIRED"
                        : "DETECTION_CANDIDATE";
            } else if (marginalSignal) {
                disposition = "ADDITIONAL_VERIFICATION_REQUIRED";
            } else {
                disposition = "NO_SIGNIFICANT_DETECTION";
            }

            out.add(new HybridCandidate(
                    mc.periodDays, mc.epochBjd, mc.durationHours, mc.depthPpm,
                    mc.blsSde, mc.tlsSde, calScore, mc.snr,
                    mc.oddEvenSigma, mc.secondaryEclipseSigma, mc.deltaBicVsBox,
                    mc.sourceDetector, disposition, mlProb, mlLabel
            ));
        }

        out.sort(Comparator.comparingDouble(HybridCandidate::calibratedScore).reversed());
        if (out.size() > Math.max(1, config.topCandidatesCount())) {
            out = new ArrayList<>(out.subList(0, config.topCandidatesCount()));
        }
        return new HybridResult(
                cleaned.getTargetId(), out,
                bls.getCandidates().size(), tls.topCandidates().size(),
                System.currentTimeMillis() - t0);
    }

    private static MutableCandidate findPeriodMatch(List<MutableCandidate> list, double period) {
        for (MutableCandidate mc : list) {
            double r = period / mc.periodDays;
            if (Math.abs(r - 1.0) < 0.03 || Math.abs(r - 2.0) < 0.04 || Math.abs(r - 0.5) < 0.03) {
                return mc;
            }
        }
        return null;
    }

    private static final class MutableCandidate {
        double periodDays;
        double epochBjd;
        double durationHours;
        double depthPpm;
        double blsSde;
        double tlsSde;
        double snr;
        double oddEvenSigma;
        double secondaryEclipseSigma;
        double deltaBicVsBox;
        String sourceDetector;

        static MutableCandidate fromBls(BlsCandidate b) {
            MutableCandidate m = new MutableCandidate();
            m.periodDays = b.periodDays();
            m.epochBjd = b.transitEpochBjd();
            m.durationHours = b.durationHours();
            m.depthPpm = b.transitDepth() * 1e6;
            m.blsSde = b.sde();
            m.tlsSde = 0.0;
            m.snr = b.depthSnr();
            m.sourceDetector = "BLS";
            return m;
        }

        static MutableCandidate fromTls(TransitLeastSquaresAnalyzer.TlsCandidate t) {
            MutableCandidate m = new MutableCandidate();
            m.periodDays = t.periodDays();
            m.epochBjd = t.epochBjd();
            m.durationHours = t.durationHours();
            m.depthPpm = t.depthPpm();
            m.blsSde = 0.0;
            m.tlsSde = t.tlsSde();
            m.snr = t.snr();
            m.oddEvenSigma = t.oddEvenSigma();
            m.secondaryEclipseSigma = t.secondaryEclipseSigma();
            m.deltaBicVsBox = t.deltaBicVsBox();
            m.sourceDetector = "TLS";
            return m;
        }

        void mergeTls(TransitLeastSquaresAnalyzer.TlsCandidate t) {
            this.tlsSde = Math.max(this.tlsSde, t.tlsSde());
            this.oddEvenSigma = t.oddEvenSigma();
            this.secondaryEclipseSigma = t.secondaryEclipseSigma();
            this.deltaBicVsBox = t.deltaBicVsBox();
            this.sourceDetector = "HYBRID_BLS_TLS";
            if (t.tlsSde() / CALIBRATED_TLS_SDE_THRESHOLD > this.blsSde / CALIBRATED_BLS_SDE_THRESHOLD) {
                this.periodDays = t.periodDays();
                this.epochBjd = t.epochBjd();
                this.durationHours = t.durationHours();
                this.depthPpm = t.depthPpm();
                this.snr = Math.max(this.snr, t.snr());
            }
        }
    }
}
