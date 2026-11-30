# ASTRA COSMOS / ELYSIAN — Scientific Validation Report

## 1. Transit Detection & Physical Modeling Pipeline
- **Reference Target**: `KIC 11904151` (`Kepler-10`), `4,070` valid epochs (`4,354` total frames), `4,058/4,070` preprocessed valid epochs (`p2p scatter = 49.6 ppm`).
- **Box Least Squares (BLS)**: `44,942` trial periods evaluated in `~710-773 ms`, recovering `P = 0.837725 d` (`SDE = 54.45`, depth `158.6 ppm`).
- **NASA Exoplanet Archive TAP Resolution**: `Kepler-10` (`R* = 1.065 +/- 0.009 R_sun`, `M* = 0.910 +/- 0.021 M_sun`, `Teff = 5708 +/- 28 K`).
- **Planetary Characterization**: `Rp = 1.463 (+0.018 / -0.018) R_earth`, `a = 0.01685 (+0.00013 / -0.00013) AU`, `Teq = 2188 (+17 / -16) K`.
- **Limb-Darkened Transit Fit & Vetting**: `Rp/R* = 0.01213 +/- 0.00023`, `b = 0.050 +/- 0.620`, `a/R* = 3.44`, `chi2_red = 1.387`, `Category = PLANETARY_INTERPRETATION_PLAUSIBLE` (`OE = 0.60 sigma`, `SecSNR = 2.50`, `Grazing = false`).

## 2. Multi-Observatory & Spectroscopy (COSMOS)
- **MAST Observatory Integration**: Live JWST, Hubble, TESS, and DSS2 metadata queries (`80` MAST observations retrieved for `WASP-39`) with FITS preview & `INFERNO` colormap rendering.
- **Spectroscopy (`ASTRA SPECTRA`)**: Transmission spectrum visualization (`WASP-39 b` JWST NIRSpec) with molecular band overlays (`H2O`, `CO2`, `SO2`, `CO`, `CH4`, `Na`, `K`).

## 3. Scientific Visualization Transparency
- Every 3D planetary render in `ASTRA ORBITAL` displays a persistent `SCIENTIFICALLY INFORMED ARTIST'S IMPRESSION — NOT DIRECT IMAGERY` badge and explicit parameter provenance (`Cataloged` / `Derived` / `Measured`).
