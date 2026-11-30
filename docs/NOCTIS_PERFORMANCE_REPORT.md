# ASTRA PHASE 6H: NOCTIS — Performance & Benchmark Report

## 1. Before vs. After Measurements
| Metric | Pre-NOCTIS (`1003c13`) | NOCTIS (`Phase 6H`) |
|---|---|---|
| JVM Heap Used (Idle on NEXUS/Settings) | `240.7 MB` (`598 MB` committed) | `155 MB / 4024 MB (3.9%)` |
| Idle Hidden 3D `AnimationTimer`s | 4 running continuously at 60 FPS (`QuantumRenderer-0`: `3,390.62 ms` / 64s) | `0` (paused via `WorkspaceLifecycle` + minimize hook) |
| JavaFX Heartbeat Latency (Last / P95 / Max) | Unmonitored | `0 ms / 0 ms / 0 ms` (`0` stalls `> 500 ms`) |
| 3D Midnight Starfield Draw Time (`560` stars) | N/A | `1.49 ms` (`Depth Sky (3D)`, redraw on resize/switch only) |
| Rapid Planetary Target Switch (`55` switches) | Unbounded `ForkJoinPool` buildup | `submitted=55`, `cancelled=54`, `applied=1`, `0.260 s`, `4.50 MB` cache |
| Texture Generation (`LOW / MEDIUM / HIGH`) | `118.2 / 359.5 / 1,344.5 ms` | `118.2 / 359.5 / 1,344.5 ms` (bounded 1-thread `TEXTURE` pool, `<= 250 MB` LRU) |

## 2. Measurement Honesty
- Native GPU utilization and VRAM are not exposed by standard JDK/JavaFX APIs and are reported as `Unavailable via Standard JVM API (Not Fabricated)` in Diagnostics.
