# ASTRA Phase 6B: Machine Learning Candidate Vetting Validation

## 1. Dataset & Leakage-Free Split
- **Source**: Genuine Kepler Q1-Q17 DR25 KOI catalog (`q1_q17_dr25_koi` via NASA Exoplanet Archive TAP), `7,995` downloaded KOIs filtered to `6,640` labeled `CONFIRMED` / `FALSE POSITIVE` dispositions.
- **Host-Star Grouped Split**: `GroupShuffleSplit(test_size=0.30, random_state=42)` grouped strictly by `kepid`:
  - **Training Set**: `4,661` KOIs across `4,045` unique stars.
  - **Held-Out Test Set**: `1,979` KOIs across `1,734` unique stars (zero star overlap).
- **Zero Leakage**: Excluded `kepid`, `koi_period`, `koi_disposition`, `koi_score`, and Robovetter false-positive flags (`koi_fpflag_*`).
- **Input Features (8)**: `model_snr`, `log10_depth_ppm`, `duration_hours`, `duration_ratio_vs_keplerian`, `teff_k`, `r_star_solar`, `logg`, `snr_per_sqrt_dur`.

## 2. Held-Out Evaluation Results
| Model | PR-AUC | ROC-AUC | F1 | Brier Score | Default Active |
|---|---:|---:|---:|---:|---|
| Rule-Based Baseline | 0.3173 | - | 0.5943 | 0.4542 | No |
| **RandomForest (`kepler-dr25-rf-v1`, 24 trees, depth 6)** | **0.8889** | **0.9316** | **0.8161** | **0.1107** | **Yes** |

## 3. Java-Native Runtime Inference
- Exported to `astra-core/src/main/resources/ml/kepler_dr25_rf.json` (34,975 bytes) and loaded natively by `MlCandidateVettingModel.loadBundledKeplerDr25Model()` with zero Python runtime dependency.
- Persisted to PostgreSQL `ml_vetting_models` table and displayed live in `PrecisionIntelligenceView`.
