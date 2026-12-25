package com.liebreich.bfsg.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic CSS &amp; inline-style analyzer covering:
 * <ul>
 *     <li>{@code BFSG-OUTLINE-NONE} (WCAG 2.2 SC 2.4.7 Focus Visible)</li>
 *     <li>{@code BFSG-LOW-CONTRAST} (WCAG 2.2 SC 1.4.3 Contrast Minimum + Auto-Contrast AA Solver)</li>
 *     <li>{@code BFSG-TARGET-SIZE} (WCAG 2.2 SC 2.5.8 Target Size Minimum 24px)</li>
 * </ul>
 */
public final class CssScanner {

    private static final double MIN_TARGET_SIZE_PX = 24.0;
    private static final Pattern PX_OR_REM = Pattern.compile("^([0-9]+(?:\\.[0-9]+)?)\\s*(px|rem|pt)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern INTERACTIVE_SELECTOR = Pattern.compile(
            "(?:^|[\\s,+~>])(?:button|a|input|select|textarea|summary|\\[role\\s*=\\s*[\"']?(?:button|link|checkbox|radio|switch|tab|menuitem)[\"']?\\]|\\.(?:btn|button|icon-btn|close-btn|nav-link|chip-btn)\\b)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SR_ONLY_SELECTOR = Pattern.compile(
            "\\.(?:sr-only|visually-hidden|screen-reader-text|a11y-hidden)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private CssScanner() {
    }

    public record CssDeclaration(
            String property,
            String value,
            int declStart,
            int declEnd,
            int valueStart,
            int valueEnd
    ) {
    }

    @FunctionalInterface
    public interface FindingSink {
        void emit(
                BfsgRuleId ruleId,
                BfsgSeverity severity,
                int startOffset,
                int endOffset,
                String message,
                String snippet,
                List<QuickFixPatch> fixes
        );
    }

    /**
     * Scans a standalone CSS stylesheet or embedded {@code <style>} block.
     */
    public static void scanStylesheet(String fullSource, int baseOffset, String cssText, FindingSink sink) {
        if (cssText == null || cssText.isBlank()) {
            return;
        }
        String masked = maskCssComments(cssText);
        boolean stylesheetHasFocusVisible = masked.toLowerCase(Locale.ROOT).contains(":focus-visible");

        int len = masked.length();
        int i = 0;
        while (i < len) {
            int braceOpen = masked.indexOf('{', i);
            if (braceOpen < 0) {
                break;
            }
            String selector = masked.substring(i, braceOpen).trim();
            int braceClose = findMatchingBrace(masked, braceOpen);
            if (braceClose < 0) {
                break;
            }

            // Recurse into @media / @supports / @layer blocks
            if (selector.startsWith("@media") || selector.startsWith("@supports") || selector.startsWith("@layer")) {
                String inner = cssText.substring(braceOpen + 1, braceClose);
                scanStylesheet(fullSource, baseOffset + braceOpen + 1, inner, sink);
                i = braceClose + 1;
                continue;
            }
            if (selector.startsWith("@keyframes") || selector.startsWith("@font-face")) {
                i = braceClose + 1;
                continue;
            }

            String rawBody = cssText.substring(braceOpen + 1, braceClose);
            String maskedBody = masked.substring(braceOpen + 1, braceClose);
            List<CssDeclaration> decls = parseCssDeclarations(rawBody, maskedBody, baseOffset + braceOpen + 1);
            boolean isInteractive = INTERACTIVE_SELECTOR.matcher(selector).find();
            boolean isSrOnly = SR_ONLY_SELECTOR.matcher(selector).find();

            analyzeDeclarations(
                    fullSource,
                    selector,
                    decls,
                    isInteractive,
                    isSrOnly,
                    stylesheetHasFocusVisible,
                    false,
                    sink
            );

            i = braceClose + 1;
        }
    }

