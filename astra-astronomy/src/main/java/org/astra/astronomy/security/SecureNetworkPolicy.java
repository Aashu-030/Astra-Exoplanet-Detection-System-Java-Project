package org.astra.astronomy.security;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Objects;
import java.util.Set;

/**
 * Hardened Network Policy Enforcer for astronomical archive downloads and query endpoints.
 * Restricts network communication exclusively to official, TLS-secured NASA / MAST servers.
 * Enforces DNS resolution safety, IPv6/IPv4 private address validation, and strict scheme/port checks.
 */
public final class SecureNetworkPolicy {

    // Approved NASA / STScI hosts for MAST, Exoplanet Archive, HEASARC, and consented Astrometry.net plate solving
    private static final Set<String> ALLOWED_HOSTS = Set.of(
            "archive.stsci.edu",
            "mast.stsci.edu",
            "stpubdata.s3.us-east-1.amazonaws.com",
            "exoplanetarchive.ipac.caltech.edu",
            "heasarc.gsfc.nasa.gov",
            "mastweb.stsci.edu",
            "nova.astrometry.net"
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
     * @throws SecurityException if the URI uses cleartext HTTP, targets an untrusted host, or resolves to an internal IP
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

        // Validate DNS resolution to eliminate SSRF via DNS rebinding or private IP aliasing
        validateHostResolution(normalizedHost);

        return uri;
    }

    /**
     * Validates that the resolved IP addresses for a host are not loopback, site-local, multicast, or private.
     *
     * @param host hostname to resolve
     * @throws SecurityException if the resolved address is within a restricted IP range
     */
    public static void validateHostResolution(String host) {
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses == null || addresses.length == 0) {
                throw new SecurityException("Unable to resolve host: " + host);
            }

            for (InetAddress addr : addresses) {
                if (addr.isLoopbackAddress() ||
                    addr.isSiteLocalAddress() ||
                    addr.isLinkLocalAddress() ||
                    addr.isMulticastAddress() ||
                    addr.isAnyLocalAddress()) {
                    throw new SecurityException("Host resolves to restricted or private network address: " + addr.getHostAddress());
                }
            }
        } catch (UnknownHostException e) {
            throw new SecurityException("DNS resolution failed for host: " + host, e);
        }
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
