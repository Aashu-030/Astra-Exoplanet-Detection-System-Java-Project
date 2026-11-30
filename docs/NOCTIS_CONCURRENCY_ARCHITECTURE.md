# ASTRA PHASE 6H: NOCTIS — Concurrency & Resource Lifecycle Architecture

## 1. Bounded Executor Topology (`AstraTaskManager`)
| Category | Threads | Queue Capacity | Policy |
|---|---|---|---|
| `SEARCH` | 2 | 16 | `DiscardOldestPolicy` + `submitLatest` superseding |
| `DATABASE` | 2 | 24 | `DiscardOldestPolicy` + 5s read-only query timeout |
| `NETWORK` | 3 | 24 | `DiscardOldestPolicy` |
| `SCIENCE` | 2 | 12 | `DiscardOldestPolicy` |
| `TEXTURE` | 1 | 8 | `DiscardOldestPolicy` + `submitLatest` superseding |
| `TELEMETRY` | 1 | 8 | `DiscardOldestPolicy` |
| `EXPORT` | 1 | 8 | `DiscardOldestPolicy` |

## 2. Lifecycle Management (`WorkspaceLifecycle`)
- `AstraDesktopApp.selectWorkspace(index)` invokes `onDeactivate()` on hidden workspaces and `onActivate()` on the active workspace.
- `stage.iconifiedProperty()` invokes `onPause()` / `onResume()` on both `CosmicBackgroundPane` and the active workspace.
- `AstraDesktopApp.stop()` cleanly terminates `UiResponsivenessWatchdog`, `CosmicBackgroundPane`, `OrbitalWorkspaceView`, and `AstraTaskManager`.