    /**
     * Scans an HTML inline {@code style="..."} attribute value.
     */
    public static void scanInlineStyle(
            String fullSource,
            int valueStartOffset,
            String styleValue,
            boolean isInteractiveElement,
            FindingSink sink
    ) {
        if (styleValue == null || styleValue.isBlank()) {
            return;
        }
        String masked = maskCssComments(styleValue);
        List<CssDeclaration> decls = parseCssDeclarations(styleValue, masked, valueStartOffset);
        analyzeDeclarations(fullSource, "inline style", decls, isInteractiveElement, false, false, false, sink);
    }

    /**
     * Scans a JSX inline object style expression, e.g. {@code {{ color: '#999', backgroundColor: '#fff', width: '16px' }}}.
     */
    public static void scanJsxStyleObject(
            String fullSource,
            int exprStartOffset,
            String rawExpr,
            boolean isInteractiveElement,
            FindingSink sink
    ) {
        if (rawExpr == null || rawExpr.isBlank()) {
            return;
        }
        // Expect outer { { ... } }
        int firstBrace = rawExpr.indexOf('{');
        int secondBrace = (firstBrace >= 0) ? rawExpr.indexOf('{', firstBrace + 1) : -1;
        int lastBrace = rawExpr.lastIndexOf('}');
        int innerClose = (lastBrace > 0) ? rawExpr.lastIndexOf('}', lastBrace - 1) : -1;
        if (secondBrace < 0 || innerClose <= secondBrace) {
            return;
        }

        List<CssDeclaration> decls = parseJsxStyleEntries(
                rawExpr.substring(secondBrace + 1, innerClose),
                exprStartOffset + secondBrace + 1
        );
        analyzeDeclarations(fullSource, "JSX style", decls, isInteractiveElement, false, false, true, sink);
    }

