# ASTRA 1.0.0 — Academic Handover & Viva Defense Guide

## 1. Project Overview
**ASTRA** (*Astronomical Signal & Transit Research Analyzer*) is a modular Java 21+ / JavaFX 21 scientific desktop and CLI application for exoplanet transit discovery, planetary characterization, multi-observatory FITS image & spectroscopy analysis, 3D scientific visualization, and PostgreSQL research persistence.

## 2. Maven Multi-Module Architecture
| Module | Responsibility | Key Classes |
|---|---|---|
| `astra-core` | Numerical signal processing, preprocessing, BLS/TLS period search, limb-darkened physical transit fitting, Bayesian MCMC, planetary characterization | `LightCurve`, `LightCurvePreprocessor`, `BoxLeastSquaresAnalyzer`, `TransitLeastSquaresAnalyzer`, `HybridTransitDetector`, `PhysicalTransitFitter`, `PlanetaryCharacterizationEngine` |
| `astra-astronomy` | NASA MAST, Caltech IPAC TAP, DSS2/SkyView archive retrieval, FITS parsing (`nom-tam-fits`), WCS astrometry, spectroscopy | `FitsLightCurveReader`, `NasaExoplanetTapClient`, `SkyVisionCatalogClient`, `TelescopeImageReader`, `ObservatoryArchiveService`, `SpectraArchiveService` |
| `astra-validation` | Synthetic light curves, injection-recovery validation, transit false-positive vetting (odd-even depth, secondary eclipse, grazing check) | `TransitVettingEngine`, `SyntheticTransitGenerator` |
| `astra-storage` | PostgreSQL 16 schema migrations, research sessions, 10M+ expandable `stellar_sources` catalog, storage quota guard, standalone ingestor | `DbConfig`, `MigrationRunner`, `PrecisionRepository`, `StorageQuotaManager`, `HorizonStandaloneIngestor` |
| `astra-desktop` | JavaFX 21 desktop workstation (17 workspaces), 3D planetary renderer, 3D midnight starfield, bounded concurrency, PDF reporting | `AstraDesktopApp`, `NexusHomeView`, `OrbitalWorkspaceView`, `ProceduralPlanetRenderer`, `CosmicBackgroundPane`, `AstraTaskManager`, `UiResponsivenessWatchdog`, `AstraPdfReportGenerator` |
| `astra-cli` | Headless CLI for batch pipelines and automated verification | `AstraCli` |

## 3. Object-Oriented Design Principles Demonstrated
- **Encapsulation & Immutability**: Java `record` types (`BlsCandidate`, `OrbitalPlanetModel`, `SpectrumPoint`, `StorageSnapshot`) protect scientific results from accidental mutation.
- **Abstraction & Interfaces**: `WorkspaceLifecycle` (`onActivate`, `onDeactivate`, `onPause`, `onResume`, `dispose`) decouples shell navigation from workspace-specific timers and resources.
- **Separation of Concerns (MVC / Layered Architecture)**: Pure numerical algorithms (`astra-core`) have zero JavaFX or JDBC dependencies, enabling identical execution from CLI, JUnit tests, and Desktop UI.
- **Singleton & Strategy Patterns**: `AstraTaskManager` centralizes bounded thread pools; `ProceduralPlanetRenderer.GraphicsPreset` and `CosmicBackgroundPane.BackgroundMode` encapsulate rendering strategies.

## 4. Multithreading, Concurrency & Exception Handling
- **JavaFX Thread Safety**: All FITS parsing, BLS/physical fitting, PostgreSQL queries, MAST HTTP calls, and 3D texture generation run on bounded daemon pools in `AstraTaskManager` (`SEARCH`, `DATABASE`, `NETWORK`, `SCIENCE`, `TEXTURE`, `TELEMETRY`, `EXPORT`). Only scene-graph mutations run via `Platform.runLater(...)`.
- **Generation-ID Superseding**: `submitLatest(category, slotKey, ...)` cancels obsolete tasks and validates generation tokens before updating UI state so rapid target switches never overwrite current selections.
- **Defensive Error Handling**: Parameterized SQL (`PreparedStatement`), 5-second read-only interactive query timeouts, `SecurePathValidator`, NaN/Inf rejection, and graceful offline degradation when PostgreSQL or NASA archives are unreachable.

## 5. Scientific Detection Methodology (BLS & Physical Fit)
- **Box Least Squares (BLS)** searches trial orbital periods $P$ and transit durations $q$ by phase-folding normalized flux and maximizing the Signal Residue ($SR$) and Signal Detection Efficiency ($SDE = (SR_{\max} - \overline{SR}) / \sigma_{SR}$).
- **Physical Limb-Darkened Fitting** refines $(R_p/R_*, b, a/R_*, T_0)$ via multi-start Levenberg-Marquardt optimization, followed by Monte Carlo radius/temperature propagation and false-positive vetting (odd-even transit depth consistency, secondary eclipse SNR, grazing geometry).

## 6. Common Viva Questions & Defensible Answers
- **Q: Why does ASTRA label 3D planets as "Artist's Impression"?**
  - *A*: Exoplanets cannot be spatially resolved at surface-feature scales with current telescopes; procedural textures are deterministically synthesized from cataloged $R_p$ and $T_{\text{eq}}$ solely for educational and scientific visualization.
- **Q: Are the built-in WASP-39 b spectra raw JWST files?**
  - *A*: No — built-in spectra are explicitly labeled `PUBLISHED LITERATURE SUMMARY` (curated digitized reference points), while `Open 1D FITS (x1d)` ingests actual calibrated native FITS spectral arrays.
- **Q: How does ASTRA handle 10M+ stars without running out of RAM?**
  - *A*: Stars are stored in PostgreSQL (`stellar_sources`) with B-tree/name/coordinate indexes and queried via 50-row pagination and fast `pg_class.reltuples` estimates; the JVM never loads the full table into memory.
- **Q: How do you prevent UI freezes during heavy computation?**
  - *A*: Lazy workspace initialization, `WorkspaceLifecycle` pausing hidden 3D `AnimationTimer`s and `Timeline`s, bounded `AstraTaskManager` pools with task cancellation, and `UiResponsivenessWatchdog` monitoring FX heartbeat latency.
