# ASTRA Phase 4B: False-Positive Vetting & Evidence-Based Candidate Assessment

**Module Locations**:
- `astra-validation`: `org.astra.validation.vetting.*` (`TransitVettingEngine`, `TransitVettingReport`, `TransitVettingExporter`)
- `astra-validation` Tests: `org.astra.validation.vetting.TransitModelingAndVettingValidationTest`

---

## 1. Scientific Vetting Philosophy & Anti-Fabrication Rules

Astrophysical false positives—most notably **eclipsing binaries (EBs)** diluted by a third star, **grazing stellar eclipses**, **single-star background blends**, and **correlated instrumental/stellar noise**—outnumber genuine transiting exoplanets in raw wide-field photometric surveys.

ASTRA's `TransitVettingEngine` adheres to four strict scientific honesty principles:
1. **No Fabricated Planethood Percentages**: ASTRA never invents an uncalibrated numerical percentage probability of planethood (e.g., `"98.4% planet"`).
2. **No Photometric-Only "Confirmed Planet" Claims**: Transit photometry alone measures the size and orbital geometry of a transiting body, not its mass. ASTRA never classifies a newly detected signal as a confirmed planet; radial-velocity (RV) or transit-timing-variation (TTV) mass confirmation is always required. Published confirmed status from the NASA Exoplanet Archive is displayed strictly as external catalog reference metadata.
3. **Grazing Transits Are Not Automatic False Positives**: A V-shaped grazing transit ($b > 1 - R_p/R_*$) is **not** treated as proof of a false positive—as demonstrated by `TrES-2 b / Kepler-1 b` ($b = 0.854$), genuine hot Jupiters can transit at high impact parameter. Instead, grazing candidates are assigned to **`ADDITIONAL_VERIFICATION_REQUIRED`**.
4. **Honest Reporting of Unperformed Checks**: Because 1D extracted light-curve FITS tables (`PDCSAP_FLUX`) or generic CSVs do not include 2D Target Pixel File (`TPF`) focal-plane postage stamps, ASTRA explicitly reports pixel-level centroid shift vetting as **`NOT_PERFORMED_NO_PIXEL_CENTROID_DATA`**.

---

## 2. Mathematical Formulation of Vetting Diagnostics

### 2.1 Odd–Even Transit Depth Consistency (Template-Weighted Regression)
When an eclipsing binary with orbital period $P_{\text{EB}}$ has primary and secondary eclipses of different depths ($\delta_1 \neq \delta_2$, due to $T_{\text{eff},1} \neq T_{\text{eff},2}$) and is detected by BLS at half its true orbital period ($P_{\text{detected}} = P_{\text{EB}} / 2$), odd-numbered transits ($|N| \bmod 2 = 1$) correspond to primary eclipses and even-numbered transits ($|N| \bmod 2 = 0$) correspond to secondary eclipses.

Because discrete long-cadence timestamps sample the curved limb-darkened transit floor at slightly different sub-cadence phases on odd vs. even transits, a naive unweighted box average induces artificial phase-sampling noise on short baselines. ASTRA eliminates phase-sampling bias by performing **template-weighted linear regression** against the fitted physical transit profile $m_i = [F_0 - F_{\text{model}}(t_i)] / \delta_{\text{peak}} \in [0.15, 1.0]$:
$$\hat{\delta}_{\text{odd}} = \frac{\sum_{i \in \text{odd}} w_i \, m_i \, (F_0 - F_i)}{\sum_{i \in \text{odd}} w_i \, m_i^2}, \quad \sigma_{\text{odd}} = \frac{1}{\sqrt{\sum_{i \in \text{odd}} w_i \, m_i^2}}$$
and analogously for $\hat{\delta}_{\text{even}}, \sigma_{\text{even}}$ (with $w_i = \sigma_{\text{eff},i}^{-2}$). Incorporating a $1.0\%$ fractional systematic floor $\sigma_{\text{sys}} = 0.01\bar{\delta}$ for starspot/granulation modulation across alternating transits, the odd–even significance score is:
$$Z_{\text{OE}} = \frac{|\hat{\delta}_{\text{odd}} - \hat{\delta}_{\text{even}}|}{\sqrt{\sigma_{\text{odd}}^2 + \sigma_{\text{even}}^2 + \sigma_{\text{sys}}^2}}$$
- **Pass Criterion**: $Z_{\text{OE}} < 3.0\sigma$.
- **False-Positive Warning**: $Z_{\text{OE}} \ge 3.0\sigma \implies$ flags `ODD_EVEN_DEPTH_MISMATCH_SUSPECTED_EB`.

