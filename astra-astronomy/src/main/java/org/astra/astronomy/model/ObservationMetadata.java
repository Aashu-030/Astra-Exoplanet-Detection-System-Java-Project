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
        int validFrames,
        double exposureDurationSeconds,
        double medianCadenceSpacingSeconds,
        String cadenceType,
        double crowdingFraction
) {
    /**
     * Backward-compatible 17-argument constructor using mission-standard integration defaults.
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
            String timeSys,
            String timeUnit,
            double bjdRefI,
            double bjdRefF,
            double startTimeBjd,
            double endTimeBjd,
            int totalFrames,
            int validFrames
    ) {
        this(targetId, mission, objectName, raDegrees, decDegrees, keplerOrTessMag,
                fluxType, fluxUnit, timeStandard, timeSys, timeUnit,
                bjdRefI, bjdRefF, startTimeBjd, endTimeBjd, totalFrames, validFrames,
                mission == Mission.KEPLER ? 1625.3468 : (mission == Mission.TESS ? 108.0 : 0.0),
                mission == Mission.KEPLER ? 1765.46 : (mission == Mission.TESS ? 120.0 : 0.0),
                mission == Mission.KEPLER ? "LONG_CADENCE" : (mission == Mission.TESS ? "SHORT_CADENCE" : "GENERIC"),
                1.0);
    }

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

    public double exposureDurationDays() {
        return exposureDurationSeconds / 86_400.0;
    }

    public double exposureDurationMinutes() {
        return exposureDurationSeconds / 60.0;
    }

    public double medianCadenceSpacingMinutes() {
        return medianCadenceSpacingSeconds / 60.0;
    }

    public double estimatedThirdLightDilution() {
        return (Double.isFinite(crowdingFraction) && crowdingFraction > 0.0 && crowdingFraction <= 1.0)
                ? Math.max(0.0, 1.0 - crowdingFraction)
                : 0.0;
    }
}