    private static void analyzeDeclarations(
            String fullSource,
            String contextLabel,
            List<CssDeclaration> decls,
            boolean isInteractive,
            boolean isSrOnly,
            boolean stylesheetHasFocusVisible,
            boolean isJsxStyle,
            FindingSink sink
    ) {
        if (decls.isEmpty()) {
            return;
        }
        Map<String, CssDeclaration> byProp = new LinkedHashMap<>();
        for (CssDeclaration d : decls) {
            byProp.put(d.property(), d);
        }

        // Rule 13: BFSG-OUTLINE-NONE
        CssDeclaration outline = byProp.get("outline");
        CssDeclaration outlineStyle = byProp.get("outline-style");
        CssDeclaration outlineTarget = null;
        if (outline != null && isOutlineRemoved(outline.value())) {
            outlineTarget = outline;
        } else if (outlineStyle != null && isOutlineRemoved(outlineStyle.value())) {
            outlineTarget = outlineStyle;
        }
        if (outlineTarget != null) {
            boolean hasReplacementFocus = hasVisibleFocusReplacement(byProp);
            boolean selectorGuardsFocusVisible = contextLabel.toLowerCase(Locale.ROOT).contains(":focus:not(:focus-visible)");
            if (!hasReplacementFocus && !selectorGuardsFocusVisible && !(stylesheetHasFocusVisible && contextLabel.toLowerCase(Locale.ROOT).contains(":focus") && !contextLabel.toLowerCase(Locale.ROOT).contains(":focus-visible"))) {
                String expected = safeSlice(fullSource, outlineTarget.declStart(), outlineTarget.declEnd());
                List<QuickFixPatch> fixes = new ArrayList<>();
                if (!isJsxStyle && expected != null) {
                    fixes.add(new QuickFixPatch(
                            "Replace with accessible focus outline (2px solid currentColor)",
                            outlineTarget.declStart(),
                            outlineTarget.declEnd(),
                            expected,
                            "outline: 2px solid currentColor; outline-offset: 2px"
                    ));
                }
                sink.emit(
                        BfsgRuleId.BFSG_OUTLINE_NONE,
                        BfsgSeverity.SERIOUS,
                        outlineTarget.declStart(),
                        outlineTarget.declEnd(),
                        "Focus outline removed (" + outlineTarget.property() + ": " + outlineTarget.value()
                                + ") without a visible replacement focus indicator.",
                        expected != null ? expected : outlineTarget.property() + ": " + outlineTarget.value(),
                        fixes
                );
            }
        }

        // Rule 14: BFSG-LOW-CONTRAST
        CssDeclaration colorDecl = byProp.get("color");
        CssDeclaration bgDecl = byProp.get("background-color");
        if (bgDecl == null) {
            bgDecl = byProp.get("background");
        }
        if (colorDecl != null && bgDecl != null) {
            ContrastMath.ParsedColor fg = ContrastMath.parseColorAlpha(colorDecl.value());
            ContrastMath.ParsedColor bg = bgDecl.property().equals("background")
                    ? ContrastMath.extractBackgroundColor(bgDecl.value())
                    : ContrastMath.parseColorAlpha(bgDecl.value());

            if (fg != null && bg != null && fg.isOpaque() && bg.isOpaque()) {
                Double fontSizePx = parseLengthPx(byProp.get("font-size"));
                String fontWeight = byProp.containsKey("font-weight") ? byProp.get("font-weight").value() : null;
                double required = ContrastMath.requiredContrast(fontSizePx, fontWeight);
                double ratio = ContrastMath.contrastRatio(fg.rgb(), bg.rgb());

                if (ratio + 1e-9 < required) {
                    ContrastMath.ContrastSuggestion suggestion = ContrastMath.suggestAaCompliantColor(fg.rgb(), bg.rgb(), required);
                    String expectedVal = safeSlice(fullSource, colorDecl.valueStart(), colorDecl.valueEnd());
                    List<QuickFixPatch> fixes = new ArrayList<>();
                    if (expectedVal != null) {
                        fixes.add(new QuickFixPatch(
                                "Replace color " + fg.rgb().toHex() + " with WCAG 2.2 AA compliant "
                                        + suggestion.hex() + " (" + ContrastMath.formatRatio(suggestion.achievedRatio())
                                        + " vs " + bg.rgb().toHex() + ")",
                                colorDecl.valueStart(),
                                colorDecl.valueEnd(),
                                expectedVal,
                                suggestion.hex()
                        ));
                    }
                    String snippet = safeSlice(fullSource, colorDecl.declStart(), colorDecl.declEnd());
                    sink.emit(
                            BfsgRuleId.BFSG_LOW_CONTRAST,
                            BfsgSeverity.SERIOUS,
                            colorDecl.declStart(),
                            colorDecl.declEnd(),
                            "Insufficient color contrast " + ContrastMath.formatRatio(ratio)
                                    + " (" + fg.rgb().toHex() + " on " + bg.rgb().toHex()
                                    + "); WCAG 2.2 AA requires at least " + ContrastMath.formatRatio(required)
                                    + ". Nearest AA color: " + suggestion.hex()
                                    + " (" + ContrastMath.formatRatio(suggestion.achievedRatio()) + ").",
                            snippet != null ? snippet : colorDecl.property() + ": " + colorDecl.value(),
                            fixes
                    );
                }
            }
        }

        // Rule 15: BFSG-TARGET-SIZE (WCAG 2.2 SC 2.5.8 Target Size Minimum 24x24px)
        if (isInteractive && !isSrOnly && !isHiddenOrVisuallyHidden(byProp)) {
            boolean borderBox = isBorderBox(byProp);
            double[] pad = parsePaddingPx(byProp); // [top, right, bottom, left]

            checkDimension(fullSource, byProp, "width", "min-width", borderBox ? 0.0 : (pad[1] + pad[3]), isJsxStyle, sink);
            checkDimension(fullSource, byProp, "height", "min-height", borderBox ? 0.0 : (pad[0] + pad[2]), isJsxStyle, sink);
        }
    }

