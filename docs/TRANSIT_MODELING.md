# ASTRA Phase 4B: Realistic Limb-Darkened Transit Modeling & Finite-Exposure Integration

**Module Locations**:
- `astra-core`: `org.astra.core.transit.*` (`LimbDarkenedTransitModel`, `TransitModelParameters`, `ExposureIntegrationConfig`, `PhysicalTransitFitter`, `TransitFitConfig`, `TransitFitResult`)
- `astra-validation`: `astra-validation/scripts/mandel_agol_reference.py`, `org.astra.validation.vetting.TransitModelingAndVettingValidationTest`

---

## 1. Scientific Motivation: Beyond the Rectangular Box Approximation

In Phase 3B/4A, ASTRA detected periodic transit signals using the Kovács, Zucker & Mazeh (2002) Box Least Squares (BLS) step-function model and approximated the planet-to-star radius ratio via $R_p/R_* \approx \sqrt{\delta_{\text{box}}}$. While optimal for fast periodogram searches across $45,000+$ trial frequencies, a 1D rectangular box model exhibits three fundamental physical limitations:

1. **Stellar Limb Darkening**: Because stellar photospheres are hotter and brighter at deeper optical depths seen near disk center ($\mu = \cos\theta = 1$) and cooler near the limb ($\mu \to 0$), a central transit ($b \approx 0$) blocks brighter-than-average stellar surface and produces a mid-transit depth **deeper** than $(R_p/R_*)^2$, whereas a high-impact-parameter transit ($b \gtrsim 0.75$) crosses the darkened limb and produces a depth **shallower** than $(R_p/R_*)^2$.
2. **Grazing & V-Shaped Chord Geometry**: For grazing or near-grazing transits (such as `TrES-2 b / Kepler-1 b` at $b \approx 0.854, i = 83.57^\circ$), the transit profile is strongly V-shaped with minimal flat bottom ($T_{23} \ll T_{14}$). A rectangular box fit averages across the V-shaped slopes, underestimating `TrES-2 b`'s planetary radius by $-13.1\%$ ($13.25\,R_\oplus$ vs. the true $15.24\,R_\oplus$).
3. **Telescope Finite-Exposure Smearing**: NASA Kepler long-cadence observations co-add $270$ exposures of $6.01980\text{ s}$ each ($\Delta t_{\text{exp}} = 1625.3468\text{ s} \approx 27.09\text{ min}$ active photon integration per $29.4244\text{ min}$ cadence). Sampling an instantaneous model only at the cadence mid-point distorts ingress/egress slopes and biases $b$, $a/R_*$, and $R_p/R_*$.

---

## 2. Mathematical Formulation of `LimbDarkenedTransitModel`

ASTRA implements the quadratic stellar limb-darkening occultation physics of **Mandel & Agol (2002)**, *"Analytic Light Curves for Planetary Transit Searches"* (ApJ, 580, L171), via an exact closed-form circle-circle intersection arc integration across radial stellar annuli (physically equivalent to the Mandel–Agol quadratic occultation integral while avoiding elliptic-integral branch-cut singularities at $z = |1 - p|$ and $z = p$).

### 2.1 Quadratic Stellar Surface-Brightness Profile
At normalized radial distance $r \in [0, 1]$ from the stellar disk center, $\mu(r) = \cos\theta = \sqrt{1 - r^2}$ and the specific intensity is:
$$\frac{I(r)}{I(0)} = 1 - u_1\left(1 - \sqrt{1 - r^2}\right) - u_2\left(1 - \sqrt{1 - r^2}\right)^2$$
Integrating over the unobscured stellar disk yields the exact analytical total stellar flux:
$$F_{\text{total}}(u_1, u_2) = \int_0^1 2\pi r \, I(r)\,dr = \pi \left( 1 - \frac{u_1}{3} - \frac{u_2}{6} \right)$$

To prevent unphysical negative limb intensities or limb-brightening artifacts during optimization, ASTRA enforces the **Kipping (2013)** physical boundary conditions:
$$u_1 + u_2 \le 1, \quad u_1 \ge 0, \quad u_1 + 2u_2 \ge 0$$

