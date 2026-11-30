# Implementation Progress & Status

## Milestone Status: Phase 1–7 FINAL RELEASE COMPLETED (PROJECT FROZEN)

### Phase 7: FINAL RELEASE — Lag Resolution, Scientific Verification, Windows Packaging & Academic Handover [COMPLETED]
1. **Verified Startup & Runtime Lag Elimination**:
   - Diagnosed remaining startup storm (`1,093.7 MB` RAM, `488.2 MB` heap, `43.50 s` CPU in 25s) via `jcmd` profiling.
   - Implemented lazy workspace initialization (`ObservatoryWorkspaceView`, `PrecisionIntelligenceView`, `OrbitalWorkspaceView`, `SkyVisionView`), paused `SkyVisionView.pulseTimeline` when hidden, deferred auto-Kepler-10 pipeline until transit/demo workflows, and switched NEXUS row count to `<1 ms` `pg_class.reltuples`.
   - Verified on packaged `ASTRA.exe`: Working Set dropped **-48.2%** (`566.5 MB`), G1 Heap Used dropped **-79.2%** (`101.5 MB`), Startup CPU dropped **-52.7%** (`20.59 s`), `0` UI stalls.
2. **Self-Contained Windows Packaging (`jpackage`)**:
   - Added `org.astra.desktop.AstraLauncher` bootstrap class and built self-contained `C:\astra\dist\ASTRA\ASTRA.exe` (bundled Java 27 + JavaFX 21 runtime) + portable archive `C:\astra\dist\ASTRA-1.0.0-windows-portable.zip` (`61.8 MB`).
3. **Final Regression Verification, Release Docs & Academic Viva Handover**:
   - Verified `astra-astronomy` (`29/29`), `astra-desktop` (`9/9`), `astra-cli` (`8/8`), and packaged `ASTRA.exe` live launch.
   - Completed final documentation set including `ACADEMIC_HANDOVER_VIVA_GUIDE.md`, `INSTALLATION_GUIDE.md`, `DATABASE_DEPLOYMENT_GUIDE.md`, `PERFORMANCE_VALIDATION_REPORT.md`, `FINAL_ACCEPTANCE_REPORT.md`, and `RELEASE_NOTES.md`. Development frozen at **ASTRA 1.0.0**.

---

### Phase 6H: NOCTIS — True Midnight-Sky 3D Starfield, Freeze Resolution, Concurrency & Ingestion Reliability [COMPLETED]
1. **Freeze Diagnosis & Bounded Runtime (`AstraTaskManager`, `UiResponsivenessWatchdog`, `WorkspaceLifecycle`, `AdaptivePerformanceController`)**:
   - Diagnosed idle `QuantumRenderer-0` churn (`3,390 ms` / 64s) and `1.36 GiB` working set via `jcmd`; paused hidden 3D `AnimationTimer`s via `WorkspaceLifecycle` + minimize auto-pause, replaced ad-hoc threads with 7 bounded pools + generation-ID superseding (`55` rapid switches -> `54` cancelled, `0.260 s`), added 5s read-only DB query timeouts, and added live FX heartbeat watchdog (`0 ms` P95, `0` stalls).
2. **True Midnight-Black 3D Starfield (`CosmicBackgroundPane`)**:
   - Eliminated blue background fog; implemented 560-star perspective-projected 3D starfield over `#05070D` (`STATIC_SKY`, `DEPTH_SKY`, `CINEMATIC_SKY`, `PURE_MIDNIGHT`; `1.49 ms` draw, zero per-frame allocations).
3. **HORIZON Ingestion Stall Diagnosis, Stale-PID Detection & SLF4J Fix (`HorizonStandaloneIngestor`, `astra-storage/pom.xml`)**:
   - Proved unchanged `10,433,310` count came from a stale `RUNNING` status file after process exit; added PID/heartbeat tracking, explicit 19-state enum, stale-PID `STALLED_OR_UNRESPONSIVE` reporting, and runtime `logback-classic` (fixing SLF4J warnings).
4. **Live Local Diagnostics (`SettingsView`)**:
   - Added real uptime, heap, FX heartbeat latency, stall count, task queue metrics, texture cache MB, and starfield engine state without fabricating GPU/FPS metrics.

---

### Phase 6G: AETHER — Flagship NEXUS Homepage, Planetary Graphics Engine & Scientific Visualization [COMPLETED]
1. **True NEXUS Homepage & Context-Aware Shell (`NexusHomeView`, `AstraDesktopApp`, `AstraVersion`)**:
   - Built dedicated `NEXUS Home` landing page with large `ELYSIAN SIGNATURE` wordmark, universal astronomical search, 5 live PostgreSQL/SSD metric cards, 8 original procedural workspace cards, and recent persisted activity.
   - Organized sidebar into 5 logical categories with larger `162px` wordmark and centralized `ASTRA v1.0.0 • AETHER` version badge.
   - Made the 7-stage transit pipeline stepper and transit actions context-aware (visible only inside `SCIENTIFIC ANALYSIS`).
2. **ORBITAL Advanced Procedural Planetary Graphics (`ProceduralPlanetRenderer`, `OrbitalPlanetView3D`, `PlanetaryInfoPanel`)**:
   - Upgraded presets to `LOW 512px/64div`, `MEDIUM 1024px/128div`, `HIGH 2048px/160div` with true tangent-space RGB normal maps, cratered rocky/lava terrain, temperate cloud shells, turbulent gas-giant vortices, realistic side-angled terminator lighting, and fixed unit dropdown truncation.
3. **Table Readability, OBSERVATORY Layout, SPECTRA Error Bars, Transit Scatter & HORIZON Budgets**:
   - Fixed `.table-cell` high-contrast CSS (`astra-dark.css`), reconstructed `ObservatoryWorkspaceView` master-detail `SplitPane`, built `Canvas` `±1σ` error-bar plotter with honest provenance badges in `SpectraWorkspaceView`, fixed zigzag phase-folded & polygonal BLS peak plots in `TransitDetectionView`, unified `9.00 GiB` DB / `25.00 GiB` ceiling budgets in `PrecisionIntelligenceView`, and added root `C:\astra\launch-astra.cmd`.

---

