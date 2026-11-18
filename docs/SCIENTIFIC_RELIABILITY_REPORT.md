# ASTRA Phase 4C: Scientific Reliability, Independent Validation & Robustness Report

**Software Version**: `ASTRA 1.0.0-SNAPSHOT` (Java 21 target on Oracle JDK `27.0.1.0.3`, Maven Wrapper `3.9.9`)  
**Benchmark Suite**: `org.astra.validation.Phase4CReliabilityBenchmarkTest` & `org.astra.validation.vetting.TransitModelingAndVettingValidationTest`  
**Raw Data & Plots**: `C:\astra\docs\benchmarks\` (`phase4c_negative_controls.csv`, `phase4c_injection_recovery.csv`, `phase4c_negative_controls_sde.png`, `phase4c_parameter_accuracy.png`)

---

## 1. Executive Summary

Phase 4C evaluates the statistical reliability, numerical accuracy, and false-positive vetting robustness of ASTRA's Java-native transit detection (`BoxLeastSquaresAnalyzer`), limb-darkened physical modeling (`LimbDarkenedTransitModel`, `PhysicalTransitFitter`), and vetting (`TransitVettingEngine`) pipelines across:
- **1,000 null negative-control realizations** ($500$ Gaussian white noise + $500$ correlated $\text{AR}(1)$ red noise).
- **64 controlled end-to-end injection-recovery & false-positive vetting runs** across $8$ astrophysical scenarios.
- **Independent Python/NumPy 4,001-node Simpson numerical reference cross-checks**.
- **3 authentic NASA Kepler exoplanet systems** (`Kepler-10 b`, `HAT-P-7 b`, `TrES-2 b`).

---

## 2. Independent Physical Transit Model Validation

### 2.1 Reference Software & Environment Note
- **Isolated Python Environment**: `C:\astra\.venv-validation` (Python `3.14.6`, `numpy==2.5.5`, `astropy==8.0.3`, `matplotlib==3.11.2`).
- **External `batman-package` Note**: `batman-package==2.5.2` has no prebuilt binary wheel for Python 3.14 on Windows AMD64 and requires Microsoft Visual C++ 14.0 Build Tools to compile C extensions from source. Per project policy (no unapproved C-extension compilation or system-wide toolchain installation), independent verification was performed against our separately implemented Python/NumPy 4,001-node composite Simpson radial integrator + 51-node temporal Simpson exposure integrator (`astra-validation/scripts/mandel_agol_reference.py`).

### 2.2 Numerical Accuracy Results
| Validation Regime | Parameters | Max Discrepancy (ASTRA vs. Python Simpson) |
| :--- | :--- | :--- |
| **Instantaneous Occultation $F(z, p, u_1, u_2)$** | $p = 0.125, u_1 = 0.40, u_2 = 0.26$, $z \in [0.0, 1.20]$ (including contact boundaries) | **$0.1514\text{ ppm}$** |
| **Finite-Exposure Integrated Curve $\bar{F}(t_i)$** | $\Delta t_{\text{exp}} = 1625.35\text{ s}$ ($27.09\text{ min}$), $P = 2.4706\text{ d}$, $a/R_* = 7.60, b = 0.85$ | **$0.3017\text{ ppm}$** |

---

## 3. Null False-Alarm Calibration (1,000 Negative Controls)

Executed $1,000$ transit-free realizations ($N = 500$ cadences, $10.2\text{ d}$ baseline, $\sigma = 80\text{ ppm}$, $1,516$ trial periods per realization):

| Null Noise Regime | Trials ($N$) | Mean $\max(\text{SDE})$ | Max $\max(\text{SDE})$ | False Alarms ($\text{SDE} \ge 6.5$) | False Alarms ($\text{SDE} \ge 7.0$) | 95% Clopper–Pearson Upper Bound ($\text{SDE} \ge 7.0$) |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Gaussian White Noise** | $500$ | $3.97$ | $6.54$ | $1 / 500$ ($0.20\%$) | **$0 / 500$ ($0.00\%$)** | **$< 0.597\%$** |
| **Correlated $\text{AR}(1)$ Red Noise ($\alpha = 0.65$)** | $500$ | $3.66$ | $6.63$ | $1 / 500$ ($0.20\%$) | **$0 / 500$ ($0.00\%$)** | **$< 0.597\%$** |
| **Combined Null Total** | **$1,000$** | $3.82$ | $6.63$ | $2 / 1,000$ ($0.20\%$) | **$0 / 1,000$ ($0.00\%$)** | **$< 0.299\%$** |

![Phase 4C 1,000-Trial Null False-Alarm Distribution](benchmarks/phase4c_negative_controls_sde.png)

---

## 4. Detection, Vetting Confusion Matrix & Parameter Accuracy (64 Runs)

Executed $8$ independent seeds across $8$ controlled scenarios ($N = 900$ cadences, $18.4\text{ d}$ baseline, $\sigma = 80\text{ ppm}$, Kepler $27.09\text{-min}$ active exposure):

### 4.1 Confusion Matrix (Planetary Controls vs. Eclipsing Binaries)
- **Planetary BLS Detection Recall**: **$40 / 40$ ($100.0\%$)**, 95% CI $[91.2\%, 100.0\%]$.
- **Eclipsing Binary False-Positive Recall**: **$24 / 24$ ($100.0\%$)**, 95% CI $[86.2\%, 100.0\%]$.
- **Planetary False-Positive Warning Rate**: **$0 / 40$ ($0.0\%$)**, 95% CI $[0.0\%, 7.2\%]$.

| Scenario | $N$ | $R_p/R_*$ Rel. Bias | $R_p/R_*$ RMS | $b$ Bias | $b$ RMS | ASTRA Vetting Classification |
| :--- | :---: | :---: | :---: | :---: | :---: | :--- |
| `SHALLOW_150PPM` ($R_p/R_*=0.01225$) | $8$ | $+1.58\%$ | $3.11\%$ | $+0.023$ | $0.138$ | $8/8$ `PLANETARY_INTERPRETATION_PLAUSIBLE` |
| `SHALLOW_250PPM` ($R_p/R_*=0.01581$) | $8$ | $+0.77\%$ | $2.96\%$ | $-0.027$ | $0.120$ | $8/8$ `PLANETARY_INTERPRETATION_PLAUSIBLE` |
| `HOT_JUPITER_CENTRAL` ($b=0.25$) | $8$ | $-1.60\%$ | $0.18\%$ | $-0.143$ | $0.019$ | $8/8$ `PLANETARY_INTERPRETATION_PLAUSIBLE` |
| `HOT_JUPITER_GRAZING` ($b=0.84$) | $8$ | $+1.17\%$ | $0.24\%$ | $+0.004$ | $0.001$ | $8/8$ `ADDITIONAL_VERIFICATION_REQUIRED` |
| `HOT_JUPITER_REDNOISE` ($\alpha=0.50$) | $8$ | $+0.85\%$ | $2.44\%$ | $+0.063$ | $0.188$ | $8/8$ `PLANETARY_INTERPRETATION_PLAUSIBLE` |
| `EB_ODD_EVEN` ($1.2\%$ vs $0.5\%$) | $8$ | — | — | — | — | $8/8$ `SIGNIFICANT_FALSE_POSITIVE_WARNING` |
| `EB_SECONDARY` ($1800\text{ ppm}$ at $\phi=0.5$) | $8$ | — | — | — | — | $8/8$ `SIGNIFICANT_FALSE_POSITIVE_WARNING` |
| `EB_LARGE_COMPANION` ($R_p/R_*=0.32$) | $8$ | $-0.78\%$ | $0.42\%$ | $-0.045$ | $0.020$ | $8/8$ `SIGNIFICANT_FALSE_POSITIVE_WARNING` |

![Phase 4C Physical Parameter Recovery Accuracy](benchmarks/phase4c_parameter_accuracy.png)

### 4.2 Uncertainty Coverage Audit (Critical Finding)
Across the $32$ white-noise planetary injection-recovery runs, the mean $R_p/R_*$ relative bias is **$+0.478\%$**, and the formal $1\sigma$ Fisher-matrix ($J^T W J$) uncertainty interval covers the true injected $R_p/R_*$ in **$12 / 32$ ($37.5\%$)** of runs (below the nominal $68.3\%$ Gaussian expectation).
- **Root Cause**: The local finite-difference Fisher matrix ($J^T W J$) evaluated at a coordinate-search optimum is a **local quadratic approximation**, not a full Bayesian posterior. When $(R_p/R_*, b, a/R_*)$ are strongly correlated ($\rho(R_p/R_*, b) \approx +0.96$) and $(u_1, u_2)$ are held near priors, the local Hessian underestimates the true marginalized posterior width. Users must treat formal optimizer uncertainties as lower bounds; full MCMC/nested-sampling posterior estimation is deferred to future work.

---

## 5. Real Astronomical Validation & Known Limitations

1. **`Kepler-10 b` (`KIC 11904151`, Q2, SHA-256 `1C944C17...`)**:
   - Physical fit: $R_p = 1.412 \pm 0.021\,R_\oplus$ (catalog $1.470\,R_\oplus$), $b = 0.065 \pm 0.368$ (`WEAKLY_CONSTRAINED`), $Z_{\text{OE}} = 0.45\sigma$, `PLANETARY_INTERPRETATION_PLAUSIBLE`.
2. **`HAT-P-7 b` (`KIC 10666592`, Q0, SHA-256 `76FD5040...`)**:
   - Physical fit: $R_p = 16.992 \pm 2.380\,R_\oplus$ ($1.519\,R_J$, catalog $16.926\,R_\oplus$), $b = 0.532 \pm 0.030$, $i = 82.41^\circ \pm 0.45^\circ$, $Z_{\text{OE}} = 0.01\sigma$, phase-$0.50$ planetary occultation $102.0 \pm 10.4\text{ ppm}$ ($\le 265\text{ ppm}$ planetary budget), `PLANETARY_INTERPRETATION_PLAUSIBLE`.
3. **`TrES-2 b` (`KIC 11446443`, Q0, SHA-256 `E1699C5D...`)**:
   - Physical fit: $R_p = 15.434 \pm 0.983\,R_\oplus$ ($1.377\,R_J$, catalog $15.244\,R_\oplus$, reducing Phase 4A box discrepancy from $-13.1\%$ to $+1.25\%$), $b = 0.862 \pm 0.008$, $i = 83.52^\circ \pm 0.14^\circ$, $Z_{\text{OE}} = 0.40\sigma$, `ADDITIONAL_VERIFICATION_REQUIRED` (grazing).
4. **Unperformed Diagnostics & Limitations**:
   - **Pixel-Level Centroid Vetting**: Explicitly reported as `NOT_PERFORMED_NO_PIXEL_CENTROID_DATA` on 1D light curves.
   - **Circular Orbit Assumption**: $e = 0$ is assumed; eccentric systems can bias $a/R_*$ and shift secondary eclipses outside $\phi \in [0.15, 0.85]$.

---

## 6. Reproducibility Instructions

```cmd
set JAVA_HOME=C:\Program Files\Java\jdk-27.0.1.0.3&& cd /d C:\astra && .\mvnw.cmd test -pl astra-validation -Dtest=Phase4CReliabilityBenchmarkTest
C:\astra\.venv-validation\Scripts\python.exe C:\astra\astra-validation\scripts\phase4c_analysis_and_plots.py
```
