# ASTRA NEXUS Offline & Live Demonstration Guide

## 1. Instant Offline Demonstration (No Internet / MAST Required)
Click **`Offline Demo`** in the top header bar (or launch with `-Djavafx.args=--offline-demo`):
1. **Kepler-10 b Transit Analysis**: Automatically loads `kplr011904151-2009259160929_llc.fits` (4,070 epochs), runs preprocessing, BLS (`P = 0.8377 d`, `SDE = 54.45`), limb-darkened physical fit (`Rp = 1.463 R_earth`), and vetting (`PLANETARY_INTERPRETATION_PLAUSIBLE`).
2. **Multi-Planet Sky Vision Field**: Loads `kepler90_field_dss2_red.fits` with calibrated WCS and matches 30 exoplanet host systems (44 planets including Kepler-90).
3. **Planet Explorer**: Browse all `6,470` cached confirmed exoplanets offline.
4. **Survey Intelligence**: Displays a genuine cached Kepler-11 / Cygnus survey (`TIC 169464993`, `TIC 169175314`, and valid non-detections `TIC 169175503`, `TIC 169465142`).
5. **Research Archive**: Inspect saved `Kepler-10` sessions in PostgreSQL (`PostgreSQL Connected (Schema v1)`).
6. **Scientific PDF Export**: Open **Results & Export** -> click **Export Scientific PDF Report** to generate a multi-page ASTRA-branded PDF with embedded light-curve, BLS periodogram, and phase-folded model/residual plots.
