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

The Box-Least-Squares algorithm (Kovács, Zucker & Mazeh, 2002) models periodic transits as inverted box-shaped dips:

1. Phase folding: For test trial period $P$ and reference epoch $T_0$, fold timestamps into phase $\phi \in [0, 1)$:
   $$\phi_i = \left( \frac{t_i - T_0}{P} \right) \bmod 1$$
2. Binning and least-squares box fitting:
   Calculate signal residue (SR) across trial durations $q = T_{dur}/P$:
   $$SR = \max_{q, \phi} \frac{s^2}{r (1 - r)}$$
   where $s$ and $r$ are phase-binned flux weighted terms.
3. Signal Detection Efficiency (SDE):
   $$SDE = \frac{SR_{peak} - \langle SR \rangle}{\sigma_{SR}}$$
   Detections typically require $SDE \ge 7.0$ for candidate qualification.

## 5. False Positive Vetting Criteria

A detection candidate must undergo rigorous validation before being qualified as an exoplanetary candidate:
- **Even/Odd Transit Depth Test**: Reject eclipsing binary (EB) secondary eclipses where alternating depths differ due to distinct stellar surface temperatures.
- **Secondary Eclipse Check**: Search at phase $\phi = 0.5$ (for circular orbits) to rule out stellar companions.
- **Duration vs. Physical Limits**: Verify that duration does not exceed the theoretical maximum central transit duration ($b=0$).