### 2.2 Secondary Eclipse Search (Circular Phase $\phi = 0.50$ & Eccentric Scan $\phi \in [0.15, 0.85]$)
ASTRA measures the inverse-variance weighted flux deficit inside a window of width $0.8\,T_{14}$ at circular superior conjunction ($\phi = 0.50$) and scans across all non-primary orbital phases $\phi \in [0.15, 0.85]$ in steps of $\Delta\phi = 0.01$ to catch eccentric secondary eclipses ($\phi_{\text{sec}} \approx 0.5 + \frac{e\cos\omega}{\pi}(1 + \csc^2 i)$).

Crucially, ultra-hot Jupiters (such as `HAT-P-7 b`, $T_{\text{eq}} \approx 2230\text{--}2733\text{ K}$) exhibit a real **planetary occultation (reflected light + thermal dayside emission)** of $\sim 70\text{--}130\text{ ppm}$ at $\phi = 0.50$ (Borucki et al. 2009, *Science*, 325, 709). To avoid misclassifying a genuine planetary occultation as a stellar EB secondary eclipse, ASTRA computes the upper bound on plausible planetary reflection + thermal emission:
$$\delta_{\text{planet,sec,max}} = \max\!\left(180\text{ ppm},\; 4\left(\frac{R_p}{a}\right)^2 \times 10^6 + 150\text{ ppm}\right)$$
A secondary dip is flagged as a **luminous stellar companion (`SIGNIFICANT_SECONDARY_ECLIPSE_SUSPECTED_EB`)** only if:
$$\text{SNR}_{\text{sec}} \ge 4.0 \quad \text{AND} \quad \delta_{\text{sec}} > \delta_{\text{planet,sec,max}} \quad \text{AND} \quad \delta_{\text{sec}} > 0.05\,\delta_{\text{primary}}$$

### 2.3 Transit Morphology & Physical Companion Size Limit
- **Flat-Bottom Ratio ($T_{23} / T_{14}$) & Impact Parameter ($b$)**: Distinguishes U-shaped planetary profiles ($b < 0.78, T_{23}/T_{14} \ge 0.25$) from V-shaped grazing profiles ($b \ge 0.78$ or $T_{23}/T_{14} < 0.25$).
- **Hydrogen-Degeneracy Planetary Radius Ceiling ($R_p \le 2.20\,R_J$)**: Cold and irradiated hydrogen/helium gas giants reach a maximum physical radius of $\sim 1.8\text{--}2.1\,R_J$ due to electron degeneracy pressure. If the derived companion radius exceeds $2.20\,R_J$ ($> 24.6\,R_\oplus$), ASTRA flags `COMPANION_RADIUS_EXCEEDS_PLANETARY_LIMIT_SUSPECTED_EB`.

### 2.4 Individual Transit Event Consistency & Residual Diagnostics
- **Multi-Event Dominance Ratio**: Verifies that at least $2$ distinct transit windows are observed and that no single glitch event accounts for $\ge 70\%$ of the cumulative transit depth sum.
- **Residual Autocorrelation**: Computes the lag-1 autocorrelation $\rho_1$ of the phase-window residuals $r_i = F_{\text{obs},i} - F_{\text{model}}(t_i)$ and flags `CORRELATED_RED_NOISE_IN_RESIDUALS` when $|\rho_1| > 0.35$.

