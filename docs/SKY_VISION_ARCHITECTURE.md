# ASTRA Sky Vision Architecture (Phase 4F)

## 1. Overview
**ASTRA Sky Vision** adds an astrometric telescope-image exoplanet-host identification workspace to ASTRA while preserving strict module decoupling (`astra-core` ← `astra-astronomy` ← `astra-desktop`) and defense-in-depth security.

Sky Vision operates strictly in **Image Mode**: it identifies known exoplanet-hosting systems by astronomical sky position (`RA`, `Dec`) via World Coordinate System (WCS) projection and NASA Exoplanet Archive TAP spatial matching. It explicitly distinguishes positional catalog matches from independent transit discoveries, and provides direct handoff to NASA MAST time-series light curves for ASTRA's **Data Explorer & Transit Detection** pipeline.

---

## 2. Module Responsibilities

### `astra-core` (`org.astra.core.skyvision`)
Pure, immutable astrometric math and data models (zero JavaFX or network dependencies):
- **`SkyCoordinate`**: J2000 `(raDeg, decDeg)` with `[0, 360)` normalization, `[-90, 90]` clamping, and sexagesimal HMS/DMS formatting.
- **`PixelCoordinate`**: 0-based image pixel `(x, y)` aligned with FITS 1-based `(1.0, 1.0)` center convention and bounds checking.
- **`SipDistortion`**: Simple Imaging Polynomial (SIP) forward (`A/B`) and inverse (`AP/BP` or 2D fixed-point inversion) geometric distortion model.
- **`WcsSolution`**: Full FITS WCS projection engine supporting `TAN` (gnomonic), `TAN-SIP`, `SIN` (orthographic), and `ARC` (zenithal equidistant) projections, `CD` matrix rotation/skew, RA `0°/360°` wraparound handling, footprint computation (`SkyFootprint`), and Vincenty spherical angular separation.
- **`CatalogExoplanet`**, **`ExoplanetHostSystem`**, **`SkyVisionAnalysisResult`**: Immutable records grouping multiple planets per host star with explicit `Double.NaN` representation for missing catalog fields and full provenance/reference tracking.

### `astra-astronomy` (`org.astra.astronomy.skyvision` & `org.astra.astronomy.mast`)
- **`TelescopeImageReader`** & **`TelescopeImageData`**:
  - Ingests 2D FITS images (`nom-tam-fits`) and PNG/JPEG raster images (`ImageIO`).
  - Explicitly rejects Kepler/TESS light-curve FITS tables (including light curves with small `<= 32x32` `LIGHTCURVE` aperture masks) with actionable guidance to open them in the Light Curve Explorer.
  - Enforces bounded decoding (`MAX_IMAGE_FILE_BYTES = 100 MB`, `MAX_IMAGE_DIMENSION = 16,384 px`, `MAX_TOTAL_PIXELS = 64 MP`) and `SecurePathValidator` checks before allocating buffers.
  - Provides astronomical intensity stretches (`Asinh`, `Log`, `Sqrt`, `Linear`) and raw pixel inspection.
- **`FitsWcsExtractor`**: Parses `CTYPE`, `CRVAL`, `CRPIX`, `CD` / `CDELT+CROTA2` / `PC+CDELT`, `EQUINOX`, and SIP distortion coefficients, returning explicit diagnostics when WCS headers are missing or malformed.
- **`AstrometryNetClient`**: Consent-gated remote plate solving via `https://nova.astrometry.net/api/` (whitelisted in `SecureNetworkPolicy`), requiring explicit user consent (`userConsentedToRemoteUpload == true`) and user-provided or `ASTROMETRY_NET_API_KEY` credentials.
- **`SkyVisionCatalogClient`**: Spatial NASA Exoplanet Archive TAP querying (`pscomppars`) with RA `0°/360°` wraparound `OR` clauses and local TSV caching (`~/.astra/cache/skyvision_pscomppars_cache.tsv`) supporting thousands of confirmed exoplanet records.
- **`MastObservationFinder`**: Queries NASA MAST CAOM (`https://mast.stsci.edu/api/v0/invoke`) for Kepler/K2/TESS `timeseries` FITS products near a selected host star and downloads them securely via `SecureNetworkPolicy` and `SecurePathValidator`.

### `astra-desktop` (`org.astra.desktop.views.SkyVisionView`)
- **Left Panel**: Image upload & verified DSS2 Red quick-load fields, image metadata, WCS calibration status + consent-gated plate solving, display stretch/grid/declutter controls, and catalog search/cache sync controls.
- **Center Viewer**: Interactive `Canvas` with cursor-centered mouse-wheel zoom, click-drag pan, live pixel/intensity/`(RA, Dec)` readout, RA/Dec coordinate grid overlay, and selectable exoplanet-host reticles.
- **Right Panel**: Field match summary (or honest empty state), selectable host list, host-star & grouped planet cards with uncertainties and references, positional-match disclaimer, and NASA MAST light-curve search & handoff into ASTRA's Data Explorer.
