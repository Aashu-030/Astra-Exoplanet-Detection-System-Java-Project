package org.astra.desktop.runtime;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Centralized bounded task-execution system for ASTRA NOCTIS (Phase 6H).
 * Separates interactive search, database, network, scientific computation,
 * procedural texture generation, telemetry, and export workloads onto bounded pools
 * with backpressure, cooperative cancellation, and generation-ID superseding.
 */
public final class AstraTaskManager {

    public enum Category {
        SEARCH, DATABASE, NETWORK, SCIENCE, TEXTURE, TELEMETRY, EXPORT
    }

    public record TaskEvent(Instant timestamp, Category category, String label, String state, String detail) {}

    private static final AstraTaskManager INSTANCE = new AstraTaskManager();

    private final EnumMap<Category, ThreadPoolExecutor> pools = new EnumMap<>(Category.class);
    private final ConcurrentHashMap<String, AtomicLong> slotGenerations = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Future<?>> slotFutures = new ConcurrentHashMap<>();
    private final AtomicLong completedCount = new AtomicLong();
    private final AtomicLong cancelledCount = new AtomicLong();
    private final AtomicLong failedCount = new AtomicLong();
    private final Deque<TaskEvent> recentEvents = new ArrayDeque<>(40);
    private final Deque<String> recentErrors = new ArrayDeque<>(20);

    private AstraTaskManager() {
        pools.put(Category.SEARCH, boundedPool("astra-search", 2, 16));
        pools.put(Category.DATABASE, boundedPool("astra-db", 2, 24));
        pools.put(Category.NETWORK, boundedPool("astra-net", 3, 24));
        pools.put(Category.SCIENCE, boundedPool("astra-sci", 2, 12));
        pools.put(Category.TEXTURE, boundedPool("astra-tex", 1, 8));
        pools.put(Category.TELEMETRY, boundedPool("astra-telemetry", 1, 8));
        pools.put(Category.EXPORT, boundedPool("astra-export", 1, 8));
    }

    public static AstraTaskManager getInstance() {
        return INSTANCE;
    }

    private static ThreadPoolExecutor boundedPool(String prefix, int threads, int queueCapacity) {
        AtomicInteger seq = new AtomicInteger(1);
        ThreadFactory tf = r -> {
            Thread t = new Thread(r, prefix + "-" + seq.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
        ThreadPoolExecutor exec = new ThreadPoolExecutor(
                threads, threads,
                30L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                tf,
                new ThreadPoolExecutor.DiscardOldestPolicy()
        );
        exec.allowCoreThreadTimeOut(true);
        return exec;
    }

    public ExecutorService executorFor(Category category) {
        return pools.get(category);
    }

    /**
     * Submits a task where a newer request for the same {@code slotKey} supersedes
     * and cancels any previous in-flight task, passing the generation token to the task
     * so stale results never overwrite newer UI selections.
     */
    public long submitLatest(Category category, String slotKey, String label, java.util.function.LongConsumer task) {
        AtomicLong genCounter = slotGenerations.computeIfAbsent(slotKey, k -> new AtomicLong(0));
        long myGen = genCounter.incrementAndGet();
        Future<?> prev = slotFutures.get(slotKey);
        if (prev != null && !prev.isDone()) {
            prev.cancel(true);
            cancelledCount.incrementAndGet();
        }
        Future<?> fut = pools.get(category).submit(() -> {
            if (genCounter.get() != myGen || Thread.currentThread().isInterrupted()) {
                cancelledCount.incrementAndGet();
                return;
            }
            try {
                task.accept(myGen);
                completedCount.incrementAndGet();
            } catch (Throwable ex) {
                if (ex instanceof InterruptedException || Thread.currentThread().isInterrupted()) {
                    cancelledCount.incrementAndGet();
                } else {
                    failedCount.incrementAndGet();
                    recordError(category + " [" + label + "]: " + ex.getMessage());
                }
            }
        });
        slotFutures.put(slotKey, fut);
        recordEvent(category, label, "SUBMITTED", "gen=" + myGen);
        return myGen;
    }

    public boolean isLatest(String slotKey, long generation) {
        AtomicLong gen = slotGenerations.get(slotKey);
        return gen != null && gen.get() == generation;
    }

    public Future<?> submit(Category category, String label, Runnable task) {
        recordEvent(category, label, "SUBMITTED", "");
        return pools.get(category).submit(() -> {
            try {
                task.run();
                completedCount.incrementAndGet();
            } catch (Throwable ex) {
                failedCount.incrementAndGet();
                recordError(category + " [" + label + "]: " + ex.getMessage());
            }
        });
    }

    public void cancelSlot(String slotKey) {
        AtomicLong gen = slotGenerations.get(slotKey);
        if (gen != null) gen.incrementAndGet();
        Future<?> prev = slotFutures.remove(slotKey);
        if (prev != null && !prev.isDone()) {
            prev.cancel(true);
            cancelledCount.incrementAndGet();
        }
    }

    public int getActiveTaskCount() {
        int sum = 0;
        for (ThreadPoolExecutor p : pools.values()) sum += p.getActiveCount();
        return sum;
    }

    public int getQueuedTaskCount() {
        int sum = 0;
        for (ThreadPoolExecutor p : pools.values()) sum += p.getQueue().size();
        return sum;
    }

    public int getActiveCount(Category cat) {
        ThreadPoolExecutor p = pools.get(cat);
        return p != null ? p.getActiveCount() : 0;
    }

    public long getCompletedTaskCount() { return completedCount.get(); }
    public long getCancelledTaskCount() { return cancelledCount.get(); }
    public long getFailedTaskCount() { return failedCount.get(); }

    public synchronized List<String> getRecentErrors() {
        return List.copyOf(recentErrors);
    }

    public synchronized List<TaskEvent> getRecentEvents() {
        return List.copyOf(recentEvents);
    }

    private synchronized void recordEvent(Category cat, String label, String state, String detail) {
        if (recentEvents.size() >= 40) recentEvents.removeFirst();
        recentEvents.addLast(new TaskEvent(Instant.now(), cat, label, state, detail));
    }

    private synchronized void recordError(String err) {
        if (recentErrors.size() >= 20) recentErrors.removeFirst();
        recentErrors.addLast(Instant.now() + " — " + err);
    }

    public void shutdown() {
        for (ThreadPoolExecutor p : pools.values()) {
            p.shutdownNow();
        }
    }
}