### Phase 6F: ELYSIAN — Brand Identity, Midnight Black Design System & Responsive 3D Engine [COMPLETED]
1. **Responsive 3D Viewport Engine (`astra-desktop`)**:
   - Diagnosed JavaFX `SubScene` min-size feedback loop and missing viewport clipping; implemented `ResponsiveSubSceneHost` (`minSize(0, 0)`, exact `Rectangle` clip, `layoutChildren()` sizing, `computeFitZ(...)` aspect-ratio-aware framing) across all 5 3D views (`OrbitalPlanetView3D`, `StellarSystemSimulatorView`, `InteractiveTransitSimulatorView`, `PlanetComparisonLabView`, `StarAtlas3DView`).
   - Verified at `1280x720`, `1440x880`, and `1920x1080` with dedicated `BorderPane` bottom controls and `stage.setMinHeight(600)`.
2. **Official Brand Family (`ELYSIAN SIGNATURE`) & Midnight Black (`#05070D`) Design System**:
   - Implemented exact approved SVG wordmark (`astra-elysian-wordmark.svg`, `viewBox="0 0 360 110"`) and all 10 official divisions (`GENERAL`, `NEXUS`, `PRECISION`, `HORIZON`, `ORBITAL`, `OBSERVATORY`, `SPECTRA`, `SKY_VISION`, `SURVEY_INTELLIGENCE`, `RESEARCH_ARCHIVE`) in `ElysianBrand`.
   - Switched application canvas to Midnight Black (`#05070D`) + Obsidian/Carbon/Graphite/Gunmetal/Titanium surface hierarchy (`astra-dark.css`, `CosmicBackgroundPane`).
3. **Safe Launcher, Documentation & Concurrent Ingestion Preservation**:
   - Added `scripts/launch-astra.cmd` and Phase 6F ELYSIAN documentation while keeping active PostgreSQL 16 and HORIZON 50M ingestion completely uninterrupted.

---

### Phase 6D–6E: ORBITAL & COSMOS [COMPLETED]
- Delivered 3D planetary exploration (`ASTRA ORBITAL`), multi-observatory JWST/HST/TESS/DSS2 archive access (`ASTRA OBSERVATORY`), and transmission spectroscopy (`ASTRA SPECTRA`).

---

### Phase 6C: HORIZON — 10M+ Dataset Expansion, Recall Correction, Advanced Validation & GPU Audit [COMPLETED]
1. **Recall Regression Diagnosis & Hybrid BLS+TLS (`astra-core`, `astra-validation`)**:
   - Diagnosed Phase 6B `42.9%` recall regression via `StageRetentionDiagnostic`: `ML >= 0.45` hard rejection gate caused `-35%` to `-55%` recall loss.
   - Built `HybridTransitDetector` (`CALIBRATED_BLS_SDE_THRESHOLD = 6.5`, `CALIBRATED_TLS_SDE_THRESHOLD = 7.0`, advisory-only ML ranking) restoring recall to **99.20%** and precision to **98.41%** (`FPR=1.60%`, `FNR=0.80%`, `medPErr=0.0730%`) on `1,000` full end-to-end waveforms.
2. **10,048,314-Star Deduplicated PostgreSQL Index & Identity Resolution (`astra-storage`, `V3`)**:
   - Audited `1M` baseline (`30` confirmed matches, `1` ambiguous) and expanded progressively through `3,052,698` -> `5,065,461` -> **`10,048,314`** unique stellar sources (`3,752 MB` DB, `1,885 MB` table + `1,854 MB` indexes, `45.40 GiB` free SSD remaining).
   - Updated `StorageQuotaManager` to revised `25 GiB` allocations (`9 GiB` DB, `7 GiB` cache, `3 GiB` validation, `2 GiB` ML/reports, `4 GiB` temp/WAL).
3. **Expanded ML, Bayesian MCMC, Real & Statistical Benchmarks, GPU Audit**:
   - Trained/compared `RandomForest`, `LightGBM`, `XGBoost`, `MLP` on `22,640` Kepler DR25 KOIs+TCEs (`11,704` stars) + `2,819` TESS TOI transfer test; exported `kepler-dr25-horizon-rf-v2`.
   - Executed `1,000,000` statistical trials (`140 ms`), `1,000` full-pipeline E2E (`62,101 ms`), `100` Bayesian MCMC (`87.0%` converged, `96.0%` coverage), and `100` distinct real stellar targets (`75` acquired, `0` internal errors).
   - Inspected `RTX 3050 6GB` (Driver `610.62`, no CUDA JVM runtime): retained verified CPU fallback.

---

### Phase 6B: Precision — Million-Star Dataset, Advanced Scientific Accuracy & Intelligent Analysis [COMPLETED]
1. **1,000,000-Star PostgreSQL Index & Storage Quota Guard (`astra-storage`, `V2__million_star_index.sql`)**:
   - Populated `stellar_sources` with **1,000,000 genuine deduplicated stellar sources** (`687,041` ESA Gaia DR3 bulk, `200,259` K2 `k2targets`, `100,000` Kepler `keplerstellar`, `7,835` TESS `toi`, `4,865` `pscomppars` hosts) in `347 MB` total DB size.
   - Implemented `StorageQuotaManager` enforcing `20 GiB` soft / `25 GiB` hard additional limits, `>= 15 GiB` SSD free reserve, pre-download reservations, LRU cache eviction, pinned target protection, and temp cleanup.
2. **Precision Scientific Engine & ML Vetting (`astra-core`, `astra-validation`)**:
   - Implemented `AnalysisMode` (`RAPID_SCAN`, `PRECISION_ANALYSIS`, `DEEP_RESEARCH`), `TransitLeastSquaresAnalyzer` (limb-darkened template + finite-exposure supersampling + stellar-density duration bounds), `AdaptiveLightCurvePreprocessor` (asymmetric flare masking + transit-preserving continuum + red-noise $\beta$), and `BayesianTransitCharacterizer` (4-chain Metropolis-within-Gibbs MCMC with ridge-aligned $(b, a/R_*)$ proposals, $\hat{R}$, and ESS).
   - Trained `kepler-dr25-rf-v1` (24-tree Random Forest) on `6,640` genuine Kepler DR25 KOIs with host-star grouped split (`PR-AUC=0.8889`, `Brier=0.1107` vs rule-based `PR-AUC=0.3173`, `Brier=0.4542`).
   - Reconciled `SurveyConfig` thresholds (`DEFAULT_MIN_SDE=6.5`, `STRONG_CANDIDATE_SDE=7.0`, `MARGINAL_VERIFICATION_MIN_SDE=5.5`), fixed `TessCubeAperturePhotometry` URL (`v0.1`), and added `analysis_sessions.snapshot_json` for FITS-free chart restoration.
