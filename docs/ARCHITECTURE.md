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
  - `org.astra.core.security`: Defensive file and numerical bounds validators (`SecurePathValidator`, `NumericalBoundsValidator`).
- **Dependencies**: SLF4J, JUnit 5. Zero GUI or network dependencies.

### 2. `astra-astronomy`
- **Responsibilities**: Retrieval and parsing of authentic mission observations.
- **Key Concepts**:
  - Reading Kepler and TESS Target Pixel Files (TPF) and Light Curve Files (LCF) via `nom-tam-fits` (`FitsLightCurveReader`, `CsvLightCurveReader`).
  - MAST API (`MastArchiveClient`) and hardened NASA Exoplanet Archive TAP integration (`NasaExoplanetTapClient`) with J2000 coordinate matching and anti-misidentification conflict verification.
  - Extraction of quality flags, Barycentric Julian Date timestamps, and Pre-search Data Conditioning (PDC-SAP) flux.
- **Dependencies**: `astra-core`, `nom-tam-fits`, SLF4J.

### 3. `astra-validation`
- **Responsibilities**: Algorithmic correctness verification and sensitivity benchmarking.
- **Key Concepts**:
  - Synthetic transit light-curve generation using analytical Mandel-Agol (2002) transit models with limb darkening.
  - Injection-recovery pipelines: injecting artificial planetary transits into real stellar noise baselines and determining recovery completeness ($S/N$, period accuracy).
  - Benchmark performance metrics against published exoplanetary parameters.
- **Dependencies**: `astra-core`, SLF4J, JUnit 5.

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
