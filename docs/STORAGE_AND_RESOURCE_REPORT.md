# ASTRA Phase 6B: Storage, Hardware & Resource Report

## 1. Host Hardware Assessment
- **CPU**: 13th Gen Intel Core i5-13450HX (10 physical cores / 16 logical processors, 2400 MHz)
- **GPU**: NVIDIA GeForce RTX 3050 6GB Laptop GPU + Intel UHD Graphics
- **RAM**: 15.71 GiB total physical RAM (~3.10 GiB free at baseline)
- **SSD (`C:`)**: ~50.94 GiB free space at Phase 6B start (~423.77 GiB used)
- **Baseline ASTRA Footprint**: `C:\astra` = 213.20 MB; `~/.astra` = 884.88 MB; PostgreSQL `astra` = 8.38 MB

## 2. Mandatory Storage Limits (`StorageQuotaManager`)
- **Soft Additional Limit**: `20 GiB`
- **Hard Additional Ceiling**: `25 GiB`
- **Minimum Free SSD Reserve**: `15 GiB`
- **PostgreSQL Index Budget**: `3 GiB` (Actual after 1,000,000 stars: `347 MB` = 11.3% of budget)
- **Cached Observations Budget**: `12 GiB`

## 3. Protections Implemented
- **Pre-Download Reservations**: `StorageQuotaManager.tryReserve(requestedBytes, currentDbBytes)` checks both hard ceiling and `>= 15 GiB` SSD reserve before any download.
- **Automatic LRU Eviction**: `evictOldestUnpinned(...)` removes oldest unpinned cache/download files when approaching the soft limit or cache budget.
- **Pinned Dataset Protection**: Core calibration & demonstration targets (`Kepler-10`, `HAT-P-7`, `TrES-2`, `TRAPPIST-1`, `kepler_dr25`) and explicitly pinned paths are immune to eviction.
- **Rolling Observation Pipeline**: `DynamicObservationPipeline` enforces `Reserve -> Stage & SHA-256 Verify -> Analyze -> Persist -> Evict unpinned`.
- **FITS-Free Snapshot Restoration**: `analysis_sessions.snapshot_json` preserves historical session chart snapshots even after raw FITS files are evicted.
