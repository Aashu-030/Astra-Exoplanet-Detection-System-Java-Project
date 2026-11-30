# ASTRA PHASE 6G: AETHER — Planetary Rendering Engine

## 1. Root Cause of Phase 6F ORBITAL Visual Artifacts
1. **Faceted Silhouette**: `Sphere` geometry used `36`–`64` divisions (`LOW`/`MEDIUM`), visibly polygonizing planetary limbs.
2. **Overexposed Glossy Appearance**: `PointLight` was placed near the camera axis (`z = -520`), illuminating the entire front hemisphere flatly with `specularPower = 22.0` and high specular map values (`0.35–0.38`), creating a bright plastic hotspot.
3. **Incorrect Bump Map Encoding**: Passing a grayscale heightmap into JavaFX `PhongMaterial.setBumpMap(...)` instead of a tangent-space RGB normal map flattened surface relief.
4. **Milky Atmospheric Haze**: Outer atmosphere spheres (`alpha = 0.13`) washed out underlying surface detail.

## 2. AETHER Procedural Planetary Graphics Engine (`ProceduralPlanetRenderer` + `OrbitalPlanetView3D`)
- **Bounded Quality Presets**:
  - `LOW`: `512x256` textures, `64` sphere divisions
  - `MEDIUM`: `1024x512` textures, `128` sphere divisions
  - `HIGH`: `2048x1024` textures, `160` sphere divisions
  - Bounded LRU texture cache (`MAX_CACHE_BYTES = 250 MB`).
- **True Tangent-Space RGB Normal Maps**: Scalar elevation/crater/cloud heightfields are converted via central-difference Sobel gradients into tangent-space RGB normal maps for crisp directional surface relief.
- **Deterministic Planetary Classes**:
  - Cratered rocky & hot basalt/lava worlds (deterministic impact craters + raised rims + multiscale 3D fBm terrain)
  - Temperate terrestrial illustrations (continents, oceans, polar ice caps, rotating procedural cloud shell — explicitly labeled hypothetical artistic scenarios)
  - Gas giants & hot giants (domain-warped multiscale zonal bands + turbulent storm vortices)
  - Neptune-like & sub-Neptune worlds (layered atmospheric banding, dark spots, subtle methane streaks)
- **Realistic Directional Lighting**: Side-angled `PointLight` (`-960, -260, +160`) + restrained `AmbientLight` (`rgb(14,18,28)`) + controlled `specularPower = 64.0` produce a clear day-night terminator and matte rocky surfaces.
- **Explicit Scientific Disclosures**: Persistent `SCIENTIFICALLY INFORMED ARTIST'S IMPRESSION — NOT DIRECT IMAGERY` and `ILLUSTRATIVE ATMOSPHERIC LAYER — NOT MEASURED CLOUD STRUCTURE` badges.
- **Honest JavaFX 3D Limitations**: JavaFX `Scene3D` uses fixed-function `PhongMaterial` without custom GLSL/HLSL fragment shaders; atmospheric Fresnel scattering is approximated via controlled translucent shells rather than physically based rayleigh scattering.
