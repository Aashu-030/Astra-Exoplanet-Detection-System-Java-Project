# ASTRA PHASE 6C: HORIZON Architecture

## 1. System Overview
ASTRA HORIZON transforms ASTRA NEXUS into a multi-million-star astronomical research workstation with:
- **Hybrid BLS+TLS Transit Detection** (`HybridTransitDetector`, `TransitLeastSquaresAnalyzer`, `BoxLeastSquaresAnalyzer`, `AdaptiveLightCurvePreprocessor`).
- **PostgreSQL Multi-Million-Star Index & Identity Resolution** (`V3__horizon_identity_and_scale.sql`, `HorizonIdentityAndExpansionService`, `PrecisionRepository`, `stellar_sources`, `stellar_aliases`, `identity_audit_log`).
- **25 GiB Cumulative Storage Guard** (`StorageQuotaManager`: `9 GiB` DB, `7 GiB` dynamic cache, `3 GiB` validation, `2 GiB` ML/reports, `4 GiB` temp/WAL/overhead, `20 GiB` soft, `25 GiB` hard, `>= 15 GiB` SSD reserve).
- **Advisory ML Vetting & Bayesian MCMC** (`MlCandidateVettingModel` trained on `22,640` Kepler DR25 KOIs+TCEs, `BayesianTransitCharacterizer`).
- **Hardware Telemetry & CPU Fallback** (`PrecisionIntelligenceView` in 13th workspace).
