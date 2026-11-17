package org.astra.core.security;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.Set;

/**
 * Hardened Path Validator preventing path traversal, unsafe filenames, and unauthorized directory escape.
 */
public final class SecurePathValidator {

    // Forbidden characters in base file names across OS boundaries
    private static final Set<Character> ILLEGAL_CHARS = Set.of(
            '/', '\\', ':', '*', '?', '"', '<', '>', '|', '\0'
    );

    private SecurePathValidator() {
        // Utility class
    }

    /**
     * Validates that a filename contains only safe characters, has an approved extension, and contains no path separators.
     *
     * @param fileName       the bare filename (e.g. "kplr010666592-2009166043257_llc.fits")
     * @param allowedExtensions set of permitted lower-case extensions without leading dot (e.g. ["fits", "csv"])
     * @return the sanitized, validated filename
     * @throws SecurityException if the filename contains traversal tokens, invalid characters, or forbidden extensions
     */
    public static String validateFileName(String fileName, Set<String> allowedExtensions) {
        Objects.requireNonNull(fileName, "fileName must not be null");
        String trimmed = fileName.trim();

        if (trimmed.isEmpty()) {
            throw new SecurityException("Filename must not be empty");
        }

        if (trimmed.length() > 255) {
            throw new SecurityException("Filename exceeds maximum permitted length of 255 characters");
        }

        // Check for traversal sequences
        if (trimmed.contains("..") || trimmed.contains("/") || trimmed.contains("\\")) {
            throw new SecurityException("Directory traversal sequence detected in filename: " + fileName);
        }

        // Check illegal characters
        for (char c : trimmed.toCharArray()) {
            if (ILLEGAL_CHARS.contains(c) || Character.isISOControl(c)) {
                throw new SecurityException("Disallowed character in filename: ASCII " + (int) c);
            }
        }

        // Check extension
        int dotIndex = trimmed.lastIndexOf('.');
        if (dotIndex <= 0 || dotIndex == trimmed.length() - 1) {
            throw new SecurityException("Filename must have an explicit approved extension: " + fileName);
        }

        String extension = trimmed.substring(dotIndex + 1).toLowerCase();
        if (allowedExtensions != null && !allowedExtensions.isEmpty() && !allowedExtensions.contains(extension)) {
            throw new SecurityException("Unapproved file extension ." + extension + ". Allowed: " + allowedExtensions);
        }

        return trimmed;
    }

    /**
     * Resolves a child path within a trusted base directory and verifies that the canonical path does not escape the base.
     *
     * @param baseDir   the root directory allowed for reading or writing
     * @param childPath untrusted relative path or child filename
     * @return validated absolute and normalized Path
     * @throws SecurityException if path traversal outside baseDir is detected
     */
    public static Path resolveSecureChild(Path baseDir, String childPath) {
        Objects.requireNonNull(baseDir, "baseDir must not be null");
        Objects.requireNonNull(childPath, "childPath must not be null");

        Path baseNormalized = baseDir.toAbsolutePath().normalize();
        Path childNormalized = baseNormalized.resolve(childPath).normalize();

        if (!childNormalized.startsWith(baseNormalized)) {
            throw new SecurityException("Path traversal attempt detected: '" + childPath + "' escapes base '" + baseNormalized + "'");
        }

        return childNormalized;
    }

    /**
     * Validates that an input file exists, is a regular file (not directory or symlink/device file),
     * and does not exceed maximum allowable bytes.
     *
     * @param file         path to input file
     * @param maxSizeBytes maximum permitted file size
     * @throws IOException       if file cannot be accessed
     * @throws SecurityException if file violates size limits or is not a regular file
     */
    public static void validateInputFile(Path file, long maxSizeBytes) throws IOException {
        Objects.requireNonNull(file, "file must not be null");

        if (!Files.exists(file)) {
            throw new IOException("File does not exist: " + file);
        }

        if (!Files.isRegularFile(file)) {
            throw new SecurityException("Target path is not a regular file: " + file);
        }

        long size = Files.size(file);
        if (size > maxSizeBytes) {
            throw new SecurityException(String.format(
                    "File size (%d bytes) exceeds safe processing threshold (%d bytes)",
                    size, maxSizeBytes));
        }

        if (size == 0) {
            throw new SecurityException("Empty file rejected: " + file);
        }
    }
}
