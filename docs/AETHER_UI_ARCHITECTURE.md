# ASTRA PHASE 6G: AETHER — UI Architecture

## 1. True NEXUS Flagship Homepage (`NexusHomeView`)
- **Location**: `org.astra.desktop.views.NexusHomeView` (Workspace index `0`, `HOME -> NEXUS Home`).
- **Hero**: Crisp `ELYSIAN SIGNATURE` `ASTRA` wordmark (`235px`), `NEXUS • YOUR GATEWAY TO THE UNIVERSE`, centralized `ASTRA v1.0.0 • AETHER` badge, live PostgreSQL 16 connection badge, and Universal Astronomical Search (`GlobalAstronomicalSearchService` across 6,470 cataloged exoplanets + PostgreSQL 10M+ `stellar_sources` + direct JWST/HST/SPECTRA dispatch).
- **Live Research Overview**: Real PostgreSQL `stellar_sources` count + 50M progress %, `6,470` cataloged exoplanets, `7` supported missions, persisted `analysis_sessions` / `transit_candidates` counts, and live SSD free headroom.
- **8 Procedural Visual Workspace Cards**: Original local JavaFX `Canvas` artwork (zero runtime network dependency) in a responsive `FlowPane` grid reflowing cleanly at `1280x720` through `1920x1080`.
- **Recent Activity**: Persisted `analysis_sessions` from PostgreSQL with informative empty states.

## 2. Redesigned Global Shell & Context-Aware Workspace Headers
- **Sidebar**: Larger `162px` `ELYSIAN SIGNATURE` wordmark, 5 logical categories (`HOME`, `SCIENTIFIC ANALYSIS`, `ASTRONOMICAL EXPLORATION`, `RESEARCH INFRASTRUCTURE`, `SYSTEM`), workspace-accented icons, scrollable nav list, and centralized `AstraVersion.SIDEBAR_VERSION_BADGE`.
- **Context-Aware Headers**: The 7-stage transit pipeline stepper (`1. Import -> ... -> 7. Export`) and transit action buttons (`Offline Demo`, `Import FITS`, `Save Session`, `Run Full Analysis`) are displayed **only** inside the `SCIENTIFIC ANALYSIS` workflow (`indices 1..7`). All other workspaces display their division-branded `ELYSIAN` wordmark and tagline.
