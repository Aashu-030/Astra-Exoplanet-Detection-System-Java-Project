package org.astra.storage;

import java.time.Instant;
import java.util.List;

/**
 * Persistence-ready DTOs for ASTRA Research Archive and PostgreSQL storage.
 */
public final class PersistenceModels {

    private PersistenceModels() {}

    public record DatabaseStatus(
            boolean configured,
            boolean connected,
            int schemaVersion,
            String message,
            Instant checkedAt
    ) {}

    public record SavedCandidateRecord(
            String candidateId,
            int rankIndex,
            double periodDays,
            double t0Bjd,
            double durationHours,
            double depthPpm,
            double depthErrPpm,
            double sde,
            double snr,
            double physicalRpOverRs,
            double physicalB,
            double physicalAOverRs,
            double physicalChi2Red,
            double planetRadiusEarth,
            double semiMajorAxisAu,
            double equilibriumTempK,
            String vettingCategory,
            double oddEvenSigma,
            double secondarySnr,
            String vettingSummary
    ) {}

    public record SavedAnalysisSession(
            String sessionId,
            String sessionName,
            String targetName,
            String mission,
            String sourceFileName,
            String cachedFilePath,
            String cachedFileSha256,
            long cachedFileSizeBytes,
            int epochCount,
            double baselineDays,
            String preprocessingConfigJson,
            String blsConfigJson,
            String workflowStage,
            String status,
            String provenanceNotes,
            String scientificLimitations,
            String snapshotJson,
            Instant createdAt,
            Instant updatedAt,
            List<SavedCandidateRecord> candidates
    ) {}

    public record SavedSkyMatch(
            String matchId,
            String hostName,
            double raDeg,
            double decDeg,
            double pixelX,
            double pixelY,
            int planetCount,
            String planetsSummary,
            String referenceLabel
    ) {}

    public record SavedSkyField(
            String imageId,
            String imageName,
            String cachedFilePath,
            String cachedFileSha256,
            long cachedFileSizeBytes,
            int widthPx,
            int heightPx,
            double centerRaDeg,
            double centerDecDeg,
            double radiusDeg,
            double pixelScaleArcsec,
            String wcsSource,
            String wcsJson,
            Instant catalogRetrievedAt,
            String notes,
            Instant createdAt,
            List<SavedSkyMatch> matches
    ) {}

    public record SavedSurveyRecord(
            String surveyId,
            String regionName,
            double centerRaDeg,
            double centerDecDeg,
            double radiusDeg,
            String missionFilter,
            int discoveredStarsCount,
            int eligibleTargetsCount,
            int analyzedTargetsCount,
            int transitLikeCount,
            int needsVerificationCount,
            int fpWarningCount,
            int noDetectionCount,
            int failedTargetsCount,
            long elapsedMs,
            boolean cancelled,
            String summaryJson,
            Instant startedAt,
            Instant completedAt
    ) {}

    public record FavoriteTargetRecord(
            String targetId,
            String canonicalName,
            double raDeg,
            double decDeg,
            String primaryMission,
            Double apparentMag,
            boolean favorite,
            String notes,
            Instant updatedAt
    ) {}

    public record CandidateLibraryEntry(
            String candidateId,
            String sessionId,
            String sessionName,
            String targetName,
            String mission,
            double periodDays,
            double depthPpm,
            double sde,
            double planetRadiusEarth,
            String vettingCategory,
            Instant createdAt
    ) {}
}