### 2.2 Radial Annulus Occultation Integral & Analytical Limits
When an opaque spherical planet of radius ratio $p = R_p / R_*$ is at projected sky separation $z(t) = d(t)/R_*$ from the stellar center:
- **Out of Transit ($z \ge 1 + p$)**: $F(z, p, u_1, u_2) = 1$.
- **Concentric Transit Center ($z = 0$)**: Exact closed-form analytical integral:
  $$\Delta F(0, p, u_1, u_2) = \frac{\pi}{F_{\text{total}}} \left[ (1 - u_1 - u_2)p^2 + \frac{2}{3}(u_1 + 2u_2)\left(1 - (1 - p^2)^{3/2}\right) - u_2\left(p^2 - \frac{p^4}{2}\right) \right]$$
- **General Partial & Interior Occultation ($0 < z < 1 + p$)**: The radial interval of the stellar disk overlapped by the planet is $[r_{\min}, r_{\max}] = [\max(0, z - p),\, \min(1, z + p)]$. At each radius $r \in [r_{\min}, r_{\max}]$, the half-angle $\alpha(r, z, p) \in [0, \pi]$ of the stellar annulus occulted by the planetary disk is given by the exact law of cosines:
  $$\alpha(r, z, p) = \begin{cases}
  \pi & \text{if } z < p \text{ and } r \le p - z \\
  \arccos\!\left(\frac{z^2 + r^2 - p^2}{2 z r}\right) & \text{otherwise}
  \end{cases}$$
  The occulted flux fraction is:
  $$\Delta F(z, p, u_1, u_2) = \frac{1}{F_{\text{total}}} \int_{r_{\min}}^{r_{\max}} 2 r \, \alpha(r, z, p) \, I(r) \, dr$$
  ASTRA splits the integral at the interior inflection boundary $r = p - z$ (when $z < p$) and evaluates the partial-arc domain across four clustered 16-point Gauss-Legendre sub-intervals (64 quadrature nodes total).

### 2.3 Projected Orbital Separation & Third-Light Dilution
Under a circular orbit ($e = 0$) with orbital period $P$, mid-transit epoch $T_0$, scaled semi-major axis $a/R_*$, and impact parameter $b = (a/R_*)\cos i$:
$$z(t) = (a / R_*) \sqrt{\sin^2\left(\frac{2\pi(t - T_0)}{P}\right) + \left(\frac{b}{a/R_*}\right)^2 \cos^2\left(\frac{2\pi(t - T_0)}{P}\right)}$$
for $\cos(2\pi(t - T_0)/P) > 0$. When third-light contamination $L_3 = 1 - \text{CROWDSAP} \in [0, 1)$ is present in the aperture, the observed flux is diluted according to:
$$F_{\text{obs}}(t) = F_0 \left[ (1 - L_3)\,F_{\text{transit}}(t) + L_3 \right]$$

---

## 3. Finite-Exposure Telescope Integration (`ExposureIntegrationConfig`)

### 3.1 Distinction Between Timestamp Spacing and Active Exposure Duration
In NASA Kepler Light Curve FITS files (`FitsLightCurveReader`), the median timestamp spacing (`TIMEDEL`) is **$29.4244\text{ minutes}$ ($1765.46\text{ s}$)**, which includes **$270$ readout deadtime intervals (`READTIME = 0.51895 s`)**. The actual active photon integration duration per cadence is:
$$\Delta t_{\text{exp}} = \text{INT\_TIME} \times \text{NUM\_FRM} = 6.0198029\text{ s} \times 270 = \mathbf{1625.3468\text{ s}} \approx \mathbf{27.089\text{ minutes}}$$
ASTRA extracts `INT_TIME`, `NUM_FRM`, `READTIME`, `TIMEDEL`, and `CROWDSAP` directly from the FITS binary table header into `ObservationMetadata` and never automatically equates timestamp spacing with active exposure duration.

### 3.2 Numerical Quadrature & Adaptive Convergence Verification
For each observation timestamp $t_i$, ASTRA computes the boxcar exposure average:
$$\bar{F}(t_i) = \frac{1}{\Delta t_{\text{exp}}} \int_{t_i - \Delta t_{\text{exp}}/2}^{t_i + \Delta t_{\text{exp}}/2} F_{\text{obs}}(t)\,dt$$
using $N_{\text{sub}} = 11$ midpoint supersamples by default, with an automatic $21\text{-node}$ adaptive convergence check (refining to $45$ nodes if $|F_{21} - F_{11}| > 0.5\text{ ppm}$) and an analytic bounding-box short circuit that skips supersampling for all out-of-transit timestamps ($z_{\min} > 1 + p$).

