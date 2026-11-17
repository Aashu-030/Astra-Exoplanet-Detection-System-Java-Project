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

## 3. Light Curve Preprocessing Pipeline

Stellar light curves from space telescopes (Kepler/TESS) contain instrumental systematic trends, thermal drifts, and intrinsic stellar variability (e.g. starspots, rotation, solar-like oscillations).

The preprocessing workflow:
1. **Quality Flag Filtering**: Reject epochs flagged by NASA pipelines (e.g., thruster firings, cosmic ray hits, earth-shine contamination).
2. **Sigma-Clipping**: Robust iterative removal of positive outliers (flares) and unflagged instrumental spikes.
3. **Detrending**: 
   - Moving median filter with window size calibrated to exceed typical transit durations ($w \gg T_{dur}$, usually 2-3 days).
   - Spline or Gaussian Process detrending to preserve transit shape while eliminating red noise.
4. **Flux Normalization**: Centering relative out-of-transit flux to unity ($\mu = 1.0$).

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
