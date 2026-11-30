package org.astra.desktop.runtime;

import javafx.application.Platform;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Lightweight JavaFX UI heartbeat responsiveness watchdog (Phase 6H NOCTIS).
 * Runs on a dedicated daemon thread, measures FX-thread scheduling latency without
 * adding heavy overhead, and records diagnostic snapshots when stalls exceed 500 ms.
 * Never uses unsafe Thread.stop() or fabricates recovery from deadlocks.
 */
public final class UiResponsivenessWatchdog {

    public record StallRecord(
            Instant timestamp,
            long latencyMs,
            String workspace,
            long heapUsedMb,
            int activeTasks,
            String fxTopFrame
    ) {}

    private static final long STALL_THRESHOLD_MS = 500L;
    private static final long PING_INTERVAL_MS = 1000L;

    private final Supplier<String> workspaceSupplier;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicLong lastLatencyMs = new AtomicLong(0);
    private final AtomicLong maxLatencyMs = new AtomicLong(0);
    private final AtomicLong stallCount = new AtomicLong(0);
    private final long[] recentLatencies = new long[60];
    private int latencyIdx = 0;
    private int latencyCount = 0;
    private final Deque<StallRecord> stalls = new ArrayDeque<>(25);
    private Thread monitorThread;

    public UiResponsivenessWatchdog(Supplier<String> workspaceSupplier) {
        this.workspaceSupplier = workspaceSupplier != null ? workspaceSupplier : () -> "Unknown";
    }

    public void start() {
        if (!running.compareAndSet(false, true)) return;
        monitorThread = new Thread(this::monitorLoop, "astra-ui-watchdog");
        monitorThread.setDaemon(true);
        monitorThread.start();
    }

    public void stop() {
        running.set(false);
        if (monitorThread != null) {
            monitorThread.interrupt();
        }
    }

    private void monitorLoop() {
        while (running.get()) {
            try {
                Thread.sleep(PING_INTERVAL_MS);
            } catch (InterruptedException e) {
                break;
            }
            if (!running.get()) break;

            CountDownLatch latch = new CountDownLatch(1);
            long t0 = System.nanoTime();
            try {
                Platform.runLater(latch::countDown);
            } catch (IllegalStateException ex) {
                break; // Toolkit shut down
            }

            try {
                boolean responded = latch.await(2500, TimeUnit.MILLISECONDS);
                long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
                lastLatencyMs.set(elapsedMs);
                maxLatencyMs.accumulateAndGet(elapsedMs, Math::max);
                synchronized (recentLatencies) {
                    recentLatencies[latencyIdx] = elapsedMs;
                    latencyIdx = (latencyIdx + 1) % recentLatencies.length;
                    if (latencyCount < recentLatencies.length) latencyCount++;
                }
                if (!responded || elapsedMs >= STALL_THRESHOLD_MS) {
                    stallCount.incrementAndGet();
                    recordStall(elapsedMs);
                }
            } catch (InterruptedException e) {
                break;
            }
        }
    }

    private void recordStall(long latencyMs) {
        String topFrame = "Unavailable";
        for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            if ("JavaFX Application Thread".equals(e.getKey().getName())) {
                StackTraceElement[] st = e.getValue();
                if (st.length > 0) {
                    topFrame = st[0].getClassName() + "." + st[0].getMethodName() + ":" + st[0].getLineNumber();
                }
                break;
            }
        }
        long heapMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024L * 1024L);
        int activeTasks = AstraTaskManager.getInstance().getActiveTaskCount();
        StallRecord rec = new StallRecord(Instant.now(), latencyMs, workspaceSupplier.get(), heapMb, activeTasks, topFrame);
        synchronized (stalls) {
            if (stalls.size() >= 25) stalls.removeFirst();
            stalls.addLast(rec);
        }
    }

    public long getLastLatencyMs() { return lastLatencyMs.get(); }
    public long getMaxLatencyMs() { return maxLatencyMs.get(); }
    public long getStallCount() { return stallCount.get(); }

    public long getP95LatencyMs() {
        synchronized (recentLatencies) {
            if (latencyCount == 0) return 0;
            long[] copy = Arrays.copyOf(recentLatencies, latencyCount);
            Arrays.sort(copy);
            int idx = Math.min(copy.length - 1, (int) Math.ceil(copy.length * 0.95) - 1);
            return copy[Math.max(0, idx)];
        }
    }

    public List<StallRecord> getRecentStalls() {
        synchronized (stalls) {
            return List.copyOf(stalls);
        }
    }
}
