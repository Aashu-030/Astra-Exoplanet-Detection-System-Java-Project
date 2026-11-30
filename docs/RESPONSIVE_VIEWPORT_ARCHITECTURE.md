# ASTRA ELYSIAN — Responsive 3D Viewport Architecture

## 1. Root Cause of Phase 6E 3D Clipping
1. JavaFX `SubScene` does not implement `Resizable`, and binding `subScene.widthProperty().bind(stackPane.widthProperty())` caused a positive-feedback minimum-size latch that prevented shrinking on smaller windows (`1280x720`, `1366x768`) or when toggling `PlanetaryInfoPanel`.
2. Parent `StackPane` containers lacked `Rectangle` clipping, allowing 3D geometry to render outside viewport bounds.
3. Hardcoded camera `DEFAULT_ZOOM_Z` values clipped wide ringed worlds, multi-planet comparison trios, and outer orbits on narrower aspect ratios.

## 2. ELYSIAN Solution (`ResponsiveSubSceneHost`)
- `org.astra.desktop.orbital.ResponsiveSubSceneHost` extends `Pane` with `minSize(0, 0)`, clips children to exact `(width, height)` via `Rectangle`, and updates `SubScene.setWidth(...)` / `SubScene.setHeight(...)` inside `layoutChildren()`.
- Provides `computeFitZ(double boundingRadius, double fovDeg, double aspect, double fillFraction)` for aspect-ratio-aware camera framing across `OrbitalPlanetView3D`, `StellarSystemSimulatorView`, `InteractiveTransitSimulatorView`, `PlanetComparisonLabView`, and `StarAtlas3DView`.
- `OrbitalPlanetView3D` places Fit/Zoom/Reset/Fullscreen controls in a dedicated `BorderPane` bottom bar so controls never overlap the 3D scene or clip off-screen.
- `AstraDesktopApp` sets `stage.setMinHeight(600)` and `OrbitalWorkspaceView` uses compact `5 10` toolbar padding so `1280x720` fits cleanly.
