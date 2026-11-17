# ASTRA Agent & Engineering Guidelines

This document governs all future AI agent sessions and human contributors working on the **ASTRA** codebase.

## 1. Scientific Integrity Principles
- **No Mock Results**: Never present simulated or placeholder numbers as authentic astronomical discoveries or observational data.
- **No Hardcoded Detections**: Every transit signal, orbital period, transit depth, and planetary radius must be derived through verified numerical computation or retrieved directly from verified public archives.
- **Explicit Labeling of Synthetic Data**: Datasets used for regression tests, injection-recovery experiments, and algorithm validation must be clearly attributed as synthetic.
- **Transparent Limitations**: Algorithmic assumptions (e.g. circular orbits $e=0$, limb-darkening approximations, linear detrending boundaries) must be documented in code comments and scientific documentation.

## 2. Architecture & Design Principles
- **Strict Decoupling**: The scientific core (`astra-core`), astronomical ingestion (`astra-astronomy`), and persistence (`astra-storage`) must NEVER depend on `astra-desktop` or JavaFX classes.
- **Headless First**: Every computational workflow must be fully executable via `astra-cli` and automated unit/integration tests without requiring a graphical display or window server.
- **Data Model Immutability**: Core numerical models (such as `LightCurve`) must be immutable and thread-safe, utilizing defensive copies of floating-point arrays to prevent accidental mutations during multi-threaded processing.
- **Numerical Edge Cases**: Algorithms must explicitly handle and validate `NaN`, `+Infinity`, `-Infinity`, irregular sampling intervals, and observational data gaps.

## 3. Environment & Tooling Rules
- **Maven Wrapper**: Always execute Maven tasks using `./mvnw` or `.\mvnw.cmd` pinned to Apache Maven 3.9.x. Do not rely on machine-wide PATH configurations.
- **Preservation of External Projects**: Work strictly within `C:\astra` (or project root). Never modify files outside this project directory.
- **Zero Secrets**: Do not commit database passwords, API tokens, or local credentials to source control.

## 4. Maintenance of Progress Tracking
At the conclusion of each implementation phase or session:
1. Update `docs/PROGRESS.md` with:
   - Completed features and components.
   - Exact test results (number of tests executed, passed, failed).
   - Any observed warnings, blockers, or environment quirks.
   - The immediate next milestone to implement.
