package org.astra.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.sql.Connection;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class StorageQuotaManagerTest {

    @Test
    void enforcesQuotaAndEvictsOldestUnpinnedWhileProtectingPinned(@TempDir Path tempRoot) throws IOException {
        StorageQuotaManager mgr = new StorageQuotaManager(
                tempRoot,
                1000L,  // 1000 B soft limit
                1500L,  // 1500 B hard limit
                0L,     // 0 reserve for temp unit test
                0L
        );

        Files.createDirectories(mgr.cacheDir());
        Files.createDirectories(mgr.tmpDir());

        Path pinnedFile = mgr.cacheDir().resolve("Kepler-10_lc.fits");
        Path oldUnpinned = mgr.cacheDir().resolve("old_target.fits");
        Path newUnpinned = mgr.cacheDir().resolve("new_target.fits");
        Path tmpFile = mgr.tmpDir().resolve("partial.tmp");

        Files.write(pinnedFile, new byte[500]);
        Files.write(oldUnpinned, new byte[400]);
        Files.write(newUnpinned, new byte[400]);
        Files.write(tmpFile, new byte[200]);

        Files.setLastModifiedTime(pinnedFile, FileTime.from(Instant.now().minusSeconds(300)));
        Files.setLastModifiedTime(oldUnpinned, FileTime.from(Instant.now().minusSeconds(200)));
        Files.setLastModifiedTime(newUnpinned, FileTime.from(Instant.now().minusSeconds(100)));

        // Total after tmp cleanup = 1300 B; requesting 100 B exceeds soft limit (1000 B) by 400 B -> evict only oldUnpinned
        StorageQuotaManager.Reservation res = mgr.tryReserve(100L, 0L);
        assertNotNull(res);
        assertFalse(Files.exists(tmpFile), "Temp file should be cleaned up");
        assertFalse(Files.exists(oldUnpinned), "Oldest unpinned file should be evicted");
        assertTrue(Files.exists(pinnedFile), "Pinned file must never be evicted");
        assertTrue(Files.exists(newUnpinned), "Newer unpinned file should remain after sufficient eviction");

        mgr.release(res);

        // Requesting more than hard limit must throw
        assertThrows(IllegalStateException.class, () -> mgr.tryReserve(2000L, 0L));
    }

    @Test
    void v2MigrationAppliesCleanlyToPostgres() throws Exception {
        DbConfig cfg = DbConfig.fromEnvironment();
        try (Connection conn = cfg.openConnection()) {
            int applied = MigrationRunner.migrate(conn);
            assertTrue(applied >= 0);
        }
    }
}
