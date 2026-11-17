package org.astra.astronomy.model;

/**
 * Astronomical observation metadata extracted from FITS headers or catalog records.
 */
public record ObservationMetadata(
        String targetId,
        Mission mission,
        String objectName,
        double raDegrees,
        double decDegrees,
        double keplerOrTessMag,
        String fluxType,
        String fluxUnit,
        String timeStandard,
        String timeSys,
        String timeUnit,
        double bjdRefI,
        double bjdRefF,
        double startTimeBjd,
        double endTimeBjd,
        int totalFrames,
        int validFrames
) {
    /**
     * Convenience constructor with default timing keywords for generic/CSV observations.
     */
    public ObservationMetadata(
            String targetId,
            Mission mission,
            String objectName,
            double raDegrees,
            double decDegrees,
            double keplerOrTessMag,
            String fluxType,
            String fluxUnit,
            String timeStandard,
            double startTimeBjd,
            double endTimeBjd,
            int totalFrames,
            int validFrames
    ) {
        this(targetId, mission, objectName, raDegrees, decDegrees, keplerOrTessMag,
                fluxType, fluxUnit, timeStandard, "TDB", "d",
                mission.getBjdOffset(), 0.0, startTimeBjd, endTimeBjd, totalFrames, validFrames);
    }
}