3. **Precision & Dataset Intelligence Workspace & Security (`astra-desktop`, `pom.xml`)**:
   - Added 13th workspace `PrecisionIntelligenceView` (`--precision-intelligence`) with live DB/SSD/ML/benchmark telemetry and 50-row paginated 1M-star search.
   - Upgraded `logback` to `1.5.38` (**0 OSV.dev vulnerabilities**).

---

### Phase 6: Release Engineering, Scientific Reporting, Security & Final Optimization [COMPLETED]
1. **Scientific PDF Reporting (`astra-desktop`, Apache PDFBox 3.0.3)**:
   - Implemented `AstraPdfReportGenerator` generating ASTRA-branded multi-page PDFs with embedded scientific charts (detrended light curve, BLS periodogram, phase-folded transit + physical model + residuals), provenance, catalog comparisons, vetting diagnostics, and page numbers for Individual Analyses, Sky Vision, Surveys, and Session Comparisons.
2. **Threshold Audit, Offline Demo Mode & Security Hardening (`astra-core`, `astra-desktop`, `pom.xml`)**:
   - Standardized `SurveyConfig.DEFAULT_MIN_SDE = 6.5` and required `SDE >= 7.0` for `DETECTION_CANDIDATE` (`5.5 <= SDE < 7.0` -> `ADDITIONAL_VERIFICATION_REQUIRED`).
   - Added `--offline-demo` / `Offline Demo` mode loading genuine cached `Kepler-10`, `Kepler-90` Sky Vision, `6,470`-record catalog, and `Kepler-11` survey results.
   - Added CSV formula injection sanitization (`SurveyResultExporter`), generated SBOM (`docs/sbom_deps.txt`), audited dependencies via OSV.dev, and upgraded `logback` from `1.5.3` to `1.5.25` (eliminating 4 of 6 advisories; remaining 2 affect unused XML/SocketReceiver features).
3. **Performance Profiling & Final Verification**:
   - `Phase6ReleaseAndPdfTest` verified all 4 PDF report types, threshold/CSV security checks, and profiled `Kepler-10` (`6,470` catalog in `279 ms`, FITS ingest `94 ms`, preprocess `70 ms`, BLS `373 ms`, physical fit `5,784 ms`, heap delta `101.1 MB`).
   - Created `docs/RELEASE_READINESS_REPORT.md`, `docs/FINAL_SECURITY_AUDIT.md`, `docs/USER_GUIDE.md`, and `docs/DEMONSTRATION_GUIDE.md`.

---

### Phase 5D: Reliability Engineering, Failure Elimination & Scientific Robustness [COMPLETED]
1. **MAST Discovery & FITS Ingestion Hardening (`astra-astronomy`, `astra-core`)**:
   - Root-caused and fixed `273231214`'s `_dvt.fits` misselection in `MastObservationFinder` (excluding `_dvt.fits`/`_tp.fits`/`_targ.fits`/`_cbv`), added `HTTP_1_1` atomic downloads, jittered exponential backoff, `HTTP 429/503` `Retry-After` handling, FITS magic header checks, and `SAP_FLUX`/`FLUX` fallback in `FitsLightCurveReader`.
   - Added 11-state `AnalysisOutcomeCategory` distinguishing `NO_SIGNIFICANT_DETECTION` from `EXTERNAL_SERVICE_UNAVAILABLE`, `NO_COMPATIBLE_OBSERVATIONS`, `UNSUPPORTED_OBSERVATION_PRODUCT`, and `INTERNAL_SOFTWARE_ERROR`.
2. **Uncertainty Calibration & Edge-Case Verification (`astra-core`, `astra-validation`)**:
   - Added Pont et al. (2006) correlated red-noise $\beta$-factor scaling and singular-matrix Tikhonov guard in `PhysicalTransitFitter`; held-out 1-sigma `Rp/R*` coverage improved from `37.5%` to `75.0%` (`Phase5DUncertaintyCalibrationTest`).
   - Verified `NaN`/Inf rejection, duplicate timestamps, constant flux, extreme noise, large gaps, and missing stellar parameters (`Phase5DNumericalEdgeCasesTest`).
3. **22-Target Real Benchmark & Multi-Process DB Restart Recovery (`astra-validation`, `astra-storage`)**:
   - `Phase5DBenchmarkAndRegressionTest` achieved `0/22` internal software errors and `5/5` clean handling of the original Phase 5B failed targets (`4` detections from cached MAST `_lc.fits`, `1` clean `EXTERNAL_SERVICE_UNAVAILABLE`).
   - `Phase5DDatabaseRecoveryTest` verified genuine multi-process JVM restart recovery, 3-thread concurrent DB writes, and SHA-256 corrupted cache detection.
   - Documented full results in `docs/RELIABILITY_REPORT.md`.

---

### Phase 5C: PostgreSQL Persistence & Research Intelligence [COMPLETED]
1. **Normalized PostgreSQL Schema & Managed File Cache (`astra-storage`)**:
   - Implemented `V1__initial_schema.sql` and `MigrationRunner` (versioned migrations with SHA-256 checksum verification and rollback), `DbConfig` (environment/`~/.astra/db.properties` credentials, zero hardcoded passwords, graceful offline fallback), `ManagedFileCacheService` (SHA-256 verified file references), and `AstraRepository` (`PreparedStatement` parameterized queries, transactional writes, SQL `NULL` for missing scientific values).
2. **Phase 5B Failure Investigation & Fixes (`astra-astronomy`, `astra-validation`)**:
   - Root-caused the 5 Kepler-11 survey failures: 3 transient MAST timeouts, 1 HTTP/2 mid-stream reset (`"closed"`) on S3 redirect, and 1 unsupported non-`_lc.fits` target (`kplr006462033`).
   - Added bounded exponential-backoff retries and `HTTP_1_1` atomic temp-file downloads in `MastObservationFinder`, plus `SurveyOrchestrator.retrySingleTarget(...)` and explicit failure categorization (`TRANSIENT_NETWORK_TIMEOUT`, `UNSUPPORTED_OBSERVATION_PRODUCT`, `INSUFFICIENT_OBSERVATION_COVERAGE`, `ANALYSIS_ERROR`).
3. **Research Archive Workspace & Persistence Integration (`astra-desktop`)**:
   - Added `ResearchArchiveView` (12th workspace, `--research-archive`) and `AstraPersistenceBridge`, wiring session save/reopen/rename/duplicate/compare/JSON-export/delete, Sky Vision field saving/reopening, Survey Intelligence persistence + single-target failed retry, and favorite targets.
