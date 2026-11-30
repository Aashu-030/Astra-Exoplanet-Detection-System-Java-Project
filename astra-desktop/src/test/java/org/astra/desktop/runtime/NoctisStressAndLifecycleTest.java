package org.astra.desktop.runtime;

import org.astra.desktop.orbital.OrbitalPlanetModel;
import org.astra.desktop.orbital.ProceduralPlanetRenderer;
import org.astra.storage.HorizonStandaloneIngestor;
import org.junit.jupiter.api.Test;

import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 6H NOCTIS Stability, Concurrency, Cancellation &amp; Ingestion State Tests.
 */
class NoctisStressAndLifecycleTest {

    @Test
    void boundedTaskManagerSupersedesRapidTargetSwitchesAndRespectsCache() throws Exception {
        ProceduralPlanetRenderer.clearCache();
        AstraTaskManager tm = AstraTaskManager.getInstance();
        AtomicInteger appliedCount = new AtomicInteger(0);
        CountDownLatch lastDone = new CountDownLatch(1);

        // Simulate 55 rapid planetary switches in quick succession
        int switches = 55;
        for (int i = 0; i < switches; i++) {
            final int idx = i;
            OrbitalPlanetModel m = OrbitalPlanetModel.fromDetectedCandidate(
                    "NOCTIS-TEST-" + idx + " b", "NOCTIS-" + idx,
                    1.0 + (idx % 12), 1.5 + idx * 0.2, 0.05,
                    250.0 + (idx % 6) * 280.0, 1.0, 1.0, 5600.0, "Cataloged");
            tm.submitLatest(AstraTaskManager.Category.TEXTURE, "stress-slot", "Planet " + idx, gen -> {
                if (!tm.isLatest("stress-slot", gen)) return;
                ProceduralPlanetRenderer.generateTextures(m, ProceduralPlanetRenderer.GraphicsPreset.LOW);
                if (tm.isLatest("stress-slot", gen)) {
                    appliedCount.incrementAndGet();
                    if (idx == switches - 1) lastDone.countDown();
                }
            });
        }

        assertTrue(lastDone.await(15, TimeUnit.SECONDS), "Final superseded texture task should complete cleanly");
        assertTrue(appliedCount.get() < switches, "Rapid switches must supersede obsolete tasks");
        assertTrue(ProceduralPlanetRenderer.getCachedBytes() <= ProceduralPlanetRenderer.MAX_CACHE_BYTES,
                "Texture cache must stay strictly within 250 MB budget");
        System.out.println("NOCTIS_STRESS_SWITCHES: submitted=" + switches
                + " applied=" + appliedCount.get()
                + " cancelled=" + tm.getCancelledTaskCount()
                + " cacheMB=" + String.format(java.util.Locale.US, "%.2f",
                ProceduralPlanetRenderer.getCachedBytes() / (1024.0 * 1024.0)));
    }

    @Test
    void adaptivePerformanceControllerRespectsHysteresisAndModes() {
        AdaptivePerformanceController ctrl = new AdaptivePerformanceController();
        assertEquals(0, ctrl.getDegradationLevel());
        ctrl.evaluate(250L, 0.88, 12);
        assertEquals(1, ctrl.getDegradationLevel());
        // Cooldown prevents immediate thrashing
        ctrl.evaluate(300L, 0.90, 15);
        assertEquals(1, ctrl.getDegradationLevel());
        ctrl.setMode(AdaptivePerformanceController.PerformanceMode.QUALITY);
        assertEquals(0, ctrl.getDegradationLevel());
    }

    @Test
    void ingestionStatusDetectsStaleRunningWithoutLivePid() {
        Properties stale = new Properties();
        stale.setProperty("state", "RUNNING");
        stale.setProperty("updatedAt", "2026-11-30T18:23:18Z");
        String resolved = HorizonStandaloneIngestor.resolveEffectiveState(stale);
        assertTrue(resolved.startsWith("STALLED_OR_UNRESPONSIVE"),
                "Stale RUNNING status without live PID must be flagged as STALLED_OR_UNRESPONSIVE");
    }
}
