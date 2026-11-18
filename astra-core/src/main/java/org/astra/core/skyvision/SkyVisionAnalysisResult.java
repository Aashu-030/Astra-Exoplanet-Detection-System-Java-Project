package org.astra.core.skyvision;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Complete result of a Sky Vision positional exoplanet-host identification run.
 */
public record SkyVisionAnalysisResult(
        String imageName,
        String imageFormat,
        int width,
        int height,
        WcsSolution wcsSolution,
        SkyFootprint footprint,
        List<ExoplanetHostSystem> matchedSystems,
        int totalPlanetsInField,
        String catalogSource,
        Instant retrievedAt,
        List<String> warnings
) {
    public SkyVisionAnalysisResult {
        Objects.requireNonNull(imageName, "imageName must not be null");
        matchedSystems = matchedSystems != null ? List.copyOf(matchedSystems) : List.of();
        warnings = warnings != null ? List.copyOf(warnings) : List.of();
        retrievedAt = retrievedAt != null ? retrievedAt : Instant.now();
    }
}
