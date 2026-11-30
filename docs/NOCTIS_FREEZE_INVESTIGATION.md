# ASTRA PHASE 6H: NOCTIS — Freeze Investigation & JVM Profiling

## 1. Baseline JVM & Process Measurements (Pre-NOCTIS, Commit `1003c13`)
Captured via `jcmd 35552 GC.heap_info`, `jcmd 35552 Thread.print`, and Windows `Win32_Process` while `AstraDesktopApp` sat idle on NEXUS Home for 64.9s:
- **Process Working Set**: `1,464,963,072` bytes (`~1,397 MB`).
- **G1 Heap**: `598 MB` committed, `240.7 MB` used, **`35 humongous regions (70 MB)`** allocated eagerly before opening ORBITAL.
- **`QuantumRenderer-0` CPU**: `3,390.62 ms` in 64.58s (`>5%` continuous GPU/render thread churn while completely idle!).

## 2. Identified Root Causes of Persistent Lag / Unrecovered Freezes
1. **Unpaused Hidden 3D `AnimationTimer`s**: `OrbitalPlanetView3D` (2 instances), `StellarSystemSimulatorView`, `InteractiveTransitSimulatorView`, and `CosmicBackgroundPane` all called `timer.start()` in their constructors and ran continuously at 60 FPS even while hidden behind other workspaces.
2. **Unbounded Thread Spawning on User Input**: `NexusHomeView` spawned a brand-new `new Thread(...)` on every keystroke without cancellation or generation-ID guarding; `OrbitalPlanetView3D` queued unbounded `CompletableFuture.supplyAsync(...)` texture jobs on rapid target switches.
3. **Database Queries Without Timeouts**: `GlobalAstronomicalSearchService` executed PostgreSQL queries without `setQueryTimeout(...)` or `setReadOnly(true)`.

## 3. Verified Fixes Applied in NOCTIS
- Implemented `WorkspaceLifecycle` across `OrbitalWorkspaceView`, `OrbitalPlanetView3D`, `StellarSystemSimulatorView`, `InteractiveTransitSimulatorView`, and `CosmicBackgroundPane` + window-minimize auto-pause.
- Routed search and texture jobs through bounded `AstraTaskManager.submitLatest(...)` with cooperative cancellation and generation-ID guards.
- Added `conn.setReadOnly(true)` and `ps.setQueryTimeout(5)` to interactive PostgreSQL search queries.
- Added `UiResponsivenessWatchdog` (`astra-ui-watchdog`) to continuously measure real FX heartbeat latency and log any stall `> 500 ms`.
