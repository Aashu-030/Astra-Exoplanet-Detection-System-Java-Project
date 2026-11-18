#!/usr/bin/env python3
"""
ASTRA Phase 3C — Independent Scientific Reference Validator
Uses Astropy's independently maintained `astropy.timeseries.BoxLeastSquares`
to evaluate identical time-series datasets, period grids, and duration grids.

Usage:
    C:\astra\.venv-validation\Scripts\python.exe astropy_bls_reference.py <input_csv> <periods_csv> <min_dur_h> <max_dur_h> <dur_steps> <output_json>
"""

import sys
import csv
import json
import time
import numpy as np
import astropy
from astropy.timeseries import BoxLeastSquares

def load_lightcurve(csv_path):
    t_list, f_list, e_list = [], [], []
    with open(csv_path, "r", encoding="utf-8") as fp:
        reader = csv.DictReader(line for line in fp if not line.startswith("#"))
        for row in reader:
            if row.get("outlier_rejected", "false").strip().lower() == "true":
                continue
            t = float(row["time"])
            # Use detrended_flux if present, otherwise flux
            f = float(row.get("detrended_flux", row.get("flux")))
            # Use normalized error if raw_flux_err and raw_flux are present, else error
            if "raw_flux_err" in row and "raw_flux" in row and float(row["raw_flux"]) > 0:
                e = float(row["raw_flux_err"]) / float(row["raw_flux"])
            else:
                e = float(row.get("error", 0.0001))
            t_list.append(t)
            f_list.append(f)
            e_list.append(e)
    return np.array(t_list, dtype=np.float64), np.array(f_list, dtype=np.float64), np.array(e_list, dtype=np.float64)

def load_periods(periods_csv):
    p_list = []
    with open(periods_csv, "r", encoding="utf-8") as fp:
        for line in fp:
            s = line.strip()
            if not s or s.startswith("#") or s.startswith("period"):
                continue
            parts = s.split(",")
            p_list.append(float(parts[0]))
    return np.array(p_list, dtype=np.float64)

def compute_robust_sde(power_arr):
    # Compute standard KZM / ASTRA continuum-subtracted robust SDE on sqrt(power)
    sr = np.sqrt(np.maximum(0.0, power_arr))
    n = len(sr)
    half_win = max(25, n // 10)
    stride = max(1, half_win // 8)
    residuals = np.zeros(n, dtype=np.float64)
    for i in range(0, n, stride):
        l = max(0, i - half_win)
        r = min(n, i + half_win + 1)
        med = np.median(sr[l:r:2])
        next_i = min(n, i + stride)
        residuals[i:next_i] = sr[i:next_i] - med
    mad = np.median(np.abs(residuals))
    rob_sigma = 1.482602218505602 * mad
    if rob_sigma <= 1e-12:
        rob_sigma = np.std(residuals)
    return np.maximum(0.0, residuals / max(rob_sigma, 1e-12)), sr

def main():
    if len(sys.argv) < 7:
        print("Usage: astropy_bls_reference.py <input_csv> <periods_csv> <min_dur_h> <max_dur_h> <dur_steps> <output_json>")
        sys.exit(1)

    input_csv = sys.argv[1]
    periods_csv = sys.argv[2]
    min_dur_h = float(sys.argv[3])
    max_dur_h = float(sys.argv[4])
    dur_steps = int(sys.argv[5])
    output_json = sys.argv[6]

    t, f, e = load_lightcurve(input_csv)
    periods = load_periods(periods_csv)
    durations_days = np.linspace(min_dur_h / 24.0, max_dur_h / 24.0, dur_steps)

    t0_wall = time.perf_counter()
    model = BoxLeastSquares(t, f, dy=e)
    # Run standard likelihood/chi2 maximization ('likelihood')
    res = model.power(periods, durations_days, objective="likelihood", method="fast")
    elapsed_ms = (time.perf_counter() - t0_wall) * 1000.0

    # Extract top peak and top 5 distinct peaks (separated by >1.5% in period)
    power = np.asarray(res.power, dtype=np.float64)
    sde_arr, sr_equiv = compute_robust_sde(power)

    order = np.argsort(power)[::-1]
    top_candidates = []
    selected_p = []
    for idx in order:
        p_val = float(periods[idx])
        if any(abs(p_val - sp) / sp < 0.015 for sp in selected_p):
            continue
        selected_p.append(p_val)
        stats = model.compute_stats(res.period[idx], res.duration[idx], res.transit_time[idx])
        # Shift transit_time to first occurrence >= t[0]
        t_epoch = float(res.transit_time[idx])
        while t_epoch < t[0]:
            t_epoch += p_val
        while t_epoch - p_val >= t[0]:
            t_epoch -= p_val

        top_candidates.append({
            "rank": len(top_candidates) + 1,
            "periodDays": p_val,
            "transitEpochBjd": t_epoch,
            "durationHours": float(res.duration[idx]) * 24.0,
            "transitDepthPpm": float(res.depth[idx]) * 1e6,
            "transitDepthUncertaintyPpm": float(res.depth_err[idx]) * 1e6,
            "depthSnr": float(res.depth_snr[idx]),
            "astropyLogLikelihoodPower": float(res.power[idx]),
            "sdeEquivalent": float(sde_arr[idx]),
            "inTransitPoints": int(np.sum(stats["per_transit_count"])),
            "observedTransits": int(np.sum(np.asarray(stats["per_transit_count"]) > 0))
        })
        if len(top_candidates) >= 5:
            break

    out_data = {
        "pythonVersion": sys.version.split()[0],
        "astropyVersion": astropy.__version__,
        "numpyVersion": np.__version__,
        "dataPoints": int(len(t)),
        "baselineDays": float(t[-1] - t[0]),
        "evaluatedPeriods": int(len(periods)),
        "executionTimeMs": float(elapsed_ms),
        "candidates": top_candidates
    }

    with open(output_json, "w", encoding="utf-8") as out_fp:
        json.dump(out_data, out_fp, indent=2)

if __name__ == "__main__":
    main()
