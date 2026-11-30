# ASTRA PHASE 6H: NOCTIS — Three-Dimensional Midnight Starfield Engine

## 1. Visual Design
- **Base Canvas**: True Midnight Black (`#05070D`) with zero blue/purple full-screen fog.
- **3D Perspective Projection**: 560 deterministic 3D stellar coordinates `(x, y, z)` distributed across 3 depth strata (`72%` distant pinpricks, `22%` mid-depth stars, `6%` rare slightly brighter foreground stars) projected via `sx = cx + (x / z) * focal`.
- **Natural Color Palette**: Predominantly crisp white and silver with subtle warm (`#FFF4E4`, `#FFEAD2`) and cool (`#DAE8FF`) variations; zero cartoon sparkles or oversized blobs.
- **Decorative Separation**: Background stars are strictly decorative, `mouseTransparent=true`, and never appear inside scientific charts, FITS viewers, or Sky Vision imagery.

## 2. Background Modes & Performance
- `STATIC_SKY`: Single cached render on resize (`0%` ongoing CPU/GPU redraw).
- `DEPTH_SKY` (Default): 3D perspective-projected starfield with subtle workspace-switch parallax; redraws only on resize or workspace change.
- `CINEMATIC_SKY`: Restrained slow 3D camera drift capped at `~15 Hz` (`66 ms` frame gate), automatically paused when minimized, hidden, or under reduced motion.
- `PURE_MIDNIGHT`: Clean `#05070D` canvas with zero stars.
- **Zero Per-Frame Allocation**: Uses flat primitive `double[]` arrays (`starX`, `starY`, `starZ`, `starBaseSize`, `starBaseAlpha`, `starPhase`) for zero GC pressure.
