# ASTRA SPECTRA & Validation Summary

- **Engine**: `org.astra.astronomy.spectra.SpectraArchiveService` & `SpectraWorkspaceView`
- **Categories**: Transmission (`(Rp/R*)^2`), Emission/Eclipse (`Fp/F*`), Direct-Imaging SED, and 1D FITS (`x1d`) Stellar/Exoplanet Spectra.
- **Molecular Evidence Classification**: Distinguishes `PUBLISHED_DETECTION`, `TENTATIVE_INTERPRETATION`, `MODEL_DEPENDENT_RETRIEVAL`, `UPPER_LIMIT`, `NON_DETECTION`, `THEORETICAL_REFERENCE`, and `USER_HYPOTHESIS`. Band overlap alone never establishes molecular presence.
- **Validation**: Verified via `CosmosPhase6ETest` (offline search, target resolution, category separation, SSRF allowlist) and `Phase6DGraphicsAndOfflineBenchTest`.
