package org.astra.astronomy.security;

import java.net.URI;
import java.util.Objects;
import java.util.Set;

/**
 * Hardened Network Policy Enforcer for astronomical archive downloads and query endpoints.
 * Restricts network communication exclusively to official, TLS-secured NASA / MAST servers.
 */
public final class SecureNetworkPolicy {

    // Approved NASA hosts for MAST, Exoplanet Archive, and HEASARC data products
    private static final Set<String> ALLOWED_HOSTS = Set.of(
            "archive.stsci.edu",
            "mast.stsci.edu",
            "exoplanetarchive.ipac.caltech.edu",
            "heasarc.gsfc.nasa.gov",
            "mastweb.stsci.edu"
    );

    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 10_000;
    public static final int DEFAULT_READ_TIMEOUT_MS = 30_000;
    public static final long MAX_DOWNLOAD_BYTES = 150_000_000L; // 150 MB safety ceiling for Kepler/TESS files

    private SecureNetworkPolicy() {
        // Utility class
    }

    /**
     * Validates that a URI is HTTPS-only, targets an approved NASA archive domain, and lacks credentials or ports.
     *
     * @param uri URI to inspect
     * @return validated URI
     * @throws SecurityException if the URI uses cleartext HTTP or targets an untrusted host
     */
    public static URI validateTargetUri(URI uri) {
        Objects.requireNonNull(uri, "URI must not be null");

        String scheme = uri.getScheme();
        if (!"https".equalsIgnoreCase(scheme)) {
            throw new SecurityException("Insecure network protocol rejected: '" + scheme + "'. Only HTTPS is permitted.");
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new SecurityException("URI host is missing: " + uri);
        }

        String normalizedHost = host.toLowerCase();

        // Prevent SSRF / internal IP targeting
        if (normalizedHost.equals("localhost") || 
            normalizedHost.startsWith("127.") || 
            normalizedHost.startsWith("10.") || 
            normalizedHost.startsWith("192.168.") ||
            normalizedHost.startsWith("172.16.") ||
            normalizedHost.equals("::1")) {
            throw new SecurityException("Loopback / private network target rejected: " + normalizedHost);
        }

        boolean matched = ALLOWED_HOSTS.stream().anyMatch(allowed -> 
                normalizedHost.equals(allowed) || normalizedHost.endsWith("." + allowed));

        if (!matched) {
            throw new SecurityException("Untrusted destination host rejected: '" + normalizedHost + "'. Allowed hosts: " + ALLOWED_HOSTS);
        }

        if (uri.getPort() != -1 && uri.getPort() != 443) {
            throw new SecurityException("Non-standard HTTPS port rejected: " + uri.getPort());
        }

        if (uri.getUserInfo() != null) {
            throw new SecurityException("Userinfo/credentials in URI rejected: " + uri.getUserInfo());
        }

        return uri;
    }

    /**
     * Validates redirect destinations to prevent open redirect and SSRF vulnerabilities.
     *
     * @param originalUri origin URI
     * @param redirectUri destination redirect URI
     * @return validated redirect URI
     */
    public static URI validateRedirect(URI originalUri, URI redirectUri) {
        Objects.requireNonNull(originalUri, "originalUri must not be null");
        Objects.requireNonNull(redirectUri, "redirectUri must not be null");

        URI resolved = originalUri.resolve(redirectUri);
        return validateTargetUri(resolved);
    }
}
