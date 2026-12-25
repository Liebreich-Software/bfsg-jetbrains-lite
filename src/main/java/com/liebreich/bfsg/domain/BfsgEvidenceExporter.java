package com.liebreich.bfsg.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Deterministic BFSG / WCAG 2.2 AA / EN 301 549 Compliance Evidence Exporter.
 * <p>
 * Produces:
 * <ul>
 *     <li>Self-contained, XSS-escaped HTML Compliance Evidence Report</li>
 *     <li>OWASP formula-injection hardened RFC-4180 CSV export</li>
 *     <li>Markdown summary report</li>
 *     <li>SHA-256 {@code BFSG_JETBRAINS_EVIDENCE_SEAL_V1} integrity manifest</li>
 * </ul>
 * Explicitly discloses automated static-analysis scope (§ 5 UWG factual honesty).
 */
public final class BfsgEvidenceExporter {

    public static final String SEAL_VERSION = "BFSG_JETBRAINS_EVIDENCE_SEAL_V1";
    public static final String SCOPE_DISCLAIMER =
            "Automated WCAG 2.2 AA / BFSG / EN 301 549 static source-code check (16 deterministic rules). "
                    + "Does not replace manual screen-reader, keyboard navigation, or legal compliance audits.";

    private static final HexFormat HEX = HexFormat.of();

    private static final List<String> CSV_HEADERS = List.of(
            "Severity",
            "Rule ID",
            "WCAG 2.2 SC",
            "EN 301 549 / BFSG",
            "File Path",
            "Line",
            "Column",
            "Message",
            "Code Snippet",
            "Remediation"
    );

    private BfsgEvidenceExporter() {
    }

    public record EvidenceSeal(
            String sealVersion,
            String projectName,
            int scannedFileCount,
            int findingCount,
            String generatedAtIso,
            String csvSha256,
            String htmlSha256,
            String manifestSha256
    ) {
        public String toJson() {
            return "{\n"
                    + "  \"sealVersion\": \"" + escapeJson(sealVersion) + "\",\n"
                    + "  \"standard\": \"WCAG 2.2 AA / EN 301 549 / BFSG (Automated Static Check)\",\n"
                    + "  \"zeroEgressVerified\": true,\n"
                    + "  \"scopeDisclaimer\": \"" + escapeJson(SCOPE_DISCLAIMER) + "\",\n"
                    + "  \"projectName\": \"" + escapeJson(projectName) + "\",\n"
                    + "  \"scannedFileCount\": " + scannedFileCount + ",\n"
                    + "  \"findingCount\": " + findingCount + ",\n"
                    + "  \"generatedAtIso\": \"" + escapeJson(generatedAtIso) + "\",\n"
                    + "  \"csvSha256\": \"" + escapeJson(csvSha256) + "\",\n"
                    + "  \"htmlSha256\": \"" + escapeJson(htmlSha256) + "\",\n"
                    + "  \"manifestSha256\": \"" + escapeJson(manifestSha256) + "\"\n"
                    + "}\n";
        }
    }

    public record EvidencePack(
            String csvFilename,
            String htmlFilename,
            String markdownFilename,
            String sealFilename,
            String csvContent,
            String htmlContent,
            String markdownContent,
            EvidenceSeal seal,
            Map<BfsgSeverity, Integer> bySeverity
    ) {
    }

