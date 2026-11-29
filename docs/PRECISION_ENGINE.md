# ASTRA Phase 6B: Precision Scientific Engine

## 1. Execution Modes (`AnalysisMode`)
- **`RAPID_SCAN`**: Fast baseline `LightCurvePreprocessor` + `BoxLeastSquaresAnalyzer` (BLS) + rule-based/ML vetting for high-throughput survey screening.
- **`PRECISION_ANALYSIS`**: `AdaptiveLightCurvePreprocessor` (asymmetric flare masking + iterative transit-masked continuum detrending + Pont et al. 2006 red-noise $\beta$ estimation) + `TransitLeastSquaresAnalyzer` (TLS) + `PhysicalTransitFitter` (Mandel-Agol quadratic limb darkening + finite-exposure supersampling) + Kepler DR25 ML Candidate Vetting (`kepler-dr25-rf-v1`).
- **`DEEP_RESEARCH`**: Full `PRECISION_ANALYSIS` pipeline plus `BayesianTransitCharacterizer` (4-chain Metropolis-within-Gibbs MCMC posterior sampler with ridge-aligned $(b, a/R_*)$ proposals, Gelman-Rubin $\hat{R}$, and Effective Sample Size diagnostics).

## 2. Transit Least Squares (`TransitLeastSquaresAnalyzer`)
- Replaces flat boxcar templates with a 64-bin normalized limb-darkened ingress/egress template computed via `LimbDarkenedTransitModel` and `ExposureIntegrationConfig.keplerLongCadenceDefault()`.
- Uses stellar-density-aware transit duration bounds ($T_{14} \propto P^{1/3}\rho_*^{-1/3}$) when host-star parameters are available.
- Computes odd/even transit depth significance (`oddEvenSigma`), secondary eclipse significance (`secondaryEclipseSigma`), and $\Delta\text{BIC}$ vs. flat-box template (`deltaBicVsBox`).

## 3. Adaptive Preprocessing (`AdaptiveLightCurvePreprocessor`)
- **Asymmetric Flare Masking**: Masks sharp positive excursions ($> 4.5\sigma_{\text{MAD}}$) and decay tails while preserving negative transit dips.
- **Transit-Preserving Continuum**: Masks trial transit windows during local continuum estimation and measures `attenuationFraction` directly.
- **Correlated Noise**: Estimates time-binned Pont et al. (2006) $\beta \in [1.0, 4.0]$ and CDPP (ppm).

## 4. Threshold Reconciliation
- `SurveyConfig.DEFAULT_MIN_SDE = 6.5`: Survey candidate retention cutoff.
- `SurveyConfig.STRONG_CANDIDATE_SDE = 7.0`: Automatic `DETECTION_CANDIDATE` threshold (`TRANSIT_LIKE` and $\text{SDE} \ge 7.0$).
- `SurveyConfig.MARGINAL_VERIFICATION_MIN_SDE = 5.5`: Marginal detections ($5.5 \le \text{SDE} < 7.0$) route to `ADDITIONAL_VERIFICATION_REQUIRED`.
