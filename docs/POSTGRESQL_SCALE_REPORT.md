# ASTRA Phase 6C: PostgreSQL Scale & Performance Report (`10,048,314` Rows)

## 1. Storage Breakdown at `10,048,314` Rows
- **Total Database (`astra`)**: **`3,752 MB` (`3.66 GiB`)** (within `9.00 GiB` budget)
- **`stellar_sources` Table**: **`1,885 MB`**
- **`stellar_sources` Indexes**: **`1,854 MB`** (Primary Key `source_id`, `(ra_deg, dec_deg)`, `primary_name`, `tic_id`, `gaia_dr3_id`, `kic_id`)
- **WAL Size**: **`0 bytes`** active uncheckpointed WAL (`walMB=0.0` at milestone checkpoints)
- **Remaining SSD Space**: **`45.40 GiB`** free (`> 30 GiB` above the `15.0 GiB` minimum reserve)

## 2. Ingestion & Pagination Architecture
- Streaming `GZIPInputStream` -> Java `HashMap` batch dedup -> `TEMP TABLE` `COPY` -> `INSERT ... ON CONFLICT (source_id) DO NOTHING`, checkpointed per file in `horizon_ingestion_checkpoints`.
- `PrecisionIntelligenceView` queries `stellar_sources` via bounded `50`-row `LIMIT/OFFSET` pagination and B-tree `(ra_deg, dec_deg)` cone search (`searchStellarSourcesByCone`), never loading millions of rows into JVM/JavaFX memory.
