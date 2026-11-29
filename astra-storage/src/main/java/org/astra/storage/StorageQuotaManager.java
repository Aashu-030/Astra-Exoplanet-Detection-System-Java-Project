package org.astra.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * Enforces strict Phase 6B disk storage ceilings, minimum free SSD reserves,
 * pre-download reservations, pinned dataset protection, temp cleanup, and
 * automatic LRU cache eviction.
 */
public final class StorageQuotaManager {

    private static final Logger log = LoggerFactory.getLogger(StorageQuotaManager.class);

    public static final long GIB = 1024L * 1024L * 1024L;
    public static final long DEFAULT_SOFT_LIMIT_BYTES = 20L * GIB;
    public static final long DEFAULT_HARD_LIMIT_BYTES = 25L * GIB;
    public static final long DEFAULT_MIN_FREE_RESERVE_BYTES = 15L * GIB;
    /** Phase 6C HORIZON revised allocations summing to 25 GiB hard ceiling */
    public static final long DEFAULT_DB_BUDGET_BYTES = 9L * GIB;
    public static final long DEFAULT_CACHE_BUDGET_BYTES = 7L * GIB;
    public static final long DEFAULT_VALIDATION_BUDGET_BYTES = 3L * GIB;
    public static final long DEFAULT_ML_REPORTS_BUDGET_BYTES = 2L * GIB;
    public static final long DEFAULT_TEMP_OVERHEAD_BUDGET_BYTES = 4L * GIB;

    public record StorageSnapshot(
            long cacheDirBytes,
            long downloadsDirBytes,
            long benchmarksDirBytes,
            long mlDirBytes,
            long tmpDirBytes,
            long dbBytes,
            long additionalUsedBytes,
            long softLimitBytes,
            long hardLimitBytes,
            long freeSsdBytes,
            long minReserveBytes,
            long reservedBytes,
            long evictionCount,
            long evictedBytes,
            boolean withinLimits
    ) {}

    public record Reservation(String tokenId, long reservedBytes) {}

    private final Path astraHomeDir;
    private final long softLimitBytes;
    private final long hardLimitBytes;
    private final long minFreeReserveBytes;
    private final long baselineDbBytes;
    private final Set<Path> pinnedPaths = ConcurrentHashMap.newKeySet();
    private final Set<String> pinnedFilePrefixes = ConcurrentHashMap.newKeySet();
    private final AtomicLong activeReservedBytes = new AtomicLong(0);
    private final AtomicLong evictionCount = new AtomicLong(0);
    private final AtomicLong evictedBytes = new AtomicLong(0);

    public StorageQuotaManager() {
        this(Path.of(System.getProperty("user.home", "."), ".astra"),
                DEFAULT_SOFT_LIMIT_BYTES,
                DEFAULT_HARD_LIMIT_BYTES,
                DEFAULT_MIN_FREE_RESERVE_BYTES,
                9L * 1024L * 1024L);
    }

    public StorageQuotaManager(
            Path astraHomeDir,
            long softLimitBytes,
            long hardLimitBytes,
            long minFreeReserveBytes,
            long baselineDbBytes) {
        this.astraHomeDir = Objects.requireNonNull(astraHomeDir, "astraHomeDir").toAbsolutePath().normalize();
        if (softLimitBytes <= 0 || hardLimitBytes < softLimitBytes || minFreeReserveBytes < 0) {
            throw new IllegalArgumentException("Invalid storage quota thresholds");
        }
        this.softLimitBytes = softLimitBytes;
        this.hardLimitBytes = hardLimitBytes;
        this.minFreeReserveBytes = minFreeReserveBytes;
        this.baselineDbBytes = Math.max(0L, baselineDbBytes);
        // Protect core demonstration & calibration targets from automatic eviction
        this.pinnedFilePrefixes.addAll(List.of("Kepler-10", "HAT-P-7", "TrES-2", "TRAPPIST-1", "kepler_dr25"));
    }