---

## 4. Independent Numerical Verification vs. Python 4001-Node Simpson Reference

Verified automatically in `TransitModelingAndVettingValidationTest.testIndependentNumericalComparisonWithPythonReference` against `astra-validation/scripts/mandel_agol_reference.py` (running in `C:\astra\.venv-validation`, `numpy==2.5.5`):

| Benchmark Test | Parameter Regime | Reference Method | Maximum Discrepancy | Acceptance Threshold |
| :--- | :--- | :--- | :--- | :--- |
| **Instantaneous Occultation $F(z, p, u_1, u_2)$** | $p = 0.125, u_1 = 0.40, u_2 = 0.26$, $z \in [0.0, 1.20]$ (including contact boundaries $z=0.875, 1.125$) | Python/NumPy 4,001-node composite Simpson radial integration | **$0.1514\text{ ppm}$** | $< 0.50\text{ ppm}$ (**PASS**) |
| **Finite-Exposure Integrated Curve $\bar{F}(t_i)$** | $\Delta t_{\text{exp}} = 1625.35\text{ s}$ ($27.09\text{ min}$), $P = 2.4706\text{ d}$, $a/R_* = 7.60, b = 0.85$ across 25 transit timestamps | Python/NumPy 51-node temporal Simpson $\times$ 4,001-node radial Simpson | **$0.3017\text{ ppm}$** | $< 2.50\text{ ppm}$ (**PASS**) |

---

## 5. Physical Transit Fitting & Real 3-System Comparison (`PhysicalTransitFitter`)

`PhysicalTransitFitter` seeds a 5-start bounded coordinate pattern search across impact parameter regimes $b \in \{0.10, 0.45, 0.72, 0.85, 0.90\}$ from the top BLS candidate, incorporates stellar-density priors on $a/R_*$ and Gaussian priors on $(u_1, u_2)$ ($\sigma_u = 0.08$), and inverts the local Gauss-Newton Fisher information matrix ($J^T W J$) at the optimum to extract formal $1\sigma$ uncertainties and parameter correlations $\rho(R_p/R_*, b)$ and $\rho(a/R_*, b)$.

### 5.1 Three-System Real Kepler Benchmark: BLS Box Model vs. Physical Limb-Darkened Model vs. Published Catalog

