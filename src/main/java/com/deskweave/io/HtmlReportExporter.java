package com.deskweave.io;

import com.deskweave.config.AppLogger;
import com.deskweave.model.CapacityRecommendation;
import com.deskweave.model.Severity;
import com.deskweave.service.CapacityPlanningService;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.logging.Logger;

/**
 * Printable HTML summary exporter for capacity planning reports and recommendations.
 */
public class HtmlReportExporter implements ReportExporter {

    private static final Logger LOGGER = AppLogger.getLogger(HtmlReportExporter.class);
    private static final DateTimeFormatter GENERATED_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Override
    public void exportRecommendations(List<CapacityRecommendation> recommendations, Path outputPath)
            throws IOException {
        Objects.requireNonNull(recommendations, "recommendations must not be null");
        Objects.requireNonNull(outputPath, "outputPath must not be null");
        writeHtmlDocument(null, recommendations, outputPath);
        LOGGER.info("Exported " + recommendations.size() + " capacity recommendation(s) to HTML: " + outputPath);
    }

    /**
     * Exports a full {@link CapacityPlanningService.CapacityReport} with KPI summary cards and recommendations.
     */
    public void exportReport(CapacityPlanningService.CapacityReport report, Path outputPath) throws IOException {
        Objects.requireNonNull(report, "report must not be null");
        Objects.requireNonNull(outputPath, "outputPath must not be null");
        writeHtmlDocument(report, report.recommendations(), outputPath);
        LOGGER.info("Exported full capacity report (" + report.fromDate() + " to " + report.toDate()
                + ") to HTML: " + outputPath);
    }

    private void writeHtmlDocument(CapacityPlanningService.CapacityReport report,
                                   List<CapacityRecommendation> recommendations,
                                   Path outputPath) throws IOException {
        Path parent = outputPath.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        try (BufferedWriter writer = Files.newBufferedWriter(outputPath, StandardCharsets.UTF_8)) {
            writer.write("<!DOCTYPE html>\n");
            writer.write("<html lang=\"en\">\n<head>\n");
            writer.write("<meta charset=\"UTF-8\">\n");
            writer.write("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n");
            writer.write("<title>DeskWeave Capacity Planning Report</title>\n");
            writer.write("<style>\n");
            writer.write(buildPrintStyles());
            writer.write("</style>\n</head>\n<body>\n");

            writer.write("<header class=\"header\">\n");
            writer.write("  <div>\n");
            writer.write("    <h1>DeskWeave Capacity Planning Report</h1>\n");
            if (report != null) {
                writer.write("    <p class=\"subtitle\">Analysis Window: "
                        + escapeHtml(report.fromDate().toString()) + " to "
                        + escapeHtml(report.toDate().toString()) + "</p>\n");
            } else {
                writer.write("    <p class=\"subtitle\">Capacity Recommendations Summary</p>\n");
            }
            writer.write("  </div>\n");
            writer.write("  <div class=\"meta\">Generated: "
                    + escapeHtml(LocalDateTime.now().format(GENERATED_FMT)) + "</div>\n");
            writer.write("</header>\n");

            if (report != null) {
                writeKpiCards(writer, report);
            }

            writer.write("<section class=\"card\">\n");
            writer.write("  <h2>Prioritized Space Recommendations (" + recommendations.size() + ")</h2>\n");
            if (recommendations.isEmpty()) {
                writer.write("  <p class=\"empty\">No capacity issues detected for the selected window.</p>\n");
            } else {
                writeRecommendationsTable(writer, recommendations);
            }
            writer.write("</section>\n");

            writer.write("</body>\n</html>\n");
        }
    }

    private void writeKpiCards(BufferedWriter writer, CapacityPlanningService.CapacityReport report)
            throws IOException {
        writer.write("<section class=\"kpi-grid\">\n");
        writeKpiCard(writer, "Active Workspaces", String.valueOf(report.totalActiveWorkspaces()));
        writeKpiCard(writer, "Bookings Analyzed", String.valueOf(report.totalBookingsAnalyzed()));
        writeKpiCard(writer, "Avg Utilization", String.format("%.1f%%", report.averageUtilizationPct()));
        writeKpiCard(writer, "Overall No-Show", String.format("%.1f%%", report.overallNoShowPct()));
        writeKpiCard(writer, "Recommendations", String.valueOf(report.recommendations().size()));
        writer.write("</section>\n");
    }

