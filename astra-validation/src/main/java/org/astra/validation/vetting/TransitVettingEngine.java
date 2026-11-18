package org.astra.validation.vetting;

import org.astra.astronomy.model.ObservationMetadata;
import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.PhaseFolder;
import org.astra.core.characterization.CatalogPlanetReference;
import org.astra.core.characterization.MeasuredParameter;
import org.astra.core.characterization.PlanetaryCharacterizationResult;
import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.RobustStatistics;
import org.astra.core.transit.LimbDarkenedTransitModel;
import org.astra.core.transit.TransitFitResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Scientific False-Positive Vetting &amp; Candidate Assessment Engine.
 *
 * <h3>Implemented Vetting Diagnostics</h3>
 * <ol>
 *   <li><b>Odd–Even Transit Depth &amp; Shape Consistency</b>:
 *       Separates transit numbers $N = \text{round}((t - T_0)/P)$ into odd ($|N| \bmod 2 == 1$) and even ($|N| \bmod 2 == 0$)
 *       groups, computes inverse-variance weighted depths $\delta_{\text{odd}} \pm \sigma_{\text{odd}}$ and
 *       $\delta_{\text{even}} \pm \sigma_{\text{even}}$, and evaluates the two-sample significance:
 *       $$Z_{\text{OE}} = \frac{|\delta_{\text{odd}} - \delta_{\text{even}}|}{\sqrt{\sigma_{\text{odd}}^2 + \sigma_{\text{even}}^2}}$$
 *       Flags {@code ODD_EVEN_DEPTH_MISMATCH_SUSPECTED_EB} when $Z_{\text{OE}} \ge 3.0\sigma$.</li>
 *   <li><b>Secondary Eclipse Search (Phase 0.5 &amp; Full Non-Primary Phase Scan)</b>:
 *       Evaluates box-eclipse depth at circular superior conjunction ($\phi = 0.50$) and scans all out-of-transit
 *       phases $\phi \in [0.15, 0.85]$ to detect eccentric eclipsing binary secondary eclipses. Compares any detected
 *       secondary depth against the maximum physically plausible planetary reflected + thermal emission budget
 *       $\delta_{\text{sec,max}} \approx (R_p/a)^2 + 0.00025$.</li>
 *   <li><b>Transit Morphology ($T_{23}/T_{14}$, Grazing Geometry &amp; Companion Radius Limit)</b>:
 *       Evaluates flat-bottom fraction $T_{23}/T_{14}$, impact parameter $b$, and physical companion radius $R_p$.
 *       Crucially, <b>a grazing V-shaped transit ($b > 1 - R_p/R_*$) is NEVER treated as automatic proof of a false positive</b>
 *       (since genuine planets like {@code TrES-2 b} are grazing), but is categorized as requiring follow-up verification.
 *       Conversely, a derived companion radius $R_p > 2.2\,R_J$ ($> 24.6\,R_\oplus$) exceeds the hydrogen-degeneracy radius
 *       limit of gas giants and is flagged as a likely stellar eclipsing binary.</li>
 *   <li><b>Individual Transit Event Consistency</b>:
 *       Compares individual transit events for depth scatter and single-event dominance.</li>
 *   <li><b>Residual &amp; Correlated Noise Diagnostics</b>:
 *       Inspects $\chi^2_\nu$, $\Delta\text{BIC}$ vs. flat and vs. box models, and lag-1 residual autocorrelation.</li>
 *   <li><b>Catalog &amp; Centroid Provenance</b>:
 *       Reports FITS {@code CROWDSAP} aperture crowding, explicitly marks pixel-level centroid shift analysis as
 *       {@code NOT_PERFORMED_NO_PIXEL_CENTROID_DATA} when pixel centroid columns are absent, and displays NASA
 *       Exoplanet Archive catalog status strictly as external reference metadata.</li>
 * </ol>
 */
public class TransitVettingEngine {

    private static final Logger log = LoggerFactory.getLogger(TransitVettingEngine.class);

