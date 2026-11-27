package org.astra.validation.pipeline;

import org.astra.core.skyvision.CatalogExoplanet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Bounded small-scale batch analysis runner for 1–15 queued stellar targets.
 * Enforces configurable concurrency (1–3), per-target error isolation, cancellation,
 * and CSV summary export.
 */
public class BatchAnalysisRunner {

    private static final Logger log = LoggerFactory.getLogger(BatchAnalysisRunner.class);
    public static final int MAX_BATCH_TARGETS = 15;

    public record BatchTargetRequest(
            String hostName,
            double raDeg,
            double decDeg,
            List<CatalogExoplanet> knownCatalogPlanets,
            List<Path> optionalLocalFits // if non-empty, skips MAST download and uses local FITS
    ) {
    }

    public enum JobStatus {
        QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED
    }

    public record BatchTargetOutcome(
            String hostName,
            JobStatus status,
            AutomatedSystemAnalysisEngine.SystemAnalysisResult result,
            String errorMessage
    ) {
    }

    private final AutomatedSystemAnalysisEngine engine;

    public BatchAnalysisRunner() {
        this(new AutomatedSystemAnalysisEngine());
    }

    public BatchAnalysisRunner(AutomatedSystemAnalysisEngine engine) {
        this.engine = Objects.requireNonNull(engine);
    }

    public List<BatchTargetOutcome> runBatch(
            List<BatchTargetRequest> requests,
            int concurrency,
            int maxObservationsPerTarget,
            int maxPlanetsPerTarget,
            double minSdeThreshold,
            AtomicBoolean cancelFlag,
            Consumer<BatchTargetOutcome> progressListener
    ) {
        Objects.requireNonNull(requests, "requests must not be null");
        if (requests.size() > MAX_BATCH_TARGETS) {
            throw new SecurityException("Batch size " + requests.size() + " exceeds bounded ceiling of " + MAX_BATCH_TARGETS);
        }

        int threads = Math.max(1, Math.min(3, concurrency));
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<BatchTargetOutcome>> futures = new ArrayList<>();

        for (BatchTargetRequest req : requests) {
            Callable<BatchTargetOutcome> task = () -> {
                if (cancelFlag != null && cancelFlag.get()) {
                    BatchTargetOutcome cancelled = new BatchTargetOutcome(
                            req.hostName(), JobStatus.CANCELLED, null, "Cancelled before start");
                    if (progressListener != null) progressListener.accept(cancelled);
                    return cancelled;
                }
                if (progressListener != null) {
                    progressListener.accept(new BatchTargetOutcome(req.hostName(), JobStatus.RUNNING, null, null));
                }
                try {
                    AutomatedSystemAnalysisEngine.SystemAnalysisResult res;
                    if (req.optionalLocalFits() != null && !req.optionalLocalFits().isEmpty()) {
                        res = engine.analyzeLocalFitsFiles(
                                req.hostName(), req.raDeg(), req.decDeg(),
                                req.optionalLocalFits().size(), req.optionalLocalFits(),
                                req.knownCatalogPlanets(), maxPlanetsPerTarget, minSdeThreshold,
                                cancelFlag, null);
                    } else {
                        res = engine.analyzeSystem(
                                req.hostName(), req.raDeg(), req.decDeg(),
                                req.knownCatalogPlanets(), maxObservationsPerTarget,
                                maxPlanetsPerTarget, minSdeThreshold, cancelFlag, null);
                    }
                    BatchTargetOutcome done = new BatchTargetOutcome(req.hostName(), JobStatus.COMPLETED, res, null);
                    if (progressListener != null) progressListener.accept(done);
                    return done;
                } catch (InterruptedException ie) {
                    BatchTargetOutcome cancelled = new BatchTargetOutcome(
                            req.hostName(), JobStatus.CANCELLED, null, ie.getMessage());
                    if (progressListener != null) progressListener.accept(cancelled);
                    return cancelled;
                } catch (Exception ex) {
                    log.warn("Batch target '{}' failed: {}", req.hostName(), ex.getMessage());
                    BatchTargetOutcome failed = new BatchTargetOutcome(
                            req.hostName(), JobStatus.FAILED, null, ex.getMessage());
                    if (progressListener != null) progressListener.accept(failed);
                    return failed;
                }
            };
            futures.add(pool.submit(task));
        }

        List<BatchTargetOutcome> outcomes = new ArrayList<>();
        for (Future<BatchTargetOutcome> f : futures) {
            try {
                outcomes.add(f.get());
            } catch (Exception ex) {
                outcomes.add(new BatchTargetOutcome("UNKNOWN", JobStatus.FAILED, null, ex.getMessage()));
            }
        }
        pool.shutdown();
        return outcomes;
    }

    public static void exportBatchCsv(List<BatchTargetOutcome> outcomes, Path outCsv) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("host_name,status,obs_analyzed,baseline_days,clean_epochs,candidates_found,top_period_d,top_sde,top_depth_ppm,vetting_category,comparison_or_error\n");
        for (BatchTargetOutcome o : outcomes) {
            if (o.status() == JobStatus.COMPLETED && o.result() != null) {
                var r = o.result();
                if (r.candidateReports().isEmpty()) {
                    sb.append(String.format(Locale.US, "\"%s\",%s,%d,%.2f,%d,0,,,,NONE,\"%s\"\n",
                            o.hostName(), o.status(), r.observationsAnalyzed(), r.combinedBaselineDays(),
                            r.totalCleanEpochs(), r.multiPlanetSearch().stoppingReason().replace("\"", "'")));
                } else {
                    var top = r.candidateReports().get(0);
                    sb.append(String.format(Locale.US, "\"%s\",%s,%d,%.2f,%d,%d,%.6f,%.2f,%.1f,%s,\"%s\"\n",
                            o.hostName(), o.status(), r.observationsAnalyzed(), r.combinedBaselineDays(),
                            r.totalCleanEpochs(), r.candidateReports().size(),
                            top.blsCandidate().periodDays(), top.blsCandidate().sde(),
                            top.blsCandidate().transitDepthPpm(), top.vettingReport().assessmentCategory().name(),
                            top.catalogComparisonNote().replace("\"", "'")));
                }
            } else {
                sb.append(String.format(Locale.US, "\"%s\",%s,0,0,0,0,,,,NONE,\"%s\"\n",
                        o.hostName(), o.status(),
                        (o.errorMessage() != null ? o.errorMessage() : "").replace("\"", "'")));
            }
        }
        Files.writeString(outCsv, sb.toString(), StandardCharsets.UTF_8);
    }
}
