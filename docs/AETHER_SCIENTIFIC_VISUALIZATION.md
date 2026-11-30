# ASTRA PHASE 6G: AETHER — Scientific Visualization & Provenance Corrections

## 1. Phase-Folded Light Curves (`TransitDetectionView`)
- **Previous Defect**: Individual phase-folded observations were connected by a `LineChart` stroke into a misleading vertical zigzag wall.
- **AETHER Fix**: Individual phase-folded observations are rendered as translucent scatter points (`-fx-stroke: transparent`), overlaid with 32-bin phase-binned mean markers and the crisp BLS Box Model line.

## 2. BLS Periodograms (`TransitDetectionView`)
- **Previous Defect**: Discrete BLS candidate peaks were connected by straight polygonal line segments across the periodogram.
- **AETHER Fix**: The continuous evaluated BLS SDE spectrum remains a peak-preserving line, while discrete candidate peaks are rendered as standalone circular markers (`-fx-stroke: transparent`) with rank/period/SDE/depth/harmonic tooltips.

## 3. SPECTRA Plotting & Honest Provenance (`SpectraWorkspaceView` + `SpectraArchiveService`)
- **Data Provenance Audit**: Verified that built-in `WASP-39 b` (17 pts JWST, 9 pts HST), `K2-18 b` (11 pts), `TRAPPIST-1 b` (1 pt), and `HIP 65426 b` (6 pts) are **Curated Digitized Literature Summary Points**, not full-resolution native MAST `x1d` arrays. Both `SpectraArchiveService` and `SpectraWorkspaceView` now explicitly label them `PUBLISHED LITERATURE SUMMARY` vs `NATIVE 1D FITS (x1d)`.
- **Scientific Error-Bar Plotter**: Replaced `LineChart` with a dedicated `Canvas` spectral plotter drawing measured points with explicit vertical `±1σ` error bars and caps, default `Points + Error Bars` mode (no arbitrary connecting lines), optional `Points + Guide Line`, shaded vertical theoretical molecular reference bands cleanly separated from published findings, Planck blackbody overlay, scroll zoom, and honest unavailable-target banners.
