-- ASTRA Phase 6B: Precision — Million-Star Stellar Source Index, Remote Observations,
-- Checkpointed Progressive Benchmarks, ML Vetting Registry, and Chart Snapshots

CREATE TABLE IF NOT EXISTS stellar_sources (
    source_id VARCHAR(64) PRIMARY KEY,
    primary_name VARCHAR(128) NOT NULL,
    tic_id BIGINT,
    gaia_dr3_id BIGINT,
    kic_id BIGINT,
    epic_id BIGINT,
    ra_deg DOUBLE PRECISION NOT NULL,
    dec_deg DOUBLE PRECISION NOT NULL,
    teff_k DOUBLE PRECISION,
    radius_solar DOUBLE PRECISION,
    mass_solar DOUBLE PRECISION,
    logg DOUBLE PRECISION,
    metallicity_feh DOUBLE PRECISION,
    mag_t DOUBLE PRECISION,
    mag_g DOUBLE PRECISION,
    distance_pc DOUBLE PRECISION,
    mission_flags VARCHAR(32) NOT NULL DEFAULT '',
    confirmed_planet_count INTEGER NOT NULL DEFAULT 0,
    provenance VARCHAR(64) NOT NULL,
    dataset_version VARCHAR(32) NOT NULL,
    ingested_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_stellar_sources_ra_dec
    ON stellar_sources (ra_deg, dec_deg);
CREATE INDEX IF NOT EXISTS idx_stellar_sources_tic
    ON stellar_sources (tic_id) WHERE tic_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_stellar_sources_gaia
    ON stellar_sources (gaia_dr3_id) WHERE gaia_dr3_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_stellar_sources_kic
    ON stellar_sources (kic_id) WHERE kic_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_stellar_sources_name
    ON stellar_sources (primary_name);

CREATE TABLE IF NOT EXISTS remote_observations (
    obs_id VARCHAR(128) PRIMARY KEY,
    source_id VARCHAR(64) NOT NULL REFERENCES stellar_sources(source_id) ON DELETE CASCADE,
    mission VARCHAR(16) NOT NULL,
    sector_or_quarter VARCHAR(32),
    product_type VARCHAR(32) NOT NULL,
    data_url VARCHAR(512),
    local_cache_path VARCHAR(512),
    sha256_hex VARCHAR(64),
    size_bytes BIGINT NOT NULL DEFAULT 0,
    pinned BOOLEAN NOT NULL DEFAULT FALSE,
    evicted BOOLEAN NOT NULL DEFAULT FALSE,
    analyzed BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_remote_obs_source
    ON remote_observations (source_id);

CREATE TABLE IF NOT EXISTS benchmark_runs (
    run_id VARCHAR(64) PRIMARY KEY,
    mode VARCHAR(32) NOT NULL,
    cohort_type VARCHAR(32) NOT NULL,
    target_count INTEGER NOT NULL,
    completed_count INTEGER NOT NULL DEFAULT 0,
    recall DOUBLE PRECISION,
    precision_val DOUBLE PRECISION,
    pr_auc DOUBLE PRECISION,
    brier_score DOUBLE PRECISION,
    median_period_err_pct DOUBLE PRECISION,
    median_depth_err_ppm DOUBLE PRECISION,
    runtime_ms BIGINT NOT NULL DEFAULT 0,
    peak_ram_mb DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    status VARCHAR(24) NOT NULL,
    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS benchmark_results (
    result_id BIGSERIAL PRIMARY KEY,
    run_id VARCHAR(64) NOT NULL REFERENCES benchmark_runs(run_id) ON DELETE CASCADE,
    source_id VARCHAR(64) NOT NULL,
    known_period_d DOUBLE PRECISION,
    detected_period_d DOUBLE PRECISION,
    bls_sde DOUBLE PRECISION,
    tls_sde DOUBLE PRECISION,
    ml_vetting_prob DOUBLE PRECISION,
    disposition VARCHAR(48) NOT NULL,
    runtime_ms BIGINT NOT NULL DEFAULT 0,
    notes VARCHAR(255)
);

CREATE INDEX IF NOT EXISTS idx_benchmark_results_run
    ON benchmark_results (run_id);

CREATE TABLE IF NOT EXISTS ml_vetting_models (
    model_id VARCHAR(64) PRIMARY KEY,
    algorithm VARCHAR(48) NOT NULL,
    feature_names TEXT NOT NULL,
    train_size INTEGER NOT NULL,
    heldout_size INTEGER NOT NULL,
    heldout_pr_auc DOUBLE PRECISION NOT NULL,
    heldout_f1 DOUBLE PRECISION NOT NULL,
    heldout_brier DOUBLE PRECISION NOT NULL,
    enabled_by_default BOOLEAN NOT NULL DEFAULT FALSE,
    model_json TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE analysis_sessions
    ADD COLUMN IF NOT EXISTS snapshot_json TEXT;
