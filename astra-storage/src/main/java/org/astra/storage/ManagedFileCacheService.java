package org.astra.storage;

import org.astra.core.security.SecurePathValidator;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;

/**
 * Bounded managed file cache for large astronomical FITS and telescope images,
 * computing SHA-256 checksums and validating safe paths rather than storing raw blobs in SQL.
 */
public final class ManagedFileCacheService {

    public static final long MAX_CACHED_FILE_BYTES = 200L * 1024 * 1024;
    private static final Set<String> ALLOWED_EXT = Set.of("fits", "fit", "fts", "gz", "csv", "png", "jpg", "jpeg");

    public record CachedFileEntry(
            String fileId,
            String logicalName,
            Path cachePath,
            String sha256Hex,
            long sizeBytes,
            String mediaType
    ) {}

    private final Path cacheRootDir;

    public ManagedFileCacheService() {
        this(Path.of(System.getProperty("user.home", "."), ".astra", "cache"));
    }

    public ManagedFileCacheService(Path cacheRootDir) {
        this.cacheRootDir = Objects.requireNonNull(cacheRootDir, "cacheRootDir").toAbsolutePath().normalize();
    }

    public CachedFileEntry registerOrStageFile(Path sourceFile, String mediaType) throws IOException {
        Objects.requireNonNull(sourceFile, "sourceFile");
        SecurePathValidator.validateInputFile(sourceFile, MAX_CACHED_FILE_BYTES);
        String origName = sourceFile.getFileName().toString();
        String safeName = SecurePathValidator.validateFileName(origName, ALLOWED_EXT);
        String sha256 = computeSha256(sourceFile);
        long size = Files.size(sourceFile);

        Files.createDirectories(cacheRootDir);
        String cachedName = sha256.substring(0, 12) + "_" + safeName;
        Path target = SecurePathValidator.resolveSecureChild(cacheRootDir, cachedName);
        if (!Files.isRegularFile(target) || Files.size(target) != size) {
            Files.copy(sourceFile, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return new CachedFileEntry(
                sha256.substring(0, 24),
                safeName,
                target,
                sha256,
                size,
                mediaType == null ? "application/octet-stream" : mediaType);
    }

    public boolean verifyFileIntegrity(Path path, String expectedSha256, long expectedSizeBytes) {
        if (path == null || expectedSha256 == null) return false;
        try {
            if (!Files.isRegularFile(path)) return false;
            if (Files.size(path) != expectedSizeBytes) return false;
            return computeSha256(path).equalsIgnoreCase(expectedSha256);
        } catch (IOException e) {
            return false;
        }
    }

    public static String computeSha256(Path file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[16384];
            try (InputStream in = Files.newInputStream(file)) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    md.update(buf, 0, n);
                }
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