4. **Live PostgreSQL Integration & Full Reactor Verification**:
   - Verified against live local **PostgreSQL 16** (`127.0.0.1:5432`, least-privilege `astra_app` role): `PostgreSqlPersistenceIntegrationTest` passed save, simulated restart/reopen, exact numerical & `NULL` preservation, SHA-256 file cache integrity, SQL-injection resilience, Sky Vision/Survey persistence, and JSON backup export.
   - Full 7-module reactor passed (**93 JUnit tests passed**, 0 failures, 0 errors, 0 skipped: `astra-core` 41, `astra-astronomy` 26, `astra-validation` 15, `astra-storage` 2, `astra-desktop` 1, `astra-cli` 8).

---

### Phase 5B: Autonomous Wide-Field Exoplanet Discovery & Survey Intelligence [COMPLETED]
1. **Persistence-Ready Survey Models & Exporters (`astra-core`)**:
   - Added `org.astra.core.survey` (`SurveyConfig`, `SurveyTarget`, `SurveyCandidateResult`, `SurveyTargetOutcome`, `SurveyExecutionSummary`, `SurveyResultExporter`) with CSV and JSON export, evidence-based vetting categories, and non-detection/failure auditability.
2. **Wide-Field MAST Discovery & Experimental TPF Aperture Photometry (`astra-astronomy`)**:
   - Implemented `WideFieldTargetDiscoveryService` using MAST CAOM wide-field `timeseries` queries + TIC cone enrichment (`stpubdata.s3.us-east-1.amazonaws.com` whitelisted as STScI MAST Open Data redirect target in `SecureNetworkPolicy`), discovering all observable stars in a sky region without restricting to known catalog hosts.
   - Implemented `TessCubeAperturePhotometry` for FITS time-series image-cube / TESSCut WCS mapping, circular aperture + annulus sky subtraction, quality-flag filtering, flux uncertainty propagation, and crowding checks (`EXPERIMENTAL_TPF_APERTURE_PHOTOMETRY`).
3. **Bounded Survey Orchestrator & NEXUS Workspace (`astra-validation`, `astra-desktop`)**:
   - Implemented `SurveyOrchestrator` coordinating bounded concurrent blind transit searches (`AutomatedSystemAnalysisEngine` + `BatchAnalysisRunner`) with post-hoc `SkyVisionCatalogClient` comparison.
   - Added `SurveyIntelligenceView` (11th workspace in `AstraDesktopApp`, `--survey-intelligence`) with KPI summary strip, Sky Vision / FITS / coordinate region controls, pan/zoom celestial field map, ranked candidate cards, target outcomes tab, and CSV/JSON export.
4. **Scientific Validation & Full Reactor Verification**:
   - `Phase5BValidationTest` verified 3D FITS image-cube aperture photometry transit recovery (`P=3.473 d`, `SDE=9.36`) and an end-to-end live MAST wide-field survey on the Kepler-11 / Cygnus field (`107` discovered stars, `8` eligible analyzed, `1` candidate signal on `TIC 169464993` honestly vetted as `ADDITIONAL_VERIFICATION_REQUIRED`, `2` non-detections, `5` isolated failures).
   - Full 7-module reactor passed (**91 JUnit tests passed**, 0 failures, 0 errors, 0 skipped: `astra-core` 41, `astra-astronomy` 26, `astra-validation` 15, `astra-desktop` 1, `astra-cli` 8).

---

### Phase 5A: Dynamic Astronomical Intelligence, Target Discovery & Automated Analysis [COMPLETED]
1. **Planet Explorer Workspace (`astra-desktop`, `astra-astronomy`)**:
   - Added `PlanetExplorerView` (10th workspace in `AstraDesktopApp`) with searchable/filterable access to the full cached/live NASA Exoplanet Archive `pscomppars` catalog (dynamically reporting actual synced count, e.g. `6,470 Confirmed Exoplanets`), multi-planet sibling summaries, `PlanetCard` inspector, and dynamic NASA MAST observation discovery (`MastObservationFinder` for Kepler/K2/TESS).
2. **Multi-Observation, Multi-Planet & 12-Stage Automated Pipeline (`astra-core`, `astra-validation`)**:
   - Implemented `MultiObservationCombiner` (preserving segment boundaries, time systems, uncertainties, and cadence checks across quarters/sectors) and `MultiPlanetSearchEngine` (iterative blind BLS + transit masking + harmonic/alias rejection).
   - Implemented `AutomatedSystemAnalysisEngine` (12-stage blind workflow from MAST discovery through vetting and post-hoc catalog comparison) and bounded `BatchAnalysisRunner` (1–15 targets, concurrency 1–3, per-target error isolation, CSV export).
3. **Expanded Validation & Full Reactor Verification**:
   - Added `Phase5AValidationTest`: verified offline filtering across `6,470` catalog records, 2-quarter synthetic multi-planet recovery (`P=1.45 d` + `P=3.30 d`), live MAST discovery + automated blind analysis on `K2-18`, and a 4-target bounded batch run (`Kepler-10`, `HAT-P-7`, `TrES-2`, plus error isolation).
   - Visually verified `PlanetExplorerView` in `docs/screenshots/nexus/13_planet_explorer.png`.
   - `.\mvnw.cmd clean test install` passed across all 7 modules (**89 JUnit tests passed**, 0 failures, 0 errors, 0 skipped: `astra-core` 41, `astra-astronomy` 26, `astra-validation` 13, `astra-desktop` 1, `astra-cli` 8).

---

### Phase 4H: Sky Vision Finalization & Real-World Image Intelligence [COMPLETED]
1. **Unfamiliar Real Astronomical Fields & Astropy WCS Verification (`astra-astronomy`)**:
   - Validated Sky Vision on 4 new real DSS2 Red FITS fields (`trappist1_dss2_red.fits` matching `TRAPPIST-1` with 7 planets, `kepler90_field_dss2_red.fits` matching 30 host systems / 44 planets including `KOI-351`/`Kepler-90` with 8 planets, 35°-rotated `k2_18_rotated_dss2_red.fits` matching `K2-18`, and `empty_south_pole_dss2_red.fits` returning 0 hosts).
   - Cross-checked Java `WcsSolution` against Astropy `WCS.pixel_to_world` across all new fields (`< 0.01 arcsec` discrepancy).
