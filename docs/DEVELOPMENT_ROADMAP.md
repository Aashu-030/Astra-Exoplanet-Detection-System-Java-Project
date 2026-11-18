# ASTRA Phased Development Roadmap

The engineering roadmap for ASTRA is organized into distinct phases ensuring complete reproducibility, rigorous scientific validation, and modular decoupling.

## Phase 1: Foundation, Build System & Multi-Module Architecture [COMPLETED]
- [x] Environment inspection (Java 27, Git, Windows 11 platform diagnostics).
- [x] Establish dedicated project repository outside OneDrive (`C:\astra`).
- [x] Integrate Apache Maven Wrapper 3.9.9 with pinned release.
- [x] Multi-module POM configuration targeting Java 21 LTS release standard.
- [x] Establish 6-module architecture:
  - `astra-core`
  - `astra-astronomy`
  - `astra-validation`
  - `astra-storage`
  - `astra-desktop`
  - `astra-cli`
- [x] Core data model: Immutable `LightCurve` representation.
- [x] Working headless CLI interface (`AstraCli`).
- [x] Minimal JavaFX desktop application window (`AstraDesktopApp`).
- [x] Multi-module automated JUnit 5 test suite.
- [x] Git repository initialization and `.gitignore` definition.

## Phase 2: Astronomical Ingestion & Data Formats [COMPLETED]
- [x] Implement FITS binary table reader via `nom-tam-fits` in `astra-astronomy`.
- [x] Support Kepler Light Curve Files (LCF) and TESS Light Curve Files.
- [x] Parse time formats (BKJD, BTJD, BJD) with accurate barycentric coordinate offsets (`BJDREFI`, `BJDREFF`, `TIMESYS`, `TIMEUNIT`).
- [x] Implement NASA MAST public archive retrieval client using HTTPS endpoints (`MastArchiveClient`, `SecureNetworkPolicy`).
- [x] Implement robust quality flag bitmask filtering (`QualityFlags`).

## Phase 3A & 3B: Core Signal Processing, Preprocessing & BLS Transit Detection [COMPLETED]
- [x] Transit-preserving asymmetric sigma-clipping outlier removal (`LightCurvePreprocessor`).
- [x] Robust local quadratic LOESS / sliding median detrending with two-pass transit-dip baseline protection.
- [x] Gap detection and light-curve segment splitting (`ObservationSegment`).
- [x] Weighted Box-Least-Squares (BLS) periodogram search algorithm (`BoxLeastSquaresAnalyzer`).
- [x] Peak detection, harmonic/alias classification, and Signal Detection Efficiency (SDE) computation (`BlsPeriodogram`, `BlsCandidate`).
- [x] Phase folding, peak-preserving min/max envelope display downsampling, and individual transit event inspection (`PhaseFolder`).
- [x] Interactive JavaFX Transit Detection Workbench (`AstraDesktopApp`) and headless CLI (`detect-transits`).

## Phase 4: Validation Engine & Synthetic Modeling
- [ ] Analytical Mandel-Agol (2002) transit light curve generator.
- [ ] Quadratic and non-linear limb darkening models.
- [ ] Injection-recovery test suite: inject artificial planets into quiet and active Kepler/TESS stars.
- [ ] Algorithm sensitivity benchmarks and recovery completeness matrices.
- [ ] False-positive diagnostics (Odd/Even depth comparison, secondary eclipse vetting).

## Phase 5: Storage Layer & Persistence
- [ ] PostgreSQL database schema definition (DDL).
- [ ] Flyway or Liquibase migrations for relational schemas.
- [ ] JDBC repositories for stellar targets, light-curve headers, candidates, and execution runs.
- [ ] Historical run reproducibility tracking.

## Phase 6: Desktop Research Workbench (JavaFX)
- [ ] Interactive JavaFX charting engine for multi-thousand point time series.
- [ ] Synchronized phase-folded transit view with model overlays.
- [ ] BLS periodogram interactive frequency viewer.
- [ ] Candidate inspection and vetting reporting panel.
- [ ] Export research reports (JSON, CSV, PDF summary).