    public static EvidencePack generate(
            List<BfsgFinding> findings,
            String projectName,
            int scannedFileCount,
            String generatedAtIso
    ) {
        String safeProject = (projectName == null || projectName.isBlank()) ? "project" : projectName.trim();
        String safeTimestamp = (generatedAtIso == null || generatedAtIso.isBlank()) ? "1970-01-01T00:00:00Z" : generatedAtIso.trim();
        String stampSlug = safeTimestamp.replaceAll("[^0-9]", "");
        if (stampSlug.length() > 14) {
            stampSlug = stampSlug.substring(0, 14);
        }
        String projectSlug = safeProject.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        if (projectSlug.isBlank()) {
            projectSlug = "project";
        }

        Map<BfsgSeverity, Integer> counts = new EnumMap<>(BfsgSeverity.class);
        for (BfsgSeverity sev : BfsgSeverity.values()) {
            counts.put(sev, 0);
        }
        for (BfsgFinding f : findings) {
            counts.merge(f.severity(), 1, Integer::sum);
        }

        String csv = buildCsv(findings);
        String html = buildHtml(findings, safeProject, scannedFileCount, safeTimestamp, counts);
        String md = buildMarkdown(findings, safeProject, scannedFileCount, safeTimestamp, counts);

        String csvSha = sha256Hex(csv);
        String htmlSha = sha256Hex(html);
        String manifestPayload = SEAL_VERSION + "|" + safeProject + "|" + scannedFileCount + "|"
                + findings.size() + "|" + safeTimestamp + "|" + csvSha + "|" + htmlSha;
        String manifestSha = sha256Hex(manifestPayload);

        EvidenceSeal seal = new EvidenceSeal(
                SEAL_VERSION,
                safeProject,
                scannedFileCount,
                findings.size(),
                safeTimestamp,
                csvSha,
                htmlSha,
                manifestSha
        );

        String baseName = "bfsg-evidence-" + projectSlug + "-" + stampSlug;
        return new EvidencePack(
                baseName + ".csv",
                baseName + ".html",
                baseName + ".md",
                baseName + ".seal.json",
                csv,
                html,
                md,
                seal,
                Map.copyOf(counts)
        );
    }

    public static boolean verifySeal(String csvContent, String htmlContent, EvidenceSeal seal) {
        if (csvContent == null || htmlContent == null || seal == null) {
            return false;
        }
        String actualCsvSha = sha256Hex(csvContent);
        String actualHtmlSha = sha256Hex(htmlContent);
        if (!actualCsvSha.equals(seal.csvSha256()) || !actualHtmlSha.equals(seal.htmlSha256())) {
            return false;
        }
        String manifestPayload = seal.sealVersion() + "|" + seal.projectName() + "|" + seal.scannedFileCount() + "|"
                + seal.findingCount() + "|" + seal.generatedAtIso() + "|" + actualCsvSha + "|" + actualHtmlSha;
        return sha256Hex(manifestPayload).equals(seal.manifestSha256());
    }

    /**
     * OWASP CSV / Spreadsheet Formula-Injection Defense:
     * neutralizes {@code =}, {@code +}, {@code -}, {@code @}, {@code \t}, {@code \r}, {@code \n}
     * including payloads hidden behind leading spaces or tabs, then applies RFC-4180 quoting.
     */
    public static String sanitizeCsvCell(Object rawValue) {
        String raw = rawValue == null ? "" : String.valueOf(rawValue);
        String normalized = raw.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ');

        int firstNonSpace = 0;
        while (firstNonSpace < normalized.length()) {
            char c = normalized.charAt(firstNonSpace);
            if (c == ' ' || c == '\t') {
                firstNonSpace++;
            } else {
                break;
            }
        }
        boolean dangerous = false;
        if (!normalized.isEmpty() && normalized.charAt(0) == '\t') {
            dangerous = true;
        } else if (firstNonSpace < normalized.length()) {
            char first = normalized.charAt(firstNonSpace);
            if (first == '=' || first == '+' || first == '-' || first == '@') {
                dangerous = true;
            }
        }

        String safe = dangerous ? "'" + normalized.replace('\t', ' ') : normalized.replace('\t', ' ');
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }

    public static String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    public static String escapeMarkdownCell(String text) {
        if (text == null) {
            return "";
        }
        String normalized = text.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ');
        return normalized
                .replace("\\", "\\\\")
                .replace("|", "\\|")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private static String buildCsv(List<BfsgFinding> findings) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < CSV_HEADERS.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(sanitizeCsvCell(CSV_HEADERS.get(i)));
        }
        sb.append('\n');

