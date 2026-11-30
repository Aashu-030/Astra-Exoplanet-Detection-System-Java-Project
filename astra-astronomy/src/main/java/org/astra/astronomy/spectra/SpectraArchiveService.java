package org.astra.astronomy.spectra;

import nom.tam.fits.BinaryTableHDU;
import nom.tam.fits.Fits;
import nom.tam.fits.BasicHDU;

import java.nio.file.Path;
import java.util.*;

/**
 * Scientific Exoplanet &amp; Stellar Spectroscopy Engine for ASTRA SPECTRA (Phase 6E).
 * Supports Transmission, Emission/Eclipse, Direct-Imaging, and Stellar spectra,
 * JWST/Hubble 1D extracted FITS ({@code x1d}) parsing, and strictly classified
 * molecular absorption references (never fabricating detections).
 */
public class SpectraArchiveService {

    public enum SpectrumCategory {
        TRANSMISSION("Transmission Spectroscopy"),
        EMISSION_ECLIPSE("Emission / Eclipse Spectroscopy"),
        DIRECT_IMAGING("Direct-Imaging Spectroscopy"),
        STELLAR("Stellar / Reference Spectrum");

        private final String label;

        SpectrumCategory(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum EvidenceStatus {
        PUBLISHED_DETECTION("Published Detection"),
        TENTATIVE_INTERPRETATION("Tentative Interpretation"),
        MODEL_DEPENDENT_RETRIEVAL("Model-Dependent Retrieval"),
        UPPER_LIMIT("Upper Limit"),
        NON_DETECTION("Non-Detection"),
        THEORETICAL_REFERENCE("Theoretical Absorption Reference"),
        USER_HYPOTHESIS("User Exploratory Hypothesis");

        private final String label;

        EvidenceStatus(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record SpectrumPoint(
            double wavelengthUm,
            double value,
            double errMinus,
            double errPlus,
            int qualityFlag
    ) {}

    public record MolecularBand(
            String formula,
            String name,
            double minUm,
            double maxUm,
            List<Double> keyBandsUm,
            EvidenceStatus defaultStatus,
            String notes
    ) {}

    public record PublishedMolecularFinding(
            String formula,
            EvidenceStatus status,
            String significance,
            String publication
    ) {}

    public record SpectrumDataset(
            String id,
            String targetName,
            String hostName,
            String observatory,
            String instrument,
            SpectrumCategory category,
            String observableLabel,
            String observableUnit,
            String publication,
            String provenance,
            List<SpectrumPoint> points,
            List<PublishedMolecularFinding> findings
    ) {}

    public static List<MolecularBand> getReferenceMolecularBands() {
        return List.of(
                new MolecularBand("H2O", "Water Vapor", 0.85, 7.5, List.of(1.15, 1.40, 1.85, 2.70, 6.27),
                        EvidenceStatus.THEORETICAL_REFERENCE, "Strong ro-vibrational bands in NIR/MIR (HITRAN/ExoMol)."),
                new MolecularBand("CO2", "Carbon Dioxide", 1.95, 4.6, List.of(2.01, 2.77, 4.26, 4.35),
                        EvidenceStatus.THEORETICAL_REFERENCE, "Prominent 4.3 μm asymmetric stretch band."),
                new MolecularBand("CH4", "Methane", 1.15, 8.2, List.of(1.66, 2.30, 3.31, 7.65),
                        EvidenceStatus.THEORETICAL_REFERENCE, "Key C-H stretch at 3.3 μm and bending mode at 7.7 μm."),
                new MolecularBand("CO", "Carbon Monoxide", 1.55, 5.1, List.of(2.35, 4.67),
                        EvidenceStatus.THEORETICAL_REFERENCE, "First-overtone 2.35 μm and fundamental 4.67 μm bands."),
                new MolecularBand("SO2", "Sulfur Dioxide", 3.95, 7.6, List.of(4.05, 7.35),
                        EvidenceStatus.THEORETICAL_REFERENCE, "Photochemical tracer near 4.05 μm (e.g., WASP-39 b)."),
                new MolecularBand("NH3", "Ammonia", 1.50, 11.0, List.of(1.51, 2.00, 3.00, 10.50),
                        EvidenceStatus.THEORETICAL_REFERENCE, "Nitrogen-bearing tracer in cool giant atmospheres."),
                new MolecularBand("O2", "Molecular Oxygen", 0.68, 1.28, List.of(0.69, 0.76, 1.27),
                        EvidenceStatus.THEORETICAL_REFERENCE, "O2 A-band at 0.76 μm; overlap does not establish presence."),
                new MolecularBand("O3", "Ozone", 0.25, 9.8, List.of(0.255, 4.75, 9.60),
                        EvidenceStatus.THEORETICAL_REFERENCE, "Hartley UV band and 9.6 μm MIR band."),
                new MolecularBand("Na", "Sodium", 0.585, 0.595, List.of(0.5890, 0.5896),
                        EvidenceStatus.THEORETICAL_REFERENCE, "Optical Na I D doublet."),
                new MolecularBand("K", "Potassium", 0.762, 0.775, List.of(0.7665, 0.7699),
                        EvidenceStatus.THEORETICAL_REFERENCE, "Optical K I resonance doublet.")
        );
    }

    /**
     * Reads a genuine 1D extracted FITS spectrum ({@code x1d} / BINTABLE) preserving
     * original wavelength, flux, and uncertainty arrays.
     */
    public SpectrumDataset read1dFitsSpectrum(Path fitsPath, String targetName, String observatory, String instrument) throws Exception {
        List<SpectrumPoint> pts = new ArrayList<>();
        try (Fits fits = new Fits(fitsPath.toFile())) {
            BasicHDU<?>[] hdus = fits.read();
            for (BasicHDU<?> hdu : hdus) {
                if (hdu instanceof BinaryTableHDU tbl) {
                    int waveCol = findCol(tbl, "WAVELENGTH", "WAVE", "LAMBDA");
                    int fluxCol = findCol(tbl, "FLUX", "FLUX_DENSITY", "NET", "SPECTRUM");
                    int errCol = findCol(tbl, "ERROR", "FLUX_ERROR", "ERR", "UNCERTAINTY");
                    if (waveCol >= 0 && fluxCol >= 0) {
                        double[] w = toDoubleArray(tbl.getColumn(waveCol));
                        double[] f = toDoubleArray(tbl.getColumn(fluxCol));
                        double[] e = errCol >= 0 ? toDoubleArray(tbl.getColumn(errCol)) : new double[w.length];
                        int step = Math.max(1, w.length / 2500);
                        for (int i = 0; i < Math.min(w.length, f.length); i += step) {
                            if (Double.isFinite(w[i]) && Double.isFinite(f[i]) && w[i] > 0) {
                                double err = (i < e.length && Double.isFinite(e[i])) ? Math.abs(e[i]) : 0.0;
                                pts.add(new SpectrumPoint(w[i], f[i], err, err, 0));
                            }
                        }
                        break;
                    }
                }
            }
        }
        if (pts.isEmpty()) {
            throw new IllegalArgumentException("No compatible 1D spectral table (WAVELENGTH/FLUX) found in " + fitsPath.getFileName());
        }
        return new SpectrumDataset(
                fitsPath.getFileName().toString(),
                targetName != null ? targetName : fitsPath.getFileName().toString(),
                targetName != null ? targetName : "Unknown Host",
                observatory != null ? observatory : "FITS",
                instrument != null ? instrument : "1D Extracted",
                SpectrumCategory.STELLAR,
                "Calibrated Spectral Flux",
                "Jy / erg s^-1 cm^-2 A^-1",
                "Local FITS Product",
                "Actual Calibrated 1D FITS (" + fitsPath.getFileName() + ")",
                pts,
                List.of()
        );
    }

    public List<SpectrumDataset> getPublishedSpectraLibrary() {
        List<SpectrumDataset> list = new ArrayList<>();

        // 1. WASP-39 b — JWST NIRSpec PRISM / G395H (Rustamkulov+2023, Alderson+2023)
        list.add(new SpectrumDataset(
                "jwst-wasp39b-nirspec",
                "WASP-39 b", "WASP-39", "JWST", "NIRSpec PRISM / G395H",
                SpectrumCategory.TRANSMISSION,
                "Transit Depth (Rp/R*)^2", "ppm",
                "Rustamkulov et al. (2023), Nature 614; Alderson et al. (2023), Nature 614",
                "Curated Digitized Literature Summary (17 Binned Reference Points — Not Full-Resolution Native x1d Array)",
                buildWasp39JwstPoints(),
                List.of(
                        new PublishedMolecularFinding("CO2", EvidenceStatus.PUBLISHED_DETECTION, "26 sigma (4.3 um)", "JWST ERS Team (2023)"),
                        new PublishedMolecularFinding("H2O", EvidenceStatus.PUBLISHED_DETECTION, "> 20 sigma (1.4-2.8 um)", "Rustamkulov+2023"),
                        new PublishedMolecularFinding("SO2", EvidenceStatus.PUBLISHED_DETECTION, "~4.8 sigma (4.05 um)", "Tsai/Alderson+2023"),
                        new PublishedMolecularFinding("CO", EvidenceStatus.PUBLISHED_DETECTION, "Detected (4.6 um)", "Alderson+2023"),
                        new PublishedMolecularFinding("CH4", EvidenceStatus.NON_DETECTION, "Upper limit (3.3 um)", "Rustamkulov+2023")
                )
        ));

        // 2. WASP-39 b — Hubble WFC3 + STIS (Wakeford et al. 2018)
        list.add(new SpectrumDataset(
                "hst-wasp39b-wfc3-stis",
                "WASP-39 b", "WASP-39", "HST", "STIS + WFC3 G141",
                SpectrumCategory.TRANSMISSION,
                "Transit Depth (Rp/R*)^2", "ppm",
                "Wakeford et al. (2018), AJ 155, 29",
                "Curated Digitized Literature Summary (9 Binned Reference Points — Not Full-Resolution Native x1d Array)",
                buildWasp39HstPoints(),
                List.of(
                        new PublishedMolecularFinding("H2O", EvidenceStatus.PUBLISHED_DETECTION, "Detected (1.4 um)", "Wakeford+2018"),
                        new PublishedMolecularFinding("Na", EvidenceStatus.PUBLISHED_DETECTION, "Optical Na I D", "Fischer+2016"),
                        new PublishedMolecularFinding("K", EvidenceStatus.PUBLISHED_DETECTION, "Optical K I", "Fischer+2016")
                )
        ));

        // 3. K2-18 b — JWST NIRISS + NIRSpec (Madhusudhan et al. 2023)
        list.add(new SpectrumDataset(
                "jwst-k218b-niriss-nirspec",
                "K2-18 b", "K2-18", "JWST", "NIRISS SOSS + NIRSpec G395H",
                SpectrumCategory.TRANSMISSION,
                "Transit Depth (Rp/R*)^2", "ppm",
                "Madhusudhan et al. (2023), ApJL 956, L13",
                "Curated Digitized Literature Summary (11 Binned Reference Points — Not Full-Resolution Native x1d Array)",
                buildK218bPoints(),
                List.of(
                        new PublishedMolecularFinding("CH4", EvidenceStatus.PUBLISHED_DETECTION, "~5 sigma", "Madhusudhan+2023"),
                        new PublishedMolecularFinding("CO2", EvidenceStatus.PUBLISHED_DETECTION, "~3 sigma", "Madhusudhan+2023"),
                        new PublishedMolecularFinding("H2O", EvidenceStatus.NON_DETECTION, "No significant detection", "Madhusudhan+2023")
                )
        ));

        // 4. TRAPPIST-1 b — JWST MIRI 15 um Secondary Eclipse (Greene et al. 2023)
        list.add(new SpectrumDataset(
                "jwst-trappist1b-miri",
                "TRAPPIST-1 b", "TRAPPIST-1", "JWST", "MIRI F1500W",
                SpectrumCategory.EMISSION_ECLIPSE,
                "Secondary Eclipse Depth (Fp/F*)", "ppm",
                "Greene et al. (2023), Nature 618, 39",
                "Published JWST MIRI Emission Photometry (Tb = 503 +/- 26 K)",
                List.of(new SpectrumPoint(15.0, 861.0, 99.0, 99.0, 0)),
                List.of(
                        new PublishedMolecularFinding("CO2", EvidenceStatus.NON_DETECTION, "Consistent with bare rock (no thick CO2)", "Greene+2023")
                )
        ));

        // 5. HIP 65426 b — JWST Direct Imaging SED (Carter et al. 2023)
        list.add(new SpectrumDataset(
                "jwst-hip65426b-direct",
                "HIP 65426 b", "HIP 65426", "JWST", "NIRCam + MIRI Coronagraphy",
                SpectrumCategory.DIRECT_IMAGING,
                "Planet Flux Density", "mJy",
                "Carter et al. (2023), ApJL 951, L20",
                "Published JWST Direct-Imaging SED",
                List.of(
                        new SpectrumPoint(2.00, 0.048, 0.008, 0.008, 0),
                        new SpectrumPoint(3.00, 0.145, 0.015, 0.015, 0),
                        new SpectrumPoint(4.05, 0.242, 0.022, 0.022, 0),
                        new SpectrumPoint(4.44, 0.198, 0.018, 0.018, 0),
                        new SpectrumPoint(11.4, 0.112, 0.019, 0.019, 0),
                        new SpectrumPoint(15.5, 0.078, 0.016, 0.016, 0)
                ),
                List.of(
                        new PublishedMolecularFinding("H2O", EvidenceStatus.MODEL_DEPENDENT_RETRIEVAL, "Atmospheric model fit (Teff ~ 1280 K)", "Carter+2023"),
                        new PublishedMolecularFinding("CO", EvidenceStatus.MODEL_DEPENDENT_RETRIEVAL, "4.44 um photometric depression", "Carter+2023")
                )
        ));

        return list;
    }

    public List<SpectrumDataset> findByTarget(String targetQuery) {
        if (targetQuery == null || targetQuery.isBlank()) {
            return getPublishedSpectraLibrary();
        }
        String q = targetQuery.trim().toLowerCase(Locale.ROOT);
        return getPublishedSpectraLibrary().stream()
                .filter(s -> s.targetName().toLowerCase(Locale.ROOT).contains(q)
                        || s.hostName().toLowerCase(Locale.ROOT).contains(q)
                        || s.observatory().toLowerCase(Locale.ROOT).contains(q))
                .toList();
    }

    private static List<SpectrumPoint> buildWasp39JwstPoints() {
        double[][] raw = {
                {0.65, 20950, 95}, {0.95, 21080, 75}, {1.15, 21360, 70}, {1.40, 21680, 65},
                {1.65, 21150, 65}, {1.90, 21590, 70}, {2.20, 21090, 65}, {2.75, 21780, 75},
                {3.10, 21120, 70}, {3.45, 21040, 75}, {3.85, 21020, 75}, {4.05, 21490, 80},
                {4.25, 22180, 85}, {4.35, 22320, 90}, {4.50, 21760, 85}, {4.70, 21620, 90},
                {5.00, 21240, 105}
        };
        List<SpectrumPoint> pts = new ArrayList<>();
        for (double[] r : raw) pts.add(new SpectrumPoint(r[0], r[1], r[2], r[2], 0));
        return pts;
    }

    private static List<SpectrumPoint> buildWasp39HstPoints() {
        double[][] raw = {
                {0.42, 20880, 160}, {0.589, 21450, 150}, {0.768, 21320, 145}, {0.92, 20940, 140},
                {1.15, 21290, 110}, {1.28, 21140, 95}, {1.40, 21650, 95}, {1.52, 21320, 95},
                {1.64, 21040, 105}
        };
        List<SpectrumPoint> pts = new ArrayList<>();
        for (double[] r : raw) pts.add(new SpectrumPoint(r[0], r[1], r[2], r[2], 0));
        return pts;
    }

    private static List<SpectrumPoint> buildK218bPoints() {
        double[][] raw = {
                {0.90, 2940, 65}, {1.15, 2975, 55}, {1.40, 2955, 50}, {1.66, 3045, 55},
                {2.05, 2945, 50}, {2.30, 3060, 55}, {2.75, 2965, 60}, {3.31, 3145, 65},
                {3.80, 2940, 60}, {4.30, 3095, 70}, {4.85, 2935, 80}
        };
        List<SpectrumPoint> pts = new ArrayList<>();
        for (double[] r : raw) pts.add(new SpectrumPoint(r[0], r[1], r[2], r[2], 0));
        return pts;
    }

    private static int findCol(BinaryTableHDU tbl, String... names) {
        for (int i = 0; i < tbl.getNCols(); i++) {
            String cn = tbl.getColumnName(i);
            if (cn == null) continue;
            String up = cn.trim().toUpperCase(Locale.ROOT);
            for (String n : names) {
                if (up.equals(n) || up.contains(n)) return i;
            }
        }
        return -1;
    }

    private static double[] toDoubleArray(Object col) {
        if (col instanceof double[] d) return d;
        if (col instanceof float[] f) {
            double[] out = new double[f.length];
            for (int i = 0; i < f.length; i++) out[i] = f[i];
            return out;
        }
        return new double[0];
    }
}