2. **Expanded Catalog, Filtering, Cancellation & Responsive Sizing (`astra-astronomy`, `astra-desktop`)**:
   - Added `SkyVisionCatalogClient.getCacheLastSyncedAt()`, interactive host/planet/method filtering in `SkyVisionView`, `Cancel` support for consent-gated Astrometry.net plate solving, and quick-load buttons for `Kepler-90 Wide` and `TRAPPIST-1`.
   - Fixed `--size=WxH` Stage/Scene sizing in `AstraDesktopApp` and verified genuine responsive layouts at `1366×768`, `1440×880`, and `1920×1080` (`docs/screenshots/nexus/10_skyvision_1366x768.png`, `11_skyvision_1920x1080.png`, `12_skyvision_kepler90_1440x880.png`).
3. **Full Maven Reactor Verification**:
   - `.\mvnw.cmd clean test install` passed across all 7 modules (**85 JUnit tests passed**, 0 failures, 0 errors, 0 skipped: `astra-core` 41, `astra-astronomy` 26, `astra-validation` 9, `astra-desktop` 1, `astra-cli` 8).

---

### Phase 4G: ASTRA NEXUS — Futuristic Premium Scientific Interface [COMPLETED]
1. **ASTRA NEXUS Design System & Bundled Typography (`astra-desktop`)**:
   - Upgraded `src/main/resources/css/astra-dark.css` to the ASTRA NEXUS palette (`#070B14` deep-space radial background, `#0B1220` navigation, `#111B2E` panels, `#18263A` elevated surfaces, `#283C54` borders, `#EDF6FF` / `#91A6BF` text, `#42E8F5` Ion Cyan, `#A78BFA` Nebula Violet, `#A4F9C8` Aurora Mint, `#F7C66F` Amber, `#FA7185` Coral).
   - Bundled OFL-licensed `SpaceGrotesk.ttf`, `Inter.ttf`, and `JetBrainsMono.ttf` in `src/main/resources/fonts/` and loaded them via `Font.loadFont` in `AstraDesktopApp`.
2. **Reusable NEXUS Components & Command-Center Shell**:
   - Enhanced `AstraComponents` with `nexusBrandmark`, `featuredCard`, `collapsibleSection`, `emptyState`, and `planetCard` (featuring planet category classification, `Confirmed` chip, `JetBrains Mono` orbital period/radius/mass/semi-major axis/temperature with uncertainties, and a real-data-scaled schematic orbital diagram).
   - Updated `AstraDesktopApp` with grouped sidebar navigation (`TELEMETRY & TRANSITS`, `IMAGING & CATALOG`, `SYSTEM`), smooth workspace fade transitions, `SettingsView` **Reduced Motion** accessibility toggle (`AstraState.reducedMotion`), and distinct header badges (`SKY FIELD:` vs `TRANSIT:`).
3. **Sky Vision NEXUS & Responsive QA**:
   - Refined `SkyVisionView` with compact left import/WCS + collapsible advanced settings, dominant center viewport with cyan/amber-violet markers, selection pulse, 4-quadrant label collision avoidance, and hover tooltips.
   - Converted `DashboardView` and `DataExplorerView` toolbars to `FlowPane` to eliminate control truncation.
   - Visually verified all 9 workspaces in `docs/screenshots/nexus/` (`01_dashboard.png`–`09_sky_vision.png`).
   - `.\mvnw.cmd clean test install` passed across all 7 modules (**84 JUnit tests passed**, 0 failures, 0 errors, 0 skipped).

---

### Phase 4F: Sky Vision — Telescope Image Exoplanet Identification [COMPLETED]
1. **Astrometric WCS Engine & Sky Vision Data Models (`astra-core`)**:
   - Implemented `WcsSolution`, `SipDistortion`, `SkyCoordinate`, `PixelCoordinate`, `SkyFootprint`, `CatalogExoplanet`, `ExoplanetHostSystem`, and `SkyVisionAnalysisResult` supporting `TAN`, `TAN-SIP`, `SIN`, and `ARC` projections, full `CD` matrix rotation, and `RA = 0°/360°` wraparound.
2. **Telescope Image Ingestion, Consent-Gated Plate Solving & Large-Scale Catalog Matching (`astra-astronomy`)**:
   - Implemented `TelescopeImageReader` (2D FITS + bounded PNG/JPEG decoding with `100 MB` / `64 MP` / `16,384 px` limits and explicit rejection of Kepler/TESS light-curve tables), `FitsWcsExtractor`, consent-gated `AstrometryNetClient`, spatial `SkyVisionCatalogClient` (NASA Exoplanet Archive `pscomppars` TAP + local TSV cache), `SkyVisionService`, and `MastObservationFinder` for Kepler/K2/TESS light-curve handoff.
3. **Interactive Sky Vision JavaFX Workspace (`astra-desktop`)**:
   - Added `SkyVisionView` (9th workspace in `AstraDesktopApp`) with zoom/pan telescope viewer, live pixel + J2000 `(RA, Dec)` readout, RA/Dec grid overlay, decluttered selectable host markers, grouped planet detail cards, and NASA MAST light-curve integration.
4. **Scientific Validation & Full Reactor Verification**:
   - Validated against 3 real DSS2 Red FITS fields (`kepler10_dss2_red.fits`, `hatp7_dss2_red.fits`, `kepler11_field_dss2_red.fits` matching 31 host systems / 49 confirmed exoplanets) plus controlled edge-case fixtures (`docs/SKY_VISION_VALIDATION.md`, `docs/SKY_VISION_ARCHITECTURE.md`).
   - `.\mvnw.cmd clean test install` passed across all 7 modules (**84 JUnit tests passed**, 0 failures, 0 errors, 0 skipped: `astra-core` 41, `astra-astronomy` 25, `astra-validation` 9, `astra-desktop` 1, `astra-cli` 8).

---

### Phase 4E: Complete Professional UI/UX Overhaul [COMPLETED]
1. **Dark-Mode Scientific Design System & Reusable UI Architecture (`astra-desktop`)**:
   - Implemented `src/main/resources/css/astra-dark.css` using a cohesive dark scientific palette (`#0B1020` primary background, `#111827` secondary background, `#1B2537` elevated cards, `#F3F6FC` / `#9CAFC5` typography, `#38BDF8` cyan, `#818CF8` violet, `#34D399` emerald, `#FBBF24` amber, `#FB7185` rose) on an 8px spacing grid.
   - Created `AstraComponents` (Lucide-style SVG vector icons, `metricCard`, `sectionCard`, `badge`, `labeledField`, `createScientificChart`, `keyValueRow`), `AstraState` (centralized reactive state, `PipelineStep` enum, downstream invalidation, `AtomicBoolean` job/cancel flags), and `ScientificAnalysisService` (off-FX-thread FITS/CSV ingestion, preprocessing, BLS search, NASA TAP + `PhysicalTransitFitter` + `PlanetaryCharacterizationEngine` + `TransitVettingEngine`, and provenance-tagged exports).
