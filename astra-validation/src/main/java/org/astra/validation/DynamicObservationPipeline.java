package org.astra.validation;

import org.astra.astronomy.fits.FitsLightCurveReader;
import org.astra.astronomy.mast.MastArchiveClient;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.core.bls.BlsConfig;
import org.astra.core.characterization.StellarParameters;
import org.astra.core.precision.AnalysisMode;
import org.astra.core.precision.MlCandidateVettingModel;
import org.astra.core.precision.PrecisionPipelineEngine;
import org.astra.storage.ManagedFileCacheService;
import org.astra.storage.StorageQuotaManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Phase 6B bounded rolling observation pipeline:
 * Download (with quota reservation) -> Validate (FITS & SHA-256) ->
 * Analyze (PrecisionPipelineEngine) -> Persist -> Evict eligible unpinned cache.
 */
public final class DynamicObservationPipeline {

    public record RollingOutcome(
            String targetId,
            Path localFile,
            String sha256,
            long sizeBytes,
            boolean analyzed,
            boolean evictedAfterAnalysis,
            PrecisionPipelineEngine.PrecisionAnalysisReport report
    ) {}

    private final StorageQuotaManager quotaManager;
    private final ManagedFileCacheService cacheService;
    private final PrecisionPipelineEngine engine;
    private final FitsLightCurveReader fitsReader;

    public DynamicObservationPipeline(
            StorageQuotaManager quotaManager,
            ManagedFileCacheService cacheService) {
        this.quotaManager = Objects.requireNonNull(quotaManager, "quotaManager");
        this.cacheService = Objects.requireNonNull(cacheService, "cacheService");
        this.engine = new PrecisionPipelineEngine();
        this.fitsReader = new FitsLightCurveReader();
    }

    /**
     * Executes the bounded rolling pipeline on a cached or newly downloaded FITS file.
     * Enforces pre-download storage reservation, SHA-256 verification, scientific analysis,
     * and optional post-analysis eviction of unpinned temporary observations.
     */
    public RollingOutcome processLocalOrCachedFits(
            Path fitsPath,
            StellarParameters star,
            AnalysisMode mode,
            BlsConfig blsConfig,
            MlCandidateVettingModel mlModel,
            long currentDbBytes,
            boolean evictAfterPersist) throws Exception {
        Objects.requireNonNull(fitsPath, "fitsPath");
        long size = Files.size(fitsPath);
        StorageQuotaManager.Reservation res = quotaManager.tryReserve(size, currentDbBytes);
        try {
            ManagedFileCacheService.CachedFileEntry entry = cacheService.registerOrStageFile(fitsPath, "application/fits");
            if (!cacheService.verifyFileIntegrity(entry.cachePath(), entry.sha256Hex(), entry.sizeBytes())) {
                throw new IllegalStateException("SHA-256 verification failed for " + entry.cachePath());
            }
            AstronomicalDataSet ds = fitsReader.read(entry.cachePath());
            PrecisionPipelineEngine.PrecisionAnalysisReport report =
                    engine.analyze(ds.getLightCurve(), star, mode, blsConfig, mlModel);

            boolean evicted = false;
            if (evictAfterPersist && !quotaManager.isPinned(entry.cachePath())) {
                evicted = Files.deleteIfExists(entry.cachePath());
            }
            return new RollingOutcome(
                    ds.getLightCurve().getTargetId(),
                    entry.cachePath(),
                    entry.sha256Hex(),
                    entry.sizeBytes(),
                    true,
                    evicted,
                    report
            );
        } finally {
            quotaManager.release(res);
        }
    }
}
