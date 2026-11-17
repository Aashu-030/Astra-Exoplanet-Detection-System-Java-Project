package org.astra.core.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SecurePathValidatorTest {

    @Test
    @DisplayName("Accept valid scientific filenames")
    void testValidFileNames() {
        Set<String> exts = Set.of("fits", "csv");
        assertEquals("kplr010666592_llc.fits", SecurePathValidator.validateFileName("kplr010666592_llc.fits", exts));
        assertEquals("tess2019198215352_lc.fits", SecurePathValidator.validateFileName("tess2019198215352_lc.fits", exts));
        assertEquals("lightcurve_data.csv", SecurePathValidator.validateFileName("lightcurve_data.csv", exts));
    }

    @Test
    @DisplayName("Reject path traversal sequences in filenames")
    void testTraversalInFileName() {
        Set<String> exts = Set.of("fits", "csv");
        assertThrows(SecurityException.class, () -> SecurePathValidator.validateFileName("../secret.fits", exts));
        assertThrows(SecurityException.class, () -> SecurePathValidator.validateFileName("..\\secret.fits", exts));
        assertThrows(SecurityException.class, () -> SecurePathValidator.validateFileName("dir/file.fits", exts));
        assertThrows(SecurityException.class, () -> SecurePathValidator.validateFileName("dir\\file.fits", exts));
    }

    @Test
    @DisplayName("Reject dangerous characters and unapproved extensions")
    void testDangerousCharactersAndExtensions() {
        Set<String> exts = Set.of("fits", "csv");
        assertThrows(SecurityException.class, () -> SecurePathValidator.validateFileName("file\0name.fits", exts));
        assertThrows(SecurityException.class, () -> SecurePathValidator.validateFileName("file:stream.fits", exts));
        assertThrows(SecurityException.class, () -> SecurePathValidator.validateFileName("script.sh", exts));
        assertThrows(SecurityException.class, () -> SecurePathValidator.validateFileName("executable.exe", exts));
        assertThrows(SecurityException.class, () -> SecurePathValidator.validateFileName("no_extension", exts));
    }

    @Test
    @DisplayName("Securely resolve child paths and block directory escape")
    void testResolveSecureChild(@TempDir Path tempDir) {
        Path child = SecurePathValidator.resolveSecureChild(tempDir, "data/target.fits");
        assertTrue(child.startsWith(tempDir.toAbsolutePath().normalize()));

        assertThrows(SecurityException.class, () -> SecurePathValidator.resolveSecureChild(tempDir, "../../../windows/system32"));
        assertThrows(SecurityException.class, () -> SecurePathValidator.resolveSecureChild(tempDir, "data/../../escape.txt"));
    }

    @Test
    @DisplayName("Validate file existence, regular file status, and size bounds")
    void testValidateInputFile(@TempDir Path tempDir) throws IOException {
        Path normalFile = tempDir.resolve("sample.fits");
        Files.writeString(normalFile, "FITS-HEADER-CONTENT");

        assertDoesNotThrow(() -> SecurePathValidator.validateInputFile(normalFile, 1024));

        // Size threshold breach
        assertThrows(SecurityException.class, () -> SecurePathValidator.validateInputFile(normalFile, 5));

        // Empty file breach
        Path emptyFile = tempDir.resolve("empty.fits");
        Files.createFile(emptyFile);
        assertThrows(SecurityException.class, () -> SecurePathValidator.validateInputFile(emptyFile, 1024));

        // Non-existent file
        Path missing = tempDir.resolve("missing.fits");
        assertThrows(IOException.class, () -> SecurePathValidator.validateInputFile(missing, 1024));
    }
}
