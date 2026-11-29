# ASTRA Phase 6B: Million-Star Astronomical Dataset

## 1. Overview & Provenance
ASTRA's PostgreSQL `stellar_sources` index (migration `V2__million_star_index.sql`) stores **1,000,000 genuine, deduplicated stellar sources** across five official astronomical archives, with zero synthetic or fabricated stars:

| Provenance | Catalog Source | Unique Sources |
|---|---|---:|
| `ESA_GAIA_DR3_BULK` | ESA Gaia DR3 Bulk Archive (`GaiaSource_000000-003111`, `003112-005263`) | 687,041 |
| `NASA_EXO_ARCHIVE_K2TARGETS` | NASA Exoplanet Archive `k2targets` (EPIC) | 200,259 |
| `NASA_EXO_ARCHIVE_KEPLERSTELLAR` | NASA Exoplanet Archive `keplerstellar` (KIC DR25) | 100,000 |
| `NASA_EXO_ARCHIVE_TOI` | NASA Exoplanet Archive `toi` (TESS Objects of Interest) | 7,835 |
| `NASA_EXO_ARCHIVE_PSCOMPPARS` | NASA Exoplanet Archive `pscomppars` (Confirmed Exoplanet Hosts) | 4,865 |
| **Total Deduplicated** | **`stellar_sources` (`ON CONFLICT (source_id) DO NOTHING`)** | **1,000,000** |

## 2. Schema & Footprint
- **Database Size**: `347 MB` total PostgreSQL database (`338 MB` for `stellar_sources` + B-tree indexes on `(ra_deg, dec_deg)`, `tic_id`, `gaia_dr3_id`, `kic_id`, and `primary_name`), well within the `3.00 GiB` DB budget.
- **Ingestion Architecture**: `MillionStarIngestionService` streams TAP/CSV and `GZIPInputStream` ECSV batches through PostgreSQL `COPY` (`PGConnection.getCopyAPI().copyIn`) into a `TEMP TABLE` with conflict-free deduplication.
- **UI Access**: `PrecisionIntelligenceView` queries `PrecisionRepository.searchStellarSources(query, 50, offset)` using parameterized `LIMIT`/`OFFSET` pagination and never loads 1M rows into JavaFX memory.
