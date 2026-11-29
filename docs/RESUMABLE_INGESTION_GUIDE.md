# Resumable 50-Million-Star Ingestion Guide

## Windows CMD Launch Commands
- Start ingestion: `scripts\ingest-start.cmd [targetRows]` (default `50000000`)
- Resume ingestion: `scripts\ingest-resume.cmd [targetRows]`
- Check status: `scripts\ingest-status.cmd`
- Safely stop after current committed batch: `scripts\ingest-stop.cmd`
- Verify unique sources & DB integrity: `scripts\ingest-verify.cmd`

## Baseline & Forecast
- Current verified deduplicated count: **10,048,314** (`9,735,355` distinct Gaia DR3 IDs + cataloged hosts, `3,751.7 MB` PostgreSQL footprint, `~373 MB / 1M rows`).
- Forecasted 50M DB footprint: `~18.6 GiB` (+ `~2 GiB` WAL/temp), fitting within `44.13 GB` free SSD while preserving `> 15 GiB` reserve (requires user confirmation if exceeding the `25 GiB` cumulative ceiling).
