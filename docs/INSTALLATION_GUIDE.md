# ASTRA 1.0.0 — Installation Guide (Windows)

## 1. Packaged Standalone Application (Recommended — No Java or Maven Required)
1. Locate the packaged Windows application image at:
   ```text
   C:\astra\dist\ASTRA\ASTRA.exe
   ```
   (or extract the portable archive `C:\astra\dist\ASTRA-1.0.0-windows-portable.zip` to any folder).
2. Double-click **`ASTRA.exe`** to launch ASTRA directly with its bundled Java 27 + JavaFX 21 runtime.
3. No `JAVA_HOME`, Maven, or system-wide Java installation is required.

## 2. Development Launch (From Repository Root)
```cmd
cd /d C:\astra
launch-astra.cmd
```

## 3. PostgreSQL Optional Connection
- ASTRA works immediately in **offline / cached catalog mode** (`6,470` confirmed exoplanets + bundled Kepler-10 / Kepler-90 datasets) even without PostgreSQL.
- To connect to an existing PostgreSQL 16 database (`10,433,310+` indexed HORIZON stars), configure `%USERPROFILE%\.astra\db.properties` or environment variables (`ASTRA_DB_URL`, `ASTRA_DB_USER`, `ASTRA_DB_PASSWORD`) per `docs/DATABASE_DEPLOYMENT_GUIDE.md`.
