# ASTRA 1.0.0 — Scientific Methodology

1. **Data Ingestion & Preprocessing**: Ingests NASA Kepler/TESS FITS light curves (`PDCSAP_FLUX` / `SAP_FLUX`), masks NaN/Inf and bad quality cadences, removes outliers, and detrends stellar variability while preserving narrow transit dips.
2. **Transit Period Search**: Evaluates trial orbital periods and durations using Box Least Squares (BLS) and optional Transit Least Squares (TLS), ranking primary candidates and classifying integer harmonics/aliases.
3. **Physical Modeling & Characterization**: Fits limb-darkened transit parameters ($R_p/R_*$, $b$, $a/R_*$, $T_0$) via multi-start optimization, resolves stellar properties ($R_*$, $M_*$, $T_{\text{eff}}$) via NASA Exoplanet Archive TAP, and propagates planetary radius, semi-major axis, and equilibrium temperature via Monte Carlo sampling.
4. **Candidate Vetting**: Performs odd-even transit depth consistency, secondary eclipse SNR, and grazing checks (`PLANETARY_INTERPRETATION_PLAUSIBLE` vs false-positive flags).
5. **Multi-Observatory & Spectroscopy**: Queries MAST (JWST, Hubble, TESS, Kepler, DSS2) for compatible public observations, inspects 2D calibrated FITS imagery, and plots transmission/emission/1D `x1d` spectra with reported `±1σ` uncertainties.
