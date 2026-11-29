package org.astra.core.survey;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/**
 * Exports wide-field survey execution summaries and candidate rankings to CSV and JSON.
 */
public final class SurveyResultExporter {

    private SurveyResultExporter() {}

    public static void exportCsv(SurveyExecutionSummary summary, Path outputPath) throws IOException {
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(outputPath, "outputPath");
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }

        StringBuilder sb = new StringBuilder();
        sb.append("survey_id,region_name,target_name,mission,ra_deg,dec_deg,planet_index,")
          .append("period_days,t0_bjd,duration_hours,depth_ppm,sde,snr,")
          .append("radius_earth,semi_major_axis_au,eq_temp_k,")
          .append("odd_even_sigma,secondary_sigma,v_shape_score,")
          .append("vetting_category,catalog_match_status,matched_catalog_planet,period_delta_pct,provenance,vetting_summary\n");

        for (SurveyCandidateResult c : summary.getRankedCandidates()) {
            sb.append(csv(summary.getConfig().getSurveyId())).append(',')
              .append(csv(summary.getConfig().getRegionName())).append(',')
              .append(csv(c.getTargetName())).append(',')
              .append(csv(c.getPrimaryMission())).append(',')
              .append(num(c.getRaDeg(), 6)).append(',')
              .append(num(c.getDecDeg(), 6)).append(',')
              .append(c.getPlanetIndex()).append(',')
              .append(num(c.getPeriodDays(), 6)).append(',')
              .append(num(c.getT0Bjd(), 6)).append(',')
              .append(num(c.getDurationHours(), 3)).append(',')
              .append(num(c.getDepthPpm(), 1)).append(',')
              .append(num(c.getSde(), 2)).append(',')
              .append(num(c.getSnr(), 2)).append(',')
              .append(num(c.getRadiusEarth(), 2)).append(',')
              .append(num(c.getSemiMajorAxisAu(), 4)).append(',')
              .append(num(c.getEquilibriumTempK(), 1)).append(',')
              .append(num(c.getOddEvenSigma(), 2)).append(',')
              .append(num(c.getSecondaryDepthSigma(), 2)).append(',')
              .append(num(c.getVShapeScore(), 3)).append(',')
              .append(csv(c.getVettingCategory().name())).append(',')
              .append(csv(c.getCatalogMatchStatus().name())).append(',')
              .append(csv(c.getMatchedCatalogPlanet())).append(',')
              .append(Double.isFinite(c.getPeriodDeltaPercent()) ? num(c.getPeriodDeltaPercent(), 2) : "").append(',')
              .append(csv(c.getProvenanceNote())).append(',')
              .append(csv(c.getVettingSummary())).append('\n');
        }

        // Also append non-detection and failed targets as summary rows for auditability
        for (SurveyTargetOutcome o : summary.getTargetOutcomes()) {
            if (o.getOutcomeStatus() == SurveyTargetOutcome.OutcomeStatus.CANDIDATE_DETECTED) {
                continue;
            }
            sb.append(csv(summary.getConfig().getSurveyId())).append(',')
              .append(csv(summary.getConfig().getRegionName())).append(',')
              .append(csv(o.getTargetName())).append(',')
              .append(csv(o.getPrimaryMission())).append(',')
              .append(num(o.getRaDeg(), 6)).append(',')
              .append(num(o.getDecDeg(), 6)).append(',')
              .append("0,,,,,,,")
              .append(",,,,,")
              .append(csv(o.getOutcomeStatus().name())).append(',')
              .append(csv(o.isKnownCatalogHost() ? "KNOWN_HOST_NO_RECOVERY" : "NON_HOST")).append(',')
              .append(",,")
              .append(csv(o.getDataSourceMode().name())).append(',')
              .append(csv(o.getDiagnosticMessage())).append('\n');
        }

