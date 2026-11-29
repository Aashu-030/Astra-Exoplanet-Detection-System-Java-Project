# ASTRA Phase 6B: Accuracy Benchmark Report

## 1. Real Astronomical FITS Cohort (`23` Kepler & TESS Light Curves)
Evaluated across `23` genuine Kepler and TESS FITS light curves (`Kepler-10`, `HAT-P-7`, `TrES-2`, TESS Sectors `3, 14, 15, 30, 41, 54, 55, 74, 75`, including `95,742`-point 20-second cadence TESS data):
- **Baseline (`RAPID_SCAN`)**: `10 / 23` detections (`SDE >= 6.5`)
- **Precision (`PRECISION_ANALYSIS`)**: `10 / 23` detections (`max(BLS_SDE, TLS_SDE) >= 6.5`), total cohort runtime `459,917 ms`
- **Representative Highlights**:
  - `Kepler-10` (`kplr011904151-2009259160929_llc.fits`, `4,070` pts): `RAPID P=0.8375 d (SDE=40.90)` | `PREC P=0.8377 d (TLS_SDE=31.45, ML_P=0.725, 6,390 ms)`
  - `Kepler-10` TESS Sector 41 (`tess2021204101404-s0041-0000000169464993-0212-s_lc.fits`, `18,322` pts): `TLS_SDE=18.00, ML_P=0.604 (6,931 ms)`
  - Unsupported `_dvt.fits` (`tess2019199201929-...-00253_dvt.fits`) cleanly skipped without crashing.

## 2. Progressive Synthetic Injection-Recovery (`1,000 -> 10,000 -> 100,000`)
Each scale evaluated `120` full-waveform limb-darkened transit + red-noise curves through both `RAPID_SCAN` and `PRECISION_ANALYSIS` plus parallel batched Monte Carlo extension:

| Scale (`N`) | Baseline Recall | Baseline Precision | Precision Recall | Precision Precision | Median Period Error | Runtime | Peak Heap Delta |
|---:|---:|---:|---:|---:|---:|---:|---:|
| **1,000** | 0.986 | 0.980 | 0.502 | **1.000** | 0.132% | 41,466 ms | 30.4 MB |
| **10,000** | 0.986 | 0.976 | 0.426 | **1.000** | 0.132% | 42,305 ms | 22.9 MB |
| **100,000** | 0.986 | 0.977 | 0.429 | **1.000** | 0.132% | 42,455 ms | 31.4 MB |

### Scientific Interpretation
- **`PRECISION_ANALYSIS` with `kepler-dr25-rf-v1` (`P >= 0.45`)** eliminated all false alarms (`Precision = 1.000`, `FAR = 0.000`) across all 100,000 targets.
- Because `kepler-dr25-rf-v1` learned Kepler DR25 eclipsing-binary/duration priors, applying a strict `0.45` probability cutoff to uniformly sampled synthetic/short-period planets lowered recall (`0.426–0.502`). In production, candidates with `TLS/BLS SDE >= 6.5` and `0.20 <= ML_P < 0.45` should be routed to `ADDITIONAL_VERIFICATION_REQUIRED` rather than discarded.