---

## 3. Evidence-Based Candidate Assessment Categories

| Category | Criteria | Scientific Interpretation |
| :--- | :--- | :--- |
| **`PLANETARY_INTERPRETATION_PLAUSIBLE`** | $\text{SDE} \ge 6.0$, $\Delta\text{BIC}_{\text{flat}} \ge 15$, $Z_{\text{OE}} < 3.0\sigma$, no stellar secondary eclipse, $R_p \le 2.2\,R_J$, non-grazing ($b < 0.78$). | Consistent with a transiting planet candidate; requires RV or TTV follow-up for mass confirmation. |
| **`ADDITIONAL_VERIFICATION_REQUIRED`** | Passes odd-even, secondary eclipse, and planetary radius bounds, but exhibits grazing V-shaped geometry ($b \ge 0.78$, $T_{23}/T_{14} < 0.25$) or aperture crowding ($\text{CROWDSAP} < 0.85$). | Grazing morphology (e.g., `TrES-2 b`) is plausible for a planet but carries elevated blended-EB risk; requires spectroscopic or high-contrast imaging follow-up. |
| **`SIGNIFICANT_FALSE_POSITIVE_WARNING`** | $Z_{\text{OE}} \ge 3.0\sigma$ OR stellar secondary eclipse ($\delta_{\text{sec}} > \delta_{\text{planet,sec,max}}$) OR $R_p > 2.2\,R_J$ OR single-event artifact. | Strong evidence of an eclipsing binary or instrumental artifact. |
| **`TRANSIT_LIKE_SIGNAL_DETECTED`** | Statistically significant periodic dip where host-star parameters are unavailable. | Periodic transit-like signal identified; host-star characterization required. |
| **`INSUFFICIENT_EVIDENCE`** | $\text{SDE} < 6.0$ OR $\Delta\text{BIC}_{\text{flat}} < 15$ OR $< 2$ observed transit events. | Signal indistinguishable from photometric noise floor. |

---

## 4. Real 3-System Vetting Results & Controlled Sensitivity Matrix

### 4.1 Real NASA Kepler Exoplanet Systems

| System | Odd Depth ($\text{ppm}$) | Even Depth ($\text{ppm}$) | Odd–Even $Z_{\text{OE}}$ | Phase $0.50$ Occultation ($\text{ppm}$) | Morphology ($b, T_{23}/T_{14}$) | Derived $R_p$ ($R_J$) | ASTRA Assessment Category |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`Kepler-10 b`** (`KIC 11904151`, Q2) | $173.1 \pm 4.1$ ($51$ tr) | $170.5 \pm 4.2$ ($48$ tr) | **$0.45\sigma$** (PASS) | $0.2 \pm 2.8\text{ ppm}$ ($\text{SNR}=0.08$) | U-Shaped ($b=0.07, T_{23}/T_{14}=0.97$) | $0.126\,R_J$ ($1.41\,R_\oplus$) | **`PLANETARY_INTERPRETATION_PLAUSIBLE`** |
| **`HAT-P-7 b`** (`KIC 10666592`, Q0) | $6694.2 \pm 16.0$ ($2$ tr) | $6694.6 \pm 13.1$ ($3$ tr) | **$0.01\sigma$** (PASS) | $102.0 \pm 10.4\text{ ppm}$ ($\text{SNR}=9.79$, $\le 265\text{ ppm}$ planetary budget!) | U-Shaped ($b=0.53, T_{23}/T_{14}=0.80$) | $1.519\,R_J$ ($16.99\,R_\oplus$) | **`PLANETARY_INTERPRETATION_PLAUSIBLE`** |
| **`TrES-2 b`** (`KIC 11446443`, Q0) | $14230.4 \pm 49.4$ ($2$ tr) | $14293.2 \pm 49.4$ ($2$ tr) | **$0.40\sigma$** (PASS) | $-6.5 \pm 27.5\text{ ppm}$ ($\text{SNR}=-0.24$) | **Grazing V-Shaped** ($b=0.862, T_{23}/T_{14}=0.19$) | $1.377\,R_J$ ($15.43\,R_\oplus$) | **`ADDITIONAL_VERIFICATION_REQUIRED`** |

