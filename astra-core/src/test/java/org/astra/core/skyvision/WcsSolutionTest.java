package org.astra.core.skyvision;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WcsSolutionTest {

    @Test
    void tanRoundTripWithRotation() {
        double scale = 1.0 / 3600.0; // 1 arcsec/px
        double theta = Math.toRadians(37.5);
        double cd11 = -scale * Math.cos(theta);
        double cd12 = scale * Math.sin(theta);
        double cd21 = -scale * Math.sin(theta);
        double cd22 = -scale * Math.cos(theta);

        WcsSolution wcs = new WcsSolution(
                285.6794, 50.2413, 512.5, 512.5,
                cd11, cd12, cd21, cd22,
                "RA---TAN", "DEC--TAN", 1024, 1024, 2000.0, null,
                "TEST", "Test TAN"
        );

        double[][] testPixels = {{0, 0}, {511.5, 511.5}, {1023, 1023}, {123.4, 876.2}};
        for (double[] p : testPixels) {
            SkyCoordinate sky = wcs.pixelToSky(p[0], p[1]);
            PixelCoordinate back = wcs.skyToPixel(sky.raDeg(), sky.decDeg());
            assertEquals(p[0], back.x(), 1e-6, "X round-trip mismatch");
            assertEquals(p[1], back.y(), 1e-6, "Y round-trip mismatch");
        }
    }

    @Test
    void handlesRaZeroWraparoundSeamlessly() {
        double scale = 1.0 / 3600.0;
        WcsSolution wcs = new WcsSolution(
                359.95, 10.0, 256.5, 256.5,
                -scale, 0.0, 0.0, scale,
                "RA---TAN", "DEC--TAN", 512, 512, 2000.0, null,
                "TEST", "RA Wrap"
        );

        SkyFootprint fp = wcs.computeFootprint();
        assertTrue(fp.crossesRaZero(), "Footprint at RA=359.95 with 512 arcsec FOV should cross RA=0");

        // Star at RA=0.01 deg (across 360/0 boundary) should project cleanly inside image
        PixelCoordinate px = wcs.skyToPixel(0.01, 10.0);
        assertTrue(px.isWithinBounds(512, 512, 0.0));
        SkyCoordinate back = wcs.pixelToSky(px.x(), px.y());
        assertEquals(0.01, back.raDeg(), 1e-6);
        assertEquals(10.0, back.decDeg(), 1e-6);
    }

    @Test
    void sipDistortionForwardAndInverseRoundTrip() {
        double[][] a = new double[3][3];
        double[][] b = new double[3][3];
        a[2][0] = 1.5e-6;
        a[0][2] = -1.2e-6;
        b[1][1] = 2.0e-6;
        SipDistortion sip = new SipDistortion(2, a, 2, b, 0, null, 0, null);

        double scale = 1.0 / 3600.0;
        WcsSolution wcs = new WcsSolution(
                180.0, -20.0, 500.5, 500.5,
                -scale, 0.0, 0.0, scale,
                "RA---TAN-SIP", "DEC--TAN-SIP", 1000, 1000, 2000.0, sip,
                "TEST", "SIP"
        );

        SkyCoordinate sky = wcs.pixelToSky(820.0, 140.0);
        PixelCoordinate back = wcs.skyToPixel(sky.raDeg(), sky.decDeg());
        assertEquals(820.0, back.x(), 1e-4);
        assertEquals(140.0, back.y(), 1e-4);
    }

    @Test
    void rejectsDegenerateMatrixAndOppositeHemisphere() {
        assertThrows(IllegalArgumentException.class, () -> new WcsSolution(
                100.0, 20.0, 100.0, 100.0,
                0.0, 0.0, 0.0, 0.0,
                "RA---TAN", "DEC--TAN", 200, 200, 2000.0, null, "TEST", "Bad"
        ));

        WcsSolution wcs = new WcsSolution(
                0.0, 0.0, 100.0, 100.0,
                -0.001, 0.0, 0.0, 0.001,
                "RA---TAN", "DEC--TAN", 200, 200, 2000.0, null, "TEST", "Valid"
        );
        assertThrows(IllegalArgumentException.class, () -> wcs.skyToPixel(180.0, 0.0));
    }
}