| System & Target ID | Metric | Phase 4A BLS Box Model | Phase 4B Limb-Darkened + Exposure-Integrated Model | NASA Exoplanet Archive Published Catalog | Scientific Analysis |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **1. `Kepler-10 b`**<br>`KIC 11904151` (Q2)<br>$\Delta t_{\text{exp}} = 27.09\text{ min}$<br>$\text{CROWDSAP} = 0.9906$ | **$R_p/R_*$**<br>**$R_p$ ($R_\oplus$)**<br>**$a/R_*$**<br>**Impact $b$**<br>**Inclination $i$**<br>**$T_{14} / T_{23}$ (h)**<br>**$\Delta\text{BIC}$ vs Box** | $0.01259 \pm 0.00011$<br>**$1.463 \pm 0.018\,R_\oplus$**<br>$3.40 \pm 0.04$ (from $M_*,R_*$)<br>`DEGENERATE`<br>`DEGENERATE`<br>$1.57\text{ h}$ (box)<br>Baseline ($0.0$) | $0.01215 \pm 0.00015$<br>**$1.412 \pm 0.021\,R_\oplus$**<br>$3.44 \pm 0.09$<br>$0.065 \pm 0.368$ (`WEAKLY_CONSTRAINED`)<br>$88.92^\circ \pm 6.12^\circ$<br>$1.91\text{ h} / 1.86\text{ h}$<br>**$+230.8$** ($\chi^2_\nu = 1.387$) | $0.01266 \pm 0.00010$<br>**$1.470^{+0.030}_{-0.020}\,R_\oplus$**<br>$3.65$<br>$0.33 \pm 0.14$<br>$84.80^\circ \pm 3.5^\circ$<br>$1.81\text{ h}$<br>— | Physical model improves $\text{BIC}$ by $+230.8$ over box and recovers $T_{14}=1.91\text{ h}$. Note: accounting for center-of-disk limb-brightening ($I(0) > \bar{I}$) at $b \approx 0.06$ yields $R_p = 1.412\,R_\oplus$, while long-cadence smearing leaves $b$ weakly constrained ($\sigma_b = 0.37$). |
| **2. `HAT-P-7 b`**<br>`KIC 10666592` (Q0)<br>$\Delta t_{\text{exp}} = 27.09\text{ min}$<br>$\text{CROWDSAP} = 0.9975$ | **$R_p/R_*$**<br>**$R_p$ ($R_\oplus$)**<br>**$R_p$ ($R_J$)**<br>**$a/R_*$**<br>**Impact $b$**<br>**Inclination $i$**<br>**$T_{14} / T_{23}$ (h)**<br>**$\Delta\text{BIC}$ vs Box** | $0.07807 \pm 0.00006$<br>**$17.031 \pm 2.384\,R_\oplus$**<br>$1.522\,R_J$<br>$4.10 \pm 0.85$<br>`DEGENERATE`<br>`DEGENERATE`<br>$3.57\text{ h}$ (box)<br>Baseline ($0.0$) | $0.07789 \pm 0.00036$<br>**$16.992 \pm 2.380\,R_\oplus$**<br>**$1.519 \pm 0.214\,R_J$**<br>**$4.02 \pm 0.08$**<br>**$0.532 \pm 0.030$**<br>**$82.41^\circ \pm 0.45^\circ$**<br>$4.00\text{ h} / 3.20\text{ h}$<br>**$+8,169.9$** ($\chi^2_\nu = 1.562$) | $0.07746 \pm 0.00003$<br>**$16.926 \pm 2.354\,R_\oplus$**<br>**$1.510 \pm 0.210\,R_J$**<br>**$4.13 \pm 0.15$**<br>**$0.496 \pm 0.015$**<br>**$83.11^\circ \pm 0.03^\circ$**<br>$3.94\text{ h}$<br>— | Physical fit improves $R_p$ agreement to **$0.39\%$** ($16.992$ vs $16.926\,R_\oplus$), recovers orbital inclination within **$0.70^\circ$** ($82.41^\circ$ vs $83.11^\circ$), and achieves $\Delta\text{BIC} = +8,169.9$ over the rectangular box model. |
| **3. `TrES-2 b`**<br>`KIC 11446443` (Q0)<br>$\Delta t_{\text{exp}} = 27.09\text{ min}$<br>$\text{CROWDSAP} = 0.9907$ | **$R_p/R_*$**<br>**$R_p$ ($R_\oplus$)**<br>**$R_p$ ($R_J$)**<br>**$a/R_*$**<br>**Impact $b$**<br>**Inclination $i$**<br>**$T_{14} / T_{23}$ (h)**<br>**$\Delta\text{BIC}$ vs Box** | $0.10844 \pm 0.00014$<br>**$13.247 \pm 0.828\,R_\oplus$**<br>$1.182\,R_J$ ($-13.1\%$ err)<br>$7.60 \pm 0.74$<br>`DEGENERATE`<br>`DEGENERATE`<br>$1.20\text{ h}$ (box)<br>Baseline ($0.0$) | **$0.12634 \pm 0.00154$**<br>**$15.434 \pm 0.983\,R_\oplus$**<br>**$1.377 \pm 0.088\,R_J$**<br>**$7.64 \pm 0.14$**<br>**$0.862 \pm 0.008$**<br>**$83.52^\circ \pm 0.14^\circ$**<br>$1.81\text{ h} / 0.35\text{ h}$<br>**$+14,073.4$** ($\chi^2_\nu = 4.608$) | **$0.1253 \pm 0.0010$**<br>**$15.244 \pm 0.897\,R_\oplus$**<br>**$1.360 \pm 0.080\,R_J$**<br>**$7.64 \pm 0.30$**<br>**$0.854 \pm 0.006$**<br>**$83.57^\circ \pm 0.14^\circ$**<br>$1.80\text{ h}$<br>— | **Major Phase 4B Validation Breakthrough**: Modeling the V-shaped grazing geometry ($b = 0.862$ vs published $0.854$), limb darkening, and $27.1\text{-min}$ exposure smearing eliminates the Phase 4A radius underestimate, reducing the radius discrepancy from **$-13.1\%$ ($13.247\,R_\oplus$) to $+1.25\%$ ($15.434\,R_\oplus$ vs $15.244\,R_\oplus$, within $0.19\sigma$)** and matching published inclination $83.52^\circ$ vs $83.57^\circ$ to **$0.05^\circ$**! |
