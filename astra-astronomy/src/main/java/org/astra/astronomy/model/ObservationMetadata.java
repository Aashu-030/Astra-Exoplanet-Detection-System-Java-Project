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
        double startTimeBjd,
        double endTimeBjd,
        int totalFrames,
        int validFrames
) {
}