    private static void checkDimension(
            String fullSource,
            Map<String, CssDeclaration> byProp,
            String dimProp,
            String minDimProp,
            double extraPaddingPx,
            boolean isJsxStyle,
            FindingSink sink
    ) {
        CssDeclaration dimDecl = byProp.get(dimProp);
        if (dimDecl == null) {
            return;
        }
        Double dimPx = parseLengthPx(dimDecl);
        if (dimPx == null || dimPx <= 1.0) {
            // Skip non-numeric values or 0px/1px sr-only clips
            return;
        }
        Double minDimPx = parseLengthPx(byProp.get(minDimProp));
        double effective = Math.max(dimPx, minDimPx != null ? minDimPx : 0.0) + extraPaddingPx;
        if (effective + 1e-9 < MIN_TARGET_SIZE_PX) {
            String expectedVal = safeSlice(fullSource, dimDecl.valueStart(), dimDecl.valueEnd());
            List<QuickFixPatch> fixes = new ArrayList<>();
            if (expectedVal != null) {
                fixes.add(new QuickFixPatch(
                        "Increase " + dimProp + " to 24px (WCAG 2.2 SC 2.5.8 minimum)",
                        dimDecl.valueStart(),
                        dimDecl.valueEnd(),
                        expectedVal,
                        isJsxStyle && isPlainNumber(expectedVal) ? "24" : "24px"
                ));
            }
            String snippet = safeSlice(fullSource, dimDecl.declStart(), dimDecl.declEnd());
            sink.emit(
                    BfsgRuleId.BFSG_TARGET_SIZE,
                    BfsgSeverity.SERIOUS,
                    dimDecl.declStart(),
                    dimDecl.declEnd(),
                    "Interactive control " + dimProp + " is " + formatPx(effective)
                            + " (< 24px WCAG 2.2 SC 2.5.8 Target Size Minimum).",
                    snippet != null ? snippet : dimDecl.property() + ": " + dimDecl.value(),
                    fixes
            );
        }
    }

    private static boolean isOutlineRemoved(String rawValue) {
        String v = stripImportant(rawValue).toLowerCase(Locale.ROOT);
        return v.equals("none") || v.equals("0") || v.equals("0px") || v.equals("0rem") || v.equals("0em");
    }

    private static boolean hasVisibleFocusReplacement(Map<String, CssDeclaration> byProp) {
        CssDeclaration boxShadow = byProp.get("box-shadow");
        if (boxShadow != null && !stripImportant(boxShadow.value()).equalsIgnoreCase("none")) {
            return true;
        }
        CssDeclaration border = byProp.get("border");
        if (border != null && !isOutlineRemoved(border.value())) {
            return true;
        }
        CssDeclaration borderColor = byProp.get("border-color");
        if (borderColor != null && !stripImportant(borderColor.value()).equalsIgnoreCase("transparent")) {
            return true;
        }
        return false;
    }

    private static boolean isHiddenOrVisuallyHidden(Map<String, CssDeclaration> byProp) {
        CssDeclaration display = byProp.get("display");
        if (display != null && stripImportant(display.value()).equalsIgnoreCase("none")) {
            return true;
        }
        CssDeclaration visibility = byProp.get("visibility");
        if (visibility != null && stripImportant(visibility.value()).equalsIgnoreCase("hidden")) {
            return true;
        }
        CssDeclaration clip = byProp.get("clip");
        return clip != null && clip.value().toLowerCase(Locale.ROOT).contains("rect(0");
    }

    private static boolean isBorderBox(Map<String, CssDeclaration> byProp) {
        CssDeclaration bs = byProp.get("box-sizing");
        return bs != null && stripImportant(bs.value()).equalsIgnoreCase("border-box");
    }