    private void writeKpiCard(BufferedWriter writer, String label, String value) throws IOException {
        writer.write("  <div class=\"kpi-card\">\n");
        writer.write("    <div class=\"kpi-value\">" + escapeHtml(value) + "</div>\n");
        writer.write("    <div class=\"kpi-label\">" + escapeHtml(label) + "</div>\n");
        writer.write("  </div>\n");
    }

    private void writeRecommendationsTable(BufferedWriter writer, List<CapacityRecommendation> recommendations)
            throws IOException {
        writer.write("  <table>\n");
        writer.write("    <thead>\n");
        writer.write("      <tr>\n");
        writer.write("        <th>Severity</th>\n");
        writer.write("        <th>Category</th>\n");
        writer.write("        <th>Floor</th>\n");
        writer.write("        <th>Type</th>\n");
        writer.write("        <th>Metric</th>\n");
        writer.write("        <th>Summary</th>\n");
        writer.write("        <th>Suggested Action</th>\n");
        writer.write("      </tr>\n");
        writer.write("    </thead>\n");
        writer.write("    <tbody>\n");
        for (CapacityRecommendation rec : recommendations) {
            String badgeClass = severityClass(rec.getSeverity());
            writer.write("      <tr>\n");
            writer.write("        <td><span class=\"badge " + badgeClass + "\">"
                    + escapeHtml(rec.getSeverity().name()) + "</span></td>\n");
            writer.write("        <td>" + escapeHtml(rec.getCategory().name()) + "</td>\n");
            writer.write("        <td>Floor " + rec.getFloor() + "</td>\n");
            writer.write("        <td>" + escapeHtml(rec.getWorkspaceType().name()) + "</td>\n");
            writer.write("        <td>" + String.format("%.1f%%", rec.getMetricValue() * 100.0) + "</td>\n");
            writer.write("        <td>" + escapeHtml(rec.getSummary()) + "</td>\n");
            writer.write("        <td>" + escapeHtml(rec.getSuggestedAction()) + "</td>\n");
            writer.write("      </tr>\n");
        }
        writer.write("    </tbody>\n");
        writer.write("  </table>\n");
    }

    private static String severityClass(Severity severity) {
        return switch (severity) {
            case HIGH -> "badge-high";
            case MEDIUM -> "badge-medium";
            case LOW -> "badge-low";
        };
    }

    private static String buildPrintStyles() {
        return """
                * { box-sizing: border-box; }
                body {
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                  margin: 28px auto;
                  max-width: 1080px;
                  padding: 0 20px;
                  color: #0f172a;
                  background: #f8fafc;
                }
                .header {
                  display: flex;
                  justify-content: space-between;
                  align-items: flex-end;
                  border-bottom: 2px solid #cbd5e1;
                  padding-bottom: 12px;
                  margin-bottom: 20px;
                }
                h1 { margin: 0; font-size: 24px; }
                h2 { margin: 0 0 14px 0; font-size: 17px; color: #1e293b; }
                .subtitle { margin: 4px 0 0 0; color: #475569; font-size: 14px; }
                .meta { color: #64748b; font-size: 12px; }
                .kpi-grid {
                  display: grid;
                  grid-template-columns: repeat(5, minmax(0, 1fr));
                  gap: 12px;
                  margin-bottom: 20px;
                }
                .kpi-card, .card {
                  background: #ffffff;
                  border: 1px solid #e2e8f0;
                  border-radius: 10px;
                  padding: 14px 16px;
                }
                .kpi-value { font-size: 22px; font-weight: 700; color: #0f172a; }
                .kpi-label { font-size: 12px; color: #64748b; margin-top: 2px; }
                table { width: 100%; border-collapse: collapse; font-size: 13px; }
                th, td { text-align: left; padding: 10px 8px; border-bottom: 1px solid #e2e8f0; vertical-align: top; }
                th { background: #f1f5f9; color: #334155; font-weight: 700; }
                .badge {
                  display: inline-block;
                  padding: 3px 9px;
                  border-radius: 10px;
                  font-size: 11px;
                  font-weight: 700;
                }
                .badge-high { background: #fee2e2; color: #991b1b; }
                .badge-medium { background: #fef3c7; color: #92400e; }
                .badge-low { background: #dcfce7; color: #166534; }
                .empty { color: #64748b; font-style: italic; }
                @media print {
                  body { background: #ffffff; margin: 0; }
                  .card, .kpi-card { break-inside: avoid; }
                }
                """;
    }

    private static String escapeHtml(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(ch);
            }
        }
        return sb.toString();
    }
}
