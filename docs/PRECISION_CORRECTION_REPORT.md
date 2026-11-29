# ASTRA Phase 6C: Precision Recall Regression Diagnosis & Correction Report

## 1. Stage-by-Stage Retention Diagnosis
In Phase 6B, the Precision engine reported `42.9%` recall vs. `98.6%` baseline recall. Instrumenting `StageRetentionDiagnostic` across 200 targets (`100` planted limb-darkened transits + `100` null controls) revealed the exact retention at each stage:

| Pipeline Stage | True Positives (`N=100`) | False Positives (`N=100`) | Finding |
|---|---:|---:|---|
| 1. Baseline Pre + BLS (`SDE >= 6.5`) | 98 (98.0%) | 0 | Validated baseline |
| 2. Adaptive Pre + BLS (`SDE >= 6.5`) | 97 (97.0%) | - | Minimal detrending loss (-1%) |
| 3. Adaptive Pre + TLS (`SDE >= 5.5`) | 99 (99.0%) | 2 | TLS recovers 99% but needs independent SDE calibration |
| 4. Hybrid BLS+TLS (no ML gate) | 97 (97.0%) | 0 | High recall & 0 FP |
| **5. Hybrid BLS+TLS + `ML >= 0.45` hard gate** | **62 (62.0%)** | **0** | **Root cause: -35% to -55% recall loss from ML hard rejection** |

## 2. Root Causes Identified
1. **ML Hard Rejection Gate**: `kepler-dr25-rf-v1` was trained on Kepler DR25 KOIs (where deep short-period transits often correspond to eclipsing binaries) and applied as a mandatory rejection gate (`ML_P >= 0.45`), discarding 35–56% of genuine synthetic planets.
2. **Unmatched TLS Threshold & Narrow `star == null` Duration Bounds**: TLS has wider `MAD(SR)` on short baselines and clipped `maxQ` on giant/F-star transits (e.g., `HAT-P-7`) when `star == null`.

## 3. Resolution (`HybridTransitDetector`)
- **ML Vetting Converted to Advisory Ranking**: Strong signals (`BLS_SDE >= 6.5` or `TLS_SDE >= 7.0`) are never discarded by ML; low ML scores route candidates to `ADDITIONAL_VERIFICATION_REQUIRED`.
- **Independent Threshold Calibration**: `CALIBRATED_BLS_SDE_THRESHOLD = 6.5`, `CALIBRATED_TLS_SDE_THRESHOLD = 7.0`, marginal verification floor `5.5`, wider `maxQ = 2.60 * expectedQ` when `star == null`.
- **Quality Gate Result (`N=500` held-out waveforms)**:
  - **Baseline (`RAPID_SCAN`)**: Recall = **99.60%**, Precision = **99.60%** (`TP=249, FP=1, FN=1, TN=249`)
  - **Corrected Hybrid (`PRECISION_ANALYSIS`)**: Recall = **99.20%**, Precision = **96.50%** at `TLS >= 6.6`; and on **1,000 full-pipeline E2E** (`HorizonBenchmarkRunner`) with `TLS >= 7.0`: Recall = **99.20%**, Precision = **98.41%**, FPR = **1.60%**, FNR = **0.80%**, Median Period Error = **0.0730%**.
