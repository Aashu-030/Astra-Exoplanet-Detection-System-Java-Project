# ASTRA Phase 4A: Planetary Physical Characterization & Uncertainty Propagation

**Module Locations**:
- `astra-core`: `org.astra.core.characterization.*` (`PlanetaryCharacterizationEngine`, `PlanetaryCharacterizationResult`, `StellarParameters`, `CatalogPlanetReference`, `CharacterizationAssumptions`, `MeasuredParameter`, `CharacterizationResultExporter`)
- `astra-astronomy`: `org.astra.astronomy.catalog.NasaExoplanetTapClient`

---

## 1. Scientific Scope & Provenance Separation

Transit photometry measures the **relative** diminution of stellar flux during a planetary occultation. Deriving absolute planetary physical parameters ($R_p$, $a$, $T_{\text{eq}}$) requires combining transit observables with host-star properties ($R_*, M_*, T_{\text{eff}}$) and explicit physical assumptions.

To maintain strict scientific integrity, ASTRA categorizes every parameter in its internal data models, CLI outputs, JavaFX workbench, and JSON/CSV exports into five distinct provenance classes:

| Provenance Tag | Definition | Examples |
| :--- | :--- | :--- |
| **`OBSERVED`** | Directly measured from telescope photometry or extracted from calibrated FITS headers. | Observation baseline, valid cadence count, observed box transit depth $\delta$ ($\text{ppm}$). |
| **`FITTED`** | Estimated by ASTRA's weighted Box Least Squares (BLS) periodogram fit. | Orbital period $P$ ($\text{days}$), mid-transit epoch $T_0$ ($\text{BJD}$), box duration $T_{\text{dur}}$ ($\text{hours}$). |
| **`STELLAR_CATALOG`** | Host-star parameters retrieved from the NASA Exoplanet Archive TAP service with source table and publication citation. | $R_*$ ($R_\odot$), $M_*$ ($M_\odot$), $T_{\text{eff}}$ ($\text{K}$), $\log_{10}(L_*/L_\odot)$, $\log g$, $[\text{Fe/H}]$. |
| **`ASSUMED`** | Explicit user-configurable model assumptions required for radiative or orbital calculations. | Bond albedo $A_B \in [0, 1)$, heat redistribution factor $f \in [0.25, 2/3]$, circular orbit ($e = 0$). |
| **`DERIVED`** | Physical quantities calculated by ASTRA from `OBSERVED` + `FITTED` + `STELLAR_CATALOG` + `ASSUMED` inputs, with full uncertainty propagation. | $R_p/R_*$, $R_p$ ($R_\oplus, R_J, \text{km}$), $a$ ($\text{AU}, \text{km}, a/R_*$), $T_{\text{eq}}$ ($\text{K}$), central chord duration $T_{\text{dur}}(b=0)$. |
| **`CATALOG`** | Externally published planetary parameters from the NASA Exoplanet Archive, used **strictly for post-characterization comparison** and never injected into ASTRA's derivation engine. | Published $R_{p,\text{cat}}$, $a_{\text{cat}}$, $T_{\text{eq,cat}}$. |

---

## 2. Host-Star Properties & Anti-Misidentification Safeguards

### 2.1 Authoritative Coordinate Matching
During Phase 3B/3C, we discovered that `kplr010666592-2009131105131_llc.fits` (`KIC 10666592`) is actually **`HAT-P-7`** ($\text{RA} = 292.24728^\circ, \text{Dec} = +47.96952^\circ$), whereas **`Kepler-10`** is `KIC 11904151` ($\text{RA} = 285.67930^\circ, \text{Dec} = +50.24148^\circ$).

To prevent target misidentification:
1. **`NasaExoplanetTapClient` anchors lookups on the exact J2000 sky coordinates (`RA_OBJ`, `DEC_OBJ`) stored in the FITS primary header**, querying a $\pm 0.008^\circ$ bounding box on `https://exoplanetarchive.ipac.caltech.edu/TAP/sync` and verifying that the spherical angular separation is $\le 25\text{ arcsec}$:
   $$\Delta\theta = 2\arcsin\sqrt{\sin^2\left(\frac{\Delta\delta}{2}\right) + \cos\delta_1\cos\delta_2\sin^2\left(\frac{\Delta\alpha}{2}\right)}$$
