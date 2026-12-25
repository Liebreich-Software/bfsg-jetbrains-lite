package com.liebreich.bfsg;

import com.liebreich.bfsg.domain.BfsgAnalyzer;
import com.liebreich.bfsg.domain.BfsgEvidenceExporter;
import com.liebreich.bfsg.domain.BfsgFileFilter;
import com.liebreich.bfsg.domain.BfsgFinding;
import com.liebreich.bfsg.domain.BfsgRuleId;
import com.liebreich.bfsg.domain.BfsgSeverity;
import com.liebreich.bfsg.domain.ContrastMath;
import com.liebreich.bfsg.domain.QuickFixPatch;

import java.util.List;

/**
 * Pure Java 21 standalone zero-dependency self-test runner.
 * Compiles and runs directly with bare {@code javac 21} + {@code java} to prove every single
 * one of the 16 BFSG / WCAG 2.2 AA rules, Quick-Fixes, WCAG contrast solver math,
 * JSX/Vue/Svelte nuances, inline suppressions, and OWASP-safe HTML/CSV/SHA-256 exports.
 */
public final class BfsgSelfTestMain {

    private static int passed = 0;

    private static void check(boolean condition, String label) {
        if (!condition) {
            throw new AssertionError("FAILED: " + label);
        }
        passed++;
    }

    private static List<BfsgFinding> hits(String file, String code, BfsgRuleId rule) {
        return BfsgAnalyzer.analyze(file, code).stream().filter(f -> f.ruleId() == rule).toList();
    }

