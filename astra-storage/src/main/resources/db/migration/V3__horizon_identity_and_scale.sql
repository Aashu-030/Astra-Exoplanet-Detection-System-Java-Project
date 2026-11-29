-- ASTRA Phase 6C HORIZON: Astronomical Identity Resolution, Cross-Catalog Aliases,
-- Ingestion Checkpoints, and 20M-Scale Telemetry

ALTER TABLE stellar_sources
    ADD COLUMN IF NOT EXISTS has_verified_obs BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS obs_mission VARCHAR(24);

UPDATE stellar_sources
SET has_verified_obs = TRUE,
    obs_mission = CASE
        WHEN provenance = 'NASA_EXO_ARCHIVE_KEPLERSTELLAR' THEN 'KEPLER'
        WHEN provenance = 'NASA_EXO_ARCHIVE_K2TARGETS' THEN 'K2'
        WHEN provenance = 'NASA_EXO_ARCHIVE_TOI' THEN 'TESS'
        WHEN provenance = 'NASA_EXO_ARCHIVE_PSCOMPPARS' THEN 'MULTI_EXO'
        ELSE obs_mission
    END
WHERE provenance IN (
    'NASA_EXO_ARCHIVE_KEPLERSTELLAR',
    'NASA_EXO_ARCHIVE_K2TARGETS',
    'NASA_EXO_ARCHIVE_TOI',
    'NASA_EXO_ARCHIVE_PSCOMPPARS'
) AND has_verified_obs = FALSE;

CREATE TABLE IF NOT EXISTS stellar_aliases (
    alias_id BIGSERIAL PRIMARY KEY,
    source_id VARCHAR(64) NOT NULL REFERENCES stellar_sources(source_id) ON DELETE CASCADE,
    catalog_name VARCHAR(32) NOT NULL,
    catalog_id VARCHAR(64) NOT NULL,
    match_method VARCHAR(32) NOT NULL,
    sep_arcsec DOUBLE PRECISION,
    match_confidence VARCHAR(24) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (catalog_name, catalog_id)
);

CREATE INDEX IF NOT EXISTS idx_stellar_aliases_source
    ON stellar_aliases (source_id);

CREATE TABLE IF NOT EXISTS identity_audit_log (
    audit_id BIGSERIAL PRIMARY KEY,
    stage_name VARCHAR(64) NOT NULL,
    raw_rows_seen BIGINT NOT NULL,
    duplicates_removed BIGINT NOT NULL,
    confirmed_matches BIGINT NOT NULL,
    ambiguous_matches BIGINT NOT NULL,
    unique_sources BIGINT NOT NULL,
    sources_with_obs BIGINT NOT NULL,
    db_size_bytes BIGINT NOT NULL,
    wal_size_bytes BIGINT NOT NULL DEFAULT 0,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS horizon_ingestion_checkpoints (
    file_name VARCHAR(128) PRIMARY KEY,
    provenance VARCHAR(64) NOT NULL,
    rows_seen BIGINT NOT NULL,
    rows_inserted BIGINT NOT NULL,
    completed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
