package org.astra.astronomy.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;

class SecureNetworkPolicyTest {

    @Test
    @DisplayName("Accept official NASA and MAST HTTPS endpoints")
    void testValidEndpoints() {
        assertDoesNotThrow(() -> SecureNetworkPolicy.validateTargetUri(
                URI.create("https://archive.stsci.edu/missions/kepler/lightcurves/0106/010666592/kplr010666592.fits")));
        assertDoesNotThrow(() -> SecureNetworkPolicy.validateTargetUri(
                URI.create("https://mast.stsci.edu/api/v0/invoke")));
        assertDoesNotThrow(() -> SecureNetworkPolicy.validateTargetUri(
                URI.create("https://exoplanetarchive.ipac.caltech.edu/TAP/sync")));
    }

    @Test
    @DisplayName("Reject insecure HTTP schemes")
    void testRejectCleartextHttp() {
        assertThrows(SecurityException.class, () -> SecureNetworkPolicy.validateTargetUri(
                URI.create("http://archive.stsci.edu/data.fits")));
    }

    @Test
    @DisplayName("Reject untrusted or adversarial external domains")
    void testRejectUntrustedHosts() {
        assertThrows(SecurityException.class, () -> SecureNetworkPolicy.validateTargetUri(
                URI.create("https://malicious-astronomy-site.com/data.fits")));
        assertThrows(SecurityException.class, () -> SecureNetworkPolicy.validateTargetUri(
                URI.create("https://github.com/payload.exe")));
    }

    @Test
    @DisplayName("Reject SSRF attempts to localhost and private subnets")
    void testRejectSsrfTargets() {
        assertThrows(SecurityException.class, () -> SecureNetworkPolicy.validateTargetUri(
                URI.create("https://localhost/admin")));
        assertThrows(SecurityException.class, () -> SecureNetworkPolicy.validateTargetUri(
                URI.create("https://127.0.0.1:443/secret")));
        assertThrows(SecurityException.class, () -> SecureNetworkPolicy.validateTargetUri(
                URI.create("https://10.0.0.1/internal")));
        assertThrows(SecurityException.class, () -> SecureNetworkPolicy.validateTargetUri(
                URI.create("https://192.168.1.1/router")));
    }

    @Test
    @DisplayName("Validate safe redirects and reject external redirect hijacking")
    void testRedirectValidation() {
        URI origin = URI.create("https://archive.stsci.edu/request");
        URI safeRelative = URI.create("/data/kplr.fits");
        assertEquals(URI.create("https://archive.stsci.edu/data/kplr.fits"),
                SecureNetworkPolicy.validateRedirect(origin, safeRelative));

        URI maliciousRedirect = URI.create("https://evil-archive.org/data.fits");
        assertThrows(SecurityException.class, () ->
                SecureNetworkPolicy.validateRedirect(origin, maliciousRedirect));
    }
}
