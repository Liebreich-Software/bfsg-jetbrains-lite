package com.liebreich.bfsg;

import com.liebreich.bfsg.domain.ContrastMath;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies exact WCAG 2.2 sRGB linearization, contrast ratios, alpha guards,
 * large-text thresholds, and the nearest-color WCAG 2.2 AA Auto-Contrast Solver.
 */
final class ContrastMathTest {

    @Test
    void blackOnWhiteHasExact21To1Contrast() {
        double ratio = ContrastMath.contrastRatio("#000000", "#ffffff");
        assertEquals(21.0, ratio, 0.001);
    }

    @Test
    void identicalColorsHaveExact1To1Contrast() {
        double ratio = ContrastMath.contrastRatio("#336699", "#336699");
        assertEquals(1.0, ratio, 0.001);
    }

    @Test
    void knownWcagBoundaryGray767676OnWhitePassesAa() {
        // #767676 on #ffffff is the classic WCAG AA 4.54:1 boundary
        double ratio = ContrastMath.contrastRatio("#767676", "#ffffff");
        assertTrue(ratio >= 4.53 && ratio <= 4.56, "Expected ~4.54:1, got " + ratio);
    }

    @Test
    void shorthandHexAndRgbAndNamedColorsParseAccurately() {
        assertEquals(21.0, ContrastMath.contrastRatio("#000", "#fff"), 0.001);
        assertEquals(21.0, ContrastMath.contrastRatio("rgb(0, 0, 0)", "white"), 0.001);
        assertEquals(21.0, ContrastMath.contrastRatio("rgb(0% 0% 0% / 1)", "rgb(255 255 255)"), 0.001);
    }

    @Test
    void translucentAlphaAndCssVariablesAreSkippedDeterministically() {
        ContrastMath.ParsedColor rgbaHalf = ContrastMath.parseColorAlpha("rgba(0, 0, 0, 0.5)");
        assertNotNull(rgbaHalf);
        assertFalse(rgbaHalf.isOpaque());

        ContrastMath.ParsedColor hexAlpha = ContrastMath.parseColorAlpha("#00000040");
        assertNotNull(hexAlpha);
        assertFalse(hexAlpha.isOpaque());

        assertNull(ContrastMath.parseColorAlpha("var(--brand-fg)"));
        assertNull(ContrastMath.parseColorAlpha("transparent"));
        assertNull(ContrastMath.parseColorAlpha("linear-gradient(#fff, #000)"));
    }

    @Test
    void largeTextThresholdsFollowWcag143ExactDefinition() {
        assertTrue(ContrastMath.isLargeText(24.0, "400"));
        assertTrue(ContrastMath.isLargeText(19.0, "bold"));
        assertTrue(ContrastMath.isLargeText(18.66, "700"));
        assertFalse(ContrastMath.isLargeText(18.66, "400"));
        assertFalse(ContrastMath.isLargeText(16.0, "700"));
        assertEquals(3.0, ContrastMath.requiredContrast(24.0, "400"), 0.001);
        assertEquals(4.5, ContrastMath.requiredContrast(16.0, "400"), 0.001);
    }

    @Test
    void autoContrastSolverFindsNearestAaDarkerColorOnWhite() {
        ContrastMath.Rgb fg = new ContrastMath.Rgb(0x99, 0x99, 0x99);
        ContrastMath.Rgb bg = new ContrastMath.Rgb(0xff, 0xff, 0xff);
        ContrastMath.ContrastSuggestion suggestion = ContrastMath.suggestAaCompliantColor(fg, bg, 4.5);
        assertTrue(suggestion.achievedRatio() >= 4.5);
        assertTrue(suggestion.achievedRatio() < 4.7, "Should be close to 4.5:1 boundary, got " + suggestion.achievedRatio());
        assertEquals(suggestion.achievedRatio(), ContrastMath.contrastRatio(suggestion.suggestedForeground(), bg), 1e-6);
    }

    @Test
    void autoContrastSolverFindsNearestAaLighterColorOnDarkBg() {
        ContrastMath.Rgb fg = new ContrastMath.Rgb(0x55, 0x66, 0x77);
        ContrastMath.Rgb bg = new ContrastMath.Rgb(0x0f, 0x17, 0x2a);
        ContrastMath.ContrastSuggestion suggestion = ContrastMath.suggestAaCompliantColor(fg, bg, 4.5);
        assertTrue(suggestion.achievedRatio() >= 4.5);
        assertTrue(suggestion.suggestedForeground().r() > fg.r());
    }

    @Test
    void autoContrastSolverHandlesMidGrayBackgroundsMathematically() {
        // Mathematical invariant: every background has >= 4.58:1 contrast against either #000 or #fff
        ContrastMath.Rgb fg = new ContrastMath.Rgb(0x80, 0x80, 0x80);
        ContrastMath.Rgb midBg = new ContrastMath.Rgb(0x76, 0x76, 0x76);
        ContrastMath.ContrastSuggestion suggestion = ContrastMath.suggestAaCompliantColor(fg, midBg, 4.5);
        assertTrue(suggestion.achievedRatio() >= 4.5);
    }

    @Test
    void extractBackgroundColorHandlesShorthandAndSkipsGradients() {
        ContrastMath.ParsedColor solid = ContrastMath.extractBackgroundColor("#ffffff no-repeat center");
        assertNotNull(solid);
        assertEquals("#ffffff", solid.rgb().toHex());
        assertNull(ContrastMath.extractBackgroundColor("linear-gradient(90deg, #000, #fff)"));
    }
}
