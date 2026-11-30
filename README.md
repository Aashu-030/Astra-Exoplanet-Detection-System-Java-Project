# ASTRA: Astronomical Signal & Transit Research Analyzer

**ASTRA** is an open-source, research-grade computational astrophysics application designed to analyze high-precision stellar photometric time-series observations from NASA missions (Kepler, K2, and TESS). Its primary scientific objective is to identify, characterize, and validate potential exoplanetary transit signals.

ASTRA adheres to rigorous university research software standards: mathematical correctness, physical model transparency, reproducible data pipelines, and automated injection-recovery validation.

---

## Architecture Overview

ASTRA is built as a modular Maven application separating numerical methods, archival data ingestion, validation pipelines, persistence, desktop visualization, and automated execution:

* **`astra-core`**: Numerical data models, light-curve preprocessing, detrending algorithms, Box-Least-Squares (BLS) period searching, and transit parameter estimation.
* **`astra-astronomy`**: NASA MAST archive retrieval, FITS file ingestion (via `nom-tam-fits`), astronomical metadata handling, and NASA Exoplanet Archive TAP API integration.
* **`astra-validation`**: Synthetic light-curve generation, algorithm benchmarks, injection-recovery experiments, and scientific regression testing.
* **`astra-storage`**: PostgreSQL persistence, analysis runs, transit candidate records, and experiment metadata.
* **`astra-desktop`**: Modern ASTRA ELYSIAN Midnight Black (`#05070D` / `#090B12` / `#0E1119` design system in `astra-dark.css`, official `ElysianBrand` 10-division SVG wordmark, bundled Space Grotesk / Inter / JetBrains Mono fonts, `ResponsiveSubSceneHost` 3D engine, centralized `AstraState`, off-FX-thread `ScientificAnalysisService`, and 15 modular workspaces including **Sky Vision**, **Planet Explorer**, **Survey Intelligence**, **Research Archive**, **Precision & Datasets**, **ASTRA ORBITAL**, **ASTRA OBSERVATORY**, and **ASTRA SPECTRA**).
* **`astra-cli`**: Headless CLI entry point for reproducible batch processing, HPC execution, and automated scientific pipelines.

---

## Prerequisites

* **Operating System**: Windows, macOS, or Linux
* **Java Development Kit (JDK)**: Java 21 LTS or later (Compatible with JDK 21 through 27)
* **Build System**: Apache Maven Wrapper (`mvnw` included; no system Maven installation required)

---

## Quickstart

### 1. Build and Run Automated Tests
```bash
# On Windows
set JAVA_HOME=C:\Program Files\Java\jdk-27.0.1.0.3
.\mvnw.cmd clean test

# On Linux / macOS
export JAVA_HOME=/path/to/jdk
./mvnw clean test
```

### 2. Package Multi-Module JARs
```bash
.\mvnw.cmd package -DskipTests
```

### 3. Run Headless CLI
```bash
cd astra-cli
..\mvnw.cmd exec:java -Dexec.mainClass=org.astra.cli.AstraCli -Dexec.args="demo"
```

### 4. Launch Desktop Application (JavaFX)
From `C:\astra` in Windows Command Prompt (`cmd.exe`) or PowerShell:
```cmd
launch-astra.cmd
```
(Alternatively: `scripts\launch-astra.cmd` or `.\mvnw.cmd javafx:run -pl astra-desktop`.)
Optional workspace launch flags: `--sky-vision`, `--planet-explorer`, `--survey-intelligence`, `--research-archive`, `--precision-intelligence`, `--orbital`, `--orbital-system`, `--orbital-transit`, `--orbital-compare`, `--orbital-atlas`, `--orbital-atmosphere`, `--observatory`, `--spectra`, `--transit-detection`, `--offline-demo`.

### 6. Standalone 50-Million-Star Ingestion (Phase 6E)
* `scripts\ingest-start.cmd [targetRows]`
* `scripts\ingest-resume.cmd [targetRows]`
* `scripts\ingest-status.cmd`
* `scripts\ingest-stop.cmd`
* `scripts\ingest-verify.cmd`

### 5. PostgreSQL Persistence Configuration (Phase 5C)
Set environment variables (`ASTRA_DB_URL`, `ASTRA_DB_USER`, `ASTRA_DB_PASSWORD`) or create `~/.astra/db.properties` (`astra.db.url`, `astra.db.user`, `astra.db.password`). ASTRA applies versioned migrations automatically on connection and remains usable in offline mode when PostgreSQL is unavailable.

---

## Documentation Links

* [Architecture & System Design](docs/ARCHITECTURE.md)
* [Scientific Methodology & Transit Physics](docs/SCIENTIFIC_METHODOLOGY.md)
* [Planetary Characterization (Phase 4A)](docs/PLANETARY_CHARACTERIZATION.md)
* [Limb-Darkened Transit Modeling (Phase 4B)](docs/TRANSIT_MODELING.md)
* [False-Positive Vetting (Phase 4B)](docs/FALSE_POSITIVE_VETTING.md)
* [Scientific Reliability & Validation (Phase 4C)](docs/SCIENTIFIC_RELIABILITY_REPORT.md)
* [Phase 4 Integration & Verification Report (Phase 4D)](docs/PHASE4_INTEGRATION_REPORT.md)
* [Sky Vision Architecture (Phase 4F)](docs/SKY_VISION_ARCHITECTURE.md)
* [Sky Vision Validation Report (Phase 4F)](docs/SKY_VISION_VALIDATION.md)
* [Phase 5D Reliability Engineering Report](docs/RELIABILITY_REPORT.md)
* [Phase 6 Release Readiness Report](docs/RELEASE_READINESS_REPORT.md)
* [Phase 6 Final Security Audit](docs/FINAL_SECURITY_AUDIT.md)
* [User Guide](docs/USER_GUIDE.md)
* [Offline & Live Demonstration Guide](docs/DEMONSTRATION_GUIDE.md)
* [Development Roadmap](docs/DEVELOPMENT_ROADMAP.md)
* [Architectural Decision Records](docs/DECISIONS.md)
* [Implementation Progress & Status](docs/PROGRESS.md)
* [Engineering Guidelines for AI Agents](AGENTS.md)
