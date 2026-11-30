# ASTRA HORIZON — Ingestion Stall Investigation & Reliability Report

## 1. Conclusive Diagnosis of Unchanged `10,433,310` Count
Non-destructive inspection proved:
1. **Process State**: `Win32_Process` confirmed **zero** running `HorizonStandaloneIngestor` Java processes (`java.exe` instances were only Maven wrapper + `AstraDesktopApp`).
2. **PostgreSQL Activity**: `pg_stat_activity` showed **zero** active ingestion queries or locks on database `astra`.
3. **Status File Audit**: `%USERPROFILE%\.astra\ingest.status.properties` contained `state=RUNNING`, `current=10048314`, `updatedAt=2026-11-30T18:23:18.196124600Z`, `message=Initializing resumable Gaia DR3 ingestion...`, whereas PostgreSQL already held `10,433,310` committed unique sources across `16` checkpoint rows in `horizon_ingestion_checkpoints`.
4. **Root Cause**: The prior `HorizonStandaloneIngestor` wrote `state=RUNNING` before `expandToMilestones(...)` with no PID tracking, no `try/catch` terminal status writer, and no live-PID verification in `printStatus(...)`. When that process exited, the status file remained permanently stuck at `RUNNING`.

## 2. Reliability & Logging Fixes Implemented
- **Stale-PID Detection (`HorizonStandaloneIngestor`)**: Persists `pid`, `provider`, and explicit `IngestionState` enum (`IDLE`, `INITIALIZING`, `DOWNLOADING`, `CHECKPOINTING`, `PAUSED`, `COMPLETED`, `FAILED`, `STALLED_OR_UNRESPONSIVE`). `printStatus(...)` verifies `ProcessHandle.of(pid).isAlive()` and flags exited processes as `STALLED_OR_UNRESPONSIVE` instead of falsely reporting `RUNNING`.
- **SLF4J Provider Fix (`astra-storage/pom.xml`)**: Promoted `ch.qos.logback:logback-classic` from `<scope>test</scope>` to compile/runtime scope, eliminating `SLF4J: No SLF4J providers were found.` in `scripts\ingest-status.cmd`.

## 3. Storage Policy Constraint for 50M Target
- At `3,894 MB` (`3.80 GiB`) for `10,433,310` rows (`1,958 MB` table + `1,923 MB` indexes), `50,000,000` rows projects to **`~18.2 GiB`**.
- `StorageQuotaManager.DEFAULT_DB_BUDGET_BYTES` is currently `9 GiB` inside the `25 GiB` cumulative ceiling (`45.14 GB` free SSD). Reaching 50M rows requires redistributing internal sub-budgets within the authorized `25 GiB` ceiling (e.g., `19 GiB` DB / `2.5 GiB` cache / `1.0 GiB` validation / `1.0 GiB` ML / `1.5 GiB` temp) without raising the overall `25 GiB` limit.