2. **Cross-Identifier Conflict Detection (`verifyNoIdentifierConflict`)**: If a caller supplies a target identifier naming a specific system (e.g., `"Kepler-10"` or `"TIC 377780790"`) whose coordinates actually resolve to a different host star (e.g., `"HAT-P-7"` / `"TIC 424865156"`), `NasaExoplanetTapClient` throws an immediate `SecurityException` rather than silently returning the wrong star.
3. **Individual Solutions vs. Composite Records**: By default, ASTRA queries individual published solutions (`ps where default_flag=1`). When a default solution paper omits a stellar property (for instance, an RV-only or TTV-only follow-up paper where `st_rad` or `st_mass` is `null`), ASTRA supplements only the missing fields from `pscomppars` and explicitly tags each supplemented parameter's provenance string with `(pscomppars supplement)`.

---

## 3. Physical Characterization Equations & Nominal Constants

ASTRA adheres to **IAU 2015 Resolution B2 / B3** nominal solar and planetary conversion constants and **IAU 2012** exact Astronomical Unit definition:

- **Nominal Solar Radius**: $R_\odot = 695,700.0\text{ km}$
- **Nominal Earth Equatorial Radius**: $R_\oplus = 6,378.137\text{ km}$ ($R_\odot / R_\oplus = 109.07558116$)
- **Nominal Jupiter Equatorial Radius**: $R_J = 71,492.0\text{ km}$ ($R_\odot / R_J = 9.73115873$)
- **Nominal Solar Mass Parameter**: $(GM)_\odot = 1.3271244 \times 10^{20}\text{ m}^3\,\text{s}^{-2}$
- **Astronomical Unit**: $1\text{ AU} = 149,597,870.700\text{ km}$ ($1\text{ AU} / R_\odot = 215.03215567$)

### 3.1 Planet-to-Star Radius Ratio ($R_p / R_*$)
Under the box-model approximation (neglecting stellar limb darkening and third-light contamination):
$$k = \frac{R_p}{R_*} \approx \sqrt{\delta}$$
First-order analytical uncertainty:
$$\sigma_k = \frac{\sigma_\delta}{2\sqrt{\delta}}$$

### 3.2 Planetary Radius ($R_p$)
When stellar radius $R_*$ is available:
$$R_p = k \, R_* = \sqrt{\delta}\, R_*$$
Converted to Earth radii ($R_\oplus$), Jupiter radii ($R_J$), and kilometers ($\text{km}$). First-order analytical uncertainty (supporting asymmetric $\sigma_{R_*,+}, \sigma_{R_*,-}$):
$$\frac{\sigma_{R_p,\pm}}{R_p} = \sqrt{\left(\frac{\sigma_\delta}{2\delta}\right)^2 + \left(\frac{\sigma_{R_*,\pm}}{R_*}\right)^2}$$

### 3.3 Orbital Semi-Major Axis ($a$)
From Kepler's Third Law in the planetary limit ($M_p \ll M_*$):
$$a = \left( \frac{(GM)_\odot (M_*/M_\odot) P^2}{4\pi^2} \right)^{1/3}$$
First-order analytical uncertainty:
$$\frac{\sigma_a}{a} = \sqrt{\left(\frac{1}{3}\frac{\sigma_{M_*}}{M_*}\right)^2 + \left(\frac{2}{3}\frac{\sigma_P}{P}\right)^2}$$
When both $M_*$ and $R_*$ are available, ASTRA also computes the dimensionless scaled semi-major axis $a / R_*$.

### 3.4 Model-Dependent Equilibrium Temperature ($T_{\text{eq}}$)
Assuming radiative equilibrium between absorbed stellar flux and planetary thermal emission:
$$T_{\text{eq}} = T_{\text{eff}} \sqrt{\frac{R_*}{a}} \left[ f (1 - A_B) \right]^{1/4}$$
where:
- $A_B \in [0, 1)$ is the assumed Bond albedo (default $A_B = 0.0$ to match standard catalog conventions; configurable to e.g. $0.30$ for Earth-like albedo).
- $f$ is the heat redistribution factor:
  - $f = 1/4 = 0.25$: Uniform global ($4\pi$) atmospheric heat redistribution.
  - $f = 1/2 = 0.50$: Uniform dayside-only ($2\pi$) redistribution (tidally locked, no day-night transport).
  - $f = 2/3 \approx 0.6667$: Instantaneous reradiation (bare rock with zero atmospheric circulation).