    private static double[] parsePaddingPx(Map<String, CssDeclaration> byProp) {
        double[] pad = new double[]{0.0, 0.0, 0.0, 0.0};
        CssDeclaration shorthand = byProp.get("padding");
        if (shorthand != null) {
            String[] parts = stripImportant(shorthand.value()).split("\\s+");
            double[] vals = new double[parts.length];
            boolean allOk = true;
            for (int i = 0; i < parts.length; i++) {
                Double parsed = parseLengthPxString(parts[i]);
                if (parsed == null) {
                    allOk = false;
                    break;
                }
                vals[i] = parsed;
            }
            if (allOk && vals.length == 1) {
                pad[0] = pad[1] = pad[2] = pad[3] = vals[0];
            } else if (allOk && vals.length == 2) {
                pad[0] = pad[2] = vals[0];
                pad[1] = pad[3] = vals[1];
            } else if (allOk && vals.length == 3) {
                pad[0] = vals[0];
                pad[1] = pad[3] = vals[1];
                pad[2] = vals[2];
            } else if (allOk && vals.length >= 4) {
                pad[0] = vals[0];
                pad[1] = vals[1];
                pad[2] = vals[2];
                pad[3] = vals[3];
            }
        }
        Double pt = parseLengthPx(byProp.get("padding-top"));
        Double pr = parseLengthPx(byProp.get("padding-right"));
        Double pb = parseLengthPx(byProp.get("padding-bottom"));
        Double pl = parseLengthPx(byProp.get("padding-left"));
        if (pt != null) pad[0] = pt;
        if (pr != null) pad[1] = pr;
        if (pb != null) pad[2] = pb;
        if (pl != null) pad[3] = pl;
        return pad;
    }

    private static Double parseLengthPx(CssDeclaration decl) {
        if (decl == null) {
            return null;
        }
        return parseLengthPxString(decl.value());
    }

    static Double parseLengthPxString(String raw) {
        if (raw == null) {
            return null;
        }
        String s = stripImportant(raw);
        if (isPlainNumber(s)) {
            return Double.parseDouble(s);
        }
        Matcher m = PX_OR_REM.matcher(s);
        if (!m.matches()) {
            return null;
        }
        double num = Double.parseDouble(m.group(1));
        String unit = m.group(2).toLowerCase(Locale.ROOT);
        return switch (unit) {
            case "px" -> num;
            case "rem" -> num * 16.0;
            case "pt" -> num * (96.0 / 72.0);
            default -> null;
        };
    }

