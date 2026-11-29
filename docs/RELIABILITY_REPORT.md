# ASTRA Phase 5D Reliability Engineering & Robustness Report

**Date**: 2026-11-29  
**Baseline Commit**: `c4f98ee` (Phase 5C)  
**Java Runtime**: JDK 27.0.1.0.3 (Java 21 release target) | PostgreSQL 16.6 (`127.0.0.1:5432`)

---

## 1. Executive Summary
Phase 5D investigated, reproduced, resolved, and regression-tested the failures observed in the Phase 5B wide-field Kepler-11 survey, hardened MAST observation discovery and FITS ingestion, introduced 11 explicit scientific/operational outcome classifications (`AnalysisOutcomeCategory`), calibrated correlated-noise physical parameter uncertainties, executed a 22-target real astronomical benchmark, and verified genuine multi-process PostgreSQL restart recovery.

- **Original Phase 5B Failure Count**: `5 / 8` targets failed (`62.5%` failure rate in the initial Kepler-11 survey).
- **Phase 5D 5-Target Regression Cohort**: **`5 / 5`** handled cleanly with **`0` internal software errors** (`4` yielded blind transit detections from cached/live MAST `_lc.fits` data; `1`, `kplr006462033`, cleanly classified as `EXTERNAL_SERVICE_UNAVAILABLE` / `NO_COMPATIBLE_OBSERVATIONS` when MAST CAOM timed out or lacked `_lc.fits`).
- **22-Target Real-Data Benchmark**: **`0` internal software errors (`0.0%`)**, `10` detections (`45.5%`), `2` valid non-detections (`9.1%`), and `10` external service/archive unavailability or missing-product outcomes (`45.5%`, driven by live MAST `Mast.Caom.Cone` timeouts).
- **Uncertainty Calibration**: Held-out empirical 1-sigma `Rp/R*` coverage improved from **`37.5%` (Phase 4C)** to **`75.0%`** (`meanBias = -0.000015`, `meanSigmaK = 0.003437`) via Pont et al. (2006) time-correlated red-noise $\beta$-factor scaling.

---

## 2. Root-Cause Analysis & Implemented Fixes

| Failure Target / Subsystem | Original Phase 5B Error | Root Cause | Implemented Fix |
|---|---|---|---|
| `169175441`, `169175314`, `169176157` | `request timed out` | Single-attempt MAST CAOM queries without backoff/jitter; HTTP/2 stalls | Added bounded retries with exponential backoff + jitter (`ThreadLocalRandom`), `HTTP 429/503` `Retry-After` handling, and `30s` cone timeout in `MastObservationFinder`. |
| `273231214` (Phase 5B) | `closed` (HTTP/2 stream reset on S3) | HTTP/2 GOAWAY mid-stream reset on `stpubdata.s3.us-east-1.amazonaws.com` | Switched download client to `HTTP_1_1` with atomic temp-file writes and FITS/gzip header magic (`SIMPLE  =` / `0x1F 0x8B`) verification. |
| `273231214` (Phase 5D 1st run) | `Required column 'PDCSAP_FLUX' not found` | `MastObservationFinder` matched `_dvt.fits` (Data Validation Time Series) as a light curve | Filtered out `_dvt.fits`, `_tp.fits`, `_targ.fits`, and `_cbv` in `MastObservationFinder`; added `SAP_FLUX`/`FLUX` fallback and `Unsupported FITS light-curve product` classification in `FitsLightCurveReader`. |
| `kplr006462033` | `No compatible ... FITS observations` | CAOM listed non-`_lc.fits` metadata/product without SPOC light curve | Distinguished `NO_COMPATIBLE_OBSERVATIONS` & `UNSUPPORTED_OBSERVATION_PRODUCT` in `AnalysisOutcomeCategory` and `SurveyTargetOutcome`. |
| Ambiguous `FAILED` bucket | All errors grouped as `FAILED` | No distinction between non-detection, network timeout, unsuitable FITS, and code bugs | Added 11-state `AnalysisOutcomeCategory` (`DETECTION_CANDIDATE`, `NO_SIGNIFICANT_DETECTION`, `ADDITIONAL_VERIFICATION_REQUIRED`, `SIGNIFICANT_FALSE_POSITIVE_WARNING`, `NO_COMPATIBLE_OBSERVATIONS`, `INSUFFICIENT_OBSERVATION_COVERAGE`, `UNSUPPORTED_OBSERVATION_PRODUCT`, `EXTERNAL_SERVICE_UNAVAILABLE`, `INVALID_INPUT`, `CANCELLED`, `INTERNAL_SOFTWARE_ERROR`). |

---

## 3. Original Five-Target Regression Results

| Target | Original Phase 5B Outcome | Phase 5D Final Outcome | Source Used | Obs | Peak Period / SDE |
|---|---|---|---|---|---|
| `169175441` | `FAILED` (`request timed out`) | `DETECTION_CANDIDATE` | `CACHED_MAST_FITS` | 2 | `P = 0.4787 d`, `SDE = 77.49` |
| `169175314` | `FAILED` (`request timed out`) | `DETECTION_CANDIDATE` (also succeeded live in 1st run at `SDE = 8.07`) | `CACHED_MAST_FITS` | 2 | `P = 0.3435 d`, `SDE = 8.07` |
| `169176157` | `FAILED` (`request timed out`) | `DETECTION_CANDIDATE` | `CACHED_MAST_FITS` | 2 | `P = 0.4824 d`, `SDE = 5.85` |
| `273231214` | `FAILED` (`closed` / `_dvt.fits`) | `DETECTION_CANDIDATE` (`_dvt.fits` filtered, `_lc.fits` analyzed) | `CACHED_MAST_FITS` | 1 | `P = 4.8981 d`, `SDE = 5.76` |
| `kplr006462033` | `FAILED` (`No compatible FITS`) | `EXTERNAL_SERVICE_UNAVAILABLE` (MAST timeout; `NO_COMPATIBLE_OBSERVATIONS` when CAOM responds) | `LIVE_MAST` | 0 | `—` |