> **Scientific Disclaimer**: $T_{\text{eq}}$ is a theoretical blackbody radiative-balance estimate. It neglects greenhouse warming, internal heat flux, and atmospheric dynamics, and is never reported as a measured surface temperature.

### 3.5 Transit Geometry & Box-Model Degeneracies
For a circular orbit ($e = 0$) with central impact parameter ($b = 0$), the theoretical maximum transit chord duration is:
$$T_{\text{dur,central}}(b=0) = \frac{P}{\pi} \arcsin\left( \frac{R_* + R_p}{a} \right) = \frac{P}{\pi} \arcsin\left( \frac{1 + k}{a/R_*} \right)$$
A 1D rectangular box-model fit measures total duration $T_{\text{dur}}$ and average depth $\delta$, but cannot separate ingress/egress duration ($T_{14}$ vs. $T_{23}$) or stellar limb darkening. Consequently:
- Impact parameter ($b$) and orbital inclination ($i$) are explicitly labeled **`DEGENERATE_FROM_BOX_MODEL`**.
- When $T_{\text{dur,obs}} < 0.78 \, T_{\text{dur,central}}(b=0)$, ASTRA automatically raises the diagnostic flag **`GRAZING_OR_HIGH_IMPACT_DURATION`**, alerting the researcher that the transit chord is likely high-impact ($b \gtrsim 0.7$) or V-shaped grazing, which causes box-model depth $\delta$ to underestimate the true geometric $(R_p/R_*)^2$.

---

## 4. Dual Uncertainty Propagation (Analytical + Split-Normal Monte Carlo)

Because stellar catalog uncertainties are frequently asymmetric (e.g., $R_* = 2.00^{+0.28}_{-0.15}\,R_\odot$) and Kepler's Third Law / radiative equilibrium equations are nonlinear, `PlanetaryCharacterizationEngine` computes **both**:
1. **Analytical First-Order Gaussian Error Propagation** (partial derivatives around the nominal mode).
2. **Deterministic Split-Normal Truncated Monte Carlo Sampling** ($N = 20,000$ samples by default, fixed seed `20260401L`):
   - Each input parameter ($\delta, P, R_*, M_*, T_{\text{eff}}$) is sampled from a two-piece split-normal distribution matching its upper ($\sigma_+$) and lower ($\sigma_-$) uncertainties, truncated strictly above physical positive floors via rejection sampling.
   - Derived distributions are summarized by the **50th percentile (median)** and **16th / 84th percentiles** ($68.27\%$ credible interval).

---

## 5. Real Astronomical Validation on Three Authentic Kepler Systems

All three systems below were characterized end-to-end starting from raw NASA Kepler FITS light curves $\rightarrow$ Phase 3A transit-preserving preprocessing $\rightarrow$ Phase 3B blind BLS transit detection $\rightarrow$ live NASA Exoplanet Archive TAP coordinate lookup $\rightarrow$ Phase 4A `PlanetaryCharacterizationEngine`.

### 5.1 System 1: `Kepler-10 b` (`KIC 11904151`, Quarter 2 FITS)
- **Host Star Match**: `Kepler-10` (`TIC 377780790`, angular separation $0.70''$)
- **Retrieved Stellar Properties**: $R_* = 1.065 \pm 0.009\,R_\odot$, $M_* = 0.910 \pm 0.021\,M_\odot$, $T_{\text{eff}} = 5708 \pm 28\text{ K}$ (Dumusque et al. 2014 / Bonomo et al. 2025)