2. **8 Modular Workspaces & Collapsible Shell**:
   - Replaced the monolithic desktop class with a collapsible sidebar shell, top header bar, 7-stage workflow stepper, and 8 dedicated views: `DashboardView`, `DataExplorerView`, `SignalProcessingView`, `TransitDetectionView`, `PlanetCharacterizationView`, `TransitModelingVettingView`, `ResultsExportView`, and `SettingsView`.
   - Verified all 8 workspaces visually via automated `--capture-and-exit` screenshots on `Kepler-10 b` (`KIC 11904151`) and polished `FlowPane` toolbars and card widths to eliminate label/button truncation.
3. **Full Reactor Verification**:
   - `.\mvnw.cmd clean test install` passed across all 7 modules (**74 JUnit tests passed**, 0 failures, 0 errors, 0 skipped: `astra-core` 37, `astra-astronomy` 19, `astra-validation` 9, `astra-desktop` 1, `astra-cli` 8).

---

### Phase 4D: Complete Application Integration, Scientific Readiness & Interactive Launch [COMPLETED]
1. **7-Workspace Integrated JavaFX Workstation (`AstraDesktopApp`)**:
   - Reorganized into 7 coherent workspaces: **1. Dashboard & Import** (with quick-load buttons for `Kepler-10 b`, `HAT-P-7 b`, `TrES-2 b`), **2. Light Curve Explorer**, **3. Scientific Preprocessing**, **4. Transit Detection (BLS)**, **5. Planetary Characterization**, **6. Transit Modeling & Vetting**, and **7. Results & Export**.
   - Added automatic downstream stale-state invalidation (`invalidateDownstreamResults()`) on dataset change or preprocessing re-run, plus `AtomicBoolean` duplicate-job guards (`blsRunning`, `fitRunning`).
2. **Phase 4C Limitations Explicitly Addressed**:
   - Added `FORMAL_UNCERTAINTIES_NOT_FULLY_CALIBRATED_LOCAL_FISHER_BOUND` warning flag and explanatory calibration note in `PhysicalTransitFitter` / `TransitFitResult`.
   - Explicitly documented the incomplete `batman-package` comparison (missing Python 3.14 Windows wheel) while preserving the Python/NumPy 4,001-node Simpson reference results.
3. **Documentation & Verification**:
   - Created `docs/PHASE4_INTEGRATION_REPORT.md` and updated `README.md`.

---

### Phase 4C: Scientific Reliability, Independent Validation & Robustness [COMPLETED]
1. **1,000-Trial Null False-Alarm Calibration**:
   - Executed $500$ Gaussian white noise + $500$ correlated $\text{AR}(1)$ red-noise realizations ($\alpha = 0.65, \sigma = 80\text{ ppm}$).
   - **$0 / 1,000$ false alarms** at $\text{SDE} \ge 7.0$ (95% Clopper–Pearson upper bound $< 0.299\%$ combined, $< 0.597\%$ per regime).
2. **64-Run Balanced Injection-Recovery & Vetting Sensitivity Matrix**:
   - **Planetary BLS Recall**: $40/40$ ($100.0\%$, 95% CI $[91.2\%, 100.0\%]$); **EB Vetting Recall**: $24/24$ ($100.0\%$, 95% CI $[86.2\%, 100.0\%]$); **Planetary False-Positive Warnings**: $0/40$ ($0.0\%$).
   - **Parameter Accuracy & Coverage Audit**: $R_p/R_*$ relative bias $+0.478\%$, formal $1\sigma$ Fisher-matrix coverage $12/32$ ($37.5\%$) — explicitly documented as a local quadratic lower bound under strong $\rho(R_p/R_*, b)$ correlation.
3. **Documentation, Raw Benchmark Tables & Plots**:
   - Created `docs/SCIENTIFIC_RELIABILITY_REPORT.md`, `docs/benchmarks/phase4c_negative_controls.csv`, `docs/benchmarks/phase4c_injection_recovery.csv`, `docs/benchmarks/phase4c_negative_controls_sde.png`, and `docs/benchmarks/phase4c_parameter_accuracy.png`.

---

### Phase 4B: Realistic Transit Modeling & False-Positive Vetting [COMPLETED]
1. **Quadratic Limb-Darkened Transit Model & Finite-Exposure Integration (`astra-core`)**:
   - Implemented `LimbDarkenedTransitModel`, `TransitModelParameters`, and `ExposureIntegrationConfig`.
   - Implements Mandel & Agol (2002) quadratic stellar limb darkening ($I(r) = 1 - u_1(1-\mu) - u_2(1-\mu)^2$) with Kipping (2013) physical bounds, configurable third-light dilution ($L_3$), and finite-exposure boxcar integration (`INT_TIME * NUM_FRM = 1625.35 s` extracted from FITS headers, with adaptive 11/21-node convergence verification).
   - Verified against an independent 4,001-node Python/NumPy Simpson reference (`astra-validation/scripts/mandel_agol_reference.py`): **$0.1514\text{ ppm}$** max instantaneous discrepancy, **$0.3017\text{ ppm}$** max finite-exposure discrepancy.
2. **Multi-Start Physical Transit Fitting Engine (`PhysicalTransitFitter`)**:
   - Seeds 5 impact-parameter regimes ($b \in \{0.10, 0.45, 0.72, 0.85, 0.90\}$) from BLS candidates, applies stellar-density and limb-darkening priors, and inverts the local Fisher information matrix ($J^T W J$) for uncertainties and correlations ($\rho(R_p/R_*, b)$, $\rho(a/R_*, b)$).
   - Integrated with `PlanetaryCharacterizationEngine.characterizeFromPhysicalFit()`.
   - **3-System Real Kepler Benchmark**:
     - `Kepler-10 b`: $R_p = 1.412 \pm 0.021\,R_\oplus$, $\Delta\text{BIC}_{\text{box}} = +230.8$, $\chi^2_\nu = 1.387$.
     - `HAT-P-7 b`: $R_p = 16.992 \pm 2.380\,R_\oplus$ ($1.519\,R_J$, within $0.39\%$ of catalog), $b = 0.532 \pm 0.030$, $i = 82.41^\circ \pm 0.45^\circ$, $\Delta\text{BIC}_{\text{box}} = +8,169.9$.
     - `TrES-2 b`: $R_p = 15.434 \pm 0.983\,R_\oplus$ ($1.377\,R_J$, within $1.25\%$ of catalog $15.244\,R_\oplus$, reducing Phase 4A box discrepancy from $-13.1\%$ to $+1.25\%$), $b = 0.862 \pm 0.008$, $i = 83.52^\circ \pm 0.14^\circ$, $\Delta\text{BIC}_{\text{box}} = +14,073.4$.
