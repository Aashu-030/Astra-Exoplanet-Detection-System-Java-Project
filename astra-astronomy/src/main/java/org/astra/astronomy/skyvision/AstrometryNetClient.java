package org.astra.astronomy.skyvision;

import nom.tam.fits.Header;
import org.astra.astronomy.security.SecureNetworkPolicy;
import org.astra.core.security.SecurePathValidator;
import org.astra.core.skyvision.WcsSolution;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Consent-gated Astrometry.net remote plate-solving client ({@code https://nova.astrometry.net/api/}).
 *
 * <p>Security controls:
 * <ul>
 *   <li>Requires explicit user consent ({@code userConsentedToUpload == true}) before any upload.</li>
 *   <li>Never hardcodes or logs API keys; reads from caller or {@code ASTROMETRY_NET_API_KEY}.</li>
 *   <li>Enforces HTTPS-only and SSRF protection via {@link SecureNetworkPolicy}.</li>
 *   <li>Supports bounded polling timeouts and immediate cancellation via {@link AtomicBoolean}.</li>
 * </ul>
 */
public class AstrometryNetClient {

    private static final Logger log = LoggerFactory.getLogger(AstrometryNetClient.class);

    public static final String API_BASE = "https://nova.astrometry.net/api";
    private static final int MAX_POLL_SECONDS = 120;
    private static final int MAX_WCS_BYTES = 1_000_000;

    private final HttpClient httpClient;

    public AstrometryNetClient() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * Resolves an API key from the explicit parameter or {@code ASTROMETRY_NET_API_KEY} environment variable.
     */
    public static String resolveApiKey(String explicitKey) {
        if (explicitKey != null && !explicitKey.isBlank()) {
            return explicitKey.trim();
        }
        String env = System.getenv("ASTROMETRY_NET_API_KEY");
        return (env != null && !env.isBlank()) ? env.trim() : "";
    }

    /**
     * Uploads an image to Astrometry.net for blind plate solving, strictly gated by explicit user consent.
     */
    public WcsSolution plateSolve(
            Path imagePath,
            int imageWidth,
            int imageHeight,
            String explicitApiKey,
            boolean userConsentedToUpload,
            AtomicBoolean cancelFlag
    ) throws IOException, InterruptedException {
        if (!userConsentedToUpload) {
            throw new SecurityException(
                    "Remote plate solving aborted: explicit user consent is required before uploading an image to nova.astrometry.net.");
        }
        String apiKey = resolveApiKey(explicitApiKey);
        if (apiKey.isBlank()) {
            throw new IllegalStateException(
                    "Astrometry.net API key is required for remote plate solving. Provide your key in Sky Vision or set ASTROMETRY_NET_API_KEY.");
        }
        SecurePathValidator.validateInputFile(imagePath, TelescopeImageReader.MAX_IMAGE_FILE_BYTES);

        String session = login(apiKey);
        long submissionId = uploadFile(session, imagePath);
        log.info("Submitted image to Astrometry.net (submissionId={}); polling for solution...", submissionId);

        long jobId = waitForJobId(submissionId, cancelFlag);
        waitForJobSuccess(jobId, cancelFlag);
        String wcsFitsText = fetchWcsHeader(jobId);
        Header header = parseFitsHeaderCards(wcsFitsText);
        FitsWcsExtractor.ExtractionOutcome outcome = FitsWcsExtractor.extract(header, imageWidth, imageHeight);
        WcsSolution wcs = outcome.wcsSolution().orElseThrow(() ->
                new IOException("Astrometry.net returned a WCS file that failed validation: " + outcome.message()));

        return new WcsSolution(
                wcs.crval1Deg(), wcs.crval2Deg(), wcs.crpix1(), wcs.crpix2(),
                wcs.cd11(), wcs.cd12(), wcs.cd21(), wcs.cd22(),
                wcs.ctype1(), wcs.ctype2(),
                imageWidth, imageHeight, wcs.equinox(), wcs.sip(),
                "ASTROMETRY_NET_PLATE_SOLVE (job=" + jobId + ")",
                "Astrometry.net Solved | " + wcs.qualitySummary()
        );
    }

    private String login(String apiKey) throws IOException, InterruptedException {
        URI uri = SecureNetworkPolicy.validateTargetUri(URI.create(API_BASE + "/login"));
        String jsonPayload = "{\"apikey\":\"" + escapeJson(apiKey) + "\"}";
        String body = "request-json=" + URLEncoder.encode(jsonPayload, StandardCharsets.UTF_8);

        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() != 200) {
            throw new IOException("Astrometry.net login failed with HTTP " + resp.statusCode());
        }
        String session = extractJsonString(resp.body(), "session");
        if (session == null || session.isBlank()) {
            throw new IOException("Astrometry.net login rejected API key or returned no session token.");
        }
        return session;
    }

    private long uploadFile(String session, Path imagePath) throws IOException, InterruptedException {
        URI uri = SecureNetworkPolicy.validateTargetUri(URI.create(API_BASE + "/upload"));
        String boundary = "----AstraBoundary" + UUID.randomUUID().toString().replace("-", "");
        String jsonPayload = "{\"session\":\"" + escapeJson(session)
                + "\",\"publicly_visible\":\"n\",\"allow_commercial_use\":\"n\",\"allow_modifications\":\"n\"}";

        byte[] fileBytes = Files.readAllBytes(imagePath);
        String fileName = imagePath.getFileName().toString().replace("\"", "_");

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        writePart(baos, boundary, "request-json", null, "text/plain", jsonPayload.getBytes(StandardCharsets.UTF_8));
        writePart(baos, boundary, "file", fileName, "application/octet-stream", fileBytes);
        baos.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(baos.toByteArray()))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() != 200) {
            throw new IOException("Astrometry.net upload failed with HTTP " + resp.statusCode());
        }
        String subIdStr = extractJsonNumber(resp.body(), "subid");
        if (subIdStr == null) {
            throw new IOException("Astrometry.net upload did not return a submission ID.");
        }
        return Long.parseLong(subIdStr);
    }

    private long waitForJobId(long submissionId, AtomicBoolean cancelFlag) throws IOException, InterruptedException {
        URI uri = SecureNetworkPolicy.validateTargetUri(URI.create(API_BASE + "/submissions/" + submissionId));
        long deadline = System.currentTimeMillis() + MAX_POLL_SECONDS * 1000L;
        while (System.currentTimeMillis() < deadline) {
            if (cancelFlag != null && cancelFlag.get()) {
                throw new InterruptedException("Plate solving cancelled by user.");
            }
            HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15)).GET().build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            Matcher m = Pattern.compile("\"jobs\"\\s*:\\s*\\[\\s*(\\d+)").matcher(resp.body());
            if (m.find()) {
                return Long.parseLong(m.group(1));
            }
            Thread.sleep(2500);
        }
        throw new IOException("Timed out waiting for Astrometry.net submission " + submissionId + " to start.");
    }

    private void waitForJobSuccess(long jobId, AtomicBoolean cancelFlag) throws IOException, InterruptedException {
        URI uri = SecureNetworkPolicy.validateTargetUri(URI.create(API_BASE + "/jobs/" + jobId));
        long deadline = System.currentTimeMillis() + MAX_POLL_SECONDS * 1000L;
        while (System.currentTimeMillis() < deadline) {
            if (cancelFlag != null && cancelFlag.get()) {
                throw new InterruptedException("Plate solving cancelled by user.");
            }
            HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15)).GET().build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String status = extractJsonString(resp.body(), "status");
            if ("success".equalsIgnoreCase(status)) {
                return;
            }
            if ("failure".equalsIgnoreCase(status)) {
                throw new IOException("Astrometry.net plate solve failed for job " + jobId + " (no star match found).");
            }
            Thread.sleep(2500);
        }
        throw new IOException("Timed out waiting for Astrometry.net job " + jobId + " to finish.");
    }

    private String fetchWcsHeader(long jobId) throws IOException, InterruptedException {
        URI uri = SecureNetworkPolicy.validateTargetUri(URI.create("https://nova.astrometry.net/wcs_file/" + jobId));
        HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).GET().build();
        HttpResponse<InputStream> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() != 200) {
            throw new IOException("Failed to fetch WCS file for job " + jobId + " (HTTP " + resp.statusCode() + ")");
        }
        try (InputStream in = resp.body()) {
            byte[] raw = in.readNBytes(MAX_WCS_BYTES);
            return new String(raw, StandardCharsets.US_ASCII);
        }
    }

    static Header parseFitsHeaderCards(String rawFitsHeader) throws IOException {
        try {
            Header header = new Header();
            // FITS WCS header blocks are 80-char cards (or newline-separated)
            String normalized = rawFitsHeader.replace("\r", "").replace("\n", "");
            for (int i = 0; i + 80 <= normalized.length(); i += 80) {
                String card = normalized.substring(i, i + 80);
                if (card.startsWith("END")) {
                    break;
                }
                header.addLine(nom.tam.fits.HeaderCard.create(card));
            }
            return header;
        } catch (Exception e) {
            throw new IOException("Failed to parse Astrometry.net WCS header cards: " + e.getMessage(), e);
        }
    }

    private static void writePart(ByteArrayOutputStream baos, String boundary, String name,
                                  String filename, String contentType, byte[] data) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("--").append(boundary).append("\r\n");
        sb.append("Content-Disposition: form-data; name=\"").append(name).append("\"");
        if (filename != null) {
            sb.append("; filename=\"").append(filename).append("\"");
        }
        sb.append("\r\nContent-Type: ").append(contentType).append("\r\n\r\n");
        baos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        baos.write(data);
        baos.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String extractJsonString(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    private static String extractJsonNumber(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(\\d+)").matcher(json);
        return m.find() ? m.group(1) : null;
    }
}
