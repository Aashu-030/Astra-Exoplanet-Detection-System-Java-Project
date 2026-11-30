package org.astra.desktop.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Adaptive visual performance controller with hysteresis and cooldown (Phase 6H NOCTIS).
 * Adjusts only non-essential decorative visual effects under sustained resource pressure;
 * never silently reduces scientific numerical accuracy or detection thresholds.
 */
public final class AdaptivePerformanceController {

    public enum PerformanceMode {
        AUTO("Auto (Adaptive)"),
        BALANCED("Balanced"),
        PERFORMANCE("Performance"),
        QUALITY("Quality");

        private final String label;

        PerformanceMode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private PerformanceMode mode = PerformanceMode.AUTO;
    private int degradationLevel = 0; // 0 = full, 1 = pause bg motion, 2 = lower star rate, 3 = disable transitions
    private long lastAdjustmentMs = 0L;
    private static final long COOLDOWN_MS = 10_000L;
    private final List<Consumer<Integer>> listeners = new ArrayList<>();

    public PerformanceMode getMode() {
        return mode;
    }

    public void setMode(PerformanceMode mode) {
        this.mode = mode != null ? mode : PerformanceMode.AUTO;
        if (this.mode == PerformanceMode.PERFORMANCE) {
            setDegradationLevel(2);
        } else if (this.mode == PerformanceMode.QUALITY) {
            setDegradationLevel(0);
        } else if (this.mode == PerformanceMode.BALANCED) {
            setDegradationLevel(1);
        }
    }

    public int getDegradationLevel() {
        return degradationLevel;
    }

    public String describeEffectiveState() {
        return switch (degradationLevel) {
            case 0 -> mode.label() + " — Full Visual Effects";
            case 1 -> mode.label() + " — Decorative Motion Paused";
            case 2 -> mode.label() + " — Reduced Starfield & Glow Effects";
            default -> mode.label() + " — Minimal Decorative Effects (Scientific Priority)";
        };
    }

    public void addListener(Consumer<Integer> listener) {
        if (listener != null) listeners.add(listener);
    }

    public void evaluate(long uiP95LatencyMs, double heapRatio, int queuedTasks) {
        if (mode != PerformanceMode.AUTO) return;
        long now = System.currentTimeMillis();
        if (now - lastAdjustmentMs < COOLDOWN_MS) return;

        boolean highPressure = uiP95LatencyMs > 180L || heapRatio > 0.82 || queuedTasks > 10;
        boolean lowPressure = uiP95LatencyMs < 40L && heapRatio < 0.65 && queuedTasks <= 2;

        if (highPressure && degradationLevel < 3) {
            lastAdjustmentMs = now;
            setDegradationLevel(degradationLevel + 1);
        } else if (lowPressure && degradationLevel > 0) {
            lastAdjustmentMs = now;
            setDegradationLevel(degradationLevel - 1);
        }
    }

    private void setDegradationLevel(int level) {
        int clamped = Math.max(0, Math.min(3, level));
        if (clamped != this.degradationLevel) {
            this.degradationLevel = clamped;
            for (Consumer<Integer> l : listeners) {
                l.accept(clamped);
            }
        }
    }
}
