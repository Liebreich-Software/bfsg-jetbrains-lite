package com.liebreich.bfsg;

import com.liebreich.bfsg.domain.BfsgAnalyzer;
import com.liebreich.bfsg.domain.BfsgEvidenceExporter;
import com.liebreich.bfsg.domain.BfsgFileFilter;
import com.liebreich.bfsg.domain.BfsgFinding;
import com.liebreich.bfsg.domain.BfsgRuleId;
import com.liebreich.bfsg.domain.BfsgSeverity;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies OWASP CSV formula-injection neutralization, HTML XSS escaping, Markdown escaping,
 * SHA-256 evidence seal integrity, file filter exclusions, and complete 16-rule catalog metadata.
 */
final class BfsgEvidenceExporterTest {

    @Test
    void csvFormulaInjectionDefenseNeutralizesAllOwaspTriggers() {
        assertEquals("\"'=HYPERLINK(\"\"http://evil\"\")\"", BfsgEvidenceExporter.sanitizeCsvCell("=HYPERLINK(\"http://evil\")"));
        assertEquals("\"'+1+2\"", BfsgEvidenceExporter.sanitizeCsvCell("+1+2"));
        assertEquals("\"'-cmd|' /C calc'!A0\"", BfsgEvidenceExporter.sanitizeCsvCell("-cmd|' /C calc'!A0"));
        assertEquals("\"'@SUM(A1:A2)\"", BfsgEvidenceExporter.sanitizeCsvCell("@SUM(A1:A2)"));
        assertEquals("\"'  =WEBSERVICE(\"\"x\"\")\"", BfsgEvidenceExporter.sanitizeCsvCell("  =WEBSERVICE(\"x\")"));
        assertEquals("\"' =cmd\"", BfsgEvidenceExporter.sanitizeCsvCell("\t=cmd"));
    }

    @Test
    void csvNeutralizesEmbeddedNewlinesAndQuotes() {
        String cell = BfsgEvidenceExporter.sanitizeCsvCell("line1\r\nline2 \"quoted\"");
        assertEquals("\"line1 line2 \"\"quoted\"\"\"", cell);
    }

    @Test
    void htmlExportEscapesXssPayloadsInSnippetsAndProjectName() {
        List<BfsgFinding> findings = BfsgAnalyzer.analyze("xss.html", "<img src=\"x\" onerror=\"alert(1)\">");
        BfsgEvidenceExporter.EvidencePack pack = BfsgEvidenceExporter.generate(
                findings,
                "Client <script>alert(1)</script>",
                1,
                "2026-12-01T15:00:00Z"
        );
        assertFalse(pack.htmlContent().contains("<script>alert(1)</script>"));
        assertTrue(pack.htmlContent().contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
        assertTrue(pack.htmlContent().contains("Does not replace manual screen-reader"));
    }

    @Test
    void markdownExportEscapesPipesAndAngleBrackets() {
        String escaped = BfsgEvidenceExporter.escapeMarkdownCell("<img src=\"a|b\">");
        assertEquals("&lt;img src=\"a\\|b\"&gt;", escaped);
    }

    @Test
    void sha256EvidenceSealValidatesAndRejectsTampering() {
        List<BfsgFinding> findings = BfsgAnalyzer.analyze("index.html", "<html><head></head><body><img src=\"a.png\"></body></html>");
        BfsgEvidenceExporter.EvidencePack pack = BfsgEvidenceExporter.generate(
                findings,
                "agency-shop",
                1,
                "2026-12-01T15:30:00Z"
        );
        assertTrue(BfsgEvidenceExporter.verifySeal(pack.csvContent(), pack.htmlContent(), pack.seal()));
        assertFalse(BfsgEvidenceExporter.verifySeal(pack.csvContent() + " ", pack.htmlContent(), pack.seal()));
        assertFalse(BfsgEvidenceExporter.verifySeal(pack.csvContent(), pack.htmlContent() + "x", pack.seal()));
        assertTrue(pack.seal().toJson().contains("\"zeroEgressVerified\": true"));
    }

    @Test
    void evidencePackCountsSeveritiesAccurately() {
        String html = "<html><head></head><body><h1>A</h1><h3>B</h3><img src=\"x.jpg\"></body></html>";
        List<BfsgFinding> findings = BfsgAnalyzer.analyze("p.html", html);
        BfsgEvidenceExporter.EvidencePack pack = BfsgEvidenceExporter.generate(findings, "demo", 1, "2026-12-01T16:00:00Z");
        assertEquals(1, pack.bySeverity().get(BfsgSeverity.CRITICAL)); // IMG-ALT
        assertEquals(2, pack.bySeverity().get(BfsgSeverity.SERIOUS));  // DOC-LANG + DOC-TITLE
        assertEquals(1, pack.bySeverity().get(BfsgSeverity.MODERATE)); // HEADING-SKIP
    }

    @Test
    void fileFilterAcceptsAll15SupportedUiExtensions() {
        String[] accepted = {
                "index.html", "page.htm", "App.jsx", "Button.tsx", "Nav.vue", "Card.svelte",
                "base.twig", "home.blade.php", "view.php", "show.erb", "layout.njk",
                "mail.hbs", "page.ftl", "legacy.jsp", "theme.css"
        };
        for (String path : accepted) {
            assertTrue(BfsgFileFilter.isScannable("src/" + path, 256, false), "Expected scannable: " + path);
        }
    }

    @Test
    void fileFilterRejectsNonUiVendorMinifiedBinaryAndOversizedFiles() {
        assertFalse(BfsgFileFilter.isScannable("src/Main.java", 128, false));
        assertFalse(BfsgFileFilter.isScannable("node_modules/pkg/index.html", 128, false));
        assertFalse(BfsgFileFilter.isScannable("dist/app.css", 128, false));
        assertFalse(BfsgFileFilter.isScannable("assets/bootstrap.min.css", 128, false));
        assertFalse(BfsgFileFilter.isScannable("bfsg-reports/report.html", 128, false));
        assertFalse(BfsgFileFilter.isScannable("index.html", 128, true));
        assertFalse(BfsgFileFilter.isScannable("index.html", BfsgFileFilter.MAX_FILE_SIZE_BYTES + 1, false));
    }

    @Test
    void all16RulesHaveCompleteWcagAndEn301549Citations() {
        assertEquals(16, BfsgRuleId.values().length);
        for (BfsgRuleId rule : BfsgRuleId.values()) {
            assertTrue(rule.code().startsWith("BFSG-"), rule.name());
            assertTrue(rule.wcagCriterion().contains("WCAG 2.2"), rule.code());
            assertTrue(rule.en301549Clause().contains("EN 301 549"), rule.code());
            assertFalse(rule.remediation().isBlank(), rule.code());
        }
    }

    @Test
    void preCommitBlockerFlagMatchesCriticalAndSeriousOnly() {
        assertTrue(BfsgSeverity.CRITICAL.isPreCommitBlocker());
        assertTrue(BfsgSeverity.SERIOUS.isPreCommitBlocker());
        assertFalse(BfsgSeverity.MODERATE.isPreCommitBlocker());
    }
}
