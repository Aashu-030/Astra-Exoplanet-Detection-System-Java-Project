# Scientific Methodology & Transit Physics

## 1. Transit Photometry Foundations

An exoplanetary transit occurs when a planet passes between an observer and its host star, obscuring a fraction of the stellar disc:

$$\Delta F = \frac{\Delta F}{F_*} \approx \left(\frac{R_p}{R_*}\right)^2$$

Where:
- $R_p$: Planetary radius.
- $R_*$: Stellar radius.
- $\delta = \Delta F$: Fractional transit depth.

For an Earth-sized planet transiting a solar-type star ($R_p \approx R_\oplus, R_* \approx R_\odot$), $\delta \approx 8.4 \times 10^{-5}$ (84 parts-per-million, ppm). For a Jupiter-sized planet, $\delta \approx 10^{-2}$ (1%).

## 2. Transit Geometry and Duration

Assuming a circular orbit ($e = 0$), the total transit duration ($T_{dur}$) is governed by:

$$T_{dur} = \frac{P}{\pi} \arcsin\left( \frac{R_*}{a} \frac{\sqrt{(1 + k)^2 - b^2}}{\sin i} \right)$$

Where:
- $P$: Orbital period.
- $a$: Semi-major axis (derived via Kepler's Third Law: $a^3 = G M_* (P / 2\pi)^2$).
- $k = R_p / R_*$: Radius ratio.
- $i$: Orbital inclination relative to the line of sight.
- $b = \frac{a \cos i}{R_*}$: Impact parameter ($0 \le b < 1 + k$ for a transit to occur).

## 3. Light Curve Preprocessing Pipeline & Transit Preservation

Stellar light curves from space telescopes (Kepler/TESS) contain instrumental systematic trends, spacecraft thermal settling after Earth-point data downlinks, cosmic-ray spikes, stellar flares, and low-frequency rotational variability from starspots.

### 3.1 Mathematical Formulation of the ASTRA Preprocessing Pipeline

1. **Barycentric Time Alignment**:
   Timestamps $t_i$ are verified for strict monotonicity ($t_i \ge t_{i-1}$) and converted to Barycentric Julian Date ($\text{BJD}_{\text{TDB}}$) using official FITS header reference keywords:
   $$\text{BJD}_i = t_i + \text{BJDREFI} + \text{BJDREFF}$$
2. **Observational Gap Detection & Segment Partitioning**:
   Whenever $\Delta t_i = t_i - t_{i-1} > \Delta t_{\text{gap}}$ (default $0.25\text{ days} = 6\text{ hours}$), the time series is split into independent contiguous segments $S_k$. Detrending and adjacency checks never bridge across gap boundaries.
3. **Robust Flux Normalization**:
   Given raw calibrated flux $F_i$ (in $\text{e}^-/\text{s}$) with uncertainty $\sigma_{F,i}$, we compute the global sample median $M_F = \text{median}(F)$ and normalize to dimensionless relative flux centered at unity:
   $$\tilde{F}_i = \frac{F_i}{M_F}, \quad \sigma_{\tilde{F},i} = \frac{\sigma_{F,i}}{M_F}$$
4. **Robust Noise Estimation via MAD & Point-to-Point Differences**:
   The Median Absolute Deviation (MAD) and Gaussian-equivalent standard deviation are defined as:
   $$\text{MAD}(x) = \text{median}\left(|x_i - \text{median}(x)|\right), \quad \hat{\sigma}_{\text{MAD}} = 1.4826022 \times \text{MAD}(x)$$
   To estimate high-frequency white photometric noise independently of slow stellar trends or deep transits, ASTRA also computes the first-difference point-to-point scatter:
   $$\hat{\sigma}_{\text{p2p}} = \frac{1.4826022}{\sqrt{2}} \, \text{median}\left(|\tilde{F}_{i+1} - \tilde{F}_i|\right)$$
5. **Segment-Bounded Sliding Median Trend Estimation**:
   Within each contiguous segment $S_k$, the low-frequency stellar continuum $B_i$ at timestamp $t_i$ is estimated as the median of unmasked normalized flux samples within a symmetric temporal window of full width $W_{\text{detrend}}$:
   $$B_i = \text{median}\left\{ \tilde{F}_j \;\middle|\; j \in S_k,\, |t_j - t_i| \le \frac{W_{\text{detrend}}}{2},\, \text{unmasked}(j) \right\}$$
6. **Transit-Preserving Asymmetric Outlier Masking**:
   On the detrended residuals $r_i = \tilde{F}_i - B_i$:
   - **Positive excursions** (stellar flares, cosmic rays) are rejected when $r_i > +\kappa_{\text{upper}} \hat{\sigma}$ (default $\kappa_{\text{upper}} = 4.0$).
   - **Negative excursions** use an asymmetric threshold $-\kappa_{\text{lower}} \hat{\sigma}$ (default $\kappa_{\text{lower}} = 10.0$). Furthermore, when `protectConsecutiveDips` is enabled, any negative excursion whose immediate neighbor within $S_k$ also dips below $-2.5\hat{\sigma}$ is recognized as a temporally coherent astrophysical transit rather than a single-cadence instrumental drop-out, and is protected from masking.
7. **Trend Division & Uncertainty Propagation**:
   After re-evaluating $B_i$ excluding masked outliers, the final detrended relative flux is:
   $$F_{\text{det},i} = \frac{\tilde{F}_i}{B_i}, \quad \sigma_{\text{det},i} = \frac{\sigma_{\tilde{F},i}}{B_i}$$

### 3.2 Conditions Under Which Preprocessing Can Distort or Erase Transits

A visually flatter light curve is **not** automatically a scientifically superior light curve. Over-aggressive detrending or symmetric clipping can degrade or erase real planetary signals under the following regimes:
- **Window Width Comparable to Transit Duration ($W_{\text{detrend}} \lesssim 3 T_{\text{dur}}$)**: Because the sample median has a breakdown point of $50\%$, if in-transit points occupy more than $50\%$ of the sliding window ($W_{\text{detrend}} < 2 T_{\text{dur}}$), the baseline $B_i$ tracks directly into the transit floor, completely erasing the transit depth ($\delta_{\text{recovered}} \to 0$). Even for $2 T_{\text{dur}} < W_{\text{detrend}} < 5 T_{\text{dur}}$, upward shift of the order statistics inside the window induces partial depth attenuation. **Rule**: Always configure $W_{\text{detrend}} \ge 10 T_{\text{dur}}$ (e.g., $W_{\text{detrend}} \ge 2.0\text{ days}$ for typical $2\text{--}5\text{ hour}$ transits).
- **Symmetric Lower Sigma Clipping ($\kappa_{\text{lower}} \le 4\sigma$)**: A hot Jupiter with a $1\%$ ($10,000\text{ ppm}$) transit depth around a bright star with $100\text{ ppm}$ noise produces a $-100\sigma$ downward excursion. Symmetric $3\sigma$ or $5\sigma$ clipping will delete every in-transit point. Asymmetric clipping ($\kappa_{\text{lower}} \ge 10\sigma$) plus consecutive-cadence dip protection prevents this failure mode.
- **Ultra-Short Cadence / Grazing Transits**: If an observation has very coarse time sampling (e.g., $\Delta t \ge T_{\text{dur}}$, so a transit only spans $1$ data point) AND exceeds $-\kappa_{\text{lower}}\hat{\sigma}$, consecutive-dip protection cannot distinguish the single-point transit from a single-cadence instrumental drop-out.
- **Segment Edge Artifacts**: When a planetary transit occurs immediately adjacent to an observational gap boundary, the one-sided effective window is halved ($W_{\text{eff}} \approx W_{\text{detrend}} / 2$), doubling the local fraction of in-transit points inside the window.

## 4. Signal Detection: Box-Least-Squares (BLS)

ASTRA implements the exact weighted least-squares Box-Least-Squares (BLS) algorithm of Kovács, Zucker & Mazeh (2002), *"A box-fitting algorithm in the search for periodic transits"*, A&A 391, 369–377.

### 4.1 Mathematical Formulation (`BoxLeastSquaresAnalyzer`)

1. **Inverse-Variance Weighting & Zero-Mean Centering**:
   Given detrended relative flux values $x_i$ and uncertainties $\sigma_i$, we define normalized inverse-variance weights $w_i$ and zero-mean centered measurements $\tilde{x}_i$:
   $$W = \sum_{k=1}^{N} \sigma_k^{-2}, \quad w_i = \frac{\sigma_i^{-2}}{W}, \quad \bar{x}_w = \sum_{i=1}^{N} w_i x_i, \quad \tilde{x}_i = x_i - \bar{x}_w$$
   such that $\sum w_i = 1$ and $\sum w_i \tilde{x}_i = 0$.
2. **Frequency Grid Generation**:
   To prevent phase slippage exceeding a fraction of the transit duration across the observation baseline $T_{\text{base}} = t_{\max} - t_{\min}$, trial frequencies $f = 1/P$ are sampled uniformly over $[1/P_{\max}, 1/P_{\min}]$ with step:
   $$\Delta f = \frac{q_{\text{char}}}{\text{oversampling} \times T_{\text{base}}}$$
3. **Phase Folding & Circular Prefix-Sum Binning**:
   For each trial period $P$, relative timestamps $\Delta t_i = t_i - t_{\min}$ are folded into $M$ phase bins ($m \in \{0, \dots, M-1\}$):
   $$\phi_i = \left(\frac{\Delta t_i}{P}\right) \bmod 1, \quad m = \lfloor M \phi_i \rfloor$$
   Each bin accumulates weight $r_m = \sum_{i \in B_m} w_i$ and weighted flux deficit $s_m = \sum_{i \in B_m} w_i \tilde{x}_i$. Extending $r_m$ and $s_m$ to circular prefix arrays of length $2M$ allows $\mathcal{O}(1)$ evaluation of any contiguous box $[j_1, j_1 + k - 1]$ wrapping across phase $\phi = 1 \to 0$:
   $$r(j_1, k) = \sum_{m=j_1}^{j_1+k-1} r_m, \quad s(j_1, k) = \sum_{m=j_1}^{j_1+k-1} s_m$$
4. **Signal Residue ($SR$) Maximization & Parameter Estimation**:
   Restricting strictly to flux dips ($s < 0$, so in-transit level $L < H$), the Signal Residue at period $P$ is:
   $$SR(P) = \max_{j_1, k} \sqrt{\frac{s(j_1, k)^2}{r(j_1, k)\,\left[1 - r(j_1, k)\right]}}$$
   At the optimal box $(j_1^*, k^*)$, the closed-form weighted least-squares step levels and transit depth $\delta$ are:
   $$L = \bar{x}_w + \frac{s}{r}, \quad H = \bar{x}_w - \frac{s}{1 - r}, \quad \delta = H - L = \frac{-s}{r(1 - r)}$$
   with formal $1\sigma$ uncertainty propagated from the measurement weights:
   $$\sigma_\delta = \frac{1}{\sqrt{W \, r(1 - r)}}, \quad \text{SNR}_\delta = \frac{\delta}{\sigma_\delta}, \quad \Delta \chi^2 = W \cdot SR^2$$
5. **Signal Detection Efficiency ($SDE$)**:
   To remove the monotonic red-noise baseline rise in $SR(P)$ toward longer periods, ASTRA subtracts a local running median continuum $B_{SR}(P)$ across the periodogram and normalizes by the robust Gaussian-equivalent scatter of the signed residuals $R(P) = SR(P) - B_{SR}(P)$:
   $$SDE(P) = \frac{\max\left(0,\, SR(P) - B_{SR}(P)\right)}{1.4826022 \times \text{MAD}\left(R(P)\right)}$$
   **Important Interpretation Rule**: $SDE$ measures the prominence of a periodic box-shaped dip relative to the periodogram noise floor; it is **not** a calibrated false-alarm probability or Bayesian planet probability.
6. **Multi-Event Verification & Harmonic Alias Identification**:
   Candidate peaks are required to exhibit at least $N_{\text{min}}$ distinct observed transits, with at least two separate transit windows contributing a genuine flux deficit (preventing a single deep glitch from aliasing with flat noise). Lower-ranked candidates at integer ratios ($1:2, 2:1, 1:3, 3:1, 2:3, 3:2, 1:4, 4:1$) of a stronger peak are automatically labeled as harmonics.

## 5. False Positive Vetting Criteria

A detection candidate must undergo rigorous validation before being qualified as an exoplanetary candidate:
- **Even/Odd Transit Depth Test**: Reject eclipsing binary (EB) secondary eclipses where alternating depths differ due to distinct stellar surface temperatures.
- **Secondary Eclipse Check**: Search at phase $\phi = 0.5$ (for circular orbits) to rule out stellar companions.
- **Duration vs. Physical Limits**: Verify that duration does not exceed the theoretical maximum central transit duration ($b=0$).

## 6. Planetary Physical Characterization & Uncertainty Propagation (Phase 4A)

Once a periodic transit signal $(P, T_0, T_{\text{dur}}, \delta \pm \sigma_\delta)$ is recovered and the host star's physical parameters $(R_*, M_*, T_{\text{eff}})$ are retrieved via J2000 coordinate matching against the NASA Exoplanet Archive TAP service (`NasaExoplanetTapClient`), `PlanetaryCharacterizationEngine` derives planetary physical parameters using **IAU 2015 Resolution B2/B3** nominal constants ($R_\odot = 695,700\text{ km}$, $R_\oplus = 6,378.137\text{ km}$, $R_J = 71,492\text{ km}$, $(GM)_\odot = 1.3271244 \times 10^{20}\text{ m}^3\text{s}^{-2}$, $1\text{ AU} = 149,597,870.700\text{ km}$):

1. **Planet-to-Star Radius Ratio** (box-model approximation):
   $$k = \frac{R_p}{R_*} \approx \sqrt{\delta}, \quad \sigma_k = \frac{\sigma_\delta}{2\sqrt{\delta}}$$
2. **Planetary Radius**:
   $$R_p = R_* \sqrt{\delta}, \quad \frac{\sigma_{R_p,\pm}}{R_p} = \sqrt{\left(\frac{\sigma_\delta}{2\delta}\right)^2 + \left(\frac{\sigma_{R_*,\pm}}{R_*}\right)^2}$$
3. **Orbital Semi-Major Axis** (Kepler's Third Law for $M_p \ll M_*$):
   $$a = \left(\frac{(GM)_\odot (M_*/M_\odot) P^2}{4\pi^2}\right)^{1/3}, \quad \frac{\sigma_a}{a} = \sqrt{\left(\frac{1}{3}\frac{\sigma_{M_*}}{M_*}\right)^2 + \left(\frac{2}{3}\frac{\sigma_P}{P}\right)^2}$$
4. **Model-Dependent Equilibrium Temperature**:
   $$T_{\text{eq}} = T_{\text{eff}} \sqrt{\frac{R_*}{a}} \left[ f (1 - A_B) \right]^{1/4}$$
   where $A_B \in [0, 1)$ is the assumed Bond albedo and $f \in \{0.25, 0.50, 2/3\}$ is the heat redistribution factor.
5. **Dual Uncertainty Propagation**:
   Every derived quantity is computed with both **Analytical First-Order Error Propagation** and **Deterministic Split-Normal Truncated Monte Carlo Sampling** ($20,000$ samples, reporting 16th/50th/84th percentiles).
6. **Box-Model Degeneracies**:
   Impact parameter ($b$) and orbital inclination ($i$) are explicitly labeled `DEGENERATE_FROM_BOX_MODEL`, and transits with $T_{\text{dur}} < 0.78\,T_{\text{dur,central}}(b=0)$ are automatically flagged `GRAZING_OR_HIGH_IMPACT_DURATION`. See `docs/PLANETARY_CHARACTERIZATION.md` for complete derivations and 3-system empirical benchmarks.

## 7. Realistic Limb-Darkened Transit Modeling & False-Positive Vetting (Phase 4B)

To overcome box-model degeneracies and finite-exposure distortion on Kepler long-cadence observations ($\Delta t_{\text{exp}} = \text{INT\_TIME} \times \text{NUM\_FRM} = 1625.35\text{ s} \approx 27.09\text{ min}$ active integration per $29.42\text{ min}$ cadence), Phase 4B introduces:

1. **Quadratic Limb-Darkened Occultation Model (`LimbDarkenedTransitModel`)**:
   Implements the Mandel & Agol (2002) quadratic surface-brightness profile $I(r) = 1 - u_1(1 - \sqrt{1-r^2}) - u_2(1 - \sqrt{1-r^2})^2$ (subject to Kipping 2013 positivity/monotonicity bounds $u_1 + u_2 \le 1, u_1 \ge 0, u_1 + 2u_2 \ge 0$) via closed-form concentric integration ($z=0$) and 64-node clustered Gauss-Legendre radial annulus intersection quadrature ($0 < z < 1 + p$), verified against an independent 4,001-node Python/NumPy Simpson reference to **$0.15\text{ ppm}$**.
2. **Finite-Exposure Boxcar Integration (`ExposureIntegrationConfig`)**:
   Integrates the instantaneous transit curve over $[t_i - \Delta t_{\text{exp}}/2, t_i + \Delta t_{\text{exp}}/2]$ with adaptive 11-to-21-node convergence verification (verified to **$0.30\text{ ppm}$** against a 51-node temporal Simpson reference).
3. **Multi-Start Physical Transit Fitter (`PhysicalTransitFitter`)**:
   Optimizes $(P, T_0, R_p/R_*, a/R_*, b, F_0, u_1, u_2)$ across 5 impact-parameter starting points ($b \in \{0.10, 0.45, 0.72, 0.85, 0.90\}$) and inverts the local Gauss-Newton Fisher matrix ($J^T W J$) to extract parameter uncertainties and correlations $\rho(R_p/R_*, b)$ and $\rho(a/R_*, b)$. On grazing hot Jupiter `TrES-2 b` ($b = 0.854$), physical modeling reduces the Phase 4A radius discrepancy from **$-13.1\%$ ($13.25\,R_\oplus$) to $+1.25\%$ ($15.43\,R_\oplus$ vs. published $15.24\,R_\oplus$)** with $\Delta\text{BIC} = +14,073.4$.
4. **False-Positive Vetting Engine (`TransitVettingEngine`)**:
   Evaluates template-weighted odd–even transit depth consistency ($Z_{\text{OE}}$), circular ($\phi=0.50$) and eccentric ($\phi \in [0.15, 0.85]$) secondary eclipse searches calibrated against the planetary reflection/thermal budget, grazing morphology ($T_{23}/T_{14}$), hydrogen-degeneracy planetary radius ceiling ($R_p \le 2.20\,R_J$), individual event dominance, and lag-1 residual autocorrelation. See `docs/TRANSIT_MODELING.md` and `docs/FALSE_POSITIVE_VETTING.md`.
