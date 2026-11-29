# ASTRA Phase 6C: Stellar Dataset Expansion & Identity Resolution (`10,048,314` Sources)

## 1. Achieved Expansion Milestones
ASTRA HORIZON expanded the deduplicated PostgreSQL `stellar_sources` index from `1,000,000` to **`10,048,314` genuine unique stellar sources** (achieving the **10M Stage C main expansion milestone**; the optional 15M/20M stretch was deferred to preserve runtime and headroom after completing 10M+):

| Milestone Stage | Unique Sources | DB Size | WAL Size | Notes |
|---|---:|---:|---:|---|
| `BASELINE_1M_AUDIT` | 1,000,000 | 432 MB | 0 bytes | Cross-catalog audit (`30` confirmed matches, `1` ambiguous) |
| `STAGE_3000000` | 3,052,698 | 1,103 MB | 0 bytes | Stage A |
| `STAGE_5000000` | 5,065,461 | 1,866 MB | 0 bytes | Stage B |
| **`STAGE_10000000`** | **`10,048,314`** | **`3,752 MB`** | **0 bytes** | **Stage C (Main Milestone)** |

## 2. Dataset Composition & Verified Observations
| Provenance | Unique Sources | Verified Observations |
|---|---:|---|
| `ESA_GAIA_DR3_BULK` | 9,735,355 | Catalog-indexed (on-demand MAST/TGLC discovery) |
| `NASA_EXO_ARCHIVE_K2TARGETS` | 200,259 | Verified (`has_verified_obs=TRUE`) |
| `NASA_EXO_ARCHIVE_KEPLERSTELLAR` | 100,000 | Verified (`has_verified_obs=TRUE`) |
| `NASA_EXO_ARCHIVE_TOI` | 7,835 | Verified (`has_verified_obs=TRUE`) |
| `NASA_EXO_ARCHIVE_PSCOMPPARS` | 4,865 | Verified (`has_verified_obs=TRUE`) |
| **Total** | **10,048,314** | **312,959** catalog-verified + rolling MAST discovery |

## 3. Astronomical Identity Resolution
- Cross-catalog coordinate matching (`<= 1.5 arcsec` unique vs. `<= 3.0 arcsec` ambiguous) recorded in `stellar_aliases` and `identity_audit_log` without blindly merging ambiguous neighbors.
