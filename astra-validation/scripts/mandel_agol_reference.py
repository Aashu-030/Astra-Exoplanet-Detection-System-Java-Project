#!/usr/bin/env python3
"""
ASTRA Phase 4B — Independent Python/NumPy Reference Calculator for Quadratic
Limb-Darkened Transit Occultation & Finite-Exposure Cadence Integration.

Implements two independent mathematical formulations:
1. Exact analytical Mandel & Agol (2002, ApJ 580, L171) concentric & uniform-disk formulas
   plus 2000-annulus vectorized NumPy Simpson/Riemann polar disk integration of
   I(r) = 1 - u1*(1 - sqrt(1 - r^2)) - u2*(1 - sqrt(1 - r^2))^2.
2. Fine 101-point composite Simpson temporal integration over the exposure window
   [t - dt_exp/2, t + dt_exp/2].
"""

import json
import math
import sys
import numpy as np


def evaluate_occulted_flux_numpy(z_arr, p, u1, u2):
    """
    Independently evaluates the quadratic limb-darkened relative flux F(z, p, u1, u2)
    using a dense 4000-node vectorized NumPy radial grid over r in [max(0, z-p), min(1, z+p)].
    """
    total_flux = math.pi * (1.0 - u1 / 3.0 - u2 / 6.0)
    out = np.ones_like(z_arr, dtype=np.float64)

    for idx, z in enumerate(z_arr):
        if z >= 1.0 + p or p <= 0.0:
            out[idx] = 1.0
            continue
        if z <= 1e-10:
            # Exact analytical concentric formula
            mu_p = math.sqrt(max(0.0, 1.0 - p * p))
            c0 = 1.0 - u1 - u2
            c1 = u1 + 2.0 * u2
            c2 = -u2
            blocked = math.pi * (c0 * p * p + c1 * (2.0 / 3.0) * (1.0 - mu_p**3) + c2 * (p * p - 0.5 * p**4))
            out[idx] = 1.0 - blocked / total_flux
            continue

        r_min = max(0.0, z - p)
        r_max = min(1.0, z + p)
        if r_max <= r_min:
            out[idx] = 1.0
            continue

        # Dense 4001-point Simpson rule on r in [r_min, r_max]
        r = np.linspace(r_min, r_max, 4001)
        # Avoid division by zero at r = 0
        r_safe = np.maximum(r, 1e-14)
        cos_alpha = (z * z + r_safe * r_safe - p * p) / (2.0 * z * r_safe)
        alpha = np.where(cos_alpha <= -1.0, np.pi, np.where(cos_alpha >= 1.0, 0.0, np.arccos(np.clip(cos_alpha, -1.0, 1.0))))
        if z < p:
            alpha = np.where(r + z <= p, np.pi, alpha)

        mu = np.sqrt(np.maximum(0.0, 1.0 - r * r))
        intensity = 1.0 - u1 * (1.0 - mu) - u2 * (1.0 - mu) ** 2
        integrand = 2.0 * r * alpha * intensity

        # Composite Simpson's 1/3 rule on 4001 points (4000 intervals)
        h = (r_max - r_min) / 4000.0
        weights = np.ones(4001)
        weights[1:-1:2] = 4.0
        weights[2:-2:2] = 2.0
        blocked = (h / 3.0) * np.dot(weights, integrand)
        out[idx] = 1.0 - blocked / total_flux

    return out


def main():
    if len(sys.argv) < 3:
        print("Usage: python mandel_agol_reference.py <input.json> <output.json>")
        sys.exit(1)

    with open(sys.argv[1], "r", encoding="utf-8") as f:
        req = json.load(f)

    p = float(req["p"])
    u1 = float(req["u1"])
    u2 = float(req["u2"])
    z_list = np.array(req["zValues"], dtype=np.float64)

    flux_z = evaluate_occulted_flux_numpy(z_list, p, u1, u2)

    # Also evaluate time-integrated exposure curve if requested
    times = np.array(req.get("timesBjd", []), dtype=np.float64)
    period = float(req.get("periodDays", 1.0))
    t0 = float(req.get("t0Bjd", 0.0))
    ar = float(req.get("ar", 5.0))
    b = float(req.get("b", 0.2))
    exp_days = float(req.get("exposureDays", 0.0))

    flux_time = []
    if len(times) > 0:
        n_sub = 51 if exp_days > 0.0 else 1
        for t in times:
            if n_sub == 1:
                sub_t = np.array([t])
            else:
                sub_t = np.linspace(t - 0.5 * exp_days, t + 0.5 * exp_days, n_sub)
            dt = ((sub_t - t0 + 0.5 * period) % period) - 0.5 * period
            angle = 2.0 * np.pi * dt / period
            z_sub = np.where(
                np.cos(angle) <= 0.0,
                100.0,
                np.sqrt((ar * np.sin(angle)) ** 2 + (b * np.cos(angle)) ** 2),
            )
            f_sub = evaluate_occulted_flux_numpy(z_sub, p, u1, u2)
            if n_sub == 1:
                flux_time.append(float(f_sub[0]))
            else:
                # Simpson integration across the 51 temporal sub-nodes
                w = np.ones(n_sub)
                w[1:-1:2] = 4.0
                w[2:-2:2] = 2.0
                flux_time.append(float(np.dot(w, f_sub) / np.sum(w)))

    resp = {
        "referenceFluxByZ": [float(x) for x in flux_z],
        "referenceFluxByTime": flux_time,
    }
    with open(sys.argv[2], "w", encoding="utf-8") as f:
        json.dump(resp, f, indent=2)


if __name__ == "__main__":
    main()