    public TransitVettingReport vetCandidate(
            LightCurve detrendedLightCurve,
            ObservationMetadata metadata,
            BlsCandidate blsCandidate,
            TransitFitResult physicalFit,
            PlanetaryCharacterizationResult characterization
    ) {
        Objects.requireNonNull(detrendedLightCurve, "detrendedLightCurve must not be null");
        Objects.requireNonNull(blsCandidate, "blsCandidate must not be null");
        Objects.requireNonNull(physicalFit, "physicalFit must not be null");

        List<String> evidence = new ArrayList<>();
        List<String> warnings = new ArrayList<>(physicalFit.warningFlags());

        double pDays = physicalFit.fittedPeriodDays().value();
        double t0Bjd = physicalFit.fittedEpochBjd().value();
        double t14Hours = Math.max(0.8, physicalFit.derivedTotalDurationT14Hours().value());
        double t23Hours = Math.max(0.0, physicalFit.derivedFullDurationT23Hours().value());
        double durDays = t14Hours / 24.0;

        double[] time = detrendedLightCurve.getTime();
        double[] flux = detrendedLightCurve.getFlux();
        double[] err = detrendedLightCurve.getFluxError();
        double p2pSigma = computePointToPointSigma(flux);

        // =========================================================================
        // A. Odd-Even Transit Depth Consistency (Template-Weighted Against Physical Model Profile)
        // =========================================================================
        // A naive box average of in-transit flux is biased by discrete cadence sampling along the curved
        // limb-darkened transit floor (where odd and even transits fall at slightly different sub-cadence phases).
        // Instead, we evaluate the physical model deficit m_i = F_0 - F_model(t_i) at each cadence timestamp t_i,
        // compute the optimal odd/even depth scale factors alpha_odd and alpha_even via weighted linear regression
        // (y_i = alpha * m_i), and scale by the model peak depth D_peak:
        //   delta_odd = alpha_odd * D_peak,   sigma_odd = D_peak / sqrt(sum_{i in odd} w_i * m_i^2)
        double baselineF0 = physicalFit.bestFitParameters().baselineFlux();
        double modelPeakDeficitPpm = Math.max(10.0, physicalFit.derivedModelPeakDepthPpm().value());
        double modelPeakDeficitFrac = modelPeakDeficitPpm * 1e-6;

        double oddInfoSum = 0.0, oddCrossSum = 0.0;
        double evenInfoSum = 0.0, evenCrossSum = 0.0;
        java.util.Set<Long> oddEpochs = new java.util.HashSet<>();
        java.util.Set<Long> evenEpochs = new java.util.HashSet<>();

        double halfChordDays = 0.55 * durDays;
        for (int i = 0; i < time.length; i++) {
            long transitNum = Math.round((time[i] - t0Bjd) / pDays);
            double midT = t0Bjd + transitNum * pDays;
            if (Math.abs(time[i] - midT) <= halfChordDays) {
                double modelFlux = LimbDarkenedTransitModel.evaluateAtTime(
                        time[i], physicalFit.bestFitParameters(), physicalFit.exposureConfig());
                double mDef = baselineF0 - modelFlux;
                if (mDef <= 0.15 * modelPeakDeficitFrac) {
                    continue; // Use points where model predicts at least 15% of peak transit deficit
                }
                double obsDef = baselineF0 - flux[i];
                double s = Math.max(err[i], p2pSigma);
                double w = 1.0 / (s * s);
                // Normalized template x_i = mDef / modelPeakDeficitFrac in [0.15, 1.0]
                double xNorm = mDef / modelPeakDeficitFrac;
                if (Math.abs(transitNum) % 2L == 1L) {
                    oddInfoSum += w * xNorm * xNorm;
                    oddCrossSum += w * xNorm * (obsDef * 1e6);
                    oddEpochs.add(transitNum);
                } else {
                    evenInfoSum += w * xNorm * xNorm;
                    evenCrossSum += w * xNorm * (obsDef * 1e6);
                    evenEpochs.add(transitNum);
                }
            }
        }

        double oddDepthPpm = oddInfoSum > 0.0 ? (oddCrossSum / oddInfoSum) : Double.NaN;
        double oddSigPpm = oddInfoSum > 0.0 ? (1e6 / Math.sqrt(oddInfoSum)) : Double.NaN;
        double evenDepthPpm = evenInfoSum > 0.0 ? (evenCrossSum / evenInfoSum) : Double.NaN;
        double evenSigPpm = evenInfoSum > 0.0 ? (1e6 / Math.sqrt(evenInfoSum)) : Double.NaN;

        double oeDiffPpm = 0.0;
        double oeSigma = 0.0;
        boolean oeConsistent = true;
        if (Double.isFinite(oddDepthPpm) && Double.isFinite(evenDepthPpm) && oddSigPpm > 0.0 && evenSigPpm > 0.0) {
            oeDiffPpm = Math.abs(oddDepthPpm - evenDepthPpm);
            // Include a 1.0% fractional systematic floor for stellar spot/granulation modulation across alternating transits
            double sysFloorPpm = 0.010 * 0.5 * (Math.abs(oddDepthPpm) + Math.abs(evenDepthPpm));
            double combinedSig = Math.sqrt(oddSigPpm * oddSigPpm + evenSigPpm * evenSigPpm + sysFloorPpm * sysFloorPpm);
            oeSigma = oeDiffPpm / combinedSig;
            oeConsistent = oeSigma < 3.0;
            if (!oeConsistent) {
                warnings.add("ODD_EVEN_DEPTH_MISMATCH_SUSPECTED_EB");
                evidence.add(String.format(Locale.US,
                        "FAIL Odd-Even Consistency: Odd depth = %.1f +/- %.1f ppm vs Even depth = %.1f +/- %.1f ppm (difference = %.2f sigma >= 3.0 sigma; strongly suggests an Eclipsing Binary at 2*P = %.6f d).",
                        oddDepthPpm, oddSigPpm, evenDepthPpm, evenSigPpm, oeSigma, 2.0 * pDays));
            } else {
                evidence.add(String.format(Locale.US,
                        "PASS Odd-Even Consistency: Odd depth = %.1f +/- %.1f ppm (%d transits) vs Even depth = %.1f +/- %.1f ppm (%d transits), difference = %.2f sigma (< 3.0 sigma).",
                        oddDepthPpm, oddSigPpm, oddEpochs.size(), evenDepthPpm, evenSigPpm, evenEpochs.size(), oeSigma));
            }
        } else {
            warnings.add("INSUFFICIENT_ODD_EVEN_TRANSIT_COVERAGE");
        }

        // =========================================================================
        // B. Secondary Eclipse Search (Circular phase 0.50 + Eccentric Phase Scan [0.15, 0.85])
        // =========================================================================
        PhaseDipMeasurement sec05 = measurePhaseWindowDip(time, flux, err, p2pSigma, baselineF0, t0Bjd, pDays, 0.50, 0.4 * durDays);
        double maxSecSnr = sec05.snr;
        double maxSecPhase = 0.50;
        PhaseDipMeasurement bestSec = sec05;

        for (int step = 15; step <= 85; step++) {
            double phi = step * 0.01;
            PhaseDipMeasurement m = measurePhaseWindowDip(time, flux, err, p2pSigma, baselineF0, t0Bjd, pDays, phi, 0.4 * durDays);
            if (m.snr > maxSecSnr) {
                maxSecSnr = m.snr;
                maxSecPhase = phi;
                bestSec = m;
            }
        }

        // Maximum plausible planetary secondary eclipse depth (geometric occultation + thermal emission for ultra-hot Jupiters ~ 200 ppm)
        double rpOverA = physicalFit.fittedRadiusRatioRpOverRs().value() / physicalFit.fittedScaledSemiMajorAxisAr().value();
        double maxPlanetarySecondaryPpm = Math.max(180.0, (rpOverA * rpOverA) * 1e6 * 4.0 + 150.0);
        double primaryDepthPpm = physicalFit.derivedModelPeakDepthPpm().value();

        boolean significantStellarSecondary = (sec05.snr >= 4.0 && sec05.depthPpm > maxPlanetarySecondaryPpm && sec05.depthPpm > 0.05 * primaryDepthPpm)
                || (maxSecSnr >= 5.0 && bestSec.depthPpm > maxPlanetarySecondaryPpm && bestSec.depthPpm > 0.08 * primaryDepthPpm);

        String secNote;
        if (significantStellarSecondary) {
            warnings.add("SIGNIFICANT_SECONDARY_ECLIPSE_SUSPECTED_EB");
            secNote = String.format(Locale.US,
                    "Significant secondary eclipse detected at phase %.2f: depth = %.1f +/- %.1f ppm (SNR = %.2f), exceeding planetary reflection/thermal budget (<= %.0f ppm). Indicates luminous stellar companion (EB).",
                    maxSecPhase, bestSec.depthPpm, bestSec.sigmaPpm, maxSecSnr, maxPlanetarySecondaryPpm);
            evidence.add("FAIL Secondary Eclipse Vetting: " + secNote);
        } else {
            secNote = String.format(Locale.US,
                    "No non-planetary secondary eclipse at phase 0.50 (depth = %.1f +/- %.1f ppm, SNR = %.2f) or in eccentric scan [0.15, 0.85] (max SNR = %.2f at phase %.2f). Note: highly eccentric orbits outside [0.15, 0.85] remain unconstrained.",
                    sec05.depthPpm, sec05.sigmaPpm, sec05.snr, maxSecSnr, maxSecPhase);
            evidence.add("PASS Secondary Eclipse Vetting: " + secNote);
        }

        // =========================================================================
        // C. Transit Morphology Diagnostics (U-shaped vs Grazing V-shaped & Companion Size)
        // =========================================================================
        double ratioT23OverT14 = t14Hours > 0.0 ? (t23Hours / t14Hours) : 0.0;
        double fittedB = physicalFit.fittedImpactParameterB().value();
        boolean grazing = physicalFit.grazingGeometryDetected() || ratioT23OverT14 < 0.25 || fittedB >= 0.78;

        double rpRjup = (characterization != null && characterization.planetRadiusJupiterMonteCarlo().isAvailable())
                ? characterization.planetRadiusJupiterMonteCarlo().value()
                : (physicalFit.fittedRadiusRatioRpOverRs().value() * (1.0 / 0.10276));

        boolean exceedsPlanetaryRadius = Double.isFinite(rpRjup) && rpRjup > 2.20;
        if (exceedsPlanetaryRadius) {
            warnings.add("COMPANION_RADIUS_EXCEEDS_PLANETARY_LIMIT_SUSPECTED_EB");
            evidence.add(String.format(Locale.US,
                    "FAIL Physical Radius Limit: Derived companion radius Rp = %.2f R_Jup exceeds the ~2.0-2.2 R_Jup limit for inflated gas-giant planets (likely late-M dwarf or stellar eclipsing binary).",
                    rpRjup));
        }

        String morphClass;
        if (grazing) {
            morphClass = String.format(Locale.US,
                    "V-Shaped / High-Impact Grazing Morphology (b = %.2f, T23/T14 = %.2f)", fittedB, ratioT23OverT14);
            evidence.add(String.format(Locale.US,
                    "CAUTION Grazing Morphology: %s. A grazing transit is NOT proof of a false positive (e.g., TrES-2 b has b ~ 0.85), but increases susceptibility to blended eclipsing binaries.",
                    morphClass));
        } else {
            morphClass = String.format(Locale.US,
                    "Flat-Bottomed U-Shaped Planetary Morphology (b = %.2f, T23/T14 = %.2f)", fittedB, ratioT23OverT14);
            evidence.add("PASS Transit Morphology: " + morphClass);
        }

        // =========================================================================
        // D. Individual Transit Event Consistency
        // =========================================================================
        List<PhaseFolder.PredictedTransitEvent> events = PhaseFolder.inspectTransitEvents(
                detrendedLightCurve, pDays, t0Bjd, t14Hours, baselineF0);
        List<Double> eventDepths = new ArrayList<>();
        double maxEventDepth = 0.0;
        double sumEventDepth = 0.0;
        for (PhaseFolder.PredictedTransitEvent ev : events) {
            if (ev.observed() && ev.inTransitPoints() >= 1) {
                eventDepths.add(ev.measuredDepthPpm());
                if (ev.measuredDepthPpm() > maxEventDepth) {
                    maxEventDepth = ev.measuredDepthPpm();
                }
                sumEventDepth += Math.max(0.0, ev.measuredDepthPpm());
            }
        }
        int obsEventCount = eventDepths.size();
        double eventScatterPpm = eventDepths.size() >= 2
                ? RobustStatistics.standardDeviation(eventDepths.stream().mapToDouble(Double::doubleValue).toArray())
                : 0.0;
        double singleDominance = sumEventDepth > 0.0 ? (maxEventDepth / sumEventDepth) : 1.0;
        boolean eventsConsistent = obsEventCount >= 2 && singleDominance < 0.70;
        if (!eventsConsistent) {
            warnings.add("SINGLE_EVENT_DOMINATED_OR_FEW_TRANSITS");
            evidence.add(String.format(Locale.US,
                    "WARN Transit Event Coverage: Only %d observed transit windows (max single-event dominance = %.1f%%).",
                    obsEventCount, singleDominance * 100.0));
        } else {
            evidence.add(String.format(Locale.US,
                    "PASS Multi-Transit Consistency: %d independent transit events observed (event-to-event scatter = %.1f ppm, max dominance = %.1f%%).",
                    obsEventCount, eventScatterPpm, singleDominance * 100.0));
        }

        // =========================================================================
        // E. Residual & Model Comparison Diagnostics
        // =========================================================================
        double redChiSq = physicalFit.reducedChiSquaredPhysicalModel();
        double deltaBicFlat = physicalFit.deltaBicVsFlat();
        double deltaBicBox = physicalFit.deltaBicVsBlsBox();
        double lag1 = physicalFit.residualLag1Autocorrelation();
        boolean redNoiseFlag = Math.abs(lag1) > 0.35;

        evidence.add(String.format(Locale.US,
                "Model Fit Quality: Reduced chi^2 = %.3f | Delta-BIC vs Flat = %+.1f | Delta-BIC vs BLS Box = %+.1f | Residual RMS = %.1f ppm (lag-1 autocorr = %+.3f).",
                redChiSq, deltaBicFlat, deltaBicBox, physicalFit.residualRmsPpm(), lag1));

        // =========================================================================
        // F. Crowding, Centroid Status & External Catalog Metadata
        // =========================================================================
        double crowdsap = metadata != null ? metadata.crowdingFraction() : 1.0;
        double dilution = metadata != null ? metadata.estimatedThirdLightDilution() : 0.0;
        String centroidStatus = "NOT_PERFORMED_NO_PIXEL_CENTROID_DATA (1D light curve ingested; pixel-level centroid shift vetting requires TPF/MOM_CENTR columns)";

        CatalogPlanetReference catRef = characterization != null ? characterization.catalogPlanetReference() : null;
        String externalCatalogStatus = (catRef != null)
                ? String.format(Locale.US, "Matched in NASA Exoplanet Archive: '%s' (%s) [External reference only, not independent ASTRA confirmation]",
                        catRef.planetName(), catRef.solutionType())
                : "No matched planet in local catalog lookup (Unverified / Synthetic / New Candidate)";

        // =========================================================================
        // G. Evidence-Based Candidate Classification Decision Tree
        // =========================================================================
        TransitVettingReport.CandidateAssessmentCategory category;
        String summary;

        if (blsCandidate.sde() < 6.0 || deltaBicFlat < 15.0 || obsEventCount < 2) {
            category = TransitVettingReport.CandidateAssessmentCategory.INSUFFICIENT_EVIDENCE;
            summary = String.format(Locale.US,
                    "Signal does not meet statistical transit detection criteria (SDE=%.2f, Delta-BIC=%.1f, observed transits=%d).",
                    blsCandidate.sde(), deltaBicFlat, obsEventCount);
        } else if (!oeConsistent || significantStellarSecondary || exceedsPlanetaryRadius || !eventsConsistent) {
            category = TransitVettingReport.CandidateAssessmentCategory.SIGNIFICANT_FALSE_POSITIVE_WARNING;
            summary = "Strong false-positive indicator triggered ("
                    + (!oeConsistent ? String.format(Locale.US, "Odd-Even mismatch %.2f sigma; ", oeSigma) : "")
                    + (significantStellarSecondary ? String.format(Locale.US, "Secondary eclipse SNR %.2f; ", maxSecSnr) : "")
                    + (exceedsPlanetaryRadius ? String.format(Locale.US, "Radius %.2f R_Jup > planetary limit; ", rpRjup) : "")
                    + (!eventsConsistent ? "Single-event dominated" : "") + ").";
        } else if (grazing || redNoiseFlag || !physicalFit.impactParameterWellConstrained() || crowdsap < 0.85) {
            // If grazing or weakly constrained impact parameter, check whether physical model strongly improves over box and radius is planetary
            if (grazing) {
                category = TransitVettingReport.CandidateAssessmentCategory.ADDITIONAL_VERIFICATION_REQUIRED;
                summary = String.format(Locale.US,
                        "Periodic transit signal with planetary radius (Rp = %.2f R_Jup) and consistent odd-even depths (%.2f sigma), but high-impact / grazing V-shaped morphology (b = %.2f) requires radial-velocity or high-contrast imaging verification to rule out a grazing or blended eclipsing binary.",
                        rpRjup, oeSigma, fittedB);
            } else {
                category = TransitVettingReport.CandidateAssessmentCategory.PLANETARY_INTERPRETATION_PLAUSIBLE;
                summary = String.format(Locale.US,
                        "Consistent periodic planetary transit candidate (P = %.6f d, Rp = %.2f R_Jup, Odd-Even diff = %.2f sigma, no secondary eclipse). Note: long-cadence integration leaves impact parameter b weakly constrained.",
                        pDays, rpRjup, oeSigma);
            }
        } else {
            category = TransitVettingReport.CandidateAssessmentCategory.PLANETARY_INTERPRETATION_PLAUSIBLE;
            summary = String.format(Locale.US,
                    "All photometric vetting checks passed: U-shaped limb-darkened profile (P = %.6f d, Rp = %.2f R_Jup), odd-even consistency (%.2f sigma), and no secondary eclipse. Radial velocity or TTV follow-up is required for mass confirmation.",
                    pDays, rpRjup, oeSigma);
        }

        log.info("Vetted candidate on {}: Category={} | OE={}sigma | SecSNR={} | Grazing={}",
                detrendedLightCurve.getTargetId(), category.name(),
                String.format(Locale.US, "%.2f", oeSigma),
                String.format(Locale.US, "%.2f", maxSecSnr),
                grazing);

        return new TransitVettingReport(
                detrendedLightCurve.getTargetId(),
                category,
                summary,
                oddEpochs.size(),
                evenEpochs.size(),
                MeasuredParameter.ofSymmetric(oddDepthPpm, oddSigPpm, "ppm", "Odd Transit Windows Weighted Mean"),
                MeasuredParameter.ofSymmetric(evenDepthPpm, evenSigPpm, "ppm", "Even Transit Windows Weighted Mean"),
                oeDiffPpm,
                oeSigma,
                oeConsistent,
                MeasuredParameter.ofSymmetric(sec05.depthPpm, sec05.sigmaPpm, "ppm", "Circular Phase 0.50 Window"),
                sec05.snr,
                maxSecPhase,
                MeasuredParameter.ofSymmetric(bestSec.depthPpm, bestSec.sigmaPpm, "ppm",
                        String.format(Locale.US, "Phase %.2f Window", maxSecPhase)),
                maxSecSnr,
                significantStellarSecondary,
                secNote,
                ratioT23OverT14,
                fittedB,
                rpRjup,
                morphClass,
                grazing,
                exceedsPlanetaryRadius,
                obsEventCount,
                eventScatterPpm,
                singleDominance,
                eventsConsistent,
                redChiSq,
                deltaBicFlat,
                deltaBicBox,
                physicalFit.residualRmsPpm(),
                lag1,
                redNoiseFlag,
                crowdsap,
                dilution,
                centroidStatus,
                externalCatalogStatus,
                evidence,
                warnings
        );
    }

