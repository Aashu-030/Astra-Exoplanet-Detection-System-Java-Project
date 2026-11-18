#!/usr/bin/env python3
"""
ASTRA Phase 4C — Statistical Analysis & Publication-Grade Scientific Plotting.
Reads benchmark CSVs from C:/astra/docs/benchmarks/ and generates summary statistics + PNG plots.
"""

import csv
import math
import os
import numpy as np
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt

BENCH_DIR = r"C:\astra\docs\benchmarks"


def clopper_pearson_95(k, n):
    if k == 0:
        return 0.0, 1.0 - (0.05 ** (1.0 / n))
    p = k / n
    z = 1.959964
    denom = 1.0 + z * z / n
    center = (p + z * z / (2.0 * n)) / denom
    half = (z * math.sqrt((p * (1.0 - p) + z * z / (4.0 * n)) / n)) / denom
    return max(0.0, center - half), min(1.0, center + half)


def analyze_negative_controls():
    path = os.path.join(BENCH_DIR, "phase4c_negative_controls.csv")
    white, red = [], []
    with open(path, "r", encoding="utf-8") as f:
        for row in csv.DictReader(f):
            white.append(float(row["white_max_sde"]))
            red.append(float(row["red_ar1_max_sde"]))

    white = np.array(white)
    red = np.array(red)
    n_w, n_r = len(white), len(red)

    w_fa65, w_fa70 = int(np.sum(white >= 6.5)), int(np.sum(white >= 7.0))
    r_fa65, r_fa70 = int(np.sum(red >= 6.5)), int(np.sum(red >= 7.0))

    print(f"NEGATIVE CONTROLS (N={n_w + n_r}):")
    print(f"  White (N={n_w}): mean={white.mean():.2f}, median={np.median(white):.2f}, max={white.max():.2f}, "
          f"FA(>=6.5)={w_fa65}, FA(>=7.0)={w_fa70}, 95% CI={clopper_pearson_95(w_fa70, n_w)}")
    print(f"  AR(1) Red (N={n_r}): mean={red.mean():.2f}, median={np.median(red):.2f}, max={red.max():.2f}, "
          f"FA(>=6.5)={r_fa65}, FA(>=7.0)={r_fa70}, 95% CI={clopper_pearson_95(r_fa70, n_r)}")

    # Plot 1: Negative Controls SDE Histogram
    fig, ax = plt.subplots(figsize=(8.5, 4.8), dpi=150)
    bins = np.linspace(2.0, 8.0, 31)
    ax.hist(white, bins=bins, alpha=0.65, label=f"White Noise (N={n_w}, max={white.max():.2f})", color="#2563eb", edgecolor="white")
    ax.hist(red, bins=bins, alpha=0.55, label=f"AR(1) Red Noise alpha=0.65 (N={n_r}, max={red.max():.2f})", color="#dc2626", edgecolor="white")
    ax.axvline(6.5, color="#f59e0b", linestyle="--", linewidth=1.6, label="Warning Threshold (SDE = 6.5)")
    ax.axvline(7.0, color="#111827", linestyle="-", linewidth=1.8, label="Detection Threshold (SDE = 7.0)")
    ax.set_xlabel("Maximum Periodogram Signal Detection Efficiency (SDE)", fontsize=11)
    ax.set_ylabel("Number of Null Realizations", fontsize=11)
    ax.set_title("ASTRA Phase 4C: 1,000-Trial Null False-Alarm Distribution", fontsize=12, fontweight="bold")
    ax.legend(frameon=True, fontsize=9.5)
    ax.grid(alpha=0.25)
    fig.tight_layout()
    fig.savefig(os.path.join(BENCH_DIR, "phase4c_negative_controls_sde.png"))
    plt.close(fig)


def analyze_injection_recovery():
    path = os.path.join(BENCH_DIR, "phase4c_injection_recovery.csv")
    rows = list(csv.DictReader(open(path, "r", encoding="utf-8")))

    scenarios = {}
    for r in rows:
        scenarios.setdefault(r["scenario"], []).append(r)

    print("\nINJECTION-RECOVERY & VETTING BY SCENARIO:")
    k_rel_errs, b_errs = [], []
    for sc, items in scenarios.items():
        cats = {}
        for it in items:
            c = it["vetting_category"]
            cats[c] = cats.get(c, 0) + 1
        k_err = [100.0 * (float(it["fit_k"]) - float(it["true_k"])) / float(it["true_k"]) for it in items]
        b_err = [float(it["fit_b"]) - float(it["true_b"]) for it in items]
        if items[0]["kind"] != "EB" and "REDNOISE" not in sc:
            k_rel_errs.extend(k_err)
            b_errs.extend(b_err)
        print(f"  {sc:22s} (N={len(items)}): k_rel_bias={np.mean(k_err):+.2f}% (rms={np.std(k_err):.2f}%), "
              f"b_bias={np.mean(b_err):+.3f} (rms={np.std(b_err):.3f}), categories={cats}")

    # Plot 2: Parameter Error Distributions
    fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(10.5, 4.4), dpi=150)
    ax1.hist(k_rel_errs, bins=16, color="#059669", edgecolor="white", alpha=0.85)
    ax1.axvline(0.0, color="#111827", linestyle="--", linewidth=1.5)
    ax1.axvline(np.mean(k_rel_errs), color="#dc2626", linestyle="-", linewidth=1.8,
                label=f"Mean Bias = {np.mean(k_rel_errs):+.2f}%")
    ax1.set_xlabel("Relative Radius Ratio Error (fit - true) / true [%]", fontsize=10)
    ax1.set_ylabel("Count", fontsize=10)
    ax1.set_title("Rp/R* Recovery Error (Planetary Controls)", fontsize=11, fontweight="bold")
    ax1.legend(fontsize=9)
    ax1.grid(alpha=0.25)

    ax2.hist(b_errs, bins=16, color="#7c3aed", edgecolor="white", alpha=0.85)
    ax2.axvline(0.0, color="#111827", linestyle="--", linewidth=1.5)
    ax2.axvline(np.mean(b_errs), color="#dc2626", linestyle="-", linewidth=1.8,
                label=f"Mean Bias = {np.mean(b_errs):+.3f}")
    ax2.set_xlabel("Impact Parameter Error (b_fit - b_true)", fontsize=10)
    ax2.set_ylabel("Count", fontsize=10)
    ax2.set_title("Impact Parameter (b) Recovery Error", fontsize=11, fontweight="bold")
    ax2.legend(fontsize=9)
    ax2.grid(alpha=0.25)

    fig.suptitle("ASTRA Phase 4C: Physical Transit Parameter Recovery Accuracy", fontsize=12, fontweight="bold")
    fig.tight_layout()
    fig.savefig(os.path.join(BENCH_DIR, "phase4c_parameter_accuracy.png"))
    plt.close(fig)


if __name__ == "__main__":
    analyze_negative_controls()
    analyze_injection_recovery()
    print("\nPlots saved successfully to", BENCH_DIR)
