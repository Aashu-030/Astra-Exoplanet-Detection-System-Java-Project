package org.astra.core.pipeline;

import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.BlsConfig;
import org.astra.core.bls.BlsPeriodogram;
import org.astra.core.bls.BoxLeastSquaresAnalyzer;
import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Iterative multi-planet Box Least Squares search engine.
 *
 * <p>Detects the strongest periodic transit candidate, masks its in-transit epochs via
 * {@link BoxLeastSquaresAnalyzer#maskTransitCandidate} (avoiding any alteration of out-of-transit
 * stellar noise), and re-searches for additional planetary signals up to {@code maxPlanets} or
 * until the stopping threshold ({@code SDE < minSde}) is reached.
 */
public final class MultiPlanetSearchEngine {

    private static final Logger log = LoggerFactory.getLogger(MultiPlanetSearchEngine.class);

    public record MultiPlanetSearchResult(
            BlsPeriodogram primaryPeriodogram,
            List<BlsCandidate> detectedCandidates,
            int iterationsRun,
            String stoppingReason
    ) {
    }

    private MultiPlanetSearchEngine() {
    }

    public static MultiPlanetSearchResult search(
            PreprocessedLightCurve preprocessed,
            BlsConfig config,
            int maxPlanets,
            double minSdeThreshold,
            AtomicBoolean cancelFlag
    ) {
        Objects.requireNonNull(preprocessed, "preprocessed must not be null");
        Objects.requireNonNull(config, "config must not be null");
        int maxIter = Math.max(1, Math.min(8, maxPlanets));

        BoxLeastSquaresAnalyzer analyzer = new BoxLeastSquaresAnalyzer();
        List<BlsCandidate> accepted = new ArrayList<>();
        BlsPeriodogram primaryPeriodogram = null;
        LightCurve working = preprocessed.getDetrendedLightCurve();
        String stoppingReason = "Reached maximum candidate limit (" + maxIter + ")";

        for (int iter = 1; iter <= maxIter; iter++) {
            if (cancelFlag != null && cancelFlag.get()) {
                stoppingReason = "Cancelled by user";
                break;
            }
            if (working.size() < 30) {
                stoppingReason = "Too few unmasked epochs remaining (" + working.size() + ")";
                break;
            }

            BlsPeriodogram pgram = analyzer.analyze(working, config, null, cancelFlag);
            if (iter == 1) {
                primaryPeriodogram = pgram;
            }

            BlsCandidate top = pgram.getTopCandidate();
            if (top == null || top.sde() < minSdeThreshold) {
                stoppingReason = String.format(Locale.US,
                        "No remaining candidate above SDE threshold %.1f (max SDE=%.2f)",
                        minSdeThreshold, top != null ? top.sde() : 0.0);
                break;
            }

            boolean isAliasOfPrevious = accepted.stream().anyMatch(prev ->
                    isPeriodHarmonic(top.periodDays(), prev.periodDays(), 0.015));
            if (isAliasOfPrevious) {
                stoppingReason = String.format(Locale.US,
                        "Remaining top peak (P=%.4f d, SDE=%.2f) is a harmonic/alias of a previously extracted signal",
                        top.periodDays(), top.sde());
                break;
            }

            accepted.add(top);
            log.info("Multi-planet iteration #{}: accepted P={} d, SDE={}, depth={} ppm",
                    iter,
                    String.format(Locale.US, "%.6f", top.periodDays()),
                    String.format(Locale.US, "%.2f", top.sde()),
                    String.format(Locale.US, "%.1f", top.transitDepthPpm()));

            if (iter < maxIter) {
                working = analyzer.maskTransitCandidate(
                        working, top.periodDays(), top.transitEpochBjd(), top.durationHours());
            }
        }

        return new MultiPlanetSearchResult(primaryPeriodogram, List.copyOf(accepted), accepted.size(), stoppingReason);
    }

    private static boolean isPeriodHarmonic(double p1, double p2, double tol) {
        double ratio = p1 > p2 ? p1 / p2 : p2 / p1;
        for (int k = 1; k <= 4; k++) {
            if (Math.abs(ratio - k) <= tol * k) {
                return true;
            }
        }
        return Math.abs(ratio - 1.5) <= tol || Math.abs(ratio - 2.0 / 3.0) <= tol;
    }
}