    public static void main(String[] args) {
        // Catalog integrity
        check(BfsgRuleId.values().length == 16, "Exactly 16 deterministic BFSG rules registered");
        for (BfsgRuleId r : BfsgRuleId.values()) {
            check(r.wcagCriterion().contains("WCAG 2.2") && r.en301549Clause().contains("EN 301 549"),
                    "Rule citations present for " + r.code());
        }

        // 1. BFSG-IMG-ALT
        String badImg = "<img src=\"hero.jpg\">";
        List<BfsgFinding> r1 = hits("a.html", badImg, BfsgRuleId.BFSG_IMG_ALT);
        check(r1.size() == 1 && r1.get(0).severity() == BfsgSeverity.CRITICAL, "BFSG-IMG-ALT missing alt");
        check(hits("a.html", r1.get(0).quickFixes().get(1).applyTo(badImg), BfsgRuleId.BFSG_IMG_ALT).isEmpty(),
                "BFSG-IMG-ALT decorative quick-fix clean");
        check(hits("a.html", "<img src=\"line.svg\" alt=\"\">", BfsgRuleId.BFSG_IMG_ALT).isEmpty(),
                "BFSG-IMG-ALT allows explicit decorative alt=\"\"");
        check(hits("a.html", "<img src=\"p.jpg\" alt=\"IMG_1234.jpg\">", BfsgRuleId.BFSG_IMG_ALT).size() == 1,
                "BFSG-IMG-ALT flags filename alt");
        check(hits("Card.tsx", "<Img src=\"x.png\" /><img alt={title} /><img {...props} />", BfsgRuleId.BFSG_IMG_ALT).isEmpty(),
                "BFSG-IMG-ALT JSX custom component, dynamic alt, and spread props");

        // 2. BFSG-DOC-LANG
        String badLang = "<html><head><title>Hi</title></head></html>";
        List<BfsgFinding> r2 = hits("index.html", badLang, BfsgRuleId.BFSG_DOC_LANG);
        check(r2.size() == 1, "BFSG-DOC-LANG missing lang");
        check(hits("index.html", r2.get(0).quickFixes().get(0).applyTo(badLang), BfsgRuleId.BFSG_DOC_LANG).isEmpty(),
                "BFSG-DOC-LANG quick-fix resolves");
        check(hits("index.html", "<html lang=\"de-AT\"><head><title>OK</title></head></html>", BfsgRuleId.BFSG_DOC_LANG).isEmpty(),
                "BFSG-DOC-LANG valid BCP-47 passes");
        check(hits("index.html", "<html lang=\"123-bad\"><head><title>Bad</title></head></html>", BfsgRuleId.BFSG_DOC_LANG).size() == 1,
                "BFSG-DOC-LANG invalid BCP-47 fails");

        // 3. BFSG-DOC-TITLE
        String badHead = "<html lang=\"de\"><head><meta charset=\"utf-8\"></head></html>";
        List<BfsgFinding> r3 = hits("index.html", badHead, BfsgRuleId.BFSG_DOC_TITLE);
        check(r3.size() == 1, "BFSG-DOC-TITLE missing title");
        check(hits("index.html", r3.get(0).quickFixes().get(0).applyTo(badHead), BfsgRuleId.BFSG_DOC_TITLE).isEmpty(),
                "BFSG-DOC-TITLE quick-fix resolves");
        check(hits("part.blade.php", "<div><h2>Partial</h2></div>", BfsgRuleId.BFSG_DOC_TITLE).isEmpty(),
                "BFSG-DOC-TITLE ignores template partials without <head>");

        // 4. BFSG-VIEWPORT-ZOOM
        String badVp = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, user-scalable=no, maximum-scale=1\">";
        List<BfsgFinding> r4 = hits("index.html", badVp, BfsgRuleId.BFSG_VIEWPORT_ZOOM);
        check(r4.size() == 1, "BFSG-VIEWPORT-ZOOM detects zoom block");
        String fixedVp = r4.get(0).quickFixes().get(0).applyTo(badVp);
        check(fixedVp != null && !fixedVp.contains("user-scalable=no") && hits("index.html", fixedVp, BfsgRuleId.BFSG_VIEWPORT_ZOOM).isEmpty(),
                "BFSG-VIEWPORT-ZOOM quick-fix strips restrictions cleanly");

        // 5. BFSG-EMPTY-BUTTON
        String badBtn = "<button><svg></svg></button>";
        List<BfsgFinding> r5 = hits("ui.html", badBtn, BfsgRuleId.BFSG_EMPTY_BUTTON);
        check(r5.size() == 1, "BFSG-EMPTY-BUTTON flags icon-only button");
        check(hits("ui.html", r5.get(0).quickFixes().get(0).applyTo(badBtn), BfsgRuleId.BFSG_EMPTY_BUTTON).isEmpty(),
                "BFSG-EMPTY-BUTTON quick-fix resolves");
        check(hits("Btn.tsx", "<Button icon={<X />} /><button aria-label=\"Close\"><svg/></button>", BfsgRuleId.BFSG_EMPTY_BUTTON).isEmpty(),
                "BFSG-EMPTY-BUTTON ignores custom <Button> and labeled <button>");

        // 6. BFSG-EMPTY-LINK
        String badLink = "<a href=\"/profile\"><span class=\"icon\"></span></a>";
        List<BfsgFinding> r6 = hits("nav.html", badLink, BfsgRuleId.BFSG_EMPTY_LINK);
        check(r6.size() == 1, "BFSG-EMPTY-LINK flags icon-only link");
        check(hits("nav.html", r6.get(0).quickFixes().get(0).applyTo(badLink), BfsgRuleId.BFSG_EMPTY_LINK).isEmpty(),
                "BFSG-EMPTY-LINK quick-fix resolves");
        check(hits("Nav.vue", "<a :href=\"u\">{{ text }}</a>", BfsgRuleId.BFSG_EMPTY_LINK).isEmpty(),
                "BFSG-EMPTY-LINK accepts Vue mustache expression");

        // 7. BFSG-CLICKABLE-DIV
        String badDiv = "<div onClick={() => go(a > b)}>Click</div>";
        List<BfsgFinding> r7 = hits("Card.tsx", badDiv, BfsgRuleId.BFSG_CLICKABLE_DIV);
        check(r7.size() == 1, "BFSG-CLICKABLE-DIV flags JSX div with arrow function");
        String fixedDiv = r7.get(0).quickFixes().get(0).applyTo(badDiv);
        check(fixedDiv != null && fixedDiv.contains("tabIndex={0}") && hits("Card.tsx", fixedDiv, BfsgRuleId.BFSG_CLICKABLE_DIV).isEmpty(),
                "BFSG-CLICKABLE-DIV JSX quick-fix resolves");
        check(hits("Menu.vue", "<span @click=\"open\">Open</span>", BfsgRuleId.BFSG_CLICKABLE_DIV).size() == 1,
                "BFSG-CLICKABLE-DIV flags Vue @click span");

        // 8. BFSG-POSITIVE-TABINDEX
        String badTab = "<input type=\"text\" aria-label=\"Name\" tabindex=\"5\">";
        List<BfsgFinding> r8 = hits("f.html", badTab, BfsgRuleId.BFSG_POSITIVE_TABINDEX);
        check(r8.size() == 1, "BFSG-POSITIVE-TABINDEX flags tabindex=5");
        String fixedTab = r8.get(0).quickFixes().get(0).applyTo(badTab);
        check(fixedTab != null && fixedTab.contains("tabindex=\"0\"") && hits("f.html", fixedTab, BfsgRuleId.BFSG_POSITIVE_TABINDEX).isEmpty(),
                "BFSG-POSITIVE-TABINDEX quick-fix replaces with 0");

        // 9. BFSG-FORM-LABEL
        check(hits("f.html", "<input type=\"text\" placeholder=\"Vorname\">", BfsgRuleId.BFSG_FORM_LABEL).size() == 1,
                "BFSG-FORM-LABEL rejects placeholder-only input");
        check(hits("F.tsx", "<label htmlFor=\"n\">Name</label><input id=\"n\" /><input type=\"hidden\" />", BfsgRuleId.BFSG_FORM_LABEL).isEmpty(),
                "BFSG-FORM-LABEL accepts JSX htmlFor and excludes hidden inputs");
        check(hits("f.html", "<label>E-Mail <input type=\"email\"></label>", BfsgRuleId.BFSG_FORM_LABEL).isEmpty(),
                "BFSG-FORM-LABEL accepts wrapping label");

        // 10. BFSG-HEADING-SKIP
        check(hits("a.html", "<h1>A</h1><h3>B</h3><h1>C</h1>", BfsgRuleId.BFSG_HEADING_SKIP).size() == 2,
                "BFSG-HEADING-SKIP flags skipped level and multiple h1");
        check(hits("a.html", "<h1>A</h1><h2>B</h2><h3>C</h3>", BfsgRuleId.BFSG_HEADING_SKIP).isEmpty(),
                "BFSG-HEADING-SKIP accepts sequential headings");

        // 11. BFSG-IFRAME-TITLE
        String badIframe = "<iframe src=\"/embed\"></iframe>";
        List<BfsgFinding> r11 = hits("m.html", badIframe, BfsgRuleId.BFSG_IFRAME_TITLE);
        check(r11.size() == 1, "BFSG-IFRAME-TITLE flags missing title");
        check(hits("m.html", r11.get(0).quickFixes().get(0).applyTo(badIframe), BfsgRuleId.BFSG_IFRAME_TITLE).isEmpty(),
                "BFSG-IFRAME-TITLE quick-fix resolves");

        // 12. BFSG-AUTOPLAY-MEDIA
        String badVideo = "<video src=\"a.mp4\" autoplay></video>";
        List<BfsgFinding> r12 = hits("v.html", badVideo, BfsgRuleId.BFSG_AUTOPLAY_MEDIA);
        check(r12.size() == 1, "BFSG-AUTOPLAY-MEDIA flags unmuted autoplay");
        check(hits("v.html", r12.get(0).quickFixes().get(0).applyTo(badVideo), BfsgRuleId.BFSG_AUTOPLAY_MEDIA).isEmpty(),
                "BFSG-AUTOPLAY-MEDIA quick-fix adds muted");

        // 13. BFSG-OUTLINE-NONE
        String badOutline = "a:focus { outline: none; }";
        List<BfsgFinding> r13 = hits("s.css", badOutline, BfsgRuleId.BFSG_OUTLINE_NONE);
        check(r13.size() == 1, "BFSG-OUTLINE-NONE flags bare outline: none");
        check(hits("s.css", r13.get(0).quickFixes().get(0).applyTo(badOutline), BfsgRuleId.BFSG_OUTLINE_NONE).isEmpty(),
                "BFSG-OUTLINE-NONE quick-fix restores visible outline");
        check(hits("s.css", "a:focus { outline: 0; box-shadow: 0 0 0 2px #000; }", BfsgRuleId.BFSG_OUTLINE_NONE).isEmpty(),
                "BFSG-OUTLINE-NONE allows replacement box-shadow");

        // 14. BFSG-LOW-CONTRAST + Auto-Contrast Solver
        check(Math.abs(ContrastMath.contrastRatio("#000000", "#ffffff") - 21.0) < 0.001, "Exact 21:1 contrast math");
        check(ContrastMath.contrastRatio("#767676", "#ffffff") >= 4.53, "Exact WCAG #767676 boundary math");
        String badContrastCss = ".muted { color: #9a9a9a; background-color: #ffffff; }";
        List<BfsgFinding> r14 = hits("theme.css", badContrastCss, BfsgRuleId.BFSG_LOW_CONTRAST);
        check(r14.size() == 1 && !r14.get(0).quickFixes().isEmpty(), "BFSG-LOW-CONTRAST detects failure + Auto-Contrast fix");
        QuickFixPatch contrastFix = r14.get(0).quickFixes().get(0);
        String fixedContrastCss = contrastFix.applyTo(badContrastCss);
        check(fixedContrastCss != null && hits("theme.css", fixedContrastCss, BfsgRuleId.BFSG_LOW_CONTRAST).isEmpty(),
                "Auto-Contrast Solver Quick-Fix passes WCAG 2.2 AA on re-scan");
        check(hits("ok.css", ".large { color: #949494; background: #fff; font-size: 24px; }", BfsgRuleId.BFSG_LOW_CONTRAST).isEmpty(),
                "BFSG-LOW-CONTRAST respects 3.0:1 large-text threshold");
        check(hits("var.css", ".dyn { color: var(--fg); background: rgba(0,0,0,0.4); }", BfsgRuleId.BFSG_LOW_CONTRAST).isEmpty(),
                "BFSG-LOW-CONTRAST skips CSS variables and translucent alpha");

        // 15. BFSG-TARGET-SIZE
        String smallBtn = "button.close-btn { width: 16px; height: 16px; }";
        List<BfsgFinding> r15 = hits("ui.css", smallBtn, BfsgRuleId.BFSG_TARGET_SIZE);
        check(r15.size() == 2, "BFSG-TARGET-SIZE flags < 24px width & height");
        check(hits("ui.css", "button.close-btn { width: 16px; height: 16px; padding: 6px; }", BfsgRuleId.BFSG_TARGET_SIZE).isEmpty(),
                "BFSG-TARGET-SIZE accounts for padding expansion");

        // 16. BFSG-ARIA-INVALID-ROLE
        check(hits("a.html", "<div role=\"bogus\"></div>", BfsgRuleId.BFSG_ARIA_INVALID_ROLE).size() == 1,
                "BFSG-ARIA-INVALID-ROLE flags invalid role");
        check(hits("a.html", "<div role=\"directory\"></div>", BfsgRuleId.BFSG_ARIA_INVALID_ROLE).size() == 1,
                "BFSG-ARIA-INVALID-ROLE flags deprecated role");
        String badHidden = "<a href=\"/x\" aria-hidden=\"true\">Link</a>";
        List<BfsgFinding> r16 = hits("a.html", badHidden, BfsgRuleId.BFSG_ARIA_INVALID_ROLE);
        check(r16.size() == 1 && r16.get(0).severity() == BfsgSeverity.CRITICAL,
                "BFSG-ARIA-INVALID-ROLE flags aria-hidden=true on focusable link");
        check(hits("a.html", r16.get(0).quickFixes().get(0).applyTo(badHidden), BfsgRuleId.BFSG_ARIA_INVALID_ROLE).isEmpty(),
                "BFSG-ARIA-INVALID-ROLE quick-fix removes aria-hidden=true");

        // Suppressions
        String suppressed = "<!-- bfsg-ignore: BFSG-IMG-ALT -->\n<img src=\"x.jpg\">\n";
        check(BfsgAnalyzer.analyze("sup.html", suppressed).isEmpty(), "Inline suppression comment works");

        // Evidence Export: OWASP CSV + HTML XSS + SHA-256 Seal
        check(BfsgEvidenceExporter.sanitizeCsvCell("  =HYPERLINK(\"evil\")").startsWith("\"'"),
                "OWASP leading-space CSV formula neutralized");
        List<BfsgFinding> sampleFindings = BfsgAnalyzer.analyze("index.html", "<html><head></head><body><img src=\"x.jpg\"></body></html>");
        BfsgEvidenceExporter.EvidencePack pack = BfsgEvidenceExporter.generate(
                sampleFindings, "Client <script>", 1, "2026-12-01T15:30:00Z");
        check(!pack.htmlContent().contains("<script>"), "HTML export escapes XSS");
        check(BfsgEvidenceExporter.verifySeal(pack.csvContent(), pack.htmlContent(), pack.seal()),
                "SHA-256 evidence seal valid");
        check(!BfsgEvidenceExporter.verifySeal(pack.csvContent() + "!", pack.htmlContent(), pack.seal()),
                "Tampered evidence rejected");

        // File filter
        check(BfsgFileFilter.isScannable("views/home.blade.php", 512, false), "Filter accepts .blade.php");
        check(!BfsgFileFilter.isScannable("node_modules/a/index.html", 512, false), "Filter blocks node_modules");

        System.out.println("BFSG_SELFTEST_PASS: " + passed + " checks passed (0 failed).");
    }
}