| Parameter | Provenance | ASTRA Phase 4A Value | NASA Exoplanet Archive Catalog (`Kepler-10 b`) | Agreement / Scientific Notes |
| :--- | :--- | :--- | :--- | :--- |
| Orbital Period $P$ ($\text{d}$) | `FITTED` | $0.837725 \pm 0.000012$ | $0.837491 \pm 0.000000$ | $+0.028\%$ (single-quarter Q2 baseline) |
| Transit Depth $\delta$ ($\text{ppm}$) | `OBSERVED` | $158.6 \pm 2.8$ | $192 \pm 1$ (limb-darkened central peak) | Box-average depth vs. Mandel-Agol central peak |
| Box Duration $T_{\text{dur}}$ ($\text{h}$) | `FITTED` | $1.567 \pm 0.245$ | $1.811 \pm 0.014$ ($T_{14}$) | Central $b=0$ chord = $1.933\text{ h}$ |
| Radius Ratio $R_p/R_*$ | `DERIVED` | $0.01259 \pm 0.00011$ | $0.01266 \pm 0.00010$ | **Within $0.5\sigma$ ($0.55\%$ difference)** |
| Planet Radius $R_p$ ($R_\oplus$) | `DERIVED` | **$1.463 \pm 0.018\,R_\oplus$** (MC: $1.463^{+0.018}_{-0.018}$) | **$1.470^{+0.030}_{-0.020}\,R_\oplus$** | **Within $0.3\sigma$ ($0.48\%$ difference)** |
| Planet Radius $R_p$ ($\text{km}$) | `DERIVED` | $9,330 \pm 114\text{ km}$ | $9,376\text{ km}$ | Rocky ultra-short-period super-Earth confirmed |
| Semi-Major Axis $a$ ($\text{AU}$) | `DERIVED` | **$0.01685 \pm 0.00013\text{ AU}$** | **$0.01685 \pm 0.00013\text{ AU}$** | **Exact match to 4 significant digits** |
| Scaled Semi-Major Axis $a/R_*$ | `DERIVED` | $3.40 \pm 0.04$ | $3.40 \pm 0.03$ | Exact match |
| Equilibrium Temp $T_{\text{eq}}$ ($\text{K}$) | `DERIVED` | **$2188 \pm 16\text{ K}$** ($A_B=0, f=0.25$) | **$2188 \pm 16\text{ K}$** | **Exact match** |

### 5.2 System 2: `HAT-P-7 b` (`KIC 10666592`, Quarter 0 FITS)
- **Host Star Match**: `HAT-P-7` (`TIC 424865156`, angular separation $0.23''$)
- **Retrieved Stellar Properties**: $R_* = 2.000 \pm 0.280\,R_\odot$, $M_* = 1.560 \pm 0.680\,M_\odot$, $T_{\text{eff}} = 6389 \pm 17\text{ K}$ (Stassun et al. 2017 / Pál et al. 2008)

| Parameter | Provenance | ASTRA Phase 4A Value | NASA Exoplanet Archive Catalog (`HAT-P-7 b`) | Agreement / Scientific Notes |
| :--- | :--- | :--- | :--- | :--- |
| Orbital Period $P$ ($\text{d}$) | `FITTED` | $2.203816 \pm 0.000047$ | $2.204740 \pm 0.000017$ | $-0.042\%$ (9.7-day Q0 baseline) |
| Transit Depth $\delta$ ($\text{ppm}$) | `OBSERVED` | $6094.7 \pm 9.7$ | $6000 \pm 5$ | $+1.58\%$ |
| Box Duration $T_{\text{dur}}$ ($\text{h}$) | `FITTED` | $3.574 \pm 0.245$ | $3.943 \pm 0.017$ | Central $b=0$ chord = $4.477\text{ h}$ |
| Radius Ratio $R_p/R_*$ | `DERIVED` | $0.07807 \pm 0.00006$ | $0.07746 \pm 0.00003$ | $+0.79\%$ |
| Planet Radius $R_p$ ($R_\oplus$) | `DERIVED` | **$17.031 \pm 2.384\,R_\oplus$** (MC: $17.062^{+2.393}_{-2.408}$) | **$16.926 \pm 2.354\,R_\oplus$** | **Within $0.05\sigma$ ($0.62\%$ difference)** |
| Planet Radius $R_p$ ($R_J$) | `DERIVED` | **$1.522^{+0.213}_{-0.215}\,R_J$** | **$1.510 \pm 0.210\,R_J$** | Inflated hot Jupiter radius recovered |
| Semi-Major Axis $a$ ($\text{AU}$) | `DERIVED` | **$0.03844 \pm 0.00558\text{ AU}$** | **$0.03809 \pm 0.00019\text{ AU}$** | **Within $0.06\sigma$ ($0.92\%$ difference)** |
| Equilibrium Temp $T_{\text{eq}}$ ($\text{K}$) | `DERIVED` | $2222 \pm 224\text{ K}$ ($f=0.25$) / $2642\text{ K}$ ($f=0.50$) | $2225\text{ K}$ ($f=0.25$) / $2733\text{ K}$ (dayside) | Catalog entry uses dayside redistribution |