    public Path cacheDir() { return astraHomeDir.resolve("cache"); }
    public Path downloadsDir() { return astraHomeDir.resolve("downloads"); }
    public Path benchmarksDir() { return astraHomeDir.resolve("benchmarks"); }
    public Path mlDir() { return astraHomeDir.resolve("ml"); }
    public Path tmpDir() { return astraHomeDir.resolve("tmp"); }

    public void pinPath(Path path) {
        if (path != null) {
            pinnedPaths.add(path.toAbsolutePath().normalize());
        }
    }

    public void unpinPath(Path path) {
        if (path != null) {
            pinnedPaths.remove(path.toAbsolutePath().normalize());
        }
    }

    public void pinPrefix(String prefix) {
        if (prefix != null && !prefix.isBlank()) {
            pinnedFilePrefixes.add(prefix.trim());
        }
    }

    public boolean isPinned(Path path) {
        if (path == null) return false;
        Path norm = path.toAbsolutePath().normalize();
        if (pinnedPaths.contains(norm)) return true;
        String name = norm.getFileName() != null ? norm.getFileName().toString() : "";
        for (String prefix : pinnedFilePrefixes) {
            if (name.contains(prefix)) return true;
        }
        return false;
    }

    public StorageSnapshot inspect(long currentDbBytes) {
        long cacheBytes = directorySize(cacheDir());
        long downloadsBytes = directorySize(downloadsDir());
        long benchmarksBytes = directorySize(benchmarksDir());
        long mlBytes = directorySize(mlDir());
        long tmpBytes = directorySize(tmpDir());
        long dbDelta = Math.max(0L, currentDbBytes - baselineDbBytes);
        long additionalUsed = cacheBytes + downloadsBytes + benchmarksBytes + mlBytes + tmpBytes + dbDelta;
        long freeSsd = queryUsableSpace();
        long reserved = activeReservedBytes.get();
        boolean ok = (additionalUsed + reserved) <= hardLimitBytes && (freeSsd - reserved) >= minFreeReserveBytes;
        return new StorageSnapshot(
                cacheBytes,
                downloadsBytes,
                benchmarksBytes,
                mlBytes,
                tmpBytes,
                currentDbBytes,
                additionalUsed,
                softLimitBytes,
                hardLimitBytes,
                freeSsd,
                minFreeReserveBytes,
                reserved,
                evictionCount.get(),
                evictedBytes.get(),
                ok
        );
    }

    /**
     * Checks disk space and additional storage quota, automatically evicting oldest unpinned
     * cached/downloaded files if soft limit would be exceeded, and reserving space before download.
     */
    public synchronized Reservation tryReserve(long requestedBytes, long currentDbBytes) {
        if (requestedBytes < 0) {
            throw new IllegalArgumentException("requestedBytes must be >= 0");
        }
        cleanupTempFiles(0L);
        StorageSnapshot snap = inspect(currentDbBytes);
        long projectedAdditional = snap.additionalUsedBytes() + snap.reservedBytes() + requestedBytes;
        if (projectedAdditional > softLimitBytes || snap.cacheDirBytes() + snap.downloadsDirBytes() > DEFAULT_CACHE_BUDGET_BYTES) {
            long toFree = Math.max(projectedAdditional - softLimitBytes,
                    (snap.cacheDirBytes() + snap.downloadsDirBytes()) - DEFAULT_CACHE_BUDGET_BYTES);
            if (toFree > 0) {
                evictOldestUnpinned(toFree);
                snap = inspect(currentDbBytes);
            }
        }

        long finalAdditional = snap.additionalUsedBytes() + snap.reservedBytes() + requestedBytes;
        long projectedFreeSsd = snap.freeSsdBytes() - snap.reservedBytes() - requestedBytes;
        if (finalAdditional > hardLimitBytes) {
            throw new IllegalStateException("Storage hard limit (" + (hardLimitBytes / GIB)
                    + " GiB) would be exceeded: projected=" + finalAdditional + " bytes");
        }
        if (projectedFreeSsd < minFreeReserveBytes) {
            throw new IllegalStateException("Minimum SSD free reserve (" + (minFreeReserveBytes / GIB)
                    + " GiB) would be violated: projectedFree=" + projectedFreeSsd + " bytes");
        }
        activeReservedBytes.addAndGet(requestedBytes);
        return new Reservation("res-" + System.nanoTime(), requestedBytes);
    }

