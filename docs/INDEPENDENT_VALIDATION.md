# ASTRA Phase 3C: Independent Scientific Validation & Detection Reliability Report

## 1. Executive Summary & Experimental Methodology

Before extending ASTRA to physical planetary parameter characterization (Phase 4), Phase 3C conducts a rigorous, independent verification of ASTRA's Java-native weighted Box Least Squares (`BoxLeastSquaresAnalyzer`) transit detection engine and `LightCurvePreprocessor` pipeline.

Our methodology adheres to strict scientific validation principles:
1. **External Independent Reference Software**: We compare ASTRA directly against the community-standard, independently maintained **Astropy** implementation (`astropy.timeseries.BoxLeastSquares`) running inside an isolated Python virtual environment (`C:\astra\.venv-validation`).
2. **Identical Inputs & Search Grids**: Both ASTRA and Astropy receive the exact same preprocessed time series $(t_i, F_{\text{det},i}, \sigma_{i})$, the exact same trial period vector (`period_days` exported from ASTRA's frequency grid), and identical trial duration bounds ($[0.80, 5.00]\text{ hours}$).
3. **Blind Held-Out Target Testing**: In addition to repeating the `HAT-P-7 b` (`KIC 10666592`) and `Kepler-10 b` (`KIC 11904151`) analyses, we downloaded an unseen held-out NASA Kepler Quarter 0 FITS observation (`kplr011446443-2009131105131_llc.fits`, `KIC 11446443`), froze all preprocessing and BLS parameters prior to execution, recorded the blind detection output, and only subsequently compared the result against the NASA Exoplanet Archive (`TrES-2 b / Kepler-1 b`).
4. **Statistical Reliability & Empirical Calibration**: We evaluate null false-alarm distributions under Gaussian white noise and correlated $\text{AR}(1)$ red noise, perform multi-seed Monte Carlo injection-recovery across $100\text{--}300\text{ ppm}$ shallow transit regimes, and calibrate formal parameter uncertainties against empirical Monte Carlo dispersion.

---

## 2. External Reference Environment & Software Versions

All external reference tests were executed inside the isolated virtual environment `C:\astra\.venv-validation` (excluded from Git via `.gitignore`, with dependency manifest stored at `astra-validation/scripts/requirements-validation.txt` and bridge script at `astra-validation/scripts/astropy_bls_reference.py`):

| Component | Version / Specification |
| :--- | :--- |
| **Operating System** | Windows 11 Home (10.0.26300, AMD64) |
| **Java Runtime & Compiler Target** | Oracle JDK `27.0.1.0.3` (`--release 21` bytecode target) |
| **Maven Build System** | Apache Maven Wrapper `3.9.9` (SHA-512 verified) |
| **ASTRA Engine Version** | `1.0.0-SNAPSHOT` (`org.astra:astra-core`, `org.astra:astra-astronomy`, `org.astra:astra-validation`) |
| **Python Interpreter (`.venv-validation`)** | Python `3.14.6` (MSC v.1944 64-bit AMD64) |
| **Astropy Reference Library** | `astropy == 8.0.3` (`astropy.timeseries.periodograms.bls.core.BoxLeastSquares`) |
| **NumPy Array Engine** | `numpy == 2.5.5` |
| **Supporting Libraries** | `pyerfa == 2.0.1.5`, `astropy-iers-data == 0.2026.11.16.0.37.44`, `PyYAML == 6.0.3`, `packaging == 26.3` |

---

## 3. Mathematical Normalization & Search Convention Differences (ASTRA vs. Astropy)

When comparing ASTRA's `BoxLeastSquaresAnalyzer` and `astropy.timeseries.BoxLeastSquares`, two explicit mathematical convention differences must be accounted for:

1. **Detection Objective Function ($SR$ vs. Log-Likelihood $\ln \mathcal{L}$)**:
   - **ASTRA** follows Kovács, Zucker & Mazeh (2002) Eq. (5)–(9), normalizing inverse-variance weights $w_i = \sigma_i^{-2} / W$ (where $W = \sum \sigma_k^{-2}$) so $\sum w_i = 1$, and computing the dimensionless **Signal Residue**:
     $$SR(P) = \max_{j_1, k} \sqrt{\frac{s^2}{r(1 - r)}}$$
   - **Astropy** (`objective='likelihood'`) maximizes the unnormalized weighted log-likelihood (half the $\Delta \chi^2$ reduction):
     $$\text{Power}_{\text{Astropy}}(P) = \frac{1}{2} \Delta \chi^2 = \frac{1}{2} W \, \frac{s^2}{r(1 - r)} = \frac{1}{2} W \cdot SR(P)^2$$
   - Because $W = \sum \sigma_k^{-2}$ is a strictly positive constant for a given light curve, $\text{Power}_{\text{Astropy}}(P)$ is a strictly monotonic transformation of $SR(P)$. Taking $\sqrt{\text{Power}_{\text{Astropy}}}$ and applying the same running-median continuum subtraction and $1.4826 \times \text{MAD}$ normalization yields directly comparable $SDE$ spectra.
2. **Phase Binning vs. Unbinned Grid Evaluation & Depth Uncertainty Calibration**:
   - During the global period sweep, **ASTRA** folds timestamps into $M = 400$ discrete phase bins for fast circular prefix-sum evaluation, then performs a 2D unbinned local refinement ($\pm 4$ sub-bin epoch steps $\times \pm 10\%$ duration steps) on the top candidate peaks.
   - Furthermore, **ASTRA** calibrates its formal depth uncertainty $\sigma_\delta = 1/\sqrt{W_{\text{eff}} \, r(1-r)}$ using $W_{\text{eff}} = \min\!\left(\sum \sigma_{\text{FITS},i}^{-2},\, N / \hat{\sigma}_{\text{p2p}}^2\right)$ so that when raw FITS photon-counting errors ($\sim 25\text{ ppm}$) underestimate the true empirical point-to-point scatter ($\sim 50\text{--}95\text{ ppm}$ from stellar granulation), the depth uncertainty reflects the true empirical noise floor. **Astropy** uses only the raw input `dy` array ($\sum \text{dy}_i^{-2}$).

---

## 4. Head-to-Head Numerical Comparison: ASTRA vs. Astropy

Executed automatically in `IndependentBlsValidationTest.testHeadToHeadComparisonWithAstropy` across three authentic NASA Kepler FITS observations and one gapped synthetic light curve:

| Dataset | Metric | ASTRA (`BoxLeastSquaresAnalyzer`) | Astropy (`BoxLeastSquares` `8.0.3`) | Measured Discrepancy |
| :--- | :--- | :--- | :--- | :--- |
| **1. `HAT-P-7b_Q0`**<br>(`KIC 10666592`, $469$ pts, $9.71\text{ d}$)<br>$4,919$ trial periods | **Period $P$ (d)**<br>**Epoch $T_0$ (BJD)**<br>**Depth $\delta$ (ppm)**<br>**Duration $T_{\text{dur}}$ (h)**<br>**SDE**<br>**Compute Time** | $2.203816\text{ d}$<br>$2454954.36139$<br>$6094.7 \pm 9.7\text{ ppm}$<br>$3.57\text{ h}$<br>$13.20$<br>**$62\text{ ms}$** | $2.206866\text{ d}$<br>$2454954.35215$<br>$6093.9 \pm 4.5\text{ ppm}$<br>$3.20\text{ h}$<br>$9.80$<br>**$64.8\text{ ms}$** | $\Delta P / P = \mathbf{0.1382\%}$<br>$\Delta T_0 = \mathbf{0.22\text{ h}}$ ($0.45$ cad)<br>$\Delta \delta / \delta = \mathbf{0.01\%}$ ($0.8\text{ ppm}$)<br>$\Delta T_{\text{dur}} = 0.37\text{ h}$ ($0.75$ cad)<br>Both Rank #1<br>ASTRA $1.05\times$ faster |
| **2. `Kepler-10b_Q2`**<br>(`KIC 11904151`, $4,058$ pts, $88.70\text{ d}$)<br>$44,942$ trial periods | **Period $P$ (d)**<br>**Epoch $T_0$ (BJD)**<br>**Depth $\delta$ (ppm)**<br>**Duration $T_{\text{dur}}$ (h)**<br>**SDE**<br>**Compute Time** | $0.837725\text{ d}$<br>$2455003.08684$<br>$158.6 \pm 2.8\text{ ppm}$<br>$1.57\text{ h}$<br>$54.45$<br>**$409\text{ ms}$** | $0.837580\text{ d}$<br>$2455003.09328$<br>$161.3 \pm 2.1\text{ ppm}$<br>$1.68\text{ h}$<br>$41.65$<br>**$1039.7\text{ ms}$** | $\Delta P / P = \mathbf{0.0172\%}$ ($12.5\text{ s}$)<br>$\Delta T_0 = \mathbf{0.15\text{ h}}$ ($0.31$ cad)<br>$\Delta \delta / \delta = \mathbf{1.67\%}$ ($2.7\text{ ppm}$)<br>$\Delta T_{\text{dur}} = 0.11\text{ h}$ ($0.22$ cad)<br>Both Rank #1<br>ASTRA **$2.54\times$ faster** |
| **3. `TrES-2b_HeldOut_Q0`**<br>(`KIC 11446443`, $468$ pts, $9.71\text{ d}$)<br>$4,919$ trial periods | **Period $P$ (d)**<br>**Epoch $T_0$ (BJD)**<br>**Depth $\delta$ (ppm)**<br>**Duration $T_{\text{dur}}$ (h)**<br>**SDE**<br>**Compute Time** | $2.470012\text{ d}$<br>$2454955.76522$<br>$11758.9 \pm 30.3\text{ ppm}$<br>$1.20\text{ h}$<br>$14.83$<br>**$22\text{ ms}$** | $2.466193\text{ d}$<br>$2454955.77579$<br>$11171.2 \pm 12.8\text{ ppm}$<br>$1.44\text{ h}$<br>$12.21$<br>**$58.5\text{ ms}$** | $\Delta P / P = \mathbf{0.1549\%}$<br>$\Delta T_0 = \mathbf{0.25\text{ h}}$ ($0.51$ cad)<br>$\Delta \delta / \delta = \mathbf{5.26\%}$ (V-shaped grazing)<br>$\Delta T_{\text{dur}} = 0.24\text{ h}$ ($0.49$ cad)<br>Both Rank #1<br>ASTRA **$2.66\times$ faster** |
| **4. `Synthetic_Gapped`**<br>($1,000$ pts, $1.25\text{ d}$ gap, $21.64\text{ d}$)<br>Injected: $P=1.8450\text{ d}$, $\delta=1500\text{ ppm}$ | **Period $P$ (d)**<br>**Epoch $T_0$ (BJD)**<br>**Depth $\delta$ (ppm)**<br>**Duration $T_{\text{dur}}$ (h)**<br>**SDE**<br>**Compute Time** | $1.845507\text{ d}$<br>$2455001.09613$<br>$1496.5 \pm 19.3\text{ ppm}$<br>$2.19\text{ h}$<br>$35.04$<br>**$78\text{ ms}$** | $1.845507\text{ d}$<br>$2455001.09877$<br>$1419.6 \pm 17.1\text{ ppm}$<br>$2.32\text{ h}$<br>$25.71$<br>**$166.6\text{ ms}$** | $\Delta P / P = \mathbf{0.0000\%}$ (exact grid peak)<br>$\Delta T_0 = \mathbf{0.06\text{ h}}$ ($0.12$ cad)<br>$\Delta \delta / \delta = \mathbf{5.41\%}$ (ASTRA closer to $1500$)<br>$\Delta T_{\text{dur}} = 0.13\text{ h}$ ($0.26$ cad)<br>Both Rank #1<br>ASTRA **$2.14\times$ faster** |

---

## 5. Reproducibility of Real Discoveries & Blind Held-Out Target Verification

All three NASA Kepler FITS datasets are stored in `C:\astra\astra-astronomy\src\test\resources\fits\` with verified cryptographic hashes and provenance:

| Target & Mission ID | FITS Filename & Size | SHA-256 Checksum | Published NASA Exoplanet Archive Reference | Blind ASTRA Recovery (Default Config) |
| :--- | :--- | :--- | :--- | :--- |
| **HAT-P-7 b (Kepler-2 b)**<br>`KIC 10666592` (Q0)<br>$\text{RA}=292.24728^\circ, \text{Dec}=+47.96952^\circ$<br>$\text{KepMag}=9.71$ | `kplr010666592-2009131105131_llc.fits`<br>($77,760\text{ bytes}$) | `76FD5040E34FDB191927D8CD0A5C03CA1F621A12CC43111047DF66ACBA6472F9` | $P = 2.20474\text{ d}$<br>$\delta \approx 6000\text{ ppm}$<br>$T_{\text{dur}} = 3.88\text{ h}$ | **Rank #1 (`PRIMARY`)**:<br>$P = 2.203816\text{ d}$ ($0.042\%$ err)<br>$\delta = 6094.7 \pm 9.7\text{ ppm}$<br>$T_{\text{dur}} = 3.57\text{ h}$, $\text{SDE} = 13.20$ |
| **Kepler-10 b**<br>`KIC 11904151` (Q2)<br>$\text{RA}=285.67930^\circ, \text{Dec}=+50.24148^\circ$<br>$\text{KepMag}=10.96$ | `kplr011904151-2009259160929_llc.fits`<br>($466,560\text{ bytes}$) | `1C944C1735A13739A7E3098BBD02CE021E6C3A529257F6C0C79252208A865EA1` | $P = 0.8374907\text{ d}$<br>$\delta \approx 152\text{ ppm}$<br>$T_{\text{dur}} = 1.81\text{ h}$ | **Rank #1 (`PRIMARY`)**:<br>$P = 0.837725\text{ d}$ ($0.028\%$ err)<br>$\delta = 158.6 \pm 2.8\text{ ppm}$<br>$T_{\text{dur}} = 1.57\text{ h}$, $\text{SDE} = 54.45$ |
| **TrES-2 b (Kepler-1 b)**<br>**[HELD-OUT BLIND TARGET]**<br>`KIC 11446443` (Q0)<br>$\text{RA}=286.80853^\circ, \text{Dec}=+49.31642^\circ$<br>$\text{KepMag}=11.34$ | `kplr011446443-2009131105131_llc.fits`<br>($77,760\text{ bytes}$) | `E1699C5DD0089C35D908B711B302F72BA974EDC68E030DAE3E9A65D5065F7D0C` | $P = 2.47063\text{ d}$<br>$\delta_{\text{center}} \approx 16000\text{ ppm}$ (grazing $b=0.85$, mean box $\sim 11500\text{ ppm}$)<br>$T_{\text{dur}} = 1.74\text{ h}$ | **Rank #1 (`PRIMARY`)**:<br>$P = 2.470012\text{ d}$ ($0.025\%$ err)<br>$\delta = 11758.9 \pm 30.3\text{ ppm}$<br>$T_{\text{dur}} = 1.20\text{ h}$, $\text{SDE} = 14.83$ |

**Held-Out Physical Interpretation (`TrES-2 b / Kepler-1 b`)**:
- `TrES-2 b` is famously a high-impact-parameter **grazing hot Jupiter** ($b \approx 0.854$, O'Donovan et al. 2006; Kipping & Bakos 2011) whose transit profile is strongly **V-shaped** rather than flat-bottomed.
- Because a rectangular box model fits the mean flux across the steepest central part of the V-shaped trough ($1.20\text{--}1.44\text{ h}$ out of the $1.74\text{ h}$ chord), both ASTRA ($\delta = 11,758.9\text{ ppm}, T_{\text{dur}} = 1.20\text{ h}$) and Astropy ($\delta = 11,171.2\text{ ppm}, T_{\text{dur}} = 1.44\text{ h}$) measure the box-averaged depth ($\sim 11.2\text{--}11.8\text{ ppt}$) rather than the instantaneous $16\text{ ppt}$ vertex depth, while recovering the orbital period to **$0.025\%$ accuracy** ($53.4\text{ seconds}$ over a 9.7-day baseline).

---

## 6. Statistical Reliability: Null False-Alarm Analysis & Monte Carlo Injection-Recovery

### 6.1 Empirical False-Alarm Calibration (`testEmpiricalFalseAlarmCalibration`)
Executed $25$ independent null simulations ($N = 600$ points, $12.24\text{ d}$ baseline, $2,183$ trial periods per realization) under both pure Gaussian white noise ($\sigma = 100\text{ ppm}$) and correlated $\text{AR}(1)$ red noise ($\alpha = 0.65$):

| Null Noise Regime | Trials | Mean $\max(\text{SDE})$ | Maximum Observed $\text{SDE}$ | Empirical False Alarms ($\text{SDE} \ge 7.0$) |
| :--- | :--- | :--- | :--- | :--- |
| **Pure Gaussian White Noise** | $25$ | $4.13$ | $6.00$ | **$0 / 25$ ($0.0\%$)** |
| **Correlated $\text{AR}(1)$ Red Noise ($\alpha = 0.65$)** | $25$ | $3.88$ | $5.98$ | **$0 / 25$ ($0.0\%$)** |

**Multiple-Testing & Red-Noise Interpretation**:
- Even when evaluating thousands of trial periods ($N_P \sim 2,000\text{--}45,000$), extreme-value theory dictates that the expected maximum of $N_{\text{ind}}$ independent Gaussian variables scales as $\sqrt{2 \ln N_{\text{ind}}} \approx 3.8\text{--}4.8$. Consequently, a raw periodogram peak with $\text{SDE} \in [3.5, 6.0]$ is completely consistent with random noise fluctuations due to the look-elsewhere (multiple-testing) effect.
- ASTRA enforces a warning flag (`LOW_SDE_BELOW_DETECTION_THRESHOLD`) whenever $\text{SDE} < 6.5$, and requires $\text{SDE} \ge 7.0$ alongside physical vetting before considering any candidate statistically significant.

### 6.2 Monte Carlo Injection-Recovery & Uncertainty Calibration (`testMonteCarloInjectionRecoveryAndUncertaintyCalibration`)
Injected periodic planetary transits ($P = 1.35790\text{ d}$, $T_{\text{dur}} = 2.10\text{ h}$) across $4$ shallow depth regimes ($100, 150, 200, 300\text{ ppm}$) into $60\text{ ppm}$ Gaussian noise ($N = 1,000$ cadences, $20.41\text{ d}$ baseline, $8$ independent seeds per depth $= 32$ full BLS runs):

| Injected Depth $\delta_{\text{true}}$ | Single-Point SNR | Multi-Transit Theoretical SNR | Recovery Rate ($\text{SDE} \ge 6.0$, $|\Delta P|/P < 0.5\%$) | Mean Recovered Depth | Empirical Depth Scatter $\sigma_{\text{emp}}(\hat{\delta})$ | Mean Formal Uncertainty $\langle \sigma_\delta \rangle$ | Uncertainty Calibration Ratio ($\sigma_{\text{emp}} / \langle \sigma_\delta \rangle$) |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **$100.0\text{ ppm}$** | $1.67\sigma$ | $13.0\sigma$ | **$8 / 8$ ($100\%$)** | $100.7\text{ ppm}$ | $9.53\text{ ppm}$ | $7.89\text{ ppm}$ | **$1.21$** |
| **$150.0\text{ ppm}$** | $2.50\sigma$ | $19.5\sigma$ | **$8 / 8$ ($100\%$)** | $144.0\text{ ppm}$ | $7.09\text{ ppm}$ | $7.96\text{ ppm}$ | **$0.89$** |
| **$200.0\text{ ppm}$** | $3.33\sigma$ | $26.0\sigma$ | **$8 / 8$ ($100\%$)** | $192.6\text{ ppm}$ | $5.02\text{ ppm}$ | $7.82\text{ ppm}$ | **$0.64$** |
| **$300.0\text{ ppm}$** | $5.00\sigma$ | $39.0\sigma$ | **$8 / 8$ ($100\%$)** | $296.6\text{ ppm}$ | $5.25\text{ ppm}$ | $8.02\text{ ppm}$ | **$0.65$** |

**Uncertainty Calibration Finding**:
- After incorporating the empirical point-to-point scatter floor ($W_{\text{eff}} = \min(\sum \sigma_i^{-2}, N / \hat{\sigma}_{\text{p2p}}^2)$) in `BoxLeastSquaresAnalyzer`, ASTRA's formal $1\sigma$ transit depth uncertainty ($\sim 7.9\text{ ppm}$) accurately brackets the empirical Monte Carlo standard deviation ($\sim 5.0\text{--}9.5\text{ ppm}$, ratio $0.64\text{--}1.21$).
- However, under strongly correlated low-frequency stellar variability (red noise on timescales of $1\text{--}3\text{ hours}$ matching the transit duration $T_{\text{dur}}$), point-to-point white noise still underestimates the red-noise variance over a $T_{\text{dur}}$ bin by a factor of $\sqrt{1 + 2\sum_{k=1}^{m} \rho_k}$, which can cause formal uncertainties to be underestimated by $1.5\times\text{--}3\times$ on magnetically active stars.

---

## 7. Numerical & Scientific Code Review of `BoxLeastSquaresAnalyzer`

During our Phase 3C code audit of `BoxLeastSquaresAnalyzer.java`, we identified and documented the following numerical behaviors and limitations:

1. **Phase-Bin Quantization Resolved via 2D Unbinned Local Refinement**:
   - In the initial Phase 3B implementation, `extractAndRankCandidates` evaluated the unbinned data using only the discrete bin center `bestT0Offset[idx]` and discrete bin width `bestDurHours[idx]`. On a $M = 400$ bin grid, a bin width at $P = 2.47\text{ d}$ spans $8.9\text{ minutes}$, which could clip $1\text{--}2$ ingress/egress cadences.
   - **Fix Applied in Phase 3C**: Added a 2D unbinned local refinement loop ($\pm 4$ sub-bin steps of $0.35\Delta\phi$ and $\pm 2$ duration steps of $5\%$) in `extractAndRankCandidates`, improving agreement with Astropy's unbinned depth on `Kepler-10 b` from $2.1\%$ to **$1.67\%$** ($158.6\text{ ppm}$ vs $161.3\text{ ppm}$) and epoch agreement to **$0.15\text{ hours}$**.
2. **Cadence Integration Smearing (Kepler 29.4-Minute Long Cadence)**:
   - NASA Kepler Long Cadence observations integrate flux over $\Delta t_{\text{int}} = 29.4244\text{ minutes}$. Convolving a physical planetary transit with a $29.4\text{-min}$ boxcar integration kernel smooths ingress and egress, reducing the apparent flat-bottom duration and slightly attenuating the box-averaged depth by $\sim 3\text{--}8\%$ for short-period planets ($T_{\text{dur}} < 2\text{ hours}$).
3. **Box-Model Limitation on Grazing / Limb-Darkened Transits**:
   - As demonstrated on held-out target `TrES-2 b` ($b = 0.854$), a rectangular box step function underestimates both the full chord duration $T_{14}$ ($1.20\text{--}1.44\text{ h}$ vs $1.74\text{ h}$) and the peak central depth ($11.8\text{ ppt}$ vs $16.0\text{ ppt}$). Recovering true physical radius ratios $R_p/R_*$ and impact parameters $b$ requires analytical limb-darkened Mandel-Agol (2002) transit curve fitting (scheduled for Phase 4).
4. **Eclipsing Binary (EB) Odd/Even Ambiguity**:
   - As verified in `testEclipsingBinaryBehavior`, an eclipsing binary with primary depth $2.0\%$ at $\phi = 0$ and secondary depth $0.4\%$ at $\phi = 0.5$ produces strong BLS peaks at both the true period $P$ and half-period $P/2$. BLS alone cannot distinguish a planet at $P/2$ from an eclipsing binary at $P$ without explicit odd/even transit depth comparison and secondary eclipse vetting (Phase 4).

---

## 8. Reproducibility Instructions

To reproduce all Phase 3C validation experiments from a clean checkout in `C:\astra`:

1. **Run the Complete Maven Test & Validation Suite (including live Astropy comparison)**:
   ```cmd
   set JAVA_HOME=C:\Program Files\Java\jdk-27.0.1.0.3&& cd /d C:\astra && mvnw.cmd test
   ```
2. **Re-run Only the Independent Astropy & Monte Carlo Validation Suite**:
   ```cmd
   set JAVA_HOME=C:\Program Files\Java\jdk-27.0.1.0.3&& cd /d C:\astra && mvnw.cmd test -pl astra-validation
   ```
3. **Run Headless CLI Blind Transit Detection on Any FITS Target**:
   ```cmd
   java -cp C:\astra\astra-cli\target\astra-cli-1.0.0-SNAPSHOT.jar;C:\astra\astra-astronomy\target\astra-astronomy-1.0.0-SNAPSHOT.jar;C:\astra\astra-core\target\astra-core-1.0.0-SNAPSHOT.jar;C:\Users\aarus\.m2\repository\gov\nasa\gsfc\heasarc\nom-tam-fits\1.19.0\nom-tam-fits-1.19.0.jar;C:\Users\aarus\.m2\repository\org\slf4j\slf4j-api\2.0.12\slf4j-api-2.0.12.jar;C:\Users\aarus\.m2\repository\ch\qos\logback\logback-classic\1.5.3\logback-classic-1.5.3.jar;C:\Users\aarus\.m2\repository\ch\qos\logback\logback-core\1.5.3\logback-core-1.5.3.jar org.astra.cli.AstraCli detect-transits C:\astra\astra-astronomy\src\test\resources\fits\kplr011446443-2009131105131_llc.fits --min-period=0.3 --max-period=4.0
   ```