        Files.writeString(outputPath, sb.toString(), StandardCharsets.UTF_8);
    }

    public static void exportJson(SurveyExecutionSummary summary, Path outputPath) throws IOException {
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(outputPath, "outputPath");
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }

        SurveyConfig cfg = summary.getConfig();
        StringBuilder sb = new StringBuilder(4096);
        sb.append("{\n");
        sb.append("  \"surveyId\": ").append(jsonStr(cfg.getSurveyId())).append(",\n");
        sb.append("  \"regionName\": ").append(jsonStr(cfg.getRegionName())).append(",\n");
        sb.append("  \"centerRaDeg\": ").append(jsonNum(cfg.getCenterRaDeg())).append(",\n");
        sb.append("  \"centerDecDeg\": ").append(jsonNum(cfg.getCenterDecDeg())).append(",\n");
        sb.append("  \"radiusDeg\": ").append(jsonNum(cfg.getRadiusDeg())).append(",\n");
        sb.append("  \"missionFilter\": ").append(jsonStr(cfg.getMissionFilter())).append(",\n");
        sb.append("  \"startedAt\": ").append(jsonStr(summary.getStartedAt().toString())).append(",\n");
        sb.append("  \"completedAt\": ").append(jsonStr(summary.getCompletedAt().toString())).append(",\n");
        sb.append("  \"elapsedMs\": ").append(summary.getElapsedMs()).append(",\n");
        sb.append("  \"cancelled\": ").append(summary.isCancelled()).append(",\n");
        sb.append("  \"counts\": {\n");
        sb.append("    \"discoveredStars\": ").append(summary.getDiscoveredStarsCount()).append(",\n");
        sb.append("    \"eligibleTargets\": ").append(summary.getEligibleTargetsCount()).append(",\n");
        sb.append("    \"analyzedTargets\": ").append(summary.getAnalyzedTargetsCount()).append(",\n");
        sb.append("    \"transitLike\": ").append(summary.getTransitLikeCount()).append(",\n");
        sb.append("    \"needsVerification\": ").append(summary.getNeedsVerificationCount()).append(",\n");
        sb.append("    \"falsePositiveWarning\": ").append(summary.getFalsePositiveWarningCount()).append(",\n");
        sb.append("    \"noDetection\": ").append(summary.getNoDetectionCount()).append(",\n");
        sb.append("    \"failedTargets\": ").append(summary.getFailedTargetsCount()).append(",\n");
        sb.append("    \"recoveredKnownPlanets\": ").append(summary.getRecoveredKnownPlanetsCount()).append(",\n");
        sb.append("    \"uncatalogedCandidates\": ").append(summary.getUncatalogedCandidatesCount()).append("\n");
        sb.append("  },\n");

        sb.append("  \"rankedCandidates\": [\n");
        for (int i = 0; i < summary.getRankedCandidates().size(); i++) {
            SurveyCandidateResult c = summary.getRankedCandidates().get(i);
            sb.append("    {\n");
            sb.append("      \"candidateId\": ").append(jsonStr(c.getCandidateId())).append(",\n");
            sb.append("      \"targetName\": ").append(jsonStr(c.getTargetName())).append(",\n");
            sb.append("      \"primaryMission\": ").append(jsonStr(c.getPrimaryMission())).append(",\n");
            sb.append("      \"raDeg\": ").append(jsonNum(c.getRaDeg())).append(",\n");
            sb.append("      \"decDeg\": ").append(jsonNum(c.getDecDeg())).append(",\n");
            sb.append("      \"planetIndex\": ").append(c.getPlanetIndex()).append(",\n");
            sb.append("      \"periodDays\": ").append(jsonNum(c.getPeriodDays())).append(",\n");
            sb.append("      \"t0Bjd\": ").append(jsonNum(c.getT0Bjd())).append(",\n");
            sb.append("      \"durationHours\": ").append(jsonNum(c.getDurationHours())).append(",\n");
            sb.append("      \"depthPpm\": ").append(jsonNum(c.getDepthPpm())).append(",\n");
            sb.append("      \"sde\": ").append(jsonNum(c.getSde())).append(",\n");
            sb.append("      \"snr\": ").append(jsonNum(c.getSnr())).append(",\n");
            sb.append("      \"radiusEarth\": ").append(jsonNum(c.getRadiusEarth())).append(",\n");
            sb.append("      \"semiMajorAxisAu\": ").append(jsonNum(c.getSemiMajorAxisAu())).append(",\n");
            sb.append("      \"equilibriumTempK\": ").append(jsonNum(c.getEquilibriumTempK())).append(",\n");
            sb.append("      \"vettingCategory\": ").append(jsonStr(c.getVettingCategory().name())).append(",\n");
            sb.append("      \"catalogMatchStatus\": ").append(jsonStr(c.getCatalogMatchStatus().name())).append(",\n");
            sb.append("      \"matchedCatalogPlanet\": ").append(jsonStr(c.getMatchedCatalogPlanet())).append(",\n");
            sb.append("      \"periodDeltaPercent\": ").append(jsonNum(c.getPeriodDeltaPercent())).append(",\n");
            sb.append("      \"provenanceNote\": ").append(jsonStr(c.getProvenanceNote())).append(",\n");
            sb.append("      \"vettingSummary\": ").append(jsonStr(c.getVettingSummary())).append("\n");
            sb.append("    }").append(i + 1 < summary.getRankedCandidates().size() ? "," : "").append('\n');
        }
        sb.append("  ],\n");

        sb.append("  \"targetOutcomes\": [\n");
        for (int i = 0; i < summary.getTargetOutcomes().size(); i++) {
            SurveyTargetOutcome o = summary.getTargetOutcomes().get(i);
            sb.append("    {\n");
            sb.append("      \"targetName\": ").append(jsonStr(o.getTargetName())).append(",\n");
            sb.append("      \"primaryMission\": ").append(jsonStr(o.getPrimaryMission())).append(",\n");
            sb.append("      \"raDeg\": ").append(jsonNum(o.getRaDeg())).append(",\n");
            sb.append("      \"decDeg\": ").append(jsonNum(o.getDecDeg())).append(",\n");
            sb.append("      \"outcomeStatus\": ").append(jsonStr(o.getOutcomeStatus().name())).append(",\n");
            sb.append("      \"outcomeCategory\": ").append(jsonStr(o.getOutcomeCategory() != null ? o.getOutcomeCategory().name() : null)).append(",\n");
            sb.append("      \"dataSourceMode\": ").append(jsonStr(o.getDataSourceMode().name())).append(",\n");
            sb.append("      \"observationsUsed\": ").append(o.getObservationsUsed()).append(",\n");
            sb.append("      \"baselineDays\": ").append(jsonNum(o.getBaselineDays())).append(",\n");
            sb.append("      \"bestSde\": ").append(jsonNum(o.getBestSde())).append(",\n");
            sb.append("      \"knownCatalogHost\": ").append(o.isKnownCatalogHost()).append(",\n");
            sb.append("      \"knownCatalogPlanetCount\": ").append(o.getKnownCatalogPlanetCount()).append(",\n");
            sb.append("      \"candidateCount\": ").append(o.getCandidates().size()).append(",\n");
            sb.append("      \"durationMs\": ").append(o.getDurationMs()).append(",\n");
            sb.append("      \"diagnosticMessage\": ").append(jsonStr(o.getDiagnosticMessage())).append("\n");
            sb.append("    }").append(i + 1 < summary.getTargetOutcomes().size() ? "," : "").append('\n');
        }
        sb.append("  ]\n");
        sb.append("}\n");

        Files.writeString(outputPath, sb.toString(), StandardCharsets.UTF_8);
    }

    private static String csv(String v) {
        if (v == null) return "\"\"";
        String safe = v;
        if (!safe.isEmpty()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                safe = "'" + safe; // Prevent CSV formula injection in spreadsheet tools
            }
        }
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }

    private static String num(double v, int decimals) {
        if (!Double.isFinite(v)) return "";
        return String.format(Locale.US, "%." + decimals + "f", v);
    }

    private static String jsonStr(String s) {
        if (s == null) return "null";
        StringBuilder out = new StringBuilder(s.length() + 4);
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format(Locale.US, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
        return out.toString();
    }

    private static String jsonNum(double v) {
        if (!Double.isFinite(v)) return "null";
        return String.format(Locale.US, "%.6f", v);
    }
}
