package org.astra.core.preprocessing;

/**
 * Contiguous observational segment bounded by data gaps (e.g., spacecraft Earth-point downlink or safe mode).
 *
 * @param segmentIndex   0-based segment number
 * @param startIndex     inclusive starting index in the light-curve array
 * @param endIndex       inclusive ending index in the light-curve array
 * @param startTimeBjd   timestamp at startIndex
 * @param endTimeBjd     timestamp at endIndex
 * @param gapBeforeDays  duration in days of the observational gap preceding this segment (0.0 for segment 0)
 */
public record ObservationSegment(
        int segmentIndex,
        int startIndex,
        int endIndex,
        double startTimeBjd,
        double endTimeBjd,
        double gapBeforeDays
) {
    public int pointCount() {
        return endIndex - startIndex + 1;
    }

    public double durationDays() {
        return endTimeBjd - startTimeBjd;
    }
}
