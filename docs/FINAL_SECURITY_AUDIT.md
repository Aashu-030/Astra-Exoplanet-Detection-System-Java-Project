# ASTRA ELYSIAN — Final Security Audit

- **SQL Injection Prevention**: All PostgreSQL queries in `astra-storage` and `AstraDesktopApp` telemetry use `PreparedStatement` or static `SELECT COUNT(*)` statements.
- **Credential Hygiene**: Database credentials are read from environment configuration (`DbConfig.fromEnvironment()`); no hardcoded production secrets are committed.
- **Input & File Handling**: FITS and CSV loaders validate headers and numeric bounds; screenshot export paths and user-supplied targets are sanitized.
- **Launcher Isolation**: `scripts/launch-astra.cmd` uses `setlocal` so `JAVA_HOME` and `PATH` updates stay scoped to the launched process.
