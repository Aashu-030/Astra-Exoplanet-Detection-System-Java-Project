# ASTRA ELYSIAN — Performance & Security Summary

## 1. Performance & Hardware Safeguards
- **Responsive 3D Rendering**: `ResponsiveSubSceneHost` decouples JavaFX `SubScene` sizing from layout min-size feedback loops and clips 3D viewports cleanly.
- **Background Mode**: Default `SIMPLIFIED` Midnight Black (`#05070D`) canvas avoids continuous full-screen particle/nebula redraw overhead while preserving `CINEMATIC` toggle and reduced-motion support.
- **PostgreSQL 16 + HORIZON Storage**: Streaming ingestion maintains a strict 25 GiB SSD safety ceiling and runs independently without blocking desktop UI interactions.

## 2. Security & Integrity Audit
- **External Network Requests**: Read-only HTTPS queries to public astronomical archives (NASA Exoplanet Archive TAP, MAST, SDSS/DSS2/SkyView) with sanitized target identifiers and bounded timeouts.
- **Database Access**: Parameterized JDBC queries via `DbConfig.fromEnvironment()` against `localhost:5432`.
- **Local Files & Launcher**: `scripts/launch-astra.cmd` sets `JAVA_HOME` locally inside `setlocal` scope only and does not modify global system environment variables or running PostgreSQL/ingestion processes.
