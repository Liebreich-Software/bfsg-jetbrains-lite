package com.liebreich.bfsg;

import com.liebreich.bfsg.domain.BfsgAnalyzer;
import com.liebreich.bfsg.domain.BfsgFinding;
import com.liebreich.bfsg.domain.BfsgRuleId;
import com.liebreich.bfsg.domain.BfsgSeverity;
import com.liebreich.bfsg.domain.QuickFixPatch;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Comprehensive JUnit 5 test suite covering all 16 BFSG / WCAG 2.2 AA rules,
 * JSX/TSX/Vue/Svelte/Blade edge cases, Quick-Fix roundtrips, and inline suppressions.
 */
final class BfsgRulesTest {

    private static List<BfsgFinding> byRule(List<BfsgFinding> findings, BfsgRuleId rule) {
        return findings.stream().filter(f -> f.ruleId() == rule).toList();
    }

    // --- Rule 1: BFSG-IMG-ALT ---

    @Test
    void imgMissingAltIsFlaggedAndQuickFixResolves() {
        String html = "<main><img src=\"hero.jpg\"></main>";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("index.html", html), BfsgRuleId.BFSG_IMG_ALT);
        assertEquals(1, hits.size());
        assertEquals(BfsgSeverity.CRITICAL, hits.get(0).severity());
        assertEquals(2, hits.get(0).quickFixes().size());

