package org.astra.astronomy.mast;

import org.astra.astronomy.security.SecureNetworkPolicy;
import org.astra.core.security.SecurePathValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;

/**
 * Hardened NASA Archive Downloader.
 * Securely streams FITS light curve files from official NASA MAST / HEASARC endpoints.
 */
public class MastArchiveClient {

    private static final Logger log = LoggerFactory.getLogger(MastArchiveClient.class);
    private static final int BUFFER_SIZE = 16384;

    /**
     * Downloads an astronomical observation FITS file from an approved NASA endpoint.
     *
     * @param downloadUri remote HTTPS URI to download
     * @param destinationDirectory local target directory
     * @return Path to the securely saved file
     * @throws IOException       if transfer fails
     * @throws SecurityException if URL or destination violates security policies
     */
    public Path downloadLightCurve(URI downloadUri, Path destinationDirectory) throws IOException {
        Objects.requireNonNull(downloadUri, "downloadUri must not be null");
        Objects.requireNonNull(destinationDirectory, "destinationDirectory must not be null");

        URI validatedUri = SecureNetworkPolicy.validateTargetUri(downloadUri);

        // Extract and validate destination filename
        String path = validatedUri.getPath();
        String rawFileName = path.substring(path.lastIndexOf('/') + 1);
        String safeFileName = SecurePathValidator.validateFileName(rawFileName, Set.of("fits", "fits.gz"));

        Path targetFile = SecurePathValidator.resolveSecureChild(destinationDirectory, safeFileName);

        log.info("Downloading astronomical observation from {} to {}", validatedUri, targetFile);

        HttpURLConnection conn = (HttpURLConnection) validatedUri.toURL().openConnection();
        conn.setConnectTimeout(SecureNetworkPolicy.DEFAULT_CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(SecureNetworkPolicy.DEFAULT_READ_TIMEOUT_MS);
        conn.setInstanceFollowRedirects(false); // Manually validate redirects
        conn.setRequestProperty("User-Agent", "ASTRA-Astrophysics-Analyzer/1.0");

        int responseCode = conn.getResponseCode();

        // Handle and validate safe redirects
        if (responseCode == HttpURLConnection.HTTP_MOVED_TEMP ||
            responseCode == HttpURLConnection.HTTP_MOVED_PERM ||
            responseCode == HttpURLConnection.HTTP_SEE_OTHER) {
            String redirectUrl = conn.getHeaderField("Location");
            if (redirectUrl == null) {
                throw new IOException("HTTP redirect received with missing Location header");
            }
            URI validatedRedirect = SecureNetworkPolicy.validateRedirect(validatedUri, URI.create(redirectUrl));
            conn.disconnect();
            return downloadLightCurve(validatedRedirect, destinationDirectory);
        }

        if (responseCode != HttpURLConnection.HTTP_OK) {
            throw new IOException("NASA server responded with HTTP error code " + responseCode + " for URI: " + validatedUri);
        }

        long contentLength = conn.getContentLengthLong();
        if (contentLength > SecureNetworkPolicy.MAX_DOWNLOAD_BYTES) {
            throw new SecurityException("Declared content length " + contentLength + " exceeds maximum threshold " +
                    SecureNetworkPolicy.MAX_DOWNLOAD_BYTES);
        }

        long totalBytesRead = 0;
        try (InputStream in = new BufferedInputStream(conn.getInputStream());
             FileOutputStream out = new FileOutputStream(targetFile.toFile())) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int read;
            while ((read = in.read(buffer)) != -1) {
                totalBytesRead += read;
                if (totalBytesRead > SecureNetworkPolicy.MAX_DOWNLOAD_BYTES) {
                    throw new SecurityException("Downloaded bytes exceeded safety limit of " +
                            SecureNetworkPolicy.MAX_DOWNLOAD_BYTES);
                }
                out.write(buffer, 0, read);
            }
        } finally {
            conn.disconnect();
        }

        log.info("Successfully downloaded {} ({} bytes)", safeFileName, totalBytesRead);
        return targetFile;
    }
}