**Before / After Kepler-11 Cohort Summary**:
- **Phase 5B Initial Run (8 targets)**: `1` detection (`12.5%`), `2` non-detections (`25.0%`), `5` failures (`62.5%`).
- **Phase 5D Hardened Regression + Field Controls (8 Kepler-11 field stars)**: `5` detections (`169175441`, `169175314`, `169176157`, `273231214`, `169464993`), `2` valid non-detections (`169175503`, `169465142`), `1` external timeout (`kplr006462033`), **`0` internal software errors**.

---

## 4. Expanded 22-Target Real Astronomical Benchmark

Executed via `Phase5DBenchmarkAndRegressionTest` (blind BLS search, no period injection):

- **Total Targets**: `22` (Kepler, K2, TESS: rocky, giant, multi-planet, shallow, EBs, field controls, and 5-target regression cohort)
- **Internal Software Errors**: **`0 / 22` (`0.0%`)**
- **Detections**: **`10 / 22` (`45.5%`)** — including `Kepler-10` (`P = 0.8377 d`, `SDE = 51.59`), `HAT-P-7` (`P = 2.2058 d`, `SDE = 13.94`), `TrES-2` (`P = 2.4676 d`, `SDE = 15.33`), `LHS 1140` (live TESS, `P = 14.3472 d`, `SDE = 17.36`, `SIGNIFICANT_FALSE_POSITIVE_WARNING`), `Kepler-186` (live, `P = 0.3179 d`, `SDE = 6.24`, `ADDITIONAL_VERIFICATION_REQUIRED`), `169464993` (`P = 0.3079 d`, `SDE = 14.81`), and the 4 recovered TESS regression targets.
- **Valid Scientific Non-Detections**: **`2 / 22` (`9.1%`)** — `169175503` and `169465142` (`NO_SIGNIFICANT_DETECTION`).
- **External Service Unavailable / No Compatible Obs**: **`10 / 22` (`45.5%`)** — `9` live MAST `Mast.Caom.Cone` timeouts (`kplr006462033`, `Kepler-11`, `Kepler-90`, `K2-18`, `TOI-270`, `WASP-18`, `Kepler-78`, `KIC 10661783`, `KIC 9851944`) and `1` `NO_COMPATIBLE_OBSERVATIONS` (`GJ 1214`).
- **Experimental TessCut Live Check**: External `mast.stsci.edu/tesscut/api/v0/astrocut` returned `HTTP 404` for `(297.115095, 41.909140)` during this run; `TessCubeAperturePhotometry` remains explicitly tagged `EXPERIMENTAL_TPF_APERTURE_PHOTOMETRY`.

---

## 5. Uncertainty Calibration Results (`Phase5DUncertaintyCalibrationTest`)

Added Pont et al. (2006) time-averaging correlated red-noise $\beta$-factor (`computeCorrelatedNoiseBetaFactor`, bin sizes `2..16`) and Tikhonov singular-matrix guard in `PhysicalTransitFitter`:
- **Calibration Cohort (`N = 16`, AR(1) red noise + white noise, `b = 0.15..0.60`)**:
  - Empirical 1-sigma `Rp/R*` coverage: **`75.0%`**
  - Mean bias: `+0.000498` | Mean `sigma(Rp/R*)`: `0.003220`
- **Held-Out Validation Cohort (`N = 16`, independent seed)**:
  - Empirical 1-sigma `Rp/R*` coverage: **`75.0%`** (up from **`37.5%`** in Phase 4C)
  - Mean bias: `-0.000015` | Mean `sigma(Rp/R*)`: `0.003437`
- **Transparent Limitation**: Local Fisher-matrix intervals with $\beta$-scaling remain symmetric around the MAP optimum and can still under-cover strongly non-Gaussian grazing (`b > 0.8`) or low-SNR posteriors.

---

## 6. Database Reliability & Genuine Restart Recovery (`Phase5DDatabaseRecoveryTest`)
- **Multi-Process JVM Restart**: Child Process 1 saved a real `KIC 11904151` session and exited; Child Process 2 launched cleanly, reloaded the session from PostgreSQL 16 (`127.0.0.1:5432`), and verified exact numerical values (`P = 0.837725 d`, `SDE = 54.45`, `4058` epochs) and SHA-256 cached FITS integrity.
- **Concurrent Writes & Corrupted Cache Detection**: 3-thread concurrent `AstraRepository.saveAnalysisSession` completed `6/6` writes without deadlock; 1-byte cache corruption was caught by `ManagedFileCacheService.verifyFileIntegrity(...)`.

---

## 7. Remaining Release Blockers & Limitations
1. **External MAST `Mast.Caom.Cone` Latency**: Live MAST cone queries frequently exceed 20–30s under upstream archive load, causing `EXTERNAL_SERVICE_UNAVAILABLE` outcomes on uncached targets.
2. **Live `TessCut` Cutout Coverage**: Upstream `TessCut` returned `HTTP 404` on the tested coordinate; TPF aperture photometry remains `EXPERIMENTAL_TPF_APERTURE_PHOTOMETRY`.
3. **PostgreSQL Process Lifecycle**: Local PostgreSQL 16 runs as a user-space daemon (`%USERPROFILE%\.astra\pg16`) rather than an OS service; ASTRA degrades gracefully to offline mode if stopped.