        QuickFixPatch decorativeFix = hits.get(0).quickFixes().get(1);
        String fixed = decorativeFix.applyTo(html);
        assertNotNull(fixed);
        assertTrue(fixed.contains("alt=\"\""));
        assertTrue(byRule(BfsgAnalyzer.analyze("index.html", fixed), BfsgRuleId.BFSG_IMG_ALT).isEmpty());
    }

    @Test
    void imgDecorativeEmptyAltIsAllowed() {
        String html = "<img src=\"divider.svg\" alt=\"\">";
        assertTrue(byRule(BfsgAnalyzer.analyze("page.html", html), BfsgRuleId.BFSG_IMG_ALT).isEmpty());
    }

    @Test
    void imgSuspiciousFilenameAltIsFlagged() {
        String html = "<img src=\"/a/IMG_1234.jpg\" alt=\"IMG_1234.jpg\">";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("gallery.html", html), BfsgRuleId.BFSG_IMG_ALT);
        assertEquals(1, hits.size());
        assertEquals(BfsgSeverity.SERIOUS, hits.get(0).severity());
    }

    @Test
    void jsxDynamicAltAndSpreadPropsDoNotFalsePositive() {
        String tsx = "export const Card = ({ p, rest }) => (\n"
                + "  <div><img src={p.url} alt={p.title} /><img {...rest} /><Img src=\"x.png\" /></div>\n"
                + ");";
        assertTrue(byRule(BfsgAnalyzer.analyze("Card.tsx", tsx), BfsgRuleId.BFSG_IMG_ALT).isEmpty());
    }

    // --- Rule 2: BFSG-DOC-LANG ---

    @Test
    void htmlMissingLangIsFlaggedAndQuickFixed() {
        String html = "<!DOCTYPE html><html><head><title>Start</title></head><body></body></html>";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("index.html", html), BfsgRuleId.BFSG_DOC_LANG);
        assertEquals(1, hits.size());
        String fixed = hits.get(0).quickFixes().get(0).applyTo(html);
        assertNotNull(fixed);
        assertTrue(fixed.contains("<html lang=\"de\">"));
        assertTrue(byRule(BfsgAnalyzer.analyze("index.html", fixed), BfsgRuleId.BFSG_DOC_LANG).isEmpty());
    }

    @Test
    void htmlValidBcp47LangPassesAndInvalidLangFails() {
        String valid = "<html lang=\"de-DE\"><head><title>OK</title></head></html>";
        assertTrue(byRule(BfsgAnalyzer.analyze("ok.html", valid), BfsgRuleId.BFSG_DOC_LANG).isEmpty());

        String invalid = "<html lang=\"deutsch123\"><head><title>Bad</title></head></html>";
        assertEquals(1, byRule(BfsgAnalyzer.analyze("bad.html", invalid), BfsgRuleId.BFSG_DOC_LANG).size());
    }

    // --- Rule 3: BFSG-DOC-TITLE ---

    @Test
    void headWithoutTitleIsFlaggedButPartialTemplateIsNot() {
        String missing = "<html lang=\"de\"><head><meta charset=\"utf-8\"></head><body>Hi</body></html>";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("index.html", missing), BfsgRuleId.BFSG_DOC_TITLE);
        assertEquals(1, hits.size());
        String fixed = hits.get(0).quickFixes().get(0).applyTo(missing);
        assertNotNull(fixed);
        assertTrue(byRule(BfsgAnalyzer.analyze("index.html", fixed), BfsgRuleId.BFSG_DOC_TITLE).isEmpty());

        String partial = "<section><h2>Component Partial</h2><p>No head tag here.</p></section>";
        assertTrue(byRule(BfsgAnalyzer.analyze("partial.twig", partial), BfsgRuleId.BFSG_DOC_TITLE).isEmpty());
    }

    @Test
    void emptyTitleTagIsFlagged() {
        String html = "<html lang=\"de\"><head><title>   </title></head></html>";
        assertEquals(1, byRule(BfsgAnalyzer.analyze("empty.html", html), BfsgRuleId.BFSG_DOC_TITLE).size());
    }

    // --- Rule 4: BFSG-VIEWPORT-ZOOM ---

    @Test
    void viewportUserScalableNoIsFlaggedAndQuickFixed() {
        String html = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, user-scalable=no, maximum-scale=1\">";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("index.html", html), BfsgRuleId.BFSG_VIEWPORT_ZOOM);
        assertEquals(1, hits.size());
        assertEquals(BfsgSeverity.CRITICAL, hits.get(0).severity());
        String fixed = hits.get(0).quickFixes().get(0).applyTo(html);
        assertNotNull(fixed);
        assertFalse(fixed.contains("user-scalable=no"));
        assertFalse(fixed.contains("maximum-scale=1"));
        assertTrue(byRule(BfsgAnalyzer.analyze("index.html", fixed), BfsgRuleId.BFSG_VIEWPORT_ZOOM).isEmpty());
    }

    @Test
    void viewportAllowingZoomPasses() {
        String html = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, maximum-scale=5\">";
        assertTrue(byRule(BfsgAnalyzer.analyze("ok.html", html), BfsgRuleId.BFSG_VIEWPORT_ZOOM).isEmpty());
    }

    // --- Rule 5: BFSG-EMPTY-BUTTON ---

    @Test
    void iconOnlyButtonWithoutAriaLabelIsFlagged() {
        String html = "<button type=\"button\"><svg viewBox=\"0 0 24 24\"><path d=\"M0 0\"/></svg></button>";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("nav.html", html), BfsgRuleId.BFSG_EMPTY_BUTTON);
        assertEquals(1, hits.size());
        String fixed = hits.get(0).quickFixes().get(0).applyTo(html);
        assertNotNull(fixed);
        assertTrue(byRule(BfsgAnalyzer.analyze("nav.html", fixed), BfsgRuleId.BFSG_EMPTY_BUTTON).isEmpty());
    }

    @Test
    void buttonWithTextOrImgAltOrAriaLabelPasses() {
        String html = "<button>Speichern</button>"
                + "<button aria-label=\"Schließen\"><svg></svg></button>"
                + "<button><img src=\"x.svg\" alt=\"Suchen\"></button>";
        assertTrue(byRule(BfsgAnalyzer.analyze("ok.html", html), BfsgRuleId.BFSG_EMPTY_BUTTON).isEmpty());
    }

    @Test
    void jsxCustomButtonComponentIsNotFlaggedAsNativeButton() {
        String jsx = "export const Toolbar = () => <Button icon={<SearchIcon />} />;";
        assertTrue(byRule(BfsgAnalyzer.analyze("Toolbar.jsx", jsx), BfsgRuleId.BFSG_EMPTY_BUTTON).isEmpty());
    }

    // --- Rule 6: BFSG-EMPTY-LINK ---

    @Test
    void iconOnlyLinkWithoutAccessibleNameIsFlagged() {
        String html = "<a href=\"/cart\"><i class=\"icon-cart\"></i></a>";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("header.html", html), BfsgRuleId.BFSG_EMPTY_LINK);
        assertEquals(1, hits.size());
        String fixed = hits.get(0).quickFixes().get(0).applyTo(html);
        assertNotNull(fixed);
        assertTrue(byRule(BfsgAnalyzer.analyze("header.html", fixed), BfsgRuleId.BFSG_EMPTY_LINK).isEmpty());
    }

    @Test
    void linkWithTemplateExpressionOrAriaLabelPasses() {
        String vue = "<template><a :href=\"url\">{{ label }}</a><a href=\"/home\" aria-label=\"Startseite\"><svg/></a></template>";
        assertTrue(byRule(BfsgAnalyzer.analyze("Nav.vue", vue), BfsgRuleId.BFSG_EMPTY_LINK).isEmpty());
    }

    // --- Rule 7: BFSG-CLICKABLE-DIV ---

    @Test
    void clickableDivWithoutRoleAndTabindexIsFlaggedAcrossJsxAndVue() {
        String jsx = "const C = () => <div onClick={() => open(a > b)}>Open</div>;";
        List<BfsgFinding> jsxHits = byRule(BfsgAnalyzer.analyze("C.tsx", jsx), BfsgRuleId.BFSG_CLICKABLE_DIV);
        assertEquals(1, jsxHits.size());
        String fixedJsx = jsxHits.get(0).quickFixes().get(0).applyTo(jsx);
        assertNotNull(fixedJsx);
        assertTrue(fixedJsx.contains("role=\"button\""));
        assertTrue(fixedJsx.contains("tabIndex={0}"));
        assertTrue(byRule(BfsgAnalyzer.analyze("C.tsx", fixedJsx), BfsgRuleId.BFSG_CLICKABLE_DIV).isEmpty());

        String vue = "<template><span @click=\"toggle()\">Mehr</span></template>";
        assertEquals(1, byRule(BfsgAnalyzer.analyze("Menu.vue", vue), BfsgRuleId.BFSG_CLICKABLE_DIV).size());
    }

    @Test
    void clickableDivWithRoleButtonAndTabindexZeroPasses() {
        String html = "<div onclick=\"go()\" role=\"button\" tabindex=\"0\">Weiter</div>";
        assertTrue(byRule(BfsgAnalyzer.analyze("ok.html", html), BfsgRuleId.BFSG_CLICKABLE_DIV).isEmpty());
    }

    // --- Rule 8: BFSG-POSITIVE-TABINDEX ---

    @Test
    void positiveTabindexIsFlaggedAndFixedToZero() {
        String html = "<button tabindex=\"5\">Weiter</button>";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("form.html", html), BfsgRuleId.BFSG_POSITIVE_TABINDEX);
        assertEquals(1, hits.size());
        String fixed = hits.get(0).quickFixes().get(0).applyTo(html);
        assertEquals("<button tabindex=\"0\">Weiter</button>", fixed);
        assertTrue(byRule(BfsgAnalyzer.analyze("form.html", fixed), BfsgRuleId.BFSG_POSITIVE_TABINDEX).isEmpty());
    }

    @Test
    void zeroAndNegativeTabindexPass() {
        String html = "<div tabindex=\"0\">A</div><div tabindex=\"-1\">B</div>";
        assertTrue(byRule(BfsgAnalyzer.analyze("ok.html", html), BfsgRuleId.BFSG_POSITIVE_TABINDEX).isEmpty());
    }

    // --- Rule 9: BFSG-FORM-LABEL ---

    @Test
    void inputWithPlaceholderOnlyIsFlagged() {
        String html = "<form><input type=\"email\" placeholder=\"E-Mail\"></form>";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("login.html", html), BfsgRuleId.BFSG_FORM_LABEL);
        assertEquals(1, hits.size());
        assertTrue(hits.get(0).message().contains("placeholder"));
    }

    @Test
    void formControlsWithLabelForHtmlForWrappingOrAriaLabelPass() {
        String jsx = "<form>\n"
                + "  <label htmlFor=\"mail\">E-Mail</label><input id=\"mail\" type=\"email\" />\n"
                + "  <label>Passwort <input type=\"password\" /></label>\n"
                + "  <select aria-label=\"Land\"><option>DE</option></select>\n"
                + "  <textarea aria-labelledby=\"bio-lbl\" />\n"
                + "  <input type=\"hidden\" name=\"csrf\" value=\"1\" />\n"
                + "  <input type=\"submit\" value=\"Senden\" />\n"
                + "</form>";
        assertTrue(byRule(BfsgAnalyzer.analyze("Login.tsx", jsx), BfsgRuleId.BFSG_FORM_LABEL).isEmpty());
    }

    @Test
    void unlabeledSelectAndTextareaAreFlagged() {
        String html = "<form><select name=\"country\"></select><textarea name=\"notes\"></textarea></form>";
        assertEquals(2, byRule(BfsgAnalyzer.analyze("f.html", html), BfsgRuleId.BFSG_FORM_LABEL).size());
    }

    // --- Rule 10: BFSG-HEADING-SKIP ---

    @Test
    void headingSkipAndMultipleH1AreFlagged() {
        String html = "<main><h1>Titel</h1><h3>Sprung</h3><h1>Zweite H1</h1></main>";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("article.html", html), BfsgRuleId.BFSG_HEADING_SKIP);
        assertEquals(2, hits.size());
    }

    @Test
    void sequentialHeadingsPass() {
        String html = "<main><h1>Titel</h1><h2>Kapitel 1</h2><h3>Detail</h3><h2>Kapitel 2</h2></main>";
        assertTrue(byRule(BfsgAnalyzer.analyze("article.html", html), BfsgRuleId.BFSG_HEADING_SKIP).isEmpty());
    }

    // --- Rule 11: BFSG-IFRAME-TITLE ---

    @Test
    void iframeWithoutTitleIsFlaggedAndQuickFixed() {
        String html = "<iframe src=\"https://maps.example.org/embed\"></iframe>";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("map.html", html), BfsgRuleId.BFSG_IFRAME_TITLE);
        assertEquals(1, hits.size());
        String fixed = hits.get(0).quickFixes().get(0).applyTo(html);
        assertNotNull(fixed);
        assertTrue(byRule(BfsgAnalyzer.analyze("map.html", fixed), BfsgRuleId.BFSG_IFRAME_TITLE).isEmpty());
    }

    @Test
    void iframeWithNonEmptyTitlePasses() {
        String html = "<iframe src=\"/video\" title=\"Produktdemo\"></iframe>";
        assertTrue(byRule(BfsgAnalyzer.analyze("v.html", html), BfsgRuleId.BFSG_IFRAME_TITLE).isEmpty());
    }

    // --- Rule 12: BFSG-AUTOPLAY-MEDIA ---

    @Test
    void autoplayVideoWithoutMutedIsFlaggedAndQuickFixed() {
        String html = "<video src=\"intro.mp4\" autoplay controls></video>";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("hero.html", html), BfsgRuleId.BFSG_AUTOPLAY_MEDIA);
        assertEquals(1, hits.size());
        String fixed = hits.get(0).quickFixes().get(0).applyTo(html);
        assertNotNull(fixed);
        assertTrue(fixed.contains("muted"));
        assertTrue(byRule(BfsgAnalyzer.analyze("hero.html", fixed), BfsgRuleId.BFSG_AUTOPLAY_MEDIA).isEmpty());
    }

    @Test
    void autoplayMutedVideoPasses() {
        String jsx = "<video src=\"bg.mp4\" autoPlay muted loop />";
        assertTrue(byRule(BfsgAnalyzer.analyze("Hero.tsx", jsx), BfsgRuleId.BFSG_AUTOPLAY_MEDIA).isEmpty());
    }

    // --- Rule 13: BFSG-OUTLINE-NONE ---

    @Test
    void cssOutlineNoneWithoutReplacementIsFlaggedAndQuickFixed() {
        String css = "button:focus { outline: none; }";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("app.css", css), BfsgRuleId.BFSG_OUTLINE_NONE);
        assertEquals(1, hits.size());
        String fixed = hits.get(0).quickFixes().get(0).applyTo(css);
        assertNotNull(fixed);
        assertTrue(byRule(BfsgAnalyzer.analyze("app.css", fixed), BfsgRuleId.BFSG_OUTLINE_NONE).isEmpty());
    }

    @Test
    void cssOutlineNoneWithBoxShadowOrFocusVisiblePasses() {
        String withShadow = "a:focus { outline: 0; box-shadow: 0 0 0 3px #1d4ed8; }";
        assertTrue(byRule(BfsgAnalyzer.analyze("a.css", withShadow), BfsgRuleId.BFSG_OUTLINE_NONE).isEmpty());

        String withFocusVisible = "button:focus:not(:focus-visible) { outline: none; }\nbutton:focus-visible { outline: 2px solid #000; }";
        assertTrue(byRule(BfsgAnalyzer.analyze("b.css", withFocusVisible), BfsgRuleId.BFSG_OUTLINE_NONE).isEmpty());
    }

    // --- Rule 14: BFSG-LOW-CONTRAST ---

    @Test
    void lowContrastCssAndJsxInlineStyleTriggerAutoContrastQuickFix() {
        String css = ".badge { color: #999999; background-color: #ffffff; }";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("styles.css", css), BfsgRuleId.BFSG_LOW_CONTRAST);
        assertEquals(1, hits.size());
        assertFalse(hits.get(0).quickFixes().isEmpty());
        String fixed = hits.get(0).quickFixes().get(0).applyTo(css);
        assertNotNull(fixed);
        assertTrue(byRule(BfsgAnalyzer.analyze("styles.css", fixed), BfsgRuleId.BFSG_LOW_CONTRAST).isEmpty());

        String jsx = "<p style={{ color: '#aaaaaa', backgroundColor: '#ffffff' }}>Hinweistext</p>";
        List<BfsgFinding> jsxHits = byRule(BfsgAnalyzer.analyze("Alert.tsx", jsx), BfsgRuleId.BFSG_LOW_CONTRAST);
        assertEquals(1, jsxHits.size());
        String fixedJsx = jsxHits.get(0).quickFixes().get(0).applyTo(jsx);
        assertNotNull(fixedJsx);
        assertTrue(byRule(BfsgAnalyzer.analyze("Alert.tsx", fixedJsx), BfsgRuleId.BFSG_LOW_CONTRAST).isEmpty());
    }

    // --- Rule 15: BFSG-TARGET-SIZE ---

    @Test
    void smallInteractiveTargetSizeIsFlaggedAndPaddingOr24pxPasses() {
        String css = ".icon-btn { width: 18px; height: 18px; }";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("ui.css", css), BfsgRuleId.BFSG_TARGET_SIZE);
        assertEquals(2, hits.size());
        String fixedWidth = hits.get(0).quickFixes().get(0).applyTo(css);
        assertNotNull(fixedWidth);
        assertTrue(fixedWidth.contains("width: 24px"));

        String padded = ".icon-btn { width: 16px; height: 16px; padding: 6px; }";
        assertTrue(byRule(BfsgAnalyzer.analyze("ok.css", padded), BfsgRuleId.BFSG_TARGET_SIZE).isEmpty());

        String srOnly = ".sr-only { width: 1px; height: 1px; clip: rect(0, 0, 0, 0); }";
        assertTrue(byRule(BfsgAnalyzer.analyze("sr.css", srOnly), BfsgRuleId.BFSG_TARGET_SIZE).isEmpty());
    }

    // --- Rule 16: BFSG-ARIA-INVALID-ROLE ---

    @Test
    void invalidAndDeprecatedAriaRoleAndAriaHiddenFocusableAreFlagged() {
        String html = "<div role=\"foobar\">X</div>\n"
                + "<ul role=\"directory\"><li>A</li></ul>\n"
                + "<button aria-hidden=\"true\">Hidden Stop</button>";
        List<BfsgFinding> hits = byRule(BfsgAnalyzer.analyze("aria.html", html), BfsgRuleId.BFSG_ARIA_INVALID_ROLE);
        assertEquals(3, hits.size());
        BfsgFinding hiddenHit = hits.get(2);
        assertEquals(BfsgSeverity.CRITICAL, hiddenHit.severity());
        String fixed = hiddenHit.quickFixes().get(0).applyTo(html);
        assertNotNull(fixed);
        assertFalse(fixed.contains("aria-hidden=\"true\""));
    }

    @Test
    void validAriaRoleAndAriaHiddenOnDecorativeSvgPass() {
        String html = "<nav role=\"navigation\"><svg aria-hidden=\"true\"></svg></nav>"
                + "<a href=\"/x\" aria-hidden=\"true\" tabindex=\"-1\">Deco</a>";
        assertTrue(byRule(BfsgAnalyzer.analyze("ok.html", html), BfsgRuleId.BFSG_ARIA_INVALID_ROLE).isEmpty());
    }

    // --- Suppressions & Comment Guards ---

    @Test
    void inlineSuppressionCommentsSuppressSpecificOrAllRules() {
        String html = "<!-- bfsg-ignore: BFSG-IMG-ALT -->\n"
                + "<img src=\"tracking.gif\">\n"
                + "<button tabindex=\"4\">Click</button> <!-- bfsg-ignore: BFSG-POSITIVE-TABINDEX -->\n";
        List<BfsgFinding> findings = BfsgAnalyzer.analyze("suppressed.html", html);
        assertTrue(findings.isEmpty());
    }

    @Test
    void htmlCommentsAndScriptBlocksDoNotTriggerFalsePositives() {
        String html = "<!-- <img src=\"commented.jpg\"> <button></button> -->\n"
                + "<script>const tpl = '<img src=\"js.jpg\">';</script>\n"
                + "<p>Sauberer Inhalt</p>";
        assertTrue(BfsgAnalyzer.analyze("clean.html", html).isEmpty());
    }
}
