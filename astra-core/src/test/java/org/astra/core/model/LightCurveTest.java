package org.astra.core.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LightCurveTest {

    @Test
    @DisplayName("Successfully construct valid LightCurve and verify immutability")
    void testValidLightCurve() {
        double[] time = {100.0, 100.5, 101.0};
        double[] flux = {1.0, 0.995, 1.002};
        double[] error = {0.001, 0.001, 0.001};

        LightCurve lc = new LightCurve("TIC-12345678", time, flux, error);

        assertEquals("TIC-12345678", lc.getTargetId());
        assertEquals(3, lc.size());
        assertFalse(lc.isEmpty());
        assertEquals(100.5, lc.getTimeAt(1), 1e-9);
        assertEquals(0.995, lc.getFluxAt(1), 1e-9);

        // Verify defensive copy immutability
        time[0] = 999.0;
        assertEquals(100.0, lc.getTimeAt(0), 1e-9);
    }

    @Test
    @DisplayName("Reject mismatched array dimensions")
    void testMismatchedArrays() {
        double[] time = {1.0, 2.0};
        double[] flux = {1.0};
        double[] error = {0.01, 0.01};

        assertThrows(IllegalArgumentException.class, () -> 
                new LightCurve("KIC-8462852", time, flux, error));
    }

    @Test
    @DisplayName("Reject null parameters")
    void testNullParameters() {
        assertThrows(NullPointerException.class, () ->
                new LightCurve(null, new double[0], new double[0], new double[0]));
    }
}