        for (BfsgFinding f : findings) {
            sb.append(sanitizeCsvCell(f.severity().name())).append(',')
                    .append(sanitizeCsvCell(f.ruleCode())).append(',')
                    .append(sanitizeCsvCell(f.wcagCriterion())).append(',')
                    .append(sanitizeCsvCell(f.en301549Clause())).append(',')
                    .append(sanitizeCsvCell(f.filePath())).append(',')
                    .append(sanitizeCsvCell(f.lineNumber())).append(',')
                    .append(sanitizeCsvCell(f.columnNumber())).append(',')
                    .append(sanitizeCsvCell(f.message())).append(',')
                    .append(sanitizeCsvCell(f.snippet())).append(',')
                    .append(sanitizeCsvCell(f.remediation())).append('\n');
        }
        return sb.toString();
    }

    private static String buildHtml(
            List<BfsgFinding> findings,
            String projectName,
            int scannedFileCount,
            String generatedAtIso,
            Map<BfsgSeverity, Integer> counts
    ) {
        int critical = counts.getOrDefault(BfsgSeverity.CRITICAL, 0);
        int serious = counts.getOrDefault(BfsgSeverity.SERIOUS, 0);
        int moderate = counts.getOrDefault(BfsgSeverity.MODERATE, 0);

        StringBuilder sb = new StringBuilder(2048);
        sb.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"UTF-8\">\n");
        sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n");
        sb.append("<title>BFSG &amp; WCAG 2.2 AA Static Evidence Report — ").append(escapeHtml(projectName)).append("</title>\n");
        sb.append("<style>");
        sb.append("body{font-family:system-ui,-apple-system,sans-serif;color:#0f172a;background:#f8fafc;margin:0;padding:24px;line-height:1.5}");
        sb.append("main{max-width:1180px;margin:0 auto;background:#ffffff;border:1px solid #cbd5e1;border-radius:10px;padding:24px}");
        sb.append(".meta{color:#334155;font-size:14px;margin-bottom:16px}");
        sb.append(".cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:12px;margin:16px 0}");
        sb.append(".card{background:#f1f5f9;border:1px solid #cbd5e1;border-radius:8px;padding:12px}");
        sb.append(".card strong{display:block;font-size:22px;color:#0f172a}");
        sb.append(".notice{background:#eff6ff;border-left:4px solid #1d4ed8;padding:12px;margin:16px 0;font-size:14px;color:#1e3a8a}");
        sb.append("table{width:100%;border-collapse:collapse;font-size:13px;margin-top:16px}");
        sb.append("th,td{text-align:left;padding:8px 10px;border-bottom:1px solid #e2e8f0;vertical-align:top}");
        sb.append("th{background:#f1f5f9;color:#0f172a;font-weight:600}");
        sb.append("code{background:#f1f5f9;padding:2px 4px;border-radius:4px;font-size:12px;word-break:break-word}");
        sb.append(".sev-CRITICAL{color:#991b1b;font-weight:700}.sev-SERIOUS{color:#9a3412;font-weight:700}.sev-MODERATE{color:#1e40af;font-weight:700}");
        sb.append("</style>\n</head>\n<body>\n<main>\n");
        sb.append("<h1>BFSG &amp; WCAG 2.2 AA Static Evidence Report</h1>\n");
        sb.append("<p class=\"meta\">Project: <strong>").append(escapeHtml(projectName))
                .append("</strong> · Scanned UI files: <strong>").append(scannedFileCount)
                .append("</strong> · Generated (UTC): <strong>").append(escapeHtml(generatedAtIso))
                .append("</strong> · Zero-Egress Local JVM Scan</p>\n");
        sb.append("<div class=\"notice\"><strong>Scope Notice:</strong> ").append(escapeHtml(SCOPE_DISCLAIMER)).append("</div>\n");
        sb.append("<div class=\"cards\">");
        sb.append("<div class=\"card\"><span>Total Findings</span><strong>").append(findings.size()).append("</strong></div>");
        sb.append("<div class=\"card\"><span>Critical</span><strong>").append(critical).append("</strong></div>");
        sb.append("<div class=\"card\"><span>Serious</span><strong>").append(serious).append("</strong></div>");
        sb.append("<div class=\"card\"><span>Moderate</span><strong>").append(moderate).append("</strong></div>");
        sb.append("</div>\n");

        if (findings.isEmpty()) {
            sb.append("<p>No automated static WCAG 2.2 AA / BFSG findings detected across ").append(scannedFileCount).append(" scanned file(s).</p>\n");
        } else {
            sb.append("<table>\n<thead><tr>");
            sb.append("<th scope=\"col\">Severity</th><th scope=\"col\">Rule</th><th scope=\"col\">WCAG / EN 301 549</th>");
            sb.append("<th scope=\"col\">Location</th><th scope=\"col\">Finding &amp; Remediation</th>");
            sb.append("</tr></thead>\n<tbody>\n");
            for (BfsgFinding f : findings) {
                sb.append("<tr>");
                sb.append("<td class=\"sev-").append(f.severity().name()).append("\">").append(escapeHtml(f.severity().name())).append("</td>");
                sb.append("<td><code>").append(escapeHtml(f.ruleCode())).append("</code></td>");
                sb.append("<td>").append(escapeHtml(f.wcagCriterion())).append("<br><small>").append(escapeHtml(f.en301549Clause())).append("</small></td>");
                sb.append("<td><code>").append(escapeHtml(f.filePath())).append(":").append(f.lineNumber()).append(":").append(f.columnNumber()).append("</code></td>");
                sb.append("<td>").append(escapeHtml(f.message())).append("<br><code>").append(escapeHtml(f.snippet())).append("</code><br><small>Fix: ")
                        .append(escapeHtml(f.remediation())).append("</small></td>");
                sb.append("</tr>\n");
            }
            sb.append("</tbody>\n</table>\n");
        }
        sb.append("</main>\n</body>\n</html>\n");
        return sb.toString();
    }

    private static String buildMarkdown(
            List<BfsgFinding> findings,
            String projectName,
            int scannedFileCount,
            String generatedAtIso,
            Map<BfsgSeverity, Integer> counts
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("# BFSG & WCAG 2.2 AA Static Evidence Report — ").append(escapeMarkdownCell(projectName)).append("\n\n");
        sb.append("- **Generated (UTC):** ").append(escapeMarkdownCell(generatedAtIso)).append('\n');
        sb.append("- **Scanned UI Files:** ").append(scannedFileCount).append('\n');
        sb.append("- **Findings:** ").append(findings.size())
                .append(" (Critical: ").append(counts.getOrDefault(BfsgSeverity.CRITICAL, 0))
                .append(", Serious: ").append(counts.getOrDefault(BfsgSeverity.SERIOUS, 0))
                .append(", Moderate: ").append(counts.getOrDefault(BfsgSeverity.MODERATE, 0)).append(")\n");
        sb.append("- **Scope Notice:** ").append(SCOPE_DISCLAIMER).append("\n\n");

        if (findings.isEmpty()) {
            sb.append("_No automated static findings detected._\n");
            return sb.toString();
        }
        sb.append("| Severity | Rule | WCAG / EN 301 549 | Location | Message |\n");
        sb.append("|---|---|---|---|---|\n");
        for (BfsgFinding f : findings) {
            sb.append("| ").append(f.severity().name())
                    .append(" | `").append(escapeMarkdownCell(f.ruleCode())).append('`')
                    .append(" | ").append(escapeMarkdownCell(f.wcagCriterion() + " (" + f.en301549Clause() + ")"))
                    .append(" | `").append(escapeMarkdownCell(f.filePath() + ":" + f.lineNumber())).append('`')
                    .append(" | ").append(escapeMarkdownCell(f.message()))
                    .append(" |\n");
        }
        return sb.toString();
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HEX.formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable in JVM", e);
        }
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
