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

## Phase 3C: Independent Scientific Validation & Detection Reliability [COMPLETED]
- [x] Isolated Python/Astropy reference environment (`C:\astra\.venv-validation`, `astropy==8.0.3`).
- [x] Head-to-head comparison against `astropy.timeseries.BoxLeastSquares` across 4 datasets (`HAT-P-7 b`, `Kepler-10 b`, held-out `TrES-2 b`, gapped synthetic).
- [x] Null false-alarm simulations (white & $\text{AR}(1)$ red noise) and 32-run Monte Carlo injection-recovery ($100\text{--}300\text{ ppm}$).

## Phase 4A: Research-Grade Exoplanet Physical Characterization [COMPLETED]
- [x] Hardened NASA Exoplanet Archive TAP client (`NasaExoplanetTapClient`) with J2000 coordinate matching ($\le 25''$), `ps` individual solution vs. `pscomppars` provenance tracking, and anti-misidentification conflict verification.
- [x] Planetary characterization engine (`PlanetaryCharacterizationEngine`) implementing IAU 2015 nominal constants ($R_p/R_*, R_p, a, a/R_*, T_{\text{eq}}, T_{\text{dur,central}}$).
- [x] Dual uncertainty propagation: analytical first-order error propagation and deterministic split-normal truncated Monte Carlo sampling ($20,000$ samples, 16th/50th/84th percentiles).
- [x] Explicit box-model degeneracy tagging (`DEGENERATE_FROM_BOX_MODEL` for $b$ and $i$) and automatic grazing-duration detection (`GRAZING_OR_HIGH_IMPACT_DURATION`).
- [x] End-to-end validation on 3 authentic NASA Kepler systems (`Kepler-10 b`, `HAT-P-7 b`, `TrES-2 b`).
- [x] Interactive JavaFX Planetary Characterization Workbench tab and headless CLI (`characterize-fits`) with JSON/CSV export.

## Phase 4B: Limb-Darkened Transit Fitting & False-Positive Vetting [NEXT]
- [ ] Analytical Mandel-Agol (2002) transit light curve generator & fitter.
- [ ] Quadratic and non-linear limb darkening models to break $b / i$ degeneracy.
- [ ] Automated false-positive diagnostics (Odd/Even depth comparison, secondary eclipse vetting at $\phi = 0.5$).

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
