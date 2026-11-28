package org.astra.desktop.service;

import org.astra.core.bls.BlsCandidate;
import org.astra.core.characterization.PlanetaryCharacterizationResult;
import org.astra.core.skyvision.ExoplanetHostSystem;
import org.astra.core.skyvision.SkyVisionAnalysisResult;
import org.astra.core.survey.SurveyExecutionSummary;
import org.astra.core.survey.SurveyResultExporter;
import org.astra.core.transit.TransitFitResult;
import org.astra.desktop.state.AstraState;
import org.astra.storage.AstraRepository;
import org.astra.storage.PersistenceModels;
import org.astra.validation.vetting.TransitVettingReport;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/**
 * Bridges ASTRA desktop scientific state (Analysis Pipeline, Sky Vision, Survey Intelligence)
 * with the PostgreSQL {@link AstraRepository}. All DB calls are designed to run on background threads.
 */
public class AstraPersistenceBridge {

    private final AstraRepository repository;

    public AstraPersistenceBridge() {
        this(new AstraRepository());
    }

    public AstraPersistenceBridge(AstraRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    public AstraRepository getRepository() {
        return repository;
    }

    public PersistenceModels.DatabaseStatus checkStatus() {
        return repository.checkHealthAndMigrate();
    }

    public String saveCurrentAnalysis(AstraState state, String customSessionName) throws Exception {
        Objects.requireNonNull(state, "state");
        if (state.getDataset() == null) {
            throw new IllegalStateException("No astronomical dataset is currently loaded.");
        }

        var ds = state.getDataset();
        var meta = ds.getMetadata();
        String targetName = meta != null && meta.targetId() != null ? meta.targetId() : "UNKNOWN_TARGET";
        String mission = meta != null && meta.mission() != null ? meta.mission().name() : "UNKNOWN";
        String sessionName = (customSessionName == null || customSessionName.isBlank())
                ? (targetName + " (" + mission + ")")
                : customSessionName.trim();

        int epochCount = state.getPreprocessed() != null
                ? state.getPreprocessed().getDetrendedLightCurve().size()
                : ds.getLightCurve().size();
        double baselineDays = state.getPeriodogram() != null
                ? state.getPeriodogram().getObservationBaselineDays()
                : computeBaselineDays(ds.getLightCurve().getTime());

        String stage = resolveStage(state);
        String prepJson = state.getPreprocessed() != null
                ? "{\"detrending\":\"transit_preserving\",\"validEpochs\":" + epochCount + "}"
                : "{}";
        String blsJson = state.getPeriodogram() != null
                ? String.format(Locale.US, "{\"evaluatedPeriods\":%d,\"baselineDays\":%.4f}",
                state.getPeriodogram().getEvaluatedPeriodsCount(), baselineDays)
                : "{}";

        List<PersistenceModels.SavedCandidateRecord> candidates = new ArrayList<>();
        if (state.getPeriodogram() != null && state.getPeriodogram().getCandidates() != null) {
            List<BlsCandidate> blsList = state.getPeriodogram().getCandidates();
            for (int i = 0; i < blsList.size(); i++) {
                BlsCandidate c = blsList.get(i);
                boolean isSelected = state.getSelectedCandidate() != null
                        && Math.abs(c.periodDays() - state.getSelectedCandidate().periodDays()) < 1e-6;
                TransitFitResult fit = isSelected ? state.getPhysicalFit() : null;
                PlanetaryCharacterizationResult ch = isSelected
                        ? (state.getPhysicalCharacterization() != null ? state.getPhysicalCharacterization() : state.getBoxCharacterization())
                        : null;
                TransitVettingReport vet = isSelected ? state.getVettingReport() : null;

                candidates.add(new PersistenceModels.SavedCandidateRecord(
                        UUID.randomUUID().toString(),
                        c.rank(),
                        c.periodDays(),
                        c.transitEpochBjd(),
                        c.durationHours(),
                        c.transitDepthPpm(),
                        c.transitDepthUncertaintyPpm(),
                        c.sde(),
                        c.depthSnr(),
                        fit != null ? fit.fittedRadiusRatioRpOverRs().value() : Double.NaN,
                        fit != null ? fit.fittedImpactParameterB().value() : Double.NaN,
                        fit != null ? fit.fittedScaledSemiMajorAxisAr().value() : Double.NaN,
                        fit != null ? fit.reducedChiSquaredPhysicalModel() : Double.NaN,
                        ch != null && ch.planetRadiusEarthMonteCarlo().isAvailable() ? ch.planetRadiusEarthMonteCarlo().value() : Double.NaN,
                        ch != null && ch.semiMajorAxisAuMonteCarlo().isAvailable() ? ch.semiMajorAxisAuMonteCarlo().value() : Double.NaN,
                        ch != null && ch.equilibriumTempKelvinMonteCarlo().isAvailable() ? ch.equilibriumTempKelvinMonteCarlo().value() : Double.NaN,
                        vet != null ? vet.assessmentCategory().name() : null,
                        vet != null ? vet.oddEvenSignificanceSigma() : Double.NaN,
                        vet != null ? vet.phase05SecondarySnr() : Double.NaN,
                        vet != null ? vet.assessmentSummary() : null));
            }
        }

        String limitations = state.getVettingReport() != null
                ? state.getVettingReport().centroidVettingStatus()
                : "Photometric analysis only; radial-velocity or high-contrast follow-up required for confirmation.";
        String provenance = "ASTRA Java-native pipeline | Source=" + (state.getSourceFilePath() != null
                ? state.getSourceFilePath().getFileName() : "in-memory");

        String snapshotJson = buildAnalysisSnapshotJson(targetName, mission, epochCount, baselineDays, stage, candidates);

        PersistenceModels.SavedAnalysisSession session = new PersistenceModels.SavedAnalysisSession(
                UUID.randomUUID().toString(),
                sessionName,
                targetName,
                mission,
                state.getSourceFilePath() != null ? state.getSourceFilePath().getFileName().toString() : null,
                null, null, 0L,
                epochCount,
                baselineDays,
                prepJson,
                blsJson,
                stage,
                "COMPLETED",
                provenance,
                limitations,
                snapshotJson,
                Instant.now(),
                Instant.now(),
                candidates);

        return repository.saveAnalysisSession(session, state.getSourceFilePath());
    }

    public String saveSkyVisionResult(SkyVisionAnalysisResult res, Path imagePath, String notes) throws Exception {
        Objects.requireNonNull(res, "res");
        var fp = res.footprint();
        List<PersistenceModels.SavedSkyMatch> matches = new ArrayList<>();
        if (res.matchedSystems() != null) {
            for (ExoplanetHostSystem sys : res.matchedSystems()) {
                String planets = sys.planets().stream()
                        .map(p -> p.planetName() + " (" + String.format(Locale.US, "%.2fd", p.orbitalPeriodDays()) + ")")
                        .reduce((a, b) -> a + ", " + b)
                        .orElse("");
                matches.add(new PersistenceModels.SavedSkyMatch(
                        UUID.randomUUID().toString(),
                        sys.hostName(),
                        sys.raDeg(),
                        sys.decDeg(),
                        sys.pixelX(),
                        sys.pixelY(),
                        sys.planets().size(),
                        planets,
                        "NASA Exoplanet Archive pscomppars"));
            }
        }
        String wcsJson = fp != null
                ? String.format(Locale.US, "{\"centerRa\":%.6f,\"centerDec\":%.6f,\"radiusDeg\":%.4f}",
                fp.centerRaDeg(), fp.centerDecDeg(), fp.radiusDeg())
                : "{}";

        PersistenceModels.SavedSkyField field = new PersistenceModels.SavedSkyField(
                UUID.randomUUID().toString(),
                res.imageName(),
                null, null, 0L,
                res.width(),
                res.height(),
                fp != null ? fp.centerRaDeg() : Double.NaN,
                fp != null ? fp.centerDecDeg() : Double.NaN,
                fp != null ? fp.radiusDeg() : Double.NaN,
                res.wcsSolution() != null ? Math.sqrt(Math.abs(
                        res.wcsSolution().cd11() * res.wcsSolution().cd22()
                                - res.wcsSolution().cd12() * res.wcsSolution().cd21())) * 3600.0 : Double.NaN,
                res.wcsSolution() != null ? res.wcsSolution().provenance() : "UNKNOWN",
                wcsJson,
                Instant.now(),
                notes,
                Instant.now(),
                matches);
        return repository.saveSkyVisionField(field, imagePath);
    }

    public String saveSurveySummary(SurveyExecutionSummary summary) throws Exception {
        Objects.requireNonNull(summary, "summary");
        Path tmp = Files.createTempFile("astra_survey_", ".json");
        try {
            SurveyResultExporter.exportJson(summary, tmp);
            String json = Files.readString(tmp);
            return repository.saveSurveyExecution(summary, json);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static String resolveStage(AstraState s) {
        if (s.getVettingReport() != null) return "VETTED";
        if (s.getPhysicalCharacterization() != null || s.getBoxCharacterization() != null) return "CHARACTERIZED";
        if (s.getPhysicalFit() != null) return "MODELED";
        if (s.getPeriodogram() != null) return "DETECTED";
        if (s.getPreprocessed() != null) return "PREPROCESSED";
        return "IMPORTED";
    }

    private static double computeBaselineDays(double[] time) {
        if (time == null || time.length < 2) return 0.0;
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (double t : time) {
            if (Double.isFinite(t)) {
                min = Math.min(min, t);
                max = Math.max(max, t);
            }
        }
        return (Double.isFinite(min) && Double.isFinite(max) && max > min) ? (max - min) : 0.0;
    }

    private static String buildAnalysisSnapshotJson(
            String target, String mission, int epochs, double baselineDays, String stage,
            List<PersistenceModels.SavedCandidateRecord> candidates) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("{\"target\":\"").append(esc(target))
          .append("\",\"mission\":\"").append(esc(mission))
          .append("\",\"epochs\":").append(epochs)
          .append(",\"baselineDays\":").append(String.format(Locale.US, "%.4f", baselineDays))
          .append(",\"stage\":\"").append(esc(stage))
          .append("\",\"candidateCount\":").append(candidates.size());
        if (!candidates.isEmpty()) {
            var top = candidates.get(0);
            sb.append(",\"topPeriodDays\":").append(String.format(Locale.US, "%.6f", top.periodDays()))
              .append(",\"topSde\":").append(Double.isFinite(top.sde()) ? String.format(Locale.US, "%.2f", top.sde()) : "null")
              .append(",\"topDepthPpm\":").append(Double.isFinite(top.depthPpm()) ? String.format(Locale.US, "%.1f", top.depthPpm()) : "null")
              .append(",\"topRadiusEarth\":").append(Double.isFinite(top.planetRadiusEarth()) ? String.format(Locale.US, "%.3f", top.planetRadiusEarth()) : "null");
        }
        sb.append('}');
        return sb.toString();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
