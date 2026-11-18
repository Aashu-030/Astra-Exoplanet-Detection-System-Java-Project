# ASTRA Sky Vision Scientific Validation Report (Phase 4F)

## 1. Validation Scope
Sky Vision was validated across controlled mathematical/synthetic fixtures and **three distinct real astronomical FITS images** retrieved from NASA SkyView (DSS2 Red, J2000 `RA---TAN` / `DEC--TAN` WCS headers) matched live against the **NASA Exoplanet Archive TAP service** (`pscomppars`).

---

## 2. Automated Test Suites

### `WcsSolutionTest` (`astra-core`) — 4 / 4 Passed
- **`tanRoundTripWithRotation`**: Verified `pixelToSky` → `skyToPixel` round-trip accuracy `< 1e-6 px` across a `37.5°` rotated `CD` matrix.
- **`handlesRaZeroWraparoundSeamlessly`**: Verified `SkyFootprint.crossesRaZero()` and seamless `skyToPixel` projection across the `RA = 360° / 0°` boundary (`CRVAL1 = 359.95°`, target `RA = 0.01°`).
- **`sipDistortionForwardAndInverseRoundTrip`**: Verified `TAN-SIP` polynomial forward and iterative inverse distortion `< 1e-4 px`.
- **`rejectsDegenerateMatrixAndOppositeHemisphere`**: Verified explicit `IllegalArgumentException` on singular `CD` matrices and opposite-hemisphere projections.

### `SkyVisionValidationTest` (`astra-astronomy`) — 6 / 6 Passed
1. **Real Field 1 — `kepler10_dss2_red.fits` (512×512 px, DSS2 Red, 0.5° FOV)**:
   - WCS extracted cleanly (`FITS_WCS_HEADER`, `RA---TAN / DEC--TAN`).
   - Live NASA TAP query matched **`Kepler-10`** inside image bounds at `px (255.5, 255.5)` within `< 3 px` tolerance, grouping `Kepler-10 b` and `Kepler-10 c`.
2. **Real Field 2 — `hatp7_dss2_red.fits` (512×512 px, DSS2 Red, 0.5° FOV)**:
   - WCS extracted cleanly; live NASA TAP query matched **`HAT-P-7`** inside image bounds.
3. **Real Field 3 — `kepler11_field_dss2_red.fits` (600×600 px, DSS2 Red, 1.5° × 1.5° wide field)**:
   - WCS extracted cleanly (`9.000 "/px`).
   - Live NASA TAP query matched **31 exoplanet-hosting systems (49 confirmed exoplanets)** in the field, including **`Kepler-11`** with all **6 confirmed planets (`b`–`g`)** grouped under one host system.
4. **Empty Sky Region (`empty_pole.fits`)**:
   - Controlled synthetic FITS near the South Celestial Pole (`Dec = -89.95°`, `0.05°` FOV) returned `0` matched systems and `0` planets (honest empty state).
5. **Missing WCS, Light-Curve Table Rejection & Remote Consent Gate**:
   - FITS without WCS (`no_wcs.fits`) and PNG without WCS flagged `hasValidWcs() == false` and threw `IllegalStateException` on identification.
   - `AstrometryNetClient` threw `SecurityException` when `userConsentedToRemoteUpload == false`.
   - Kepler light-curve FITS (`kplr011904151-2009259160929_llc.fits`, which contains a `LIGHTCURVE` table and an `8x9` aperture mask) was explicitly rejected by `TelescopeImageReader` with an actionable error directing the user to Data Explorer.
6. **RA Boundary Spatial Query**:
   - Verified `SkyVisionCatalogClient.buildSpatialWhereClause` generates `(ra >= ... or ra <= ...)` when `crossesRaZero == true`.

---

## 3. Live JavaFX UI Verification
- Executed `AstraDesktopApp` with `--capture-skyvision=C:\astra\docs\screenshots\09_sky_vision.png` on `kepler11_field_dss2_red.fits`.
- Visually inspected `docs/screenshots/09_sky_vision.png`: verified DSS2 Red starfield rendering with `Asinh` stretch, cyan RA/Dec grid overlay, decluttered green host markers, highlighted amber `Kepler-11 (6)` marker, 31-system results list, and host/planet detail cards with citations and positional-match disclaimer.