3. **False-Positive Vetting Engine (`TransitVettingEngine`)**:
   - Evaluates template-weighted odd–even transit depth consistency ($Z_{\text{OE}}$), circular ($\phi=0.50$) and eccentric ($\phi \in [0.15, 0.85]$) secondary eclipse searches, grazing morphology ($T_{23}/T_{14}$), planetary radius ceiling ($R_p \le 2.20\,R_J$), individual event consistency, and residual autocorrelation.
   - Correctly classifies `Kepler-10 b` & `HAT-P-7 b` as `PLANETARY_INTERPRETATION_PLAUSIBLE`, `TrES-2 b` as `ADDITIONAL_VERIFICATION_REQUIRED`, and $4/4$ controlled EB/noise negative controls in `TransitModelingAndVettingValidationTest`.
4. **JavaFX Workbench, CLI & Documentation**:
   - Extended `AstraDesktopApp` with Phase 4B physical model overlay, residual chart, limb-darkening/exposure controls, and **3. Transit Modeling & Vetting (4B)** tab + JSON export.
   - Extended `AstraCli` with `model-and-vet` command and JSON/CSV export (`TransitVettingExporter`).
   - Created `docs/TRANSIT_MODELING.md` and `docs/FALSE_POSITIVE_VETTING.md`.

---

### Phase 4A: Research-Grade Exoplanet Physical Characterization [COMPLETED]
1. **Hardened NASA Exoplanet Archive TAP Client (`NasaExoplanetTapClient`)**:
   - Queries `https://exoplanetarchive.ipac.caltech.edu/TAP/sync` (validated via `SecureNetworkPolicy`), matching host stars by authoritative J2000 FITS header coordinates (`RA_OBJ`, `DEC_OBJ`) within $\le 25\text{ arcsec}$.
   - Distinguishes single-study published solutions (`ps where default_flag=1`) from composite records (`pscomppars`), automatically supplementing `null` fields from `pscomppars` with explicit per-parameter `(pscomppars supplement)` provenance tags.
   - Enforces `verifyNoIdentifierConflict()` so any mismatch between a requested target name and coordinate-resolved host star (e.g., requesting `"Kepler-10"` with `KIC 10666592` `HAT-P-7` coordinates) throws an immediate `SecurityException`.
2. **Planetary Physical Characterization & Dual Uncertainty Propagation (`PlanetaryCharacterizationEngine`)**:
   - Implements IAU 2015 Resolution B2/B3 nominal constants ($R_\odot = 695,700\text{ km}$, $R_\oplus = 6,378.137\text{ km}$, $R_J = 71,492\text{ km}$, $(GM)_\odot = 1.3271244 \times 10^{20}\text{ m}^3\text{s}^{-2}$, $1\text{ AU} = 149,597,870.700\text{ km}$).
   - Derives $R_p/R_* \approx \sqrt{\delta}$, $R_p$ ($R_\oplus, R_J, \text{km}$), orbital semi-major axis $a$ ($\text{AU}, \text{km}, a/R_*$), model-dependent equilibrium temperature $T_{\text{eq}}$ (with configurable Bond albedo $A_B$ and heat redistribution factor $f$), and theoretical central transit chord duration $T_{\text{dur}}(b=0)$.
   - Propagates uncertainties via **both** analytical first-order error propagation and deterministic split-normal truncated Monte Carlo sampling ($20,000$ samples, seed `20260401L`, reporting 16th/50th/84th percentiles).
   - Explicitly tags impact parameter ($b$) and orbital inclination ($i$) as `DEGENERATE_FROM_BOX_MODEL` and raises `GRAZING_OR_HIGH_IMPACT_DURATION` when $T_{\text{dur,obs}} < 0.78\,T_{\text{dur,central}}(b=0)$.
3. **End-to-End Scientific Validation on 3 Authentic NASA Kepler Exoplanet Systems**:
   - **`Kepler-10 b` (`KIC 11904151`, Q2 FITS)**: Matched `Kepler-10` ($0.70''$), derived $R_p = 1.463 \pm 0.018\,R_\oplus$ (catalog $1.470^{+0.030}_{-0.020}\,R_\oplus$, $0.48\%$ diff), $a = 0.01685 \pm 0.00013\text{ AU}$ (catalog $0.01685\text{ AU}$), $T_{\text{eq}} = 2188 \pm 16\text{ K}$ (catalog $2188 \pm 16\text{ K}$).
   - **`HAT-P-7 b` (`KIC 10666592`, Q0 FITS)**: Matched `HAT-P-7` ($0.23''$), derived $R_p = 17.031 \pm 2.384\,R_\oplus = 1.522\,R_J$ (catalog $16.926\,R_\oplus = 1.510\,R_J$, $0.62\%$ diff), $a = 0.03844 \pm 0.00558\text{ AU}$ (catalog $0.03809\text{ AU}$).
   - **`TrES-2 b / Kepler-1 b` (`KIC 11446443`, Q0 FITS)**: Matched `TrES-2` ($0.15''$), derived $R_p = 13.247 \pm 0.828\,R_\oplus = 1.182\,R_J$ vs. catalog $15.244\,R_\oplus = 1.360\,R_J$, $T_{\text{eq}} = 1500 \pm 73\text{ K}$ (catalog $1466 \pm 9\text{ K}$), and automatically raised `[GRAZING_OR_HIGH_IMPACT_DURATION]` explaining the V-shaped grazing box-depth attenuation ($b \approx 0.854$).
4. **JavaFX Workbench, CLI & Documentation**:
   - Added Tab 4 (**Planetary Characterization (Phase 4A)**) and configurable albedo / heat-redistribution controls + JSON export to `AstraDesktopApp`.
   - Added `characterize-fits` command to `AstraCli` with JSON/CSV export (`CharacterizationResultExporter`).
   - Created `docs/PLANETARY_CHARACTERIZATION.md`.