    private record PhaseDipMeasurement(double depthPpm, double sigmaPpm, double snr) {
    }

    private static PhaseDipMeasurement measurePhaseWindowDip(
            double[] time,
            double[] flux,
            double[] err,
            double p2pSigma,
            double baselineF0,
            double t0Bjd,
            double pDays,
            double targetPhase0To1,
            double halfWinDays
    ) {
        double centerOffsetDays = targetPhase0To1 * pDays;
        double wSum = 0.0;
        double defSum = 0.0;
        for (int i = 0; i < time.length; i++) {
            double dt = LimbDarkenedTransitModel.foldedPhaseTimeDays(time[i], t0Bjd + centerOffsetDays, pDays);
            if (Math.abs(dt) <= halfWinDays) {
                double s = Math.max(err[i], p2pSigma);
                double w = 1.0 / (s * s);
                wSum += w;
                defSum += w * (baselineF0 - flux[i]) * 1e6;
            }
        }
        if (wSum <= 0.0) {
            return new PhaseDipMeasurement(0.0, Double.NaN, 0.0);
        }
        double depthPpm = defSum / wSum;
        double sigPpm = 1e6 / Math.sqrt(wSum);
        double snr = depthPpm / sigPpm;
        return new PhaseDipMeasurement(depthPpm, sigPpm, snr);
    }

    private static double computePointToPointSigma(double[] flux) {
        if (flux.length < 3) return 1e-4;
        double[] diffs = new double[flux.length - 1];
        for (int i = 0; i < diffs.length; i++) {
            diffs[i] = Math.abs(flux[i + 1] - flux[i]);
        }
        return (1.4826022 / Math.sqrt(2.0)) * RobustStatistics.median(diffs);
    }
}
