# ASTRA 1.0.0 — System Architecture

## 1. Layered Modular Design
- **`astra-core`**: Pure numerical Java 21 scientific engine (light-curve preprocessing, Box Least Squares, Transit Least Squares, Hybrid BLS+TLS, limb-darkened physical transit fitting, Monte Carlo planetary characterization, Bayesian MCMC).
- **`astra-astronomy`**: Archive clients & scientific parsers (`nom-tam-fits` FITS light-curve & 2D/1D image/spectrum readers, NASA Exoplanet Archive TAP, MAST JWST/HST/TESS discovery, WCS astrometry).
- **`astra-validation`**: Synthetic transit injection-recovery, false-positive vetting (`TransitVettingEngine`), and scientific regression harnesses.
- **`astra-storage`**: PostgreSQL 16 persistence (`21` tables, `MigrationRunner`, `PrecisionRepository`, `StorageQuotaManager`, `HorizonStandaloneIngestor` with PID/heartbeat stale-state detection).
- **`astra-desktop`**: JavaFX 21 workstation (`17` workspaces, `ElysianBrand` vector branding, `CosmicBackgroundPane` 3D midnight starfield, `ProceduralPlanetRenderer` + `ResponsiveSubSceneHost` 3D engine, `AstraTaskManager` bounded executors, `UiResponsivenessWatchdog`, `WorkspaceLifecycle`, `AstraPdfReportGenerator`).
- **`astra-cli`**: Headless CLI for batch pipelines and automated verification.