    private static boolean isPlainNumber(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        boolean dot = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '.') {
                if (dot) return false;
                dot = true;
            } else if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private static String stripImportant(String raw) {
        String s = raw == null ? "" : raw.trim();
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.endsWith("!important")) {
            return s.substring(0, s.length() - "!important".length()).trim();
        }
        return s;
    }

    private static List<CssDeclaration> parseCssDeclarations(String rawBody, String maskedBody, int baseOffset) {
        List<CssDeclaration> list = new ArrayList<>();
        int len = maskedBody.length();
        int start = 0;
        while (start < len) {
            int semi = maskedBody.indexOf(';', start);
            int end = (semi >= 0) ? semi : len;
            int colon = maskedBody.indexOf(':', start);
            if (colon > start && colon < end) {
                int pStart = trimStart(maskedBody, start, colon);
                int pEnd = trimEnd(maskedBody, pStart, colon);
                int vStart = trimStart(maskedBody, colon + 1, end);
                int vEnd = trimEnd(maskedBody, vStart, end);
                if (pEnd > pStart && vEnd > vStart) {
                    String prop = rawBody.substring(pStart, pEnd).trim().toLowerCase(Locale.ROOT);
                    String val = rawBody.substring(vStart, vEnd).trim();
                    list.add(new CssDeclaration(
                            prop,
                            val,
                            baseOffset + pStart,
                            baseOffset + vEnd,
                            baseOffset + vStart,
                            baseOffset + vEnd
                    ));
                }
            }
            if (semi < 0) {
                break;
            }
            start = semi + 1;
        }
        return list;
    }

    private static List<CssDeclaration> parseJsxStyleEntries(String rawBody, int baseOffset) {
        List<CssDeclaration> list = new ArrayList<>();
        int len = rawBody.length();
        int i = 0;
        while (i < len) {
            int comma = findTopLevelComma(rawBody, i);
            int end = (comma >= 0) ? comma : len;
            int colon = rawBody.indexOf(':', i);
            if (colon > i && colon < end) {
                int pStart = trimStart(rawBody, i, colon);
                int pEnd = trimEnd(rawBody, pStart, colon);
                int vStart = trimStart(rawBody, colon + 1, end);
                int vEnd = trimEnd(rawBody, vStart, end);
                if (pEnd > pStart && vEnd > vStart) {
                    String rawProp = rawBody.substring(pStart, pEnd).trim();
                    if ((rawProp.startsWith("'") && rawProp.endsWith("'")) || (rawProp.startsWith("\"") && rawProp.endsWith("\""))) {
                        rawProp = rawProp.substring(1, rawProp.length() - 1);
                    }
                    String cssProp = camelToKebab(rawProp);
                    String rawVal = rawBody.substring(vStart, vEnd).trim();
                    int effectiveValStart = vStart;
                    int effectiveValEnd = vEnd;
                    if (rawVal.length() >= 2 && ((rawVal.startsWith("'") && rawVal.endsWith("'")) || (rawVal.startsWith("\"") && rawVal.endsWith("\"")))) {
                        rawVal = rawVal.substring(1, rawVal.length() - 1);
                        effectiveValStart = vStart + 1;
                        effectiveValEnd = vEnd - 1;
                    }
                    list.add(new CssDeclaration(
                            cssProp,
                            rawVal,
                            baseOffset + pStart,
                            baseOffset + vEnd,
                            baseOffset + effectiveValStart,
                            baseOffset + effectiveValEnd
                    ));
                }
            }
            if (comma < 0) {
                break;
            }
            i = comma + 1;
        }
        return list;
    }

    private static int findTopLevelComma(String s, int from) {
        char quote = 0;
        int paren = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == '\\' && i + 1 < s.length()) {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '\'' || c == '"' || c == '`') {
                quote = c;
            } else if (c == '(') {
                paren++;
            } else if (c == ')' && paren > 0) {
                paren--;
            } else if (c == ',' && paren == 0) {
                return i;
            }
        }
        return -1;
    }

    private static String camelToKebab(String prop) {
        StringBuilder sb = new StringBuilder(prop.length() + 4);
        for (int i = 0; i < prop.length(); i++) {
            char c = prop.charAt(i);
            if (Character.isUpperCase(c)) {
                sb.append('-').append(Character.toLowerCase(c));
            } else {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static String maskCssComments(String css) {
        char[] out = css.toCharArray();
        int i = 0;
        int n = out.length;
        while (i + 1 < n) {
            if (out[i] == '/' && out[i + 1] == '*') {
                out[i] = ' ';
                out[i + 1] = ' ';
                i += 2;
                while (i + 1 < n && !(out[i] == '*' && out[i + 1] == '/')) {
                    if (out[i] != '\n' && out[i] != '\r') {
                        out[i] = ' ';
                    }
                    i++;
                }
                if (i + 1 < n) {
                    out[i] = ' ';
                    out[i + 1] = ' ';
                    i += 2;
                }
            } else {
                i++;
            }
        }
        return new String(out);
    }

    private static int findMatchingBrace(String s, int openIdx) {
        int depth = 0;
        for (int i = openIdx; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int trimStart(String s, int start, int end) {
        int i = start;
        while (i < end && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    private static int trimEnd(String s, int start, int end) {
        int i = end;
        while (i > start && Character.isWhitespace(s.charAt(i - 1))) {
            i--;
        }
        return i;
    }

    private static String safeSlice(String fullSource, int start, int end) {
        if (fullSource == null || start < 0 || end < start || end > fullSource.length()) {
            return null;
        }
        return fullSource.substring(start, end);
    }

    private static String formatPx(double px) {
        if (Math.abs(px - Math.rint(px)) < 1e-6) {
            return ((int) Math.rint(px)) + "px";
        }
        return String.format(Locale.ROOT, "%.1fpx", px);
    }
}
