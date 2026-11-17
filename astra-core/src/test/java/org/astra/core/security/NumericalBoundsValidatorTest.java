package org.astra.core.security;

import org.astra.core.model.LightCurve;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NumericalBoundsValidatorTest {

    @Test
    @DisplayName("Verify valid LightCurve passes bounds check")
    void testValidLightCurve() {
        double[] time = {100.0, 100.5, 101.0};
        double[] flux = {1.0, 0.992, 1.001};
        double[] error = {0.001, 0.001, 0.001};

        LightCurve lc = new LightCurve("TARGET-OK", time, flux, error);
        assertTrue(NumericalBoundsValidator.validateLightCurve(lc));
    }

    @Test
    @DisplayName("Reject LightCurve with NaN or infinite values")
    void testRejectNaNAndInf() {
        double[] timeWithNan = {100.0, Double.NaN, 101.0};
        double[] fluxOk = {1.0, 1.0, 1.0};
        double[] errOk = {0.01, 0.01, 0.01};

        LightCurve lcTimeNan = new LightCurve("TEST-NAN-TIME", timeWithNan, fluxOk, errOk);
        assertThrows(SecurityException.class, () -> NumericalBoundsValidator.validateLightCurve(lcTimeNan));

        double[] timeOk = {100.0, 101.0, 102.0};
        double[] fluxInf = {1.0, Double.POSITIVE_INFINITY, 1.0};
        LightCurve lcFluxInf = new LightCurve("TEST-INF-FLUX", timeOk, fluxInf, errOk);
        assertThrows(SecurityException.class, () -> NumericalBoundsValidator.validateLightCurve(lcFluxInf));
    }

    @Test
    @DisplayName("Reject non-monotonic timestamps")
    void testRejectNonMonotonic() {
        double[] nonMonotonicTime = {100.0, 99.0, 101.0};
        double[] flux = {1.0, 1.0, 1.0};
        double[] err = {0.01, 0.01, 0.01};

        LightCurve lc = new LightCurve("TEST-NON-MONOTONIC", nonMonotonicTime, flux, err);
        assertThrows(SecurityException.class, () -> NumericalBoundsValidator.validateLightCurve(lc));
    }

    @Test
    @DisplayName("Reject unsafe array allocations")
    void testCheckArrayAllocation() {
        assertDoesNotThrow(() -> NumericalBoundsValidator.checkArrayAllocation(500, 1000));
        assertThrows(SecurityException.class, () -> NumericalBoundsValidator.checkArrayAllocation(5000, 1000));
        assertThrows(IllegalArgumentException.class, () -> NumericalBoundsValidator.checkArrayAllocation(0, 1000));
        assertThrows(IllegalArgumentException.class, () -> NumericalBoundsValidator.checkArrayAllocation(-10, 1000));
    }
}
