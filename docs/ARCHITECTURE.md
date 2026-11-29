# ASTRA System Architecture

## Architectural Overview

ASTRA is engineered as a clean, multi-module Maven system. The modules are strictly layered to maintain a unidirectional dependency graph, ensuring scientific calculation logic remains isolated from presentation and persistence mechanisms.

```
       +---------------------------------------------+
       |                 astra-desktop               |
       |  (JavaFX 21 UI, Astronomical Visualizations)|
       +---------------------+-----------------------+
                             |
       +---------------------v-----------------------+
       |                   astra-cli                 |
       | (Headless CLI, Batch & Automated Workflows) |
       +----+--------------------+-------------------+
            |                    |                   |
            v                    v                   v
   +-----------------+  +-----------------+  +-----------------+
   | astra-astronomy |  | astra-validation|  |  astra-storage  |
   | (MAST, FITS, TAP|  | (Benchmarking,  |  |  (PostgreSQL,   |
   |   Ingestion)    |  |  Injection-Rec) |  |   Analysis Run) |
   +--------+--------+  +--------+--------+  +--------+--------+
            |                    |                    |
            +--------------------+--------------------+
                                 |
                                 v
                     +-----------------------+
                     |       astra-core      |
                     | (Numerical Models,    |
                     |  LightCurve, BLS, TLS,|
                     |  Transit Algorithms)  |
                     +-----------------------+
```

## Module Definitions

### 1. `astra-core`
- **Responsibilities**: Pure scientific and mathematical calculations.
- **Key Concepts**:
  - `LightCurve`: Immutable representation of photometric time series $(t, F, \sigma_F)$.
  - `org.astra.core.preprocessing`: Transit-preserving preprocessing (`LightCurvePreprocessor`, `RobustStatistics`, `ObservationSegment`, `PreprocessingConfig`, `PreprocessedLightCurve`, `PreprocessedLightCurveExporter`).
  - `org.astra.core.bls`: Weighted Box-Least-Squares periodic transit search (`BoxLeastSquaresAnalyzer`, `BlsConfig`, `BlsPeriodogram`, `BlsCandidate`, `PhaseFolder`, `BlsResultExporter`).
  - `org.astra.core.characterization`: Research-grade planetary physical characterization & uncertainty propagation (`PlanetaryCharacterizationEngine`, `PlanetaryCharacterizationResult`, `StellarParameters`, `CatalogPlanetReference`, `CharacterizationAssumptions`, `MeasuredParameter`, `CharacterizationResultExporter`).
  - `org.astra.core.transit`: Limb-darkened physical transit light-curve modeling, finite-exposure telescope integration, and multi-start Gauss-Newton optimization (`LimbDarkenedTransitModel`, `TransitModelParameters`, `ExposureIntegrationConfig`, `PhysicalTransitFitter`, `TransitFitConfig`, `TransitFitResult`).
  - `org.astra.core.skyvision`: Astrometric WCS projection (`TAN`, `TAN-SIP`, `SIN`, `ARC`), `SipDistortion`, `SkyFootprint`, `SkyCoordinate`, `PixelCoordinate`, and exoplanet-host grouping models (`ExoplanetHostSystem`, `CatalogExoplanet`, `SkyVisionAnalysisResult`).
  - `org.astra.core.pipeline`: Multi-observation quarter/sector combination (`MultiObservationCombiner`) and iterative transit-masking multi-planet search (`MultiPlanetSearchEngine`).
  - `org.astra.core.security`: Defensive file and numerical bounds validators (`SecurePathValidator`, `NumericalBoundsValidator`).
- **Dependencies**: SLF4J, JUnit 5. Zero GUI or network dependencies.

### 2. `astra-astronomy`
- **Responsibilities**: Retrieval and parsing of authentic mission observations.
- **Key Concepts**:
  - Reading Kepler and TESS Target Pixel Files (TPF) and Light Curve Files (LCF) via `nom-tam-fits` (`FitsLightCurveReader`, `CsvLightCurveReader`).
  - MAST API (`MastArchiveClient`) and hardened NASA Exoplanet Archive TAP integration (`NasaExoplanetTapClient`) with J2000 coordinate matching and anti-misidentification conflict verification.
  - Extraction of quality flags, Barycentric Julian Date timestamps, active exposure duration (`INT_TIME * NUM_FRM`), cadence spacing (`TIMEDEL`), aperture crowding (`CROWDSAP`), and Pre-search Data Conditioning (PDC-SAP) flux.
- **Dependencies**: `astra-core`, `nom-tam-fits`, SLF4J.

### 3. `astra-validation`
- **Responsibilities**: Algorithmic correctness verification, independent reference benchmarking, and false-positive candidate vetting.
- **Key Concepts**:
  - `org.astra.validation.vetting`: False-positive vetting & evidence-based candidate assessment (`TransitVettingEngine`, `TransitVettingReport`, `TransitVettingExporter`).
  - Independent Python/Astropy and NumPy Simpson reference bridges (`astropy_bls_reference.py`, `mandel_agol_reference.py`).
  - Injection-recovery pipelines: injecting artificial planetary transits and eclipsing-binary false positives into stellar noise baselines.
