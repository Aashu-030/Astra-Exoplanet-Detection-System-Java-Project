package org.astra.desktop.export;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.BlsPeriodogram;
import org.astra.core.bls.PhaseFolder;
import org.astra.core.model.LightCurve;
import org.astra.core.skyvision.ExoplanetHostSystem;
import org.astra.core.skyvision.SkyVisionAnalysisResult;
import org.astra.core.survey.SurveyCandidateResult;
import org.astra.core.survey.SurveyExecutionSummary;
import org.astra.core.survey.SurveyTargetOutcome;
import org.astra.core.transit.LimbDarkenedTransitModel;
import org.astra.desktop.state.AstraState;
import org.astra.storage.PersistenceModels;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Generates publication-grade, ASTRA-branded scientific PDF reports with embedded
 * vector/rasterized scientific charts, structured parameter tables, provenance,
 * false-positive diagnostics, limitations, references, and page numbers.
 */
public final class AstraPdfReportGenerator {

    public static final String APP_VERSION = "ASTRA NEXUS v1.1.0 (Phase 6B Precision)";
    private static final DateTimeFormatter UTC_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC);

    private static final float MARGIN = 44f;
    private static final float PAGE_W = PDRectangle.LETTER.getWidth();
    private static final float PAGE_H = PDRectangle.LETTER.getHeight();
    private static final float CONTENT_W = PAGE_W - 2 * MARGIN;

    private AstraPdfReportGenerator() {}

    public static void exportIndividualAnalysisPdf(AstraState state, Path outputPath) throws IOException {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(outputPath, "outputPath");
        if (state.getDataset() == null) {
            throw new IllegalStateException("No astronomical dataset is currently loaded.");
        }
        ensureParent(outputPath);

        var ds = state.getDataset();
        var meta = ds.getMetadata();
        String target = meta != null && meta.targetId() != null ? meta.targetId() : "UNKNOWN";
        String mission = meta != null && meta.mission() != null ? meta.mission().name() : "UNKNOWN";

        try (PDDocument doc = new PDDocument();
             PdfBuilder pdf = new PdfBuilder(doc, "Individual Planetary Transit Analysis Report", target)) {

            pdf.section("1. Target Identity, Observation Metadata & Provenance");
            pdf.kv("Target Identifier", target);
            pdf.kv("Mission / Instrument", mission + (meta != null && meta.cadenceType() != null ? " (" + meta.cadenceType() + ")" : ""));
            if (meta != null && Double.isFinite(meta.raDegrees()) && Double.isFinite(meta.decDegrees())) {
                pdf.kv("Celestial Coordinates (J2000)", String.format(Locale.US, "RA = %.5f deg, Dec = %.5f deg", meta.raDegrees(), meta.decDegrees()));
            }
            pdf.kv("Source File / Provenance", state.getSourceFilePath() != null ? state.getSourceFilePath().getFileName().toString() : "In-Memory Dataset");
            if (meta != null) {
                pdf.kv("Time Standard / Exposure", meta.timeStandard() + " / " + String.format(Locale.US, "%.1f s (crowding=%.4f)", meta.exposureDurationSeconds(), meta.crowdingFraction()));
                pdf.kv("Total / Valid Epochs", meta.totalFrames() + " total / " + meta.validFrames() + " valid");
            }

            if (state.getPreprocessed() != null) {
                var prep = state.getPreprocessed();
                var stats = prep.getStatistics();
                pdf.section("2. Preprocessing & Detrending Statistics");
                pdf.kv("Valid Post-Clean Epochs", String.valueOf(prep.getDetrendedLightCurve().size()));
                pdf.kv("Outliers Masked / Segments", stats.rejectedOutlierCount() + " masked across " + prep.getSegments().size() + " segment(s)");
                pdf.kv("Point-to-Point Scatter", String.format(Locale.US, "%.1f ppm (median RMS)", stats.pointToPointSigmaPpm()));
                pdf.image(renderLightCurveChart(prep.getDetrendedLightCurve(), target + " Detrended Light Curve"), 520, 145);
            } else {
                pdf.image(renderLightCurveChart(ds.getLightCurve(), target + " Raw Light Curve"), 520, 145);
            }

            if (state.getPeriodogram() != null) {
                BlsPeriodogram p = state.getPeriodogram();
                pdf.section("3. Box Least Squares (BLS) Transit Detection");
                pdf.kv("Evaluated Trial Periods", String.format(Locale.US, "%d periods (baseline = %.2f days)", p.getEvaluatedPeriodsCount(), p.getObservationBaselineDays()));
                pdf.image(renderPeriodogramChart(p), 520, 145);

                if (state.getSelectedCandidate() != null) {
                    BlsCandidate c = state.getSelectedCandidate();
                    pdf.kv("Top Candidate Ephemeris", String.format(Locale.US, "P = %.6f d | T0 = %.5f BJD | Dur = %.2f h", c.periodDays(), c.transitEpochBjd(), c.durationHours()));
                    pdf.kv("Box Depth / SDE / SNR", String.format(Locale.US, "%.1f +/- %.1f ppm | SDE = %.2f | SNR = %.2f", c.transitDepthPpm(), c.transitDepthUncertaintyPpm(), c.sde(), c.depthSnr()));
                }
            }

            if (state.getPreprocessed() != null && state.getSelectedCandidate() != null) {
                pdf.section("4. Phase-Folded Transit, Limb-Darkened Physical Model & Residuals");
                pdf.image(renderPhaseFoldedChart(state.getPreprocessed().getDetrendedLightCurve(), state.getSelectedCandidate(), state.getPhysicalFit()), 520, 170);
            }

            if (state.getPhysicalFit() != null) {
                var fit = state.getPhysicalFit();
                pdf.kv("Fitted Rp/R* & Impact b", String.format(Locale.US, "Rp/R* = %.5f +/- %.5f | b = %.3f +/- %.3f",
                        fit.fittedRadiusRatioRpOverRs().value(), fit.fittedRadiusRatioRpOverRs().symmetricSigma(),
                        fit.fittedImpactParameterB().value(), fit.fittedImpactParameterB().symmetricSigma()));
                pdf.kv("Scaled a/R* & Inclination", String.format(Locale.US, "a/R* = %.2f +/- %.2f | i = %.2f deg | chi2_red = %.3f",
                        fit.fittedScaledSemiMajorAxisAr().value(), fit.fittedScaledSemiMajorAxisAr().symmetricSigma(),
                        fit.derivedOrbitalInclinationDeg().value(), fit.reducedChiSquaredPhysicalModel()));
            }

            var ch = state.getPhysicalCharacterization() != null ? state.getPhysicalCharacterization() : state.getBoxCharacterization();
            if (ch != null) {
                pdf.section("5. Planetary Characterization & Catalog Comparison");
                pdf.kv("Derived Planet Radius", ch.planetRadiusEarthMonteCarlo().isAvailable()
                        ? String.format(Locale.US, "%.2f (+%.2f / -%.2f) R_earth", ch.planetRadiusEarthMonteCarlo().value(), ch.planetRadiusEarthMonteCarlo().upperUncertainty(), ch.planetRadiusEarthMonteCarlo().lowerUncertainty())
                        : "UNAVAILABLE (missing stellar radius)");
                pdf.kv("Semi-Major Axis & Eq. Temp", ch.semiMajorAxisAuMonteCarlo().isAvailable()
                        ? String.format(Locale.US, "a = %.4f AU | Teq = %.0f K", ch.semiMajorAxisAuMonteCarlo().value(), ch.equilibriumTempKelvinMonteCarlo().value())
                        : "UNAVAILABLE");
                if (ch.catalogReference() != null) {
                    var ref = ch.catalogReference();
                    pdf.kv("NASA Catalog Reference", String.format(Locale.US, "%s | P_cat = %.6f d | Rp_cat = %.2f R_earth",
                            ref.planetName(), ref.orbitalPeriodDays(), ref.planetRadiusEarth()));
                } else {
                    pdf.kv("NASA Catalog Comparison", "No matched confirmed planet within 3% period tolerance.");
                }
            }

            if (state.getVettingReport() != null) {
                var vet = state.getVettingReport();
                pdf.section("6. False-Positive Vetting Diagnostics & Scientific Limitations");
                pdf.kv("Assessment Category", vet.assessmentCategory().getDisplayName());
                pdf.paragraph("Summary: " + vet.assessmentSummary());
                pdf.kv("Odd-Even / Secondary Eclipse", String.format(Locale.US, "Odd-Even = %.2f sigma | Phase-0.5 Secondary SNR = %.2f | Grazing = %b",
                        vet.oddEvenSignificanceSigma(), vet.phase05SecondarySnr(), vet.GrazingMorphology()));
                pdf.kv("Centroid Vetting Status", vet.centroidVettingStatus());
            }

            pdf.section("7. Scientific Methodology & References");
            pdf.paragraph("Methodology: Transit-preserving biweight/spline detrending, Kovacs et al. (2002) Box Least Squares periodogram, Mandel & Agol (2002) quadratic limb-darkened physical transit fitting with finite-exposure supersampling and Pont et al. (2006) correlated red-noise beta-factor uncertainty scaling.");
            pdf.paragraph("References: Kovacs et al. (2002, A&A 391, 369); Mandel & Agol (2002, ApJ 580, L171); Pont et al. (2006, MNRAS 373, 231); NASA Exoplanet Archive (pscomppars) & MAST Archive.");

            pdf.finishPageNumbers();
            doc.save(outputPath.toFile());
        }
    }

    public static void exportSkyVisionPdf(SkyVisionAnalysisResult res, Path outputPath) throws IOException {
        Objects.requireNonNull(res, "res");
        Objects.requireNonNull(outputPath, "outputPath");
        ensureParent(outputPath);

        try (PDDocument doc = new PDDocument();
             PdfBuilder pdf = new PdfBuilder(doc, "Sky Vision Astrometric Exoplanet Identification Report", res.imageName())) {

            pdf.section("1. Telescope Image & Astrometric WCS Solution");
            pdf.kv("Image File", res.imageName() + " (" + res.imageFormat() + ", " + res.width() + " x " + res.height() + " px)");
            if (res.footprint() != null) {
                pdf.kv("Field Center (J2000)", String.format(Locale.US, "RA = %.5f deg, Dec = %.5f deg (FOV radius = %.3f deg)",
                        res.footprint().centerRaDeg(), res.footprint().centerDecDeg(), res.footprint().radiusDeg()));
            }
            if (res.wcsSolution() != null) {
                pdf.kv("WCS Provenance", res.wcsSolution().provenance() + " | " + res.wcsSolution().qualitySummary());
            }
            pdf.kv("Catalog Source & Timestamp", res.catalogSource() + " | " + UTC_FMT.format(res.retrievedAt()));

            pdf.section("2. Identified Exoplanet-Hosting Systems (" + res.matchedSystems().size() + " hosts, " + res.totalPlanetsInField() + " planets)");
            if (res.matchedSystems().isEmpty()) {
                pdf.paragraph("No known cataloged exoplanet-hosting systems matched within the calibrated image footprint.");
            } else {
                for (ExoplanetHostSystem sys : res.matchedSystems()) {
                    String pl = sys.planets().stream()
                            .map(p -> String.format(Locale.US, "%s (P=%.2fd, Rp=%.2f R_earth)", p.planetName(), p.orbitalPeriodDays(), p.planetRadiusEarth()))
                            .reduce((a, b) -> a + "; " + b).orElse("");
                    pdf.kv(sys.hostName() + String.format(Locale.US, " (px %.1f, %.1f)", sys.pixelX(), sys.pixelY()),
                            sys.planetCount() + " planet(s): " + pl);
                }
            }

            pdf.section("3. Scientific Limitations & References");
            pdf.paragraph("Sky Vision performs positional cross-matching between calibrated WCS sky footprints and confirmed NASA Exoplanet Archive hosts. Static-image matching alone does not constitute photometric transit detection.");
            pdf.finishPageNumbers();
            doc.save(outputPath.toFile());
        }
    }

    public static void exportSurveyPdf(SurveyExecutionSummary summary, Path outputPath) throws IOException {
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(outputPath, "outputPath");
        ensureParent(outputPath);

        var cfg = summary.getConfig();
        try (PDDocument doc = new PDDocument();
             PdfBuilder pdf = new PdfBuilder(doc, "Wide-Field Exoplanet Survey Intelligence Report", cfg.getRegionName())) {

            pdf.section("1. Survey Configuration & Field Summary");
            pdf.kv("Survey ID / Region", cfg.getSurveyId() + " | " + cfg.getRegionName());
            pdf.kv("Field Center & Radius", String.format(Locale.US, "RA = %.4f deg, Dec = %.4f deg, Radius = %.2f deg",
                    cfg.getCenterRaDeg(), cfg.getCenterDecDeg(), cfg.getRadiusDeg()));
            pdf.kv("Mission / Limits", cfg.getMissionFilter() + " | MaxStars=" + cfg.getMaxTargets() + " | MinSDE=" + cfg.getMinSdeThreshold());
            pdf.kv("Runtime & Outcomes", String.format(Locale.US,
                    "%.1f s | Discovered=%d, Eligible=%d, Analyzed=%d, TransitLike=%d, Verify=%d, FP=%d, NoDet=%d, Failed=%d",
                    summary.getElapsedMs() / 1000.0, summary.getDiscoveredStarsCount(), summary.getEligibleTargetsCount(),
                    summary.getAnalyzedTargetsCount(), summary.getTransitLikeCount(), summary.getNeedsVerificationCount(),
                    summary.getFalsePositiveWarningCount(), summary.getNoDetectionCount(), summary.getFailedTargetsCount()));

            pdf.section("2. Ranked Transit Candidates (" + summary.getRankedCandidates().size() + ")");
            if (summary.getRankedCandidates().isEmpty()) {
                pdf.paragraph("No periodic transit candidates exceeded the configured SDE threshold.");
            } else {
                for (SurveyCandidateResult c : summary.getRankedCandidates()) {
                    pdf.kv(c.getTargetName() + " [#" + c.getPlanetIndex() + "]",
                            String.format(Locale.US, "P=%.4f d | Depth=%.0f ppm | SDE=%.2f | %s | %s",
                                    c.getPeriodDays(), c.getDepthPpm(), c.getSde(), c.getVettingCategory().name(), c.getCatalogMatchStatus().name()));
                }
            }

            pdf.section("3. Complete Target Audit Trail (Including Non-Detections & Failures)");
            for (SurveyTargetOutcome o : summary.getTargetOutcomes()) {
                pdf.kv(o.getTargetName() + " (" + o.getPrimaryMission() + ")",
                        o.getOutcomeCategory().getDisplayName() + " | " + o.getDiagnosticMessage());
            }

            pdf.finishPageNumbers();
            doc.save(outputPath.toFile());
        }
    }

    public static void exportSessionComparisonPdf(
            PersistenceModels.SavedAnalysisSession a,
            PersistenceModels.SavedAnalysisSession b,
            Path outputPath) throws IOException {
        Objects.requireNonNull(a, "sessionA");
        Objects.requireNonNull(b, "sessionB");
        ensureParent(outputPath);

        try (PDDocument doc = new PDDocument();
             PdfBuilder pdf = new PdfBuilder(doc, "Comparative Research Session Report", a.targetName() + " vs " + b.targetName())) {

            pdf.section("1. Session A Metadata & Provenance");
            pdf.kv("Session A", a.sessionName() + " (" + a.sessionId() + ")");
            pdf.kv("Target / Stage / Epochs", a.targetName() + " | " + a.workflowStage() + " | " + a.epochCount() + " epochs");
            pdf.kv("Cached SHA-256", a.cachedFileSha256() != null ? a.cachedFileSha256() : "External / Uncached");

            pdf.section("2. Session B Metadata & Provenance");
            pdf.kv("Session B", b.sessionName() + " (" + b.sessionId() + ")");
            pdf.kv("Target / Stage / Epochs", b.targetName() + " | " + b.workflowStage() + " | " + b.epochCount() + " epochs");
            pdf.kv("Cached SHA-256", b.cachedFileSha256() != null ? b.cachedFileSha256() : "External / Uncached");

            pdf.section("3. Numerical Comparison of Top Candidates");
            var ca = a.candidates().isEmpty() ? null : a.candidates().get(0);
            var cb = b.candidates().isEmpty() ? null : b.candidates().get(0);
            if (ca != null && cb != null) {
                pdf.kv("Session A Top Signal", String.format(Locale.US, "P=%.6f d | Depth=%.1f ppm | SDE=%.2f | Rp=%.2f R_earth | %s",
                        ca.periodDays(), ca.depthPpm(), ca.sde(), ca.planetRadiusEarth(), ca.vettingCategory()));
                pdf.kv("Session B Top Signal", String.format(Locale.US, "P=%.6f d | Depth=%.1f ppm | SDE=%.2f | Rp=%.2f R_earth | %s",
                        cb.periodDays(), cb.depthPpm(), cb.sde(), cb.planetRadiusEarth(), cb.vettingCategory()));
                pdf.kv("Period / SDE Delta", String.format(Locale.US, "dP = %+.6f d | dSDE = %+.2f",
                        cb.periodDays() - ca.periodDays(), cb.sde() - ca.sde()));
            } else {
                pdf.paragraph("One or both sessions do not contain fitted transit candidates.");
            }

            pdf.finishPageNumbers();
            doc.save(outputPath.toFile());
        }
    }

    private static BufferedImage renderLightCurveChart(LightCurve lc, String title) {
        int w = 960, h = 270;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        setupChartCanvas(g, w, h, title, "Time (BJD)", "Relative Flux");
        double[] t = lc.getTime();
        double[] f = lc.getFlux();
        if (t.length > 1) {
            double tMin = Arrays.stream(t).min().orElse(0);
            double tMax = Arrays.stream(t).max().orElse(1);
            double fMin = Arrays.stream(f).min().orElse(0.99);
            double fMax = Arrays.stream(f).max().orElse(1.01);
            if (fMax <= fMin) { fMin -= 0.001; fMax += 0.001; }
            g.setColor(new Color(56, 189, 248));
            int step = Math.max(1, t.length / 1200);
            for (int i = 0; i < t.length; i += step) {
                int x = 60 + (int) ((t[i] - tMin) / Math.max(1e-9, tMax - tMin) * (w - 85));
                int y = (h - 35) - (int) ((f[i] - fMin) / (fMax - fMin) * (h - 70));
                g.fillOval(x - 1, y - 1, 3, 3);
            }
        }
        g.dispose();
        return img;
    }

    private static BufferedImage renderPeriodogramChart(BlsPeriodogram p) {
        int w = 960, h = 270;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        setupChartCanvas(g, w, h, "Box Least Squares (BLS) Periodogram", "Trial Period (days)", "SDE");
        double[] per = p.getTrialPeriodsDays();
        double[] sde = p.getSdeSpectrum();
        if (per.length > 1) {
            double pMin = per[0], pMax = per[per.length - 1];
            double sMax = Math.max(8.0, Arrays.stream(sde).max().orElse(10.0));
            g.setColor(new Color(167, 139, 250));
            g.setStroke(new BasicStroke(1.3f));
            int step = Math.max(1, per.length / 1000);
            int prevX = -1, prevY = -1;
            for (int i = 0; i < per.length; i += step) {
                int x = 60 + (int) ((per[i] - pMin) / Math.max(1e-9, pMax - pMin) * (w - 85));
                int y = (h - 35) - (int) (Math.max(0, sde[i]) / sMax * (h - 70));
                if (prevX >= 0) g.drawLine(prevX, prevY, x, y);
                prevX = x;
                prevY = y;
            }
        }
        g.dispose();
        return img;
    }

    private static BufferedImage renderPhaseFoldedChart(
            LightCurve lc, BlsCandidate cand, org.astra.core.transit.TransitFitResult fit) {
        int w = 960, h = 310;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        setupChartCanvas(g, w, h, String.format(Locale.US, "Phase-Folded Transit (P = %.5f d) & Residuals", cand.periodDays()),
                "Orbital Phase", "Flux / Residual");

        double[] t = lc.getTime();
        double[] f = lc.getFlux();
        double[] ph = new double[t.length];
        for (int i = 0; i < t.length; i++) {
            double u = (t[i] - cand.transitEpochBjd()) / cand.periodDays();
            ph[i] = u - Math.floor(u + 0.5);
        }
        double fMin = 1.0 - Math.max(0.002, cand.transitDepth() * 2.2);
        double fMax = 1.0 + Math.max(0.001, cand.transitDepth() * 0.8);

        g.setColor(new Color(56, 189, 248, 170));
        int step = Math.max(1, ph.length / 1200);
        for (int i = 0; i < ph.length; i += step) {
            if (Math.abs(ph[i]) > 0.25) continue;
            int x = 60 + (int) ((ph[i] + 0.25) / 0.50 * (w - 85));
            int y = 205 - (int) ((f[i] - fMin) / Math.max(1e-6, fMax - fMin) * 165);
            y = Math.max(35, Math.min(205, y));
            g.fillOval(x - 1, y - 1, 3, 3);
        }

        if (fit != null) {
            g.setColor(new Color(52, 211, 153));
            g.setStroke(new BasicStroke(2.2f));
            var params = fit.bestFitParameters();
            int prevX = -1, prevY = -1;
            for (int k = 0; k <= 160; k++) {
                double p = -0.25 + 0.50 * k / 160.0;
                double timeAtPhase = params.transitEpochBjd() + p * params.periodDays();
                double mod = LimbDarkenedTransitModel.evaluateAtTime(timeAtPhase, params, fit.exposureConfig());
                int x = 60 + (int) ((p + 0.25) / 0.50 * (w - 85));
                int y = 205 - (int) ((mod - fMin) / Math.max(1e-6, fMax - fMin) * 165);
                if (prevX >= 0) g.drawLine(prevX, prevY, x, y);
                prevX = x;
                prevY = y;
            }

            // Residuals strip at bottom
            g.setColor(new Color(247, 198, 111, 180));
            for (int i = 0; i < ph.length; i += step) {
                if (Math.abs(ph[i]) > 0.25) continue;
                double mod = LimbDarkenedTransitModel.evaluateAtTime(t[i], params, fit.exposureConfig());
                double res = f[i] - mod;
                int x = 60 + (int) ((ph[i] + 0.25) / 0.50 * (w - 85));
                int y = 250 - (int) (res / Math.max(1e-5, fMax - fMin) * 45);
                y = Math.max(220, Math.min(280, y));
                g.fillOval(x - 1, y - 1, 2, 2);
            }
        }
        g.dispose();
        return img;
    }

    private static void setupChartCanvas(Graphics2D g, int w, int h, String title, String xLabel, String yLabel) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(11, 18, 32));
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(40, 60, 84));
        g.drawRect(60, 32, w - 85, h - 67);
        g.setColor(new Color(237, 246, 255));
        g.setFont(new Font("SansSerif", Font.BOLD, 14));
        g.drawString(title, 60, 22);
        g.setColor(new Color(145, 166, 191));
        g.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g.drawString(xLabel, w / 2 - 40, h - 10);
        g.drawString(yLabel, 8, h / 2);
    }

    private static void ensureParent(Path p) throws IOException {
        if (p.getParent() != null) Files.createDirectories(p.getParent());
    }

    private static final class PdfBuilder implements AutoCloseable {
        private final PDDocument doc;
        private final String reportTitle;
        private final String subject;
        private final PDType1Font fontBold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        private final PDType1Font fontReg = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        private final List<PDPage> pages = new ArrayList<>();
        private PDPageContentStream cs;
        private float y;

        PdfBuilder(PDDocument doc, String reportTitle, String subject) throws IOException {
            this.doc = doc;
            this.reportTitle = reportTitle;
            this.subject = subject;
            newPage();
        }

        private void newPage() throws IOException {
            if (cs != null) cs.close();
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            pages.add(page);
            cs = new PDPageContentStream(doc, page);

            // Header bar
            cs.setNonStrokingColor(new Color(11, 18, 32));
            cs.addRect(0, PAGE_H - 54, PAGE_W, 54);
            cs.fill();

            cs.beginText();
            cs.setNonStrokingColor(new Color(66, 232, 245));
            cs.setFont(fontBold, 13);
            cs.newLineAtOffset(MARGIN, PAGE_H - 26);
            cs.showText("ASTRA NEXUS  |  " + sanitize(reportTitle));
            cs.endText();

            cs.beginText();
            cs.setNonStrokingColor(new Color(180, 200, 220));
            cs.setFont(fontReg, 9);
            cs.newLineAtOffset(MARGIN, PAGE_H - 42);
            cs.showText("Target / Subject: " + sanitize(subject) + "   |   " + APP_VERSION + "   |   " + UTC_FMT.format(Instant.now()));
            cs.endText();

            y = PAGE_H - 76;
        }

        private void ensureSpace(float needed) throws IOException {
            if (y - needed < MARGIN + 24) {
                newPage();
            }
        }

        void section(String heading) throws IOException {
            ensureSpace(28);
            y -= 6;
            cs.setNonStrokingColor(new Color(24, 38, 58));
            cs.addRect(MARGIN, y - 4, CONTENT_W, 18);
            cs.fill();

            cs.beginText();
            cs.setNonStrokingColor(new Color(66, 232, 245));
            cs.setFont(fontBold, 10.5f);
            cs.newLineAtOffset(MARGIN + 6, y);
            cs.showText(sanitize(heading));
            cs.endText();
            y -= 20;
        }

        void kv(String key, String value) throws IOException {
            List<String> lines = wrapText(sanitize(value), 74);
            ensureSpace(14 * lines.size() + 4);
            cs.beginText();
            cs.setNonStrokingColor(new Color(30, 41, 59));
            cs.setFont(fontBold, 9.5f);
            cs.newLineAtOffset(MARGIN + 4, y);
            cs.showText(sanitize(key) + ":");
            cs.endText();

            for (int i = 0; i < lines.size(); i++) {
                cs.beginText();
                cs.setNonStrokingColor(new Color(15, 23, 42));
                cs.setFont(fontReg, 9.5f);
                cs.newLineAtOffset(MARGIN + 155, y - i * 13);
                cs.showText(lines.get(i));
                cs.endText();
            }
            y -= (13 * lines.size() + 3);
        }

        void paragraph(String text) throws IOException {
            List<String> lines = wrapText(sanitize(text), 98);
            ensureSpace(13 * lines.size() + 6);
            for (String line : lines) {
                cs.beginText();
                cs.setNonStrokingColor(new Color(30, 41, 59));
                cs.setFont(fontReg, 9.2f);
                cs.newLineAtOffset(MARGIN + 4, y);
                cs.showText(line);
                cs.endText();
                y -= 13;
            }
            y -= 4;
        }

        void image(BufferedImage img, float drawW, float drawH) throws IOException {
            ensureSpace(drawH + 12);
            PDImageXObject pdImg = LosslessFactory.createFromImage(doc, img);
            cs.drawImage(pdImg, MARGIN, y - drawH, drawW, drawH);
            y -= (drawH + 10);
        }

        void finishPageNumbers() throws IOException {
            if (cs != null) {
                cs.close();
                cs = null;
            }
            int total = pages.size();
            for (int i = 0; i < total; i++) {
                try (PDPageContentStream pcs = new PDPageContentStream(
                        doc, pages.get(i), PDPageContentStream.AppendMode.APPEND, true)) {
                    pcs.beginText();
                    pcs.setNonStrokingColor(new Color(100, 116, 139));
                    pcs.setFont(fontReg, 8.5f);
                    pcs.newLineAtOffset(MARGIN, 22);
                    pcs.showText("ASTRA NEXUS Scientific Report  |  Generated " + UTC_FMT.format(Instant.now())
                            + "  |  Page " + (i + 1) + " of " + total);
                    pcs.endText();
                }
            }
        }

        @Override
        public void close() throws IOException {
            if (cs != null) cs.close();
        }

        private static List<String> wrapText(String s, int maxChars) {
            if (s == null || s.isEmpty()) return List.of("");
            List<String> out = new ArrayList<>();
            String[] words = s.split("\\s+");
            StringBuilder line = new StringBuilder();
            for (String w : words) {
                if (line.length() + w.length() + 1 > maxChars && !line.isEmpty()) {
                    out.add(line.toString());
                    line.setLength(0);
                }
                if (!line.isEmpty()) line.append(' ');
                line.append(w);
            }
            if (!line.isEmpty()) out.add(line.toString());
            return out;
        }

        private static String sanitize(String s) {
            if (s == null) return "";
            StringBuilder out = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                out.append((c >= 32 && c <= 126) ? c : ' ');
            }
            return out.toString();
        }
    }
}