### 5.3 System 3: `TrES-2 b / Kepler-1 b` (`KIC 11446443`, Quarter 0 FITS)
- **Host Star Match**: `TrES-2` (`TIC 399860444`, angular separation $0.15''$)
- **Retrieved Stellar Properties**: $R_* = 1.120 \pm 0.070\,R_\odot$, $M_* = 1.360 \pm 0.300\,M_\odot$, $T_{\text{eff}} = 5850 \pm 50\text{ K}$

| Parameter | Provenance | ASTRA Phase 4A Value | NASA Exoplanet Archive Catalog (`TrES-2 b`) | Agreement / Scientific Notes |
| :--- | :--- | :--- | :--- | :--- |
| Orbital Period $P$ ($\text{d}$) | `FITTED` | $2.470012 \pm 0.000041$ | $2.470630 \pm 0.000010$ | $-0.025\%$ (9.7-day Q0 baseline) |
| Transit Depth $\delta$ ($\text{ppm}$) | `OBSERVED` | $11758.9 \pm 30.3$ (box mean) | $16000 \pm 250$ (V-shaped trough) | **Grazing transit ($b \approx 0.85, i = 83.87^\circ$)** |
| Box Duration $T_{\text{dur}}$ ($\text{h}$) | `FITTED` | $1.200 \pm 0.245$ (box FWHM) | $1.797 \pm 0.015$ ($T_{14}$) | Central $b=0$ chord = $2.762\text{ h}$ |
| Planet Radius $R_p$ ($R_\oplus$) | `DERIVED` | $13.247 \pm 0.828\,R_\oplus$ ($1.182\,R_J$) | $15.244 \pm 0.897\,R_\oplus$ ($1.360\,R_J$) | $-13.1\%$ due to grazing V-shaped box average |
| Semi-Major Axis $a$ ($\text{AU}$) | `DERIVED` | $0.03962 \pm 0.00291\text{ AU}$ | $0.03568 \pm 0.00042\text{ AU}$ | Reflects Stassun $1.36\,M_\odot$ vs Sozzetti $0.98\,M_\odot$ |
| Equilibrium Temp $T_{\text{eq}}$ ($\text{K}$) | `DERIVED` | **$1500 \pm 73\text{ K}$** | **$1466 \pm 9\text{ K}$** | **Within $0.46\sigma$ ($2.3\%$ difference)** |
| Diagnostic Warning Flag | `DERIVED` | **`[GRAZING_OR_HIGH_IMPACT_DURATION]`** | Confirmed grazing ($b = 0.854$) | Automatically detected by ASTRA ($T_{\text{dur}} \ll T_{\text{central}}$) |

#### Root-Cause Analysis of `TrES-2 b` Radius Discrepancy ($1.182\,R_J$ vs. $1.360\,R_J$)
`TrES-2 b` is one of the highest-impact-parameter transiting hot Jupiters in the Kepler field ($i = 83.87^\circ, b \approx 0.854$; O'Donovan et al. 2006, Kipping & Bakos 2011). Because the planet crosses near the limb of the star:
1. Its transit profile is strongly **V-shaped** rather than flat-bottomed, and the chord traverses only the darker limb-darkened outer annulus of the stellar disk.
2. A rectangular box-model averages the flux drop across the V-shaped profile ($\delta_{\text{box}} = 1.176\%$), whereas a limb-darkened Mandel & Agol (2002) fit accounting for $b = 0.854$ recovers $(R_p/R_*)^2 \approx 1.57\%$.
3. Crucially, ASTRA's geometry diagnostic compares the fitted duration ($1.20\text{ h}$) against the theoretical central chord duration ($2.76\text{ h}$) and **automatically flags `GRAZING_OR_HIGH_IMPACT_DURATION`**, warning the user that the box-model radius is a lower bound.
