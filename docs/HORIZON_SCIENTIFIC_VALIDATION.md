# ASTRA Phase 6C: HORIZON Scientific Validation Report

## 1. Category A — Simplified Statistical Simulations (`1,000,000` Trials)
- **Execution**: `HorizonBenchmarkRunner` (`horizon-stat-1m`, `140 ms` on 16 logical cores).
- **Results**: Recall = **1.0000**, Precision = **0.9830**, FPR = **0.0173**, FNR = **0.0000**.

## 2. Category B — Full End-to-End Astronomical Pipeline (`1,000` Waveforms)
- **Execution**: `HorizonBenchmarkRunner` (`horizon-e2e-1000`, `62,101 ms`) running full limb-darkened transit injection, red noise, adaptive detrending, and Hybrid BLS+TLS search (`TLS >= 7.0`, `BLS >= 6.5`, advisory ML):
  - **Baseline (`RAPID_SCAN`)**: Recall = **0.9960**, Precision = **0.9940**
  - **Corrected Hybrid (`PRECISION_HYBRID`)**: Recall = **0.9920**, Precision = **0.9841**, FPR = **0.0160**, FNR = **0.0080**, Median Period Error = **0.0730%**.

## 3. Category C — Bayesian MCMC Characterization Audit (`100` Systems)
- **Execution**: `HorizonBenchmarkRunner` (`horizon-bayesian-100`, `149,482 ms`) with 4-chain Metropolis-within-Gibbs:
  - **Completed**: `100 / 100`
  - **Converged ($\hat{R} \le 1.15$, $\text{ESS} \ge 15$)**: **87.0%**
  - **Credible Interval Coverage ($R_p/R_*$)**: **96.0%**

## 4. Real Astronomical Target Benchmark (`100` Distinct Real Stellar Targets)
- **Execution**: `HorizonRealCohortBenchmark` (`870,292 ms`, 8 parallel MAST workers with rolling cache eviction):
  - **Attempted**: `100` distinct stars (including `TRAPPIST-1`, `55 Cnc`, `51 Peg`, `16 Cyg B`, `AU Mic`, `CoRoT-1/2/11/12/13/18/19/20/24`)
  - **Acquired & Analyzed**: **`75 / 100` (`75.0%`)**, `0` unsupported, `0` internal software errors
  - **Scientific Outcomes**: **`31`** detections, **`19`** marginal candidates, **`25`** non-detections; `NoObs=14`, `ExtFail=11`.
  - **Highlight**: `55 Cnc e` recovered at `P=0.7364 d` (`BLS=41.90`, `TLS=18.11`, `ML=0.850`).
