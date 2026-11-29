# ASTRA NEXUS User Guide

## 1. Launching ASTRA NEXUS
```cmd
set JAVA_HOME=C:\Program Files\Java\jdk-27.0.1.0.3
cd /d C:\astra
.\mvnw.cmd javafx:run -pl astra-desktop
```
Optional startup flags: `--sky-vision`, `--planet-explorer`, `--survey-intelligence`, `--research-archive`, `--offline-demo`.

## 2. Workspaces Overview (12 Integrated Modules)
1. **Dashboard**: Pipeline overview and quick launch.
2. **Data Explorer**: Inspect raw FITS/CSV light curves and observation metadata.
3. **Signal Processing**: Transit-preserving detrending, outlier masking, and segment diagnostics.
4. **Transit Detection**: Multi-core Box Least Squares (BLS) periodogram and phase-folded transit inspection.
5. **Planet Characterization**: Analytical + 20,000-sample Monte Carlo planetary radius, semi-major axis, and equilibrium temperature.
6. **Modeling & Vetting**: Mandel-Agol limb-darkened physical fit (`Rp/R*`, `b`, `a/R*`) with Pont et al. (2006) $\beta$-factor uncertainty scaling and odd-even / secondary-eclipse vetting.
7. **Results & Export**: Export CSV, JSON, and publication-grade **Scientific PDF Reports**.
8. **Sky Vision**: Load FITS/PNG/JPEG telescope images, inspect WCS footprints, match NASA Exoplanet Archive hosts, save fields to PostgreSQL, and export Sky Vision PDFs.
9. **Planet Explorer**: Browse/filter `6,470+` confirmed exoplanets, inspect sibling planets, and discover/analyze MAST observations.
10. **Survey Intelligence**: Select sky regions (or import from Sky Vision), discover observable stars, run bounded concurrent blind transit searches, retry individual failed targets, and export CSV/JSON/PDF.
11. **Research Archive**: Connect to PostgreSQL 16 (`127.0.0.1:5432`) to save, reopen, rename, duplicate, compare, export JSON/PDF, and manage analysis sessions, sky fields, surveys, candidates, and favorites.
12. **Settings**: Configure visualization options (symbols, reduced motion).

## 3. PostgreSQL Backup & Restore
- **Database Backup**:
  `"%USERPROFILE%\.astra\pg16\pgsql\bin\pg_dump.exe" -h 127.0.0.1 -U astra_app -Fc -f astra_backup.dump astra`
- **Portable Session Backup**: Use **Export JSON** inside **Research Archive** for human-readable single-session backups.
