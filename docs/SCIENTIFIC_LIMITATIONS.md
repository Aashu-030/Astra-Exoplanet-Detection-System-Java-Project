# ASTRA 1.0.0 — Scientific Methodology & Limitations

## 1. Verified Scientific Methodology
- **Photometric Ingestion & Preprocessing**: `FitsLightCurveReader` parses NASA Kepler/TESS FITS light curves (`PDCSAP_FLUX` / `SAP_FLUX`), masks NaN/Inf and bad quality flags, removes outliers, and detrends stellar variability while preserving transit dips.
- **Transit Search**: `BoxLeastSquaresAnalyzer` (and `HybridTransitDetector` with `TransitLeastSquaresAnalyzer`) evaluates trial orbital periods and durations, returning ranked candidates with harmonic classification.
- **Physical Modeling & Characterization**: `PhysicalTransitFitter` fits limb-darkened transit geometry ($R_p/R_*$, $b$, $a/R_*$, $T_0$), `NasaExoplanetTapClient` resolves host star parameters ($R_*$, $M_*$, $T_{\text{eff}}$), and `PlanetaryCharacterizationEngine` propagates uncertainties via Monte Carlo sampling.
- **Vetting**: `TransitVettingEngine` evaluates odd-even transit depth consistency, secondary eclipse SNR, and grazing geometry.

## 2. Explicit Scientific Limitations
1. **Formal Uncertainties**: Local Fisher matrix ($J^T W J$) parameter errors are formal estimates and not fully calibrated against correlated red noise unless Bayesian MCMC is executed.
2. **3D Visualization**: All `ASTRA ORBITAL` planetary surfaces and atmospheric layers are deterministic procedural artist impressions (`SCIENTIFICALLY INFORMED ARTIST'S IMPRESSION — NOT DIRECT IMAGERY`).
3. **Spectroscopy Provenance**: Built-in `WASP-39 b`, `K2-18 b`, `TRAPPIST-1 b`, and `HIP 65426 b` spectra are explicitly labeled `PUBLISHED LITERATURE SUMMARY` (curated digitized reference points); full-resolution native arrays require loading local/MAST 1D `x1d` FITS files.
4. **JavaFX 3D Rendering**: Uses fixed-function `PhongMaterial` (no custom GLSL shaders); atmospheric scattering is approximated via controlled translucent shells.
5. **Catalog Expansion**: `HORIZON` currently holds `10,433,310` committed unique stellar sources (`3.80 GiB` DB) with a configured expansion ceiling of `50,000,000`; reaching 50M (`~18.2 GiB` projected) requires reallocating the internal `9 GiB` DB sub-budget within the `25 GiB` overall ceiling.
6. **100-Product JWST/Hubble Validation**: Live MAST discovery (`80` observations for `WASP-39`) and FITS image inspection are verified, but a 100-product native JWST/Hubble FITS batch validation campaign remains outside this release scope.
