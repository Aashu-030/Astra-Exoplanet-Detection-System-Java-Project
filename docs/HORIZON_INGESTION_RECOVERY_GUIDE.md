# ASTRA HORIZON — Standalone Ingestion Recovery Guide

## 1. Checking Real Ingestion Status
```cmd
cd /d C:\astra
scripts\ingest-status.cmd
```
- `HorizonStandaloneIngestor` now verifies the recorded `pid` via `ProcessHandle` and flags stale status files as `STALLED_OR_UNRESPONSIVE`.

## 2. Verifying Committed Records & Checkpoints
```cmd
cd /d C:\astra
scripts\ingest-verify.cmd
```

## 3. Resuming Safely (When No Ingestor PID Is Alive)
```cmd
cd /d C:\astra
scripts\ingest-resume.cmd
```
- Automatically skips all `16` completed partitions recorded in `horizon_ingestion_checkpoints`.
- To pause safely at the next checkpoint boundary from another terminal:
```cmd
scripts\ingest-stop.cmd
```
