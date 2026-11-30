# ASTRA PHASE 6H: NOCTIS — System Architecture & Stability Engineering

## 1. Core Engineering Upgrades
- **Bounded Concurrency (`AstraTaskManager`)**: Replaces ad-hoc `new Thread(...)` spawning with 7 category-isolated bounded `ThreadPoolExecutor`s (`SEARCH`, `DATABASE`, `NETWORK`, `SCIENCE`, `TEXTURE`, `TELEMETRY`, `EXPORT`), `ArrayBlockingQueue` backpressure, `DiscardOldestPolicy`, and generation-ID superseding (`submitLatest`).
- **JavaFX UI Watchdog (`UiResponsivenessWatchdog`)**: Dedicated daemon thread measuring real FX-thread heartbeat latency (`last`, `P95`, `max`) every 1,000 ms and recording stack-trace diagnostics on stalls `> 500 ms` without unsafe `Thread.stop()`.
- **Workspace Lifecycle (`WorkspaceLifecycle`)**: Explicit `onActivate`, `onDeactivate`, `onPause`, `onResume`, and `dispose` hooks pausing hidden 3D `AnimationTimer`s (`OrbitalPlanetView3D`, `StellarSystemSimulatorView`, `InteractiveTransitSimulatorView`) and auto-pausing on window minimize (`stage.iconifiedProperty()`).
- **Adaptive Performance (`AdaptivePerformanceController`)**: `AUTO`, `BALANCED`, `PERFORMANCE`, and `QUALITY` modes with 10-second cooldown and hysteresis adjusting only decorative effects while preserving scientific accuracy.
- **True Midnight-Black 3D Starfield (`CosmicBackgroundPane`)**: Perspective-projected 3D starfield over `#05070D` Midnight Black with zero blue fog and 4 user-selectable modes (`STATIC_SKY`, `DEPTH_SKY`, `CINEMATIC_SKY`, `PURE_MIDNIGHT`).
