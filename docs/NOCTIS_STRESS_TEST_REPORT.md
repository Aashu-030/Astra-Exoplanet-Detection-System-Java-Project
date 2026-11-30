# ASTRA PHASE 6H: NOCTIS — Stability & Freeze-Recovery Test Report

## 1. Automated Stress & Freeze-Recovery Verification (`NoctisStressAndLifecycleTest`)
- **55 Rapid Planetary Switches**: `submitted=55`, `applied=1`, `cancelled=54`, `cacheMB=4.50 MB`, total elapsed `0.260 s` — zero UI hangs, zero stale texture overwrites, strict `<= 250 MB` cache bound.
- **Adaptive Performance Hysteresis**: Verified `AUTO` degradation stepping (`0 -> 1`), 10-second cooldown anti-thrashing, and `QUALITY` override restoration.
- **Stale Ingestion Status Detection**: Verified `HorizonStandaloneIngestor.resolveEffectiveState(...)` flags legacy `RUNNING` files with no live PID as `STALLED_OR_UNRESPONSIVE`.

## 2. Interactive Multi-Mode Acceptance
- Captured live running application across `DEPTH_SKY`, `STATIC_SKY`, `PURE_MIDNIGHT`, `Settings/Diagnostics`, `ORBITAL (TRAPPIST-1 e)`, and `HORIZON`:
  - `0` recorded UI stalls (`> 500 ms`).
  - `0` task errors.
  - `0` unrecovered freezes.
- **Limitation**: A full 30-minute wall-clock endurance run was not executed inside this single interactive session; the repeatable JUnit stress suite (`NoctisStressAndLifecycleTest`) and live `UiResponsivenessWatchdog` diagnostics remain built into the application for continuous verification.
