# ASTRA 1.0.0 — HORIZON Standalone Ingestion Guide

HORIZON is an expandable PostgreSQL astronomical catalog (`10,433,310` committed unique stellar sources across `16` checkpoints; configured expansion ceiling `50,000,000`).

## Control Commands (Run from `C:\astra`)
- **Check real status (with live PID check)**: `scripts\ingest-status.cmd`
- **Verify committed rows & checkpoints**: `scripts\ingest-verify.cmd`
- **Resume expansion safely**: `scripts\ingest-resume.cmd`
- **Pause cleanly at next checkpoint**: `scripts\ingest-stop.cmd`

## Storage Policy Note
At `3,894 MB` (`3.80 GiB`) for `10.43M` rows, reaching `50M` rows projects to `~18.2 GiB`. Within the `25 GiB` cumulative ceiling (`45+ GB` free SSD), reallocating the internal `9 GiB` DB sub-budget in `StorageQuotaManager` is required before expanding past `~24M` rows.