    public void release(Reservation reservation) {
        if (reservation == null || reservation.reservedBytes() <= 0) return;
        activeReservedBytes.updateAndGet(cur -> Math.max(0L, cur - reservation.reservedBytes()));
    }

    /**
     * Evicts oldest unpinned regular files from cache/ and downloads/ until at least targetBytesToFree
     * have been reclaimed or no unpinned files remain.
     */
    public synchronized long evictOldestUnpinned(long targetBytesToFree) {
        if (targetBytesToFree <= 0) return 0L;
        List<FileCandidate> candidates = new ArrayList<>();
        collectCandidates(cacheDir(), candidates);
        collectCandidates(downloadsDir(), candidates);
        candidates.sort(Comparator.comparing(FileCandidate::lastModified));

        long freed = 0L;
        for (FileCandidate candidate : candidates) {
            if (freed >= targetBytesToFree) break;
            if (isPinned(candidate.path())) continue;
            try {
                if (Files.deleteIfExists(candidate.path())) {
                    freed += candidate.size();
                    evictionCount.incrementAndGet();
                    evictedBytes.addAndGet(candidate.size());
                }
            } catch (IOException e) {
                log.warn("Failed to evict cached file {}: {}", candidate.path(), e.getMessage());
            }
        }
        if (freed > 0) {
            log.info("StorageQuotaManager evicted {} bytes across unpinned cache entries", freed);
        }
        return freed;
    }

    public int cleanupTempFiles(long maxAgeMillis) {
        Path tmp = tmpDir();
        if (!Files.isDirectory(tmp)) return 0;
        long cutoff = System.currentTimeMillis() - Math.max(0L, maxAgeMillis);
        int deleted = 0;
        try (Stream<Path> walk = Files.walk(tmp)) {
            List<Path> files = walk.filter(Files::isRegularFile).toList();
            for (Path p : files) {
                try {
                    long lm = Files.getLastModifiedTime(p).toMillis();
                    if (maxAgeMillis <= 0 || lm <= cutoff) {
                        if (Files.deleteIfExists(p)) deleted++;
                    }
                } catch (IOException ignored) {
                }
            }
        } catch (IOException ignored) {
        }
        return deleted;
    }

    private void collectCandidates(Path dir, List<FileCandidate> out) {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.filter(Files::isRegularFile).forEach(p -> {
                if (!isPinned(p)) {
                    try {
                        out.add(new FileCandidate(p, Files.size(p), Files.getLastModifiedTime(p)));
                    } catch (IOException ignored) {
                    }
                }
            });
        } catch (IOException ignored) {
        }
    }

    private long queryUsableSpace() {
        try {
            Path probe = Files.exists(astraHomeDir) ? astraHomeDir : astraHomeDir.getParent();
            if (probe == null) probe = Path.of(".").toAbsolutePath().normalize();
            FileStore store = Files.getFileStore(probe);
            return store.getUsableSpace();
        } catch (IOException e) {
            return Long.MAX_VALUE / 4;
        }
    }

    public static long directorySize(Path dir) {
        if (dir == null || !Files.exists(dir)) return 0L;
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile)
                    .mapToLong(p -> {
                        try {
                            return Files.size(p);
                        } catch (IOException e) {
                            return 0L;
                        }
                    })
                    .sum();
        } catch (IOException e) {
            return 0L;
        }
    }

    private record FileCandidate(Path path, long size, FileTime lastModified) {}
}
