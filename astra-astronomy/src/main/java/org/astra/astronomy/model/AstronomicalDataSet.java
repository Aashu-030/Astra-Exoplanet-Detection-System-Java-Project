package org.astra.astronomy.model;

import org.astra.core.model.LightCurve;

import java.util.Objects;

/**
 * Astronomical light curve bundled with full provenance and observational metadata.
 */
public final class AstronomicalDataSet {

    private final LightCurve lightCurve;
    private final ObservationMetadata metadata;
    private final String sourceOrigin;

    public AstronomicalDataSet(LightCurve lightCurve, ObservationMetadata metadata, String sourceOrigin) {
        this.lightCurve = Objects.requireNonNull(lightCurve, "lightCurve must not be null");
        this.metadata = Objects.requireNonNull(metadata, "metadata must not be null");
        this.sourceOrigin = Objects.requireNonNull(sourceOrigin, "sourceOrigin must not be null");
    }

    public LightCurve getLightCurve() {
        return lightCurve;
    }

    public ObservationMetadata getMetadata() {
        return metadata;
    }

    public String getSourceOrigin() {
        return sourceOrigin;
    }

    @Override
    public String toString() {
        return "AstronomicalDataSet[target=" + metadata.targetId() + 
                ", mission=" + metadata.mission() + 
                ", epochs=" + lightCurve.size() + "]";
    }
}