> **Astrophysical Note on `HAT-P-7 b` Phase $0.50$ Signal**: In Quarter 0 alone, ASTRA detects a $102.0 \pm 10.4\text{ ppm}$ ($\text{SNR} = 9.79$) occultation dip at phase $\phi = 0.50$. Because `HAT-P-7 b` is an ultra-hot Jupiter with $R_p/a \approx 0.0194$, its theoretical planetary reflection + thermal emission ceiling is $\delta_{\text{planet,sec,max}} \approx 265\text{ ppm}$. ASTRA correctly recognizes that a $102\text{ ppm}$ occultation is consistent with a planetary secondary eclipse (matching Borucki et al. 2009's famous discovery of `HAT-P-7 b`'s $130\text{ ppm}$ optical phase curve and occultation in Kepler Q0!) rather than a stellar EB companion.

### 4.2 Controlled Positive & Negative Vetting Sensitivity Matrix (`testFalsePositiveVettingSensitivityMatrix`)

| Controlled Test Case | Injected Signal Specification | Measured Vetting Metrics | Expected Category | Actual ASTRA Category |
| :--- | :--- | :--- | :--- | :--- |
| **A. True Planetary Control** | Central Hot Jupiter ($P=2.15\text{ d}, R_p/R_*=0.10, b=0.25, \sigma=80\text{ ppm}$) | $Z_{\text{OE}} = 0.34\sigma$, $\text{SNR}_{\text{sec}} = 1.30$, $R_p = 1.00\,R_J$ | `PLANETARY_INTERPRETATION_PLAUSIBLE` | **`PLANETARY_INTERPRETATION_PLAUSIBLE`** ✅ |
| **B. Half-Period Eclipsing Binary** | Alternating primary ($1.20\%$) and secondary ($0.50\%$) eclipses at $P/2 = 1.60\text{ d}$ | $Z_{\text{OE}} = 50.8\sigma \ge 3.0\sigma$, `ODD_EVEN_DEPTH_MISMATCH_SUSPECTED_EB` | `SIGNIFICANT_FALSE_POSITIVE_WARNING` | **`SIGNIFICANT_FALSE_POSITIVE_WARNING`** ✅ |
| **C. Secondary-Eclipse Eclipsing Binary** | Primary ($1.50\%$) at $\phi=0$, stellar secondary ($1,800\text{ ppm}$) at $\phi=0.50$ | $\text{SNR}_{\text{sec}}(\phi=0.50) = 136.4$, $\delta_{\text{sec}} = 1800\text{ ppm} > \delta_{\text{planet,max}}$ | `SIGNIFICANT_FALSE_POSITIVE_WARNING` | **`SIGNIFICANT_FALSE_POSITIVE_WARNING`** ✅ |
| **D. Stellar-Radius Companion EB** | Deep eclipse ($R_p/R_* = 0.35 \implies R_p = 3.41\,R_J > 2.20\,R_J$) | `COMPANION_RADIUS_EXCEEDS_PLANETARY_LIMIT_SUSPECTED_EB` | `SIGNIFICANT_FALSE_POSITIVE_WARNING` | **`SIGNIFICANT_FALSE_POSITIVE_WARNING`** ✅ |
| **E. Pure Noise Negative Control** | White Gaussian noise ($\sigma = 80\text{ ppm}$, zero transits) | $\text{SDE} = 4.00 < 6.0$ | `INSUFFICIENT_EVIDENCE` | **`INSUFFICIENT_EVIDENCE`** ✅ |
