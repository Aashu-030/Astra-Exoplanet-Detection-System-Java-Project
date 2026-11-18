package org.astra.core.skyvision;

/**
 * Simple Imaging Polynomial (SIP) geometric distortion model per FITS WCS standard (Shupe et al. 2005).
 * Operates on relative pixel offsets {@code u = px - CRPIX1}, {@code v = py - CRPIX2}.
 */
public record SipDistortion(
        int aOrder,
        double[][] a,
        int bOrder,
        double[][] b,
        int apOrder,
        double[][] ap,
        int bpOrder,
        double[][] bp
) {

    public boolean hasForward() {
        return aOrder >= 1 && a != null && bOrder >= 1 && b != null;
    }

    public boolean hasReverse() {
        return apOrder >= 1 && ap != null && bpOrder >= 1 && bp != null;
    }

    /**
     * Applies forward SIP distortion: {@code (u', v') = (u + f(u,v), v + g(u,v))}.
     */
    public double[] applyForward(double u, double v) {
        if (!hasForward()) {
            return new double[]{u, v};
        }
        double du = evalPoly(a, aOrder, u, v);
        double dv = evalPoly(b, bOrder, u, v);
        return new double[]{u + du, v + dv};
    }

    /**
     * Applies inverse SIP distortion: uses {@code AP/BP} if available, or 2D Newton-Raphson inversion
     * of the forward {@code A/B} polynomials.
     */
    public double[] applyReverse(double uDistorted, double vDistorted) {
        if (hasReverse()) {
            double u = uDistorted + evalPoly(ap, apOrder, uDistorted, vDistorted);
            double v = vDistorted + evalPoly(bp, bpOrder, uDistorted, vDistorted);
            return new double[]{u, v};
        }
        if (!hasForward()) {
            return new double[]{uDistorted, vDistorted};
        }

        // Fixed-point / Newton-style refinement starting from (uDistorted, vDistorted)
        double u = uDistorted;
        double v = vDistorted;
        for (int iter = 0; iter < 8; iter++) {
            double[] fwd = applyForward(u, v);
            double errU = uDistorted - fwd[0];
            double errV = vDistorted - fwd[1];
            u += errU;
            v += errV;
            if (Math.abs(errU) < 1e-9 && Math.abs(errV) < 1e-9) {
                break;
            }
        }
        return new double[]{u, v};
    }

    private static double evalPoly(double[][] coeffs, int order, double u, double v) {
        double sum = 0.0;
        for (int p = 0; p <= order && p < coeffs.length; p++) {
            double uPow = Math.pow(u, p);
            for (int q = 0; q <= order - p && q < coeffs[p].length; q++) {
                double c = coeffs[p][q];
                if (c != 0.0) {
                    sum += c * uPow * Math.pow(v, q);
                }
            }
        }
        return sum;
    }
}
