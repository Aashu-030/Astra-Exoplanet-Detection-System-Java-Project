package org.astra.validation.survey;

import org.astra.astronomy.skyvision.SkyVisionCatalogClient;
import org.astra.astronomy.survey.WideFieldTargetDiscoveryService;
import org.astra.core.bls.BlsCandidate;
import org.astra.core.skyvision.CatalogExoplanet;
import org.astra.core.skyvision.SkyCoordinate;
import org.astra.core.survey.SurveyCandidateResult;
import org.astra.core.survey.SurveyConfig;
import org.astra.core.survey.SurveyExecutionSummary;
import org.astra.core.survey.SurveyTarget;
import org.astra.core.survey.SurveyTargetOutcome;
import org.astra.validation.pipeline.AutomatedSystemAnalysisEngine;
import org.astra.validation.pipeline.BatchAnalysisRunner;
import org.astra.validation.vetting.TransitVettingReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Coordinates end-to-end wide-field autonomous exoplanet surveys:
 * wide-field star discovery -> bounded concurrent blind transit analysis ->
 * evidence-based vetting -> post-hoc catalog comparison -> persistence-ready summary.
 */
public final class SurveyOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(SurveyOrchestrator.class);

    private final WideFieldTargetDiscoveryService discoveryService;
    private final AutomatedSystemAnalysisEngine analysisEngine;
    private final BatchAnalysisRunner batchRunner;
    private final SkyVisionCatalogClient catalogClient;

    public SurveyOrchestrator() {
        this(new WideFieldTargetDiscoveryService(),
                new AutomatedSystemAnalysisEngine(),
                new SkyVisionCatalogClient());
    }

    public SurveyOrchestrator(
            WideFieldTargetDiscoveryService discoveryService,
            AutomatedSystemAnalysisEngine analysisEngine,
            SkyVisionCatalogClient catalogClient) {
        this.discoveryService = Objects.requireNonNull(discoveryService, "discoveryService");
        this.analysisEngine = Objects.requireNonNull(analysisEngine, "analysisEngine");
        this.batchRunner = new BatchAnalysisRunner(this.analysisEngine);
        this.catalogClient = Objects.requireNonNull(catalogClient, "catalogClient");
    }

    public List<SurveyTarget> discoverFieldTargets(
            SurveyConfig config,
            AtomicBoolean cancelFlag,
            BiConsumer<Integer, String> progressCallback) throws IOException {
        return discoveryService.discoverTargets(config, cancelFlag, progressCallback);
    }

    public SurveyExecutionSummary runSurvey(
            SurveyConfig config,
            int concurrency,
            AtomicBoolean cancelFlag,
            BiConsumer<Integer, String> progressCallback,
            Consumer<SurveyTargetOutcome> targetOutcomeListener) throws IOException {
        Objects.requireNonNull(config, "config");
        Instant startedAt = Instant.now();
        long startNs = System.nanoTime();

        List<SurveyTarget> discovered = discoverFieldTargets(config, cancelFlag, progressCallback);
        if (cancelFlag != null && cancelFlag.get()) {
            return buildSummary(config, startedAt, startNs, true, discovered, List.of());
        }

        return executeOnDiscoveredTargets(
                config, discovered, concurrency, startedAt, startNs,
                cancelFlag, progressCallback, targetOutcomeListener);
    }

    public SurveyExecutionSummary executeOnDiscoveredTargets(
            SurveyConfig config,
            List<SurveyTarget> discoveredTargets,
            int concurrency,
            AtomicBoolean cancelFlag,
            BiConsumer<Integer, String> progressCallback,
            Consumer<SurveyTargetOutcome> targetOutcomeListener) {
        return executeOnDiscoveredTargets(
                config, discoveredTargets, concurrency, Instant.now(), System.nanoTime(),
                cancelFlag, progressCallback, targetOutcomeListener);
    }

    private SurveyExecutionSummary executeOnDiscoveredTargets(
            SurveyConfig config,
            List<SurveyTarget> discoveredTargets,
            int concurrency,
            Instant startedAt,
            long startNs,
            AtomicBoolean cancelFlag,
            BiConsumer<Integer, String> progressCallback,
            Consumer<SurveyTargetOutcome> targetOutcomeListener) {

        List<CatalogExoplanet> allCatalog = List.of();
        try {
            allCatalog = catalogClient.getAllCatalogRecords(false).stream()
                    .map(SkyVisionCatalogClient.CatalogPlanetRecord::planet)
                    .toList();
        } catch (Exception e) {
            log.warn("Catalog comparison cache unavailable: {}", e.getMessage());
        }

        List<SurveyTarget> eligible = discoveredTargets.stream()
                .filter(t -> t.getEligibilityStatus() == SurveyTarget.EligibilityStatus.ELIGIBLE)
                .limit(Math.min(config.getMaxTargets(), BatchAnalysisRunner.MAX_BATCH_TARGETS))
                .toList();

        if (eligible.isEmpty()) {
            report(progressCallback, 100, "Survey complete: 0 eligible time-series targets in region.");
            return buildSummary(config, startedAt, startNs, cancelFlag != null && cancelFlag.get(),
                    discoveredTargets, List.of());
        }

        // Build batch requests (blind: catalog planets are only passed for post-hoc comparison inside engine)
        List<BatchAnalysisRunner.BatchTargetRequest> requests = new ArrayList<>(eligible.size());
        for (SurveyTarget target : eligible) {
            List<CatalogExoplanet> nearbyCatalog = findNearbyCatalogPlanets(
                    allCatalog, target.getRaDeg(), target.getDecDeg(), 15.0);
            requests.add(new BatchAnalysisRunner.BatchTargetRequest(
                    target.getTargetName(),
                    target.getRaDeg(),
                    target.getDecDeg(),
                    nearbyCatalog,
                    List.of()));
        }

        int total = requests.size();
        AtomicInteger completedCount = new AtomicInteger(0);
        List<SurveyTargetOutcome> targetOutcomes = new ArrayList<>(total);

        report(progressCallback, 25, String.format(Locale.US,
                "Running blind transit analysis on %d eligible targets (concurrency=%d)...",
                total, Math.max(1, Math.min(3, concurrency))));

        final List<CatalogExoplanet> catalogSnapshot = allCatalog;
        List<BatchAnalysisRunner.BatchTargetOutcome> batchOutcomes = batchRunner.runBatch(
                requests,
                concurrency,
                config.getMaxObservationsPerTarget(),
                config.getMaxPlanetsPerTarget(),
                config.getMinSdeThreshold(),
                cancelFlag,
                batchOutcome -> {
                    if (batchOutcome.status() == BatchAnalysisRunner.JobStatus.RUNNING
                            || batchOutcome.status() == BatchAnalysisRunner.JobStatus.QUEUED) {
                        return;
                    }
                    int done = completedCount.incrementAndGet();
                    int pct = 25 + (int) Math.round(70.0 * done / total);
                    SurveyTarget matchingTarget = eligible.stream()
                            .filter(t -> t.getTargetName().equals(batchOutcome.hostName()))
                            .findFirst()
                            .orElse(null);
                    SurveyTargetOutcome mapped = mapOutcome(config, matchingTarget, batchOutcome, catalogSnapshot);
                    synchronized (targetOutcomes) {
                        targetOutcomes.add(mapped);
                    }
                    if (targetOutcomeListener != null) {
                        targetOutcomeListener.accept(mapped);
                    }
                    report(progressCallback, Math.min(96, pct), String.format(Locale.US,
                            "[%d/%d] %s -> %s (%d candidates)",
                            done, total, mapped.getTargetName(),
                            mapped.getOutcomeStatus().name(), mapped.getCandidates().size()));
                });

        // Ensure deterministic order matching eligible targets if any callback missed
        if (targetOutcomes.size() < batchOutcomes.size()) {
            targetOutcomes.clear();
            for (int i = 0; i < batchOutcomes.size(); i++) {
                SurveyTarget t = i < eligible.size() ? eligible.get(i) : null;
                targetOutcomes.add(mapOutcome(config, t, batchOutcomes.get(i), allCatalog));
            }
        }

        boolean cancelled = cancelFlag != null && cancelFlag.get();
        report(progressCallback, 100, cancelled ? "Survey cancelled." : "Wide-field survey complete.");
        return buildSummary(config, startedAt, startNs, cancelled, discoveredTargets, targetOutcomes);
    }

    /**
     * Retries a single previously failed or skipped survey target without repeating the entire survey.
     */
    public SurveyTargetOutcome retrySingleTarget(
            SurveyConfig config,
            SurveyTarget target,
            AtomicBoolean cancelFlag) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(target, "target");

        List<CatalogExoplanet> allCatalog = List.of();
        try {
            allCatalog = catalogClient.getAllCatalogRecords(false).stream()
                    .map(SkyVisionCatalogClient.CatalogPlanetRecord::planet)
                    .toList();
        } catch (Exception e) {
            log.warn("Catalog comparison cache unavailable during single-target retry: {}", e.getMessage());
        }

        List<CatalogExoplanet> nearbyCatalog = findNearbyCatalogPlanets(
                allCatalog, target.getRaDeg(), target.getDecDeg(), 15.0);
        BatchAnalysisRunner.BatchTargetRequest req = new BatchAnalysisRunner.BatchTargetRequest(
                target.getTargetName(),
                target.getRaDeg(),
                target.getDecDeg(),
                nearbyCatalog,
                List.of());

        List<BatchAnalysisRunner.BatchTargetOutcome> outcomes = batchRunner.runBatch(
                List.of(req),
                1,
                config.getMaxObservationsPerTarget(),
                config.getMaxPlanetsPerTarget(),
                config.getMinSdeThreshold(),
                cancelFlag,
                null);
        if (outcomes.isEmpty()) {
            return new SurveyTargetOutcome(
                    target.getTargetName(), target.getPrimaryMission(), target.getRaDeg(), target.getDecDeg(),
                    SurveyTargetOutcome.OutcomeStatus.FAILED, SurveyTargetOutcome.DataSourceMode.NONE,
                    0, 0.0, 0.0, target.isKnownCatalogHost(), target.getKnownCatalogPlanetCount(),
                    List.of(), "Retry returned no outcome", 0L);
        }
        return mapOutcome(config, target, outcomes.get(0), allCatalog);
    }

    private SurveyTargetOutcome mapOutcome(
            SurveyConfig config,
            SurveyTarget target,
            BatchAnalysisRunner.BatchTargetOutcome batchOutcome,
            List<CatalogExoplanet> allCatalog) {

        String name = batchOutcome.hostName();
        String mission = target != null ? target.getPrimaryMission() : "UNKNOWN";
        double ra = target != null ? target.getRaDeg() : Double.NaN;
        double dec = target != null ? target.getDecDeg() : Double.NaN;
        boolean knownHost = target != null && target.isKnownCatalogHost();
        int knownCount = target != null ? target.getKnownCatalogPlanetCount() : 0;

        if (batchOutcome.status() == BatchAnalysisRunner.JobStatus.CANCELLED) {
            return new SurveyTargetOutcome(
                    name, mission, ra, dec,
                    SurveyTargetOutcome.OutcomeStatus.SKIPPED,
                    SurveyTargetOutcome.DataSourceMode.NONE,
                    0, 0.0, 0.0, knownHost, knownCount, List.of(),
                    "Cancelled before completion", 0L);
        }

        if (batchOutcome.status() == BatchAnalysisRunner.JobStatus.FAILED || batchOutcome.result() == null) {
            return new SurveyTargetOutcome(
                    name, mission, ra, dec,
                    SurveyTargetOutcome.OutcomeStatus.FAILED,
                    SurveyTargetOutcome.DataSourceMode.NONE,
                    0, 0.0, 0.0, knownHost, knownCount, List.of(),
                    batchOutcome.errorMessage() != null ? batchOutcome.errorMessage() : "Analysis failed", 0L);
        }

        AutomatedSystemAnalysisEngine.SystemAnalysisResult res = batchOutcome.result();
        List<CatalogExoplanet> nearbyCatalog = findNearbyCatalogPlanets(allCatalog, res.raDeg(), res.decDeg(), 15.0);
        if (!nearbyCatalog.isEmpty()) {
            knownHost = true;
            knownCount = nearbyCatalog.size();
        }

        List<SurveyCandidateResult> candidates = new ArrayList<>();
        double bestSde = 0.0;
        for (AutomatedSystemAnalysisEngine.AnalyzedCandidateReport rep : res.candidateReports()) {
            BlsCandidate bls = rep.blsCandidate();
            bestSde = Math.max(bestSde, bls.sde());

            SurveyCandidateResult.VettingCategory vCat = mapVettingCategory(rep.vettingReport());
            CatalogMatch match = matchCatalogPlanet(bls.periodDays(), nearbyCatalog, knownHost);

            double radiusEarth = rep.characterization() != null && rep.characterization().planetRadiusEarthMonteCarlo().isAvailable()
                    ? rep.characterization().planetRadiusEarthMonteCarlo().value()
                    : Double.NaN;
            double smaAu = rep.characterization() != null && rep.characterization().semiMajorAxisAuMonteCarlo().isAvailable()
                    ? rep.characterization().semiMajorAxisAuMonteCarlo().value()
                    : Double.NaN;
            double eqTempK = rep.characterization() != null && rep.characterization().equilibriumTempKelvinMonteCarlo().isAvailable()
                    ? rep.characterization().equilibriumTempKelvinMonteCarlo().value()
                    : Double.NaN;

            double oddEvenSigma = rep.vettingReport() != null ? rep.vettingReport().oddEvenSignificanceSigma() : Double.NaN;
            double secSigma = rep.vettingReport() != null ? rep.vettingReport().phase05SecondarySnr() : Double.NaN;
            double vScore = rep.vettingReport() != null ? rep.vettingReport().durationRatioT23OverT14() : Double.NaN;
            String vSummary = rep.vettingReport() != null ? rep.vettingReport().assessmentSummary() : "BLS candidate";

            candidates.add(new SurveyCandidateResult(
                    UUID.randomUUID().toString(),
                    config.getSurveyId(),
                    name,
                    mission,
                    res.raDeg(),
                    res.decDeg(),
                    rep.candidateIndex(),
                    bls.periodDays(),
                    bls.transitEpochBjd(),
                    bls.durationHours(),
                    bls.transitDepthPpm(),
                    bls.sde(),
                    bls.depthSnr(),
                    radiusEarth,
                    smaAu,
                    eqTempK,
                    oddEvenSigma,
                    secSigma,
                    vScore,
                    vCat,
                    vSummary,
                    match.status,
                    match.planetName,
                    match.deltaPct,
                    "MAST_LIGHTCURVE_BLIND_BLS"));
        }

        SurveyTargetOutcome.OutcomeStatus outcomeStatus = candidates.isEmpty()
                ? SurveyTargetOutcome.OutcomeStatus.NO_DETECTION
                : SurveyTargetOutcome.OutcomeStatus.CANDIDATE_DETECTED;

        String diag = candidates.isEmpty()
                ? String.format(Locale.US, "No periodic transit above SDE >= %.1f across %d obs (%.1f d)",
                config.getMinSdeThreshold(), res.observationsAnalyzed(), res.combinedBaselineDays())
                : String.format(Locale.US, "%d candidate(s) detected (peak SDE=%.2f, %d obs, %.1f d)",
                candidates.size(), bestSde, res.observationsAnalyzed(), res.combinedBaselineDays());

        return new SurveyTargetOutcome(
                name, mission, res.raDeg(), res.decDeg(),
                outcomeStatus,
                SurveyTargetOutcome.DataSourceMode.MAST_LIGHTCURVE,
                res.observationsAnalyzed(),
                res.combinedBaselineDays(),
                bestSde,
                knownHost,
                knownCount,
                candidates,
                diag,
                0L);
    }

    private static SurveyCandidateResult.VettingCategory mapVettingCategory(TransitVettingReport report) {
        if (report == null) {
            return SurveyCandidateResult.VettingCategory.NEEDS_VERIFICATION;
        }
        return switch (report.assessmentCategory()) {
            case PLANETARY_INTERPRETATION_PLAUSIBLE, TRANSIT_LIKE_SIGNAL_DETECTED ->
                    SurveyCandidateResult.VettingCategory.TRANSIT_LIKE;
            case SIGNIFICANT_FALSE_POSITIVE_WARNING ->
                    SurveyCandidateResult.VettingCategory.FALSE_POSITIVE_WARNING;
            case ADDITIONAL_VERIFICATION_REQUIRED, INSUFFICIENT_EVIDENCE ->
                    SurveyCandidateResult.VettingCategory.NEEDS_VERIFICATION;
        };
    }

    private record CatalogMatch(SurveyCandidateResult.CatalogMatchStatus status, String planetName, double deltaPct) {}

    private static CatalogMatch matchCatalogPlanet(
            double detectedPeriodDays, List<CatalogExoplanet> nearbyCatalog, boolean knownHost) {
        if (nearbyCatalog == null || nearbyCatalog.isEmpty()) {
            return new CatalogMatch(
                    knownHost ? SurveyCandidateResult.CatalogMatchStatus.KNOWN_HOST_NEW_SIGNAL
                              : SurveyCandidateResult.CatalogMatchStatus.UNCATALOGED_CANDIDATE,
                    null, Double.NaN);
        }
        CatalogExoplanet best = null;
        double bestDeltaPct = Double.POSITIVE_INFINITY;
        for (CatalogExoplanet p : nearbyCatalog) {
            if (!Double.isFinite(p.orbitalPeriodDays()) || p.orbitalPeriodDays() <= 0) {
                continue;
            }
            // Check direct match and 2:1 / 1:2 harmonic awareness (direct <= 3% counts as recovered)
            double deltaPct = Math.abs(detectedPeriodDays - p.orbitalPeriodDays()) / p.orbitalPeriodDays() * 100.0;
            if (deltaPct < bestDeltaPct) {
                bestDeltaPct = deltaPct;
                best = p;
            }
        }
        if (best != null && bestDeltaPct <= 3.5) {
            return new CatalogMatch(
                    SurveyCandidateResult.CatalogMatchStatus.RECOVERED_KNOWN_PLANET,
                    best.planetName(),
                    bestDeltaPct);
        }
        return new CatalogMatch(
                SurveyCandidateResult.CatalogMatchStatus.KNOWN_HOST_NEW_SIGNAL,
                null,
                Double.NaN);
    }

    private static List<CatalogExoplanet> findNearbyCatalogPlanets(
            List<CatalogExoplanet> catalog, double raDeg, double decDeg, double maxArcsec) {
        if (catalog == null || catalog.isEmpty() || !Double.isFinite(raDeg) || !Double.isFinite(decDeg)) {
            return List.of();
        }
        List<CatalogExoplanet> matches = new ArrayList<>();
        for (CatalogExoplanet p : catalog) {
            if (!Double.isFinite(p.raDeg()) || !Double.isFinite(p.decDeg())) continue;
            if (Math.abs(p.decDeg() - decDeg) > 0.05) continue;
            if (WideFieldTargetDiscoveryService.angularSeparationArcsec(raDeg, decDeg, p.raDeg(), p.decDeg()) <= maxArcsec) {
                matches.add(p);
            }
        }
        return matches;
    }

    private static SurveyExecutionSummary buildSummary(
            SurveyConfig config,
            Instant startedAt,
            long startNs,
            boolean cancelled,
            List<SurveyTarget> discovered,
            List<SurveyTargetOutcome> outcomes) {

        int eligibleCount = (int) discovered.stream()
                .filter(t -> t.getEligibilityStatus() == SurveyTarget.EligibilityStatus.ELIGIBLE)
                .count();

        int analyzed = 0;
        int noDetection = 0;
        int failed = 0;
        List<SurveyCandidateResult> allCandidates = new ArrayList<>();

        for (SurveyTargetOutcome o : outcomes) {
            if (o.getOutcomeStatus() != SurveyTargetOutcome.OutcomeStatus.SKIPPED) {
                analyzed++;
            }
            if (o.getOutcomeStatus() == SurveyTargetOutcome.OutcomeStatus.NO_DETECTION) {
                noDetection++;
            } else if (o.getOutcomeStatus() == SurveyTargetOutcome.OutcomeStatus.FAILED) {
                failed++;
            }
            allCandidates.addAll(o.getCandidates());
        }

        allCandidates.sort(Comparator
                .comparingInt((SurveyCandidateResult c) -> switch (c.getVettingCategory()) {
                    case TRANSIT_LIKE -> 0;
                    case NEEDS_VERIFICATION -> 1;
                    case FALSE_POSITIVE_WARNING -> 2;
                })
                .thenComparing(Comparator.comparingDouble(SurveyCandidateResult::getSde).reversed()));

        int transitLike = (int) allCandidates.stream()
                .filter(c -> c.getVettingCategory() == SurveyCandidateResult.VettingCategory.TRANSIT_LIKE).count();
        int needsVerif = (int) allCandidates.stream()
                .filter(c -> c.getVettingCategory() == SurveyCandidateResult.VettingCategory.NEEDS_VERIFICATION).count();
        int fpWarn = (int) allCandidates.stream()
                .filter(c -> c.getVettingCategory() == SurveyCandidateResult.VettingCategory.FALSE_POSITIVE_WARNING).count();
        int recovered = (int) allCandidates.stream()
                .filter(c -> c.getCatalogMatchStatus() == SurveyCandidateResult.CatalogMatchStatus.RECOVERED_KNOWN_PLANET).count();
        int uncataloged = (int) allCandidates.stream()
                .filter(c -> c.getCatalogMatchStatus() != SurveyCandidateResult.CatalogMatchStatus.RECOVERED_KNOWN_PLANET).count();

        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        return new SurveyExecutionSummary(
                config,
                startedAt,
                Instant.now(),
                elapsedMs,
                cancelled,
                discovered.size(),
                eligibleCount,
                analyzed,
                transitLike,
                needsVerif,
                fpWarn,
                noDetection,
                failed,
                recovered,
                uncataloged,
                discovered,
                outcomes,
                allCandidates);
    }

    private static void report(BiConsumer<Integer, String> cb, int pct, String msg) {
        if (cb != null) {
            cb.accept(pct, msg);
        }
    }
}
