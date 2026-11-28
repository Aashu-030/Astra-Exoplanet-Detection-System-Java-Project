-- ASTRA Phase 5C Normalized Scientific Research Schema (PostgreSQL 16+)
-- Versioned schema migration V1: targets, catalog, images/WCS, analysis sessions,
-- transit/physical/vetting results, wide-field surveys, managed file cache, and export/provenance.

CREATE TABLE IF NOT EXISTS schema_migrations (
    version INTEGER PRIMARY KEY,
    description VARCHAR(255) NOT NULL,
    checksum VARCHAR(64) NOT NULL,
    applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 1. Managed File Cache (verified SHA-256 hashes, never stores raw multi-MB FITS blobs in DB)
CREATE TABLE IF NOT EXISTS managed_file_cache (
    file_id VARCHAR(64) PRIMARY KEY,
    logical_name VARCHAR(255) NOT NULL,
    cache_path TEXT NOT NULL,
    sha256_hex VARCHAR(64) NOT NULL,
    size_bytes BIGINT NOT NULL CHECK (size_bytes >= 0),
    media_type VARCHAR(64) NOT NULL,
    source_uri TEXT,
    verified_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (sha256_hex, size_bytes)
);

-- 2. Astronomical Targets & Stellar Parameters
CREATE TABLE IF NOT EXISTS astronomical_targets (
    target_id VARCHAR(64) PRIMARY KEY,
    canonical_name VARCHAR(128) NOT NULL,
    ra_deg DOUBLE PRECISION NOT NULL CHECK (ra_deg >= 0.0 AND ra_deg < 360.0),
    dec_deg DOUBLE PRECISION NOT NULL CHECK (dec_deg >= -90.0 AND dec_deg <= 90.0),
    primary_mission VARCHAR(32),
    apparent_mag DOUBLE PRECISION,
    is_favorite BOOLEAN NOT NULL DEFAULT FALSE,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (canonical_name)
);

CREATE TABLE IF NOT EXISTS stellar_parameters (
    stellar_param_id VARCHAR(64) PRIMARY KEY,
    target_id VARCHAR(64) NOT NULL REFERENCES astronomical_targets(target_id) ON DELETE CASCADE,
    radius_solar DOUBLE PRECISION,
    radius_err_solar DOUBLE PRECISION,
    mass_solar DOUBLE PRECISION,
    mass_err_solar DOUBLE PRECISION,
    teff_k DOUBLE PRECISION,
    teff_err_k DOUBLE PRECISION,
    distance_pc DOUBLE PRECISION,
    source_reference VARCHAR(255) NOT NULL,
    retrieved_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 3. Cataloged Exoplanets (strictly separated from independently detected candidates)
CREATE TABLE IF NOT EXISTS catalog_exoplanets (
    catalog_planet_id VARCHAR(64) PRIMARY KEY,
    planet_name VARCHAR(128) NOT NULL UNIQUE,
    host_name VARCHAR(128) NOT NULL,
    ra_deg DOUBLE PRECISION NOT NULL CHECK (ra_deg >= 0.0 AND ra_deg < 360.0),
    dec_deg DOUBLE PRECISION NOT NULL CHECK (dec_deg >= -90.0 AND dec_deg <= 90.0),
    orbital_period_days DOUBLE PRECISION,
    orbital_period_err DOUBLE PRECISION,
    planet_radius_earth DOUBLE PRECISION,
    planet_radius_err DOUBLE PRECISION,
    planet_mass_earth DOUBLE PRECISION,
    semi_major_axis_au DOUBLE PRECISION,
    equilibrium_temp_k DOUBLE PRECISION,
    discovery_method VARCHAR(64),
    discovery_year INTEGER,
    catalog_table VARCHAR(32) NOT NULL DEFAULT 'pscomppars',
    reference_label TEXT,
    retrieved_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_catalog_exoplanets_host ON catalog_exoplanets(host_name);
CREATE INDEX IF NOT EXISTS idx_catalog_exoplanets_coords ON catalog_exoplanets(ra_deg, dec_deg);

-- 4. Telescope Observation Metadata
CREATE TABLE IF NOT EXISTS observation_metadata (
    obs_record_id VARCHAR(64) PRIMARY KEY,
    target_id VARCHAR(64) NOT NULL REFERENCES astronomical_targets(target_id) ON DELETE CASCADE,
    mission VARCHAR(32) NOT NULL,
    obs_id VARCHAR(128) NOT NULL,
    sector_or_quarter VARCHAR(64),
    cadence_seconds DOUBLE PRECISION,
    baseline_days DOUBLE PRECISION,
    file_id VARCHAR(64) REFERENCES managed_file_cache(file_id) ON DELETE SET NULL,
    source_uri TEXT,
    ingested_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (mission, obs_id)
);

-- 5. Sky Vision: Imported Astronomical Images, WCS Solutions & Exoplanet Matches
CREATE TABLE IF NOT EXISTS sky_vision_images (
    image_id VARCHAR(64) PRIMARY KEY,
    image_name VARCHAR(255) NOT NULL,
    file_id VARCHAR(64) REFERENCES managed_file_cache(file_id) ON DELETE SET NULL,
    width_px INTEGER NOT NULL CHECK (width_px > 0),
    height_px INTEGER NOT NULL CHECK (height_px > 0),
    center_ra_deg DOUBLE PRECISION CHECK (center_ra_deg >= 0.0 AND center_ra_deg < 360.0),
    center_dec_deg DOUBLE PRECISION CHECK (center_dec_deg >= -90.0 AND center_dec_deg <= 90.0),
    radius_deg DOUBLE PRECISION,
    pixel_scale_arcsec DOUBLE PRECISION,
    wcs_source VARCHAR(64) NOT NULL,
    wcs_json TEXT,
    catalog_retrieved_at TIMESTAMPTZ,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS sky_vision_matches (
    match_id VARCHAR(64) PRIMARY KEY,
    image_id VARCHAR(64) NOT NULL REFERENCES sky_vision_images(image_id) ON DELETE CASCADE,
    host_name VARCHAR(128) NOT NULL,
    ra_deg DOUBLE PRECISION NOT NULL,
    dec_deg DOUBLE PRECISION NOT NULL,
    pixel_x DOUBLE PRECISION,
    pixel_y DOUBLE PRECISION,
    planet_count INTEGER NOT NULL DEFAULT 0,
    planets_summary TEXT,
    reference_label TEXT
);

-- 6. Analysis Sessions (Preprocessing, BLS Candidates, Physical Fit, Characterization, Vetting)
CREATE TABLE IF NOT EXISTS analysis_sessions (
    session_id VARCHAR(64) PRIMARY KEY,
    session_name VARCHAR(255) NOT NULL,
    target_id VARCHAR(64) REFERENCES astronomical_targets(target_id) ON DELETE SET NULL,
    target_name VARCHAR(128) NOT NULL,
    mission VARCHAR(32),
    file_id VARCHAR(64) REFERENCES managed_file_cache(file_id) ON DELETE SET NULL,
    source_file_name VARCHAR(255),
    epoch_count INTEGER,
    baseline_days DOUBLE PRECISION,
    preprocessing_config_json TEXT NOT NULL,
    bls_config_json TEXT NOT NULL,
    workflow_stage VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'COMPLETED',
    provenance_notes TEXT,
    scientific_limitations TEXT,
    snapshot_json TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_analysis_sessions_target ON analysis_sessions(target_name);
CREATE INDEX IF NOT EXISTS idx_analysis_sessions_created ON analysis_sessions(created_at DESC);

CREATE TABLE IF NOT EXISTS transit_candidates (
    candidate_id VARCHAR(64) PRIMARY KEY,
    session_id VARCHAR(64) NOT NULL REFERENCES analysis_sessions(session_id) ON DELETE CASCADE,
    rank_index INTEGER NOT NULL,
    period_days DOUBLE PRECISION NOT NULL,
    t0_bjd DOUBLE PRECISION,
    duration_hours DOUBLE PRECISION,
    depth_ppm DOUBLE PRECISION,
    depth_err_ppm DOUBLE PRECISION,
    sde DOUBLE PRECISION,
    snr DOUBLE PRECISION,
    physical_rp_over_rs DOUBLE PRECISION,
    physical_b DOUBLE PRECISION,
    physical_a_over_rs DOUBLE PRECISION,
    physical_chi2_red DOUBLE PRECISION,
    planet_radius_earth DOUBLE PRECISION,
    semi_major_axis_au DOUBLE PRECISION,
    equilibrium_temp_k DOUBLE PRECISION,
    vetting_category VARCHAR(64),
    odd_even_sigma DOUBLE PRECISION,
    secondary_snr DOUBLE PRECISION,
    vetting_summary TEXT
);

-- 7. Wide-Field Survey Executions & Individual Target Outcomes
CREATE TABLE IF NOT EXISTS survey_executions (
    survey_id VARCHAR(64) PRIMARY KEY,
    region_name VARCHAR(255) NOT NULL,
    center_ra_deg DOUBLE PRECISION NOT NULL,
    center_dec_deg DOUBLE PRECISION NOT NULL,
    radius_deg DOUBLE PRECISION NOT NULL,
    mission_filter VARCHAR(32) NOT NULL,
    max_targets INTEGER NOT NULL,
    max_obs_per_target INTEGER NOT NULL,
    min_sde_threshold DOUBLE PRECISION NOT NULL,
    experimental_tesscut BOOLEAN NOT NULL DEFAULT FALSE,
    discovered_stars_count INTEGER NOT NULL DEFAULT 0,
    eligible_targets_count INTEGER NOT NULL DEFAULT 0,
    analyzed_targets_count INTEGER NOT NULL DEFAULT 0,
    transit_like_count INTEGER NOT NULL DEFAULT 0,
    needs_verification_count INTEGER NOT NULL DEFAULT 0,
    fp_warning_count INTEGER NOT NULL DEFAULT 0,
    no_detection_count INTEGER NOT NULL DEFAULT 0,
    failed_targets_count INTEGER NOT NULL DEFAULT 0,
    elapsed_ms BIGINT NOT NULL DEFAULT 0,
    cancelled BOOLEAN NOT NULL DEFAULT FALSE,
    summary_json TEXT NOT NULL,
    started_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE IF NOT EXISTS survey_target_outcomes (
    outcome_id VARCHAR(64) PRIMARY KEY,
    survey_id VARCHAR(64) NOT NULL REFERENCES survey_executions(survey_id) ON DELETE CASCADE,
    target_name VARCHAR(128) NOT NULL,
    primary_mission VARCHAR(32),
    ra_deg DOUBLE PRECISION,
    dec_deg DOUBLE PRECISION,
    outcome_status VARCHAR(32) NOT NULL,
    data_source_mode VARCHAR(64) NOT NULL,
    observations_used INTEGER NOT NULL DEFAULT 0,
    baseline_days DOUBLE PRECISION,
    best_sde DOUBLE PRECISION,
    known_catalog_host BOOLEAN NOT NULL DEFAULT FALSE,
    known_catalog_planet_count INTEGER NOT NULL DEFAULT 0,
    diagnostic_message TEXT,
    failure_category VARCHAR(64),
    duration_ms BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_survey_outcomes_survey ON survey_target_outcomes(survey_id);

-- 8. Export & Provenance Audit History
CREATE TABLE IF NOT EXISTS export_history (
    export_id VARCHAR(64) PRIMARY KEY,
    entity_type VARCHAR(32) NOT NULL,
    entity_id VARCHAR(64) NOT NULL,
    export_format VARCHAR(16) NOT NULL,
    output_path TEXT NOT NULL,
    exported_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