- **Dependencies**: `astra-core`, `astra-astronomy`, SLF4J, JUnit 5.

### 4. `astra-storage`
- **Responsibilities**: Relational persistence of analysis metadata, candidate signals, and audit trails.
- **Key Concepts**:
  - PostgreSQL schema for targets, stellar parameters, detected candidate transits, and algorithmic execution runs.
  - JDBC-based data access layer ensuring robust parameter persistence.
- **Dependencies**: `astra-core`, PostgreSQL JDBC driver, SLF4J.

### 5. `astra-desktop`
- **Responsibilities**: Desktop interactive research workbench.
- **Key Concepts**:
  - Modern JavaFX application interface with high-contrast, dark-mode astronomical styling.
  - Interactive light-curve zoom/pan charts, periodograms, folded phase plots, and vetting inspection dashboards.
- **Dependencies**: `astra-core`, `astra-astronomy`, OpenJFX (controls, fxml, graphics).

### 6. `astra-cli`
- **Responsibilities**: Headless execution interface for batch processing, automated scripting, and reproducible research benchmarks.
- **Dependencies**: `astra-core`, `astra-astronomy`, `astra-validation`, `astra-storage`.

### 7. Survey Intelligence Subsystem (Phase 5B)
- **`org.astra.core.survey`** (`astra-core`): Persistence-ready survey domain models (`SurveyConfig`, `SurveyTarget`, `SurveyCandidateResult`, `SurveyTargetOutcome`, `SurveyExecutionSummary`) and `SurveyResultExporter` (CSV & JSON).
- **`org.astra.astronomy.survey`** (`astra-astronomy`): `WideFieldTargetDiscoveryService` (MAST CAOM wide-field timeseries + TIC cone discovery with post-hoc catalog tagging) and `TessCubeAperturePhotometry` (experimental FITS time-series image-cube WCS mapping, circular aperture + annulus sky subtraction, quality filtering, crowding checks).
- **`org.astra.validation.survey`** (`astra-validation`): `SurveyOrchestrator` coordinating bounded concurrent blind transit searches (`AutomatedSystemAnalysisEngine` + `BatchAnalysisRunner`) and post-hoc catalog matching.
- **`SurveyIntelligenceView`** (`astra-desktop`): 11th ASTRA NEXUS workspace integrating region/Sky Vision selection, interactive pan/zoom celestial field map, ranked candidate cards, non-detection/failure audit trail, and CSV/JSON export.

### 8. PostgreSQL Persistence & Research Archive (Phase 5C)
- **`org.astra.storage`** (`astra-storage`): Versioned PostgreSQL migrations (`V1__initial_schema.sql` via `MigrationRunner` with SHA-256 checksum validation), environment-based `DbConfig`, `ManagedFileCacheService` (SHA-256 verified file references in `~/.astra/cache`), and `AstraRepository` (`PreparedStatement` parameterized queries, transactional saves, SQL `NULL` for missing scientific values, bounded query limits).
- **`ResearchArchiveView` & `AstraPersistenceBridge`** (`astra-desktop`): 12th ASTRA NEXUS workspace (`--research-archive`) providing live DB health status, Saved Analyses (reopen, rename, duplicate, compare, export JSON, delete), Saved Sky Fields, Previous Surveys, Candidate Library, and Favorite Targets.

### 9. Reliability Engineering & Outcome Taxonomy (Phase 5D)
- **`AnalysisOutcomeCategory`** (`astra-core`): 11-state taxonomy distinguishing scientific non-detections (`NO_SIGNIFICANT_DETECTION`) from external archive unavailability (`EXTERNAL_SERVICE_UNAVAILABLE`), unsupported products (`UNSUPPORTED_OBSERVATION_PRODUCT`), and internal errors (`INTERNAL_SOFTWARE_ERROR`).
- **Hardened Ingestion & Uncertainty Calibration**: `MastObservationFinder` filters non-light-curve products (`_dvt.fits`, `_tp.fits`), uses `HTTP_1_1` + jittered backoff + `Retry-After` + FITS magic verification; `PhysicalTransitFitter` applies Pont et al. (2006) time-correlated red-noise $\beta$-factor scaling.

### 10. Release Engineering, PDF Reporting & Offline Demo (Phase 6)
- **`AstraPdfReportGenerator`** (`astra-desktop` + Apache PDFBox 3.0.3): Generates ASTRA-branded multi-page PDF reports with embedded light-curve, BLS periodogram, and phase-folded model/residual charts across Individual Analyses, Sky Vision, Surveys, and Session Comparisons.
- **Offline Demonstration Mode**: `--offline-demo` / `Offline Demo` header action loads verified cached `Kepler-10`, `Kepler-90`, `Kepler-11` survey, and `6,470`-record catalog data without external network access.