---

### Phase 3C: Independent Scientific Validation & Detection Reliability [COMPLETED]
1. **Isolated External Python/Astropy Reference Environment**:
   - Created `C:\astra\.venv-validation` (Python `3.14.6`, `astropy==8.0.3`, `numpy==2.5.5`, `pyerfa==2.0.1.5`) using prebuilt binary wheels; excluded `.venv-validation/` via `.gitignore` and committed `astra-validation/scripts/requirements-validation.txt` and `astropy_bls_reference.py`.
2. **Head-to-Head Comparison: ASTRA vs. `astropy.timeseries.BoxLeastSquares`**:
   - Evaluated identical preprocessed time series, trial period grids, and duration grids across four datasets in `IndependentBlsValidationTest`:
     - **`HAT-P-7b_Q0` (`KIC 10666592`)**: ASTRA $P = 2.203816\text{ d}$ vs. Astropy $P = 2.206866\text{ d}$ ($\Delta P/P = 0.1382\%$), $\Delta T_0 = 0.22\text{ h}$, ASTRA depth $6094.7 \pm 9.7\text{ ppm}$ vs. Astropy $6093.9 \pm 4.5\text{ ppm}$ ($\Delta\delta/\delta = 0.01\%$).
     - **`Kepler-10b_Q2` (`KIC 11904151`)**: ASTRA $P = 0.837725\text{ d}$ vs. Astropy $P = 0.837580\text{ d}$ ($\Delta P/P = 0.0172\%$), $\Delta T_0 = 0.15\text{ h}$, ASTRA depth $158.6 \pm 2.8\text{ ppm}$ vs. Astropy $161.3 \pm 2.1\text{ ppm}$ ($\Delta\delta/\delta = 1.67\%$). ASTRA executed $2.54\times$ faster ($409\text{ ms}$ vs. $1039.7\text{ ms}$).
     - **Held-Out Blind Target `TrES-2b / Kepler-1b` (`KIC 11446443`, Q0, `kplr011446443-2009131105131_llc.fits`, SHA-256 `E1699C5D...`)**: Blind ASTRA recovered Rank #1 at $P = 2.470012\text{ d}$ (published $2.47063\text{ d}$, $0.025\%$ error) vs. Astropy $P = 2.466193\text{ d}$ ($\Delta P/P = 0.1549\%$), $\Delta T_0 = 0.25\text{ h}$.
     - **Gapped Synthetic Dataset ($P = 1.8450\text{ d}, \delta = 1500\text{ ppm}$)**: Exact grid period match ($\Delta P/P = 0.0000\%$), $\Delta T_0 = 0.06\text{ h}$, ASTRA depth $1496.5\text{ ppm}$ vs. Astropy $1419.6\text{ ppm}$.
3. **Numerical Refinement & Empirical Uncertainty Calibration**:
   - Added 2D unbinned local refinement ($\pm 4$ sub-bin epoch steps $\times \pm 2$ duration steps) and empirical point-to-point noise floor calibration in `BoxLeastSquaresAnalyzer.extractAndRankCandidates()`.
   - Executed 25-trial null false-alarm simulations (white noise and $\text{AR}(1)$ red noise $\alpha=0.65$): $0/25$ false alarms above $\text{SDE} \ge 7.0$ ($\max \text{SDE} = 6.00$).
   - Executed 32-run Monte Carlo injection-recovery across $100, 150, 200, 300\text{ ppm}$ transits ($60\text{ ppm}$ noise): $100\%$ recovery across all depths, with empirical depth scatter matching formal uncertainties within ratios of $0.64\text{--}1.21$.
   - Authored comprehensive validation report in `docs/INDEPENDENT_VALIDATION.md`.

---

### Phase 3B: Scientific Exoplanet Transit Detection Engine (Box Least Squares) [COMPLETED]
- Implemented `BoxLeastSquaresAnalyzer`, `BlsConfig`, `BlsPeriodogram`, `BlsCandidate`, `PhaseFolder`, and `BlsResultExporter` in `astra-core`.
- Integrated interactive BLS workbench in `AstraDesktopApp` and `detect-transits` command in `AstraCli`.

---

### Phase 3A: Research-Grade Light Curve Preprocessing & Visualization [COMPLETED]
- Implemented `RobustStatistics`, `ObservationSegment`, `PreprocessingConfig`, `LightCurvePreprocessor`, `PreprocessedLightCurve`, and `PreprocessedLightCurveExporter`.

---

### Phase 2: Astronomical Data & NASA Archive Ingestion [COMPLETED]
- Implemented `FitsLightCurveReader`, `CsvLightCurveReader`, `MastArchiveClient`, `QualityFlags`, `Mission`, `ObservationMetadata`, and `AstronomicalDataSet`.

---

### Phase 1 & 1.5: Foundation & Security Architecture [COMPLETED]
- Multi-module Maven reactor in `C:\astra` (Java 21 release target on JDK 27.0.1.0.3, Maven Wrapper 3.9.9).
- Hardened validators: `SecurePathValidator`, `NumericalBoundsValidator`, `SecureNetworkPolicy`.
- Upgraded `org.postgresql:postgresql` to `42.7.14` (0 CVEs in OSV.dev; OWASP NVD API unauthenticated sync limitation documented).

---

### Test & Build Execution Metrics
- **Maven Reactor**:
  - `astra-parent`: SUCCESS
  - `astra-core`: SUCCESS (33 tests)
  - `astra-astronomy`: SUCCESS (19 tests)
  - `astra-validation`: SUCCESS (4 tests — including live Astropy comparison, null FAP, Monte Carlo injection-recovery, and EB tests)
  - `astra-storage`: SUCCESS
  - `astra-desktop`: SUCCESS (1 test + live JavaFX Phase 4A characterization workbench verification)
  - `astra-cli`: SUCCESS (7 tests)
- **Total Automated JUnit Tests**: **64 passed**, 0 failures, 0 errors, 0 skipped.

---

### Next Implementation Step (Phase 4)
Implement physical planetary transit modeling (Mandel-Agol limb-darkened light curves), false-positive vetting (odd/even transit depth comparison, secondary eclipse discriminator, centroid/duration checks), and planetary parameter characterization ($R_p/R_*, a/R_*, b$) in `astra-core` and `astra-validation`.
