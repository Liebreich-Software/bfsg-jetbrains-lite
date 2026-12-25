package com.liebreich.bfsg.domain;

import com.liebreich.bfsg.domain.MarkupScanner.ParsedAttribute;
import com.liebreich.bfsg.domain.MarkupScanner.ParsedElement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Core deterministic BFSG / WCAG 2.2 AA / EN 301 549 static source analyzer.
 * <p>
 * Executes 100% locally in pure Java 21 with zero runtime dependencies and zero network egress.
 * Enforces all 16 rules across HTML, JSX/TSX, Vue, Svelte, Twig, Blade, PHP, ERB, Nunjucks,
 * Handlebars, FreeMarker, JSP, and CSS files.
 */
public final class BfsgAnalyzer {

    private static final Pattern VALID_BCP47 = Pattern.compile("^[a-zA-Z]{2,3}(?:-[a-zA-Z0-9]{2,8})*$");
    private static final Pattern FILENAME_ALT = Pattern.compile(
            "^(?:(?:img|dsc|pxl|screenshot|photo|image|bild|foto|pic|banner|icon|logo)[-_\\s]?\\d*\\.(?:jpe?g|png|gif|webp|svg|avif|bmp)|[^\\s]+\\.(?:jpe?g|png|gif|webp|svg|avif|bmp))$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Set<String> PLACEHOLDER_ALTS = Set.of(
            "image", "img", "photo", "picture", "bild", "foto", "graphic", "grafik", "placeholder", "untitled"
    );
    private static final Set<String> EXCLUDED_INPUT_TYPES = Set.of(
            "hidden", "submit", "button", "reset", "image"
    );
    private static final Set<String> INTERACTIVE_ROLES = Set.of(
            "button", "link", "menuitem", "menuitemcheckbox", "menuitemradio",
            "option", "tab", "switch", "checkbox", "radio", "treeitem"
    );

    /**
     * Valid non-deprecated WAI-ARIA 1.2/1.3 roles (aligned with BarrierPulse).
     * Note: {@code directory} is deprecated in WAI-ARIA 1.2 and explicitly flagged below.
     */
    public static final Set<String> VALID_ARIA_ROLES = Set.of(
            "alert", "alertdialog", "application", "article", "banner", "button", "caption",
            "cell", "checkbox", "code", "columnheader", "combobox", "complementary", "contentinfo",
            "definition", "deletion", "dialog", "document", "emphasis", "feed",
            "figure", "form", "generic", "grid", "gridcell", "group", "heading", "img",
            "insertion", "link", "list", "listbox", "listitem", "log", "main", "marquee",
            "math", "menu", "menubar", "menuitem", "menuitemcheckbox", "menuitemradio", "meter",
            "navigation", "none", "note", "option", "paragraph", "presentation", "progressbar",
            "radio", "radiogroup", "region", "row", "rowgroup", "rowheader", "scrollbar",
            "search", "searchbox", "separator", "slider", "spinbutton", "status", "strong",
            "subscript", "superscript", "switch", "tab", "table", "tablist", "tabpanel",
            "term", "textbox", "timer", "toolbar", "tooltip", "tree", "treegrid", "treeitem"
    );

    public static final Set<String> DEPRECATED_ARIA_ROLES = Set.of("directory");

    private static final Pattern STRIP_TAGS_RE = Pattern.compile("<[^>]+>");

    private BfsgAnalyzer() {
    }

    public static List<BfsgFinding> analyze(String filePath, String source) {
        if (filePath == null || source == null || source.isEmpty()) {
            return List.of();
        }
        LineIndex lineIndex = LineIndex.of(source);
        SuppressionIndex suppressions = SuppressionIndex.parse(source);
        List<BfsgFinding> findings = new ArrayList<>();

        CssScanner.FindingSink cssSink = (ruleId, severity, start, end, message, snippet, fixes) ->
                addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                        ruleId, severity, start, end, message, snippet, fixes);

        if (BfsgFileFilter.isCssOnlyFile(filePath)) {
            CssScanner.scanStylesheet(source, 0, source, cssSink);
            findings.sort(Comparator.comparingInt(BfsgFinding::startOffset));
            return findings;
        }

        boolean caseSensitiveComponents = BfsgFileFilter.isCaseSensitiveComponentFile(filePath);
        boolean isJsx = BfsgFileFilter.isJsxFile(filePath);
        MarkupScanner.ScanResult scan = MarkupScanner.scan(source);
        List<ParsedElement> elements = scan.elements();

        // Scan embedded <style> blocks
        for (MarkupScanner.StyleBlock styleBlock : scan.styleBlocks()) {
            CssScanner.scanStylesheet(source, styleBlock.contentStart(), styleBlock.cssText(), cssSink);
        }

        // Pre-index <label for="..."> / <label htmlFor="..."> targets & element children
        Set<String> labelForIds = new HashSet<>();
        Map<Integer, List<Integer>> childrenByParent = new HashMap<>();
        for (int idx = 0; idx < elements.size(); idx++) {
            ParsedElement el = elements.get(idx);
            if (el.parentIndex() >= 0) {
                childrenByParent.computeIfAbsent(el.parentIndex(), k -> new ArrayList<>()).add(idx);
            }
            if (isNativeTag(el, "label", caseSensitiveComponents)) {
                ParsedAttribute forAttr = el.attr("for");
                if (forAttr == null) {
                    forAttr = el.attr("htmlfor");
                }
                if (forAttr != null && !forAttr.value().isBlank()) {
                    labelForIds.add(forAttr.value().trim());
                }
            }
        }

        int lastHeadingLevel = 0;
        int h1Count = 0;

        for (int idx = 0; idx < elements.size(); idx++) {
            ParsedElement el = elements.get(idx);
            String tag = el.lowerTagName();

            // Skip PascalCase custom components in JSX/TSX/Vue/Svelte (e.g., <Button>, <Img>, <Input>)
            if (caseSensitiveComponents && !el.rawTagName().equals(tag)) {
                continue;
            }

            // Inline style CSS checks (BFSG-OUTLINE-NONE, BFSG-LOW-CONTRAST, BFSG-TARGET-SIZE)
            ParsedAttribute styleAttr = el.attr("style");
            if (styleAttr != null && styleAttr.hasValue()) {
                boolean interactiveElem = isInteractiveElement(el);
                if (styleAttr.dynamicExpression() && styleAttr.valueStart() < styleAttr.valueEnd()) {
                    String rawExpr = source.substring(styleAttr.valueStart(), styleAttr.valueEnd());
                    CssScanner.scanJsxStyleObject(source, styleAttr.valueStart(), rawExpr, interactiveElem, cssSink);
                } else if (!styleAttr.dynamicExpression()) {
                    CssScanner.scanInlineStyle(source, styleAttr.valueStart(), styleAttr.value(), interactiveElem, cssSink);
                }
            }

            // Rule 1: BFSG-IMG-ALT
            if (tag.equals("img") && !el.hasSpreadProps()) {
                checkImgAlt(el, filePath, source, lineIndex, suppressions, findings);
            }

            // Rule 2: BFSG-DOC-LANG
            if (tag.equals("html") && !el.hasSpreadProps()) {
                checkDocLang(el, filePath, source, lineIndex, suppressions, findings);
            }

            // Rule 3: BFSG-DOC-TITLE
            if (tag.equals("head")) {
                checkDocTitle(idx, el, elements, childrenByParent, filePath, source, lineIndex, suppressions, findings);
            }

            // Rule 4: BFSG-VIEWPORT-ZOOM
            if (tag.equals("meta")) {
                checkViewportZoom(el, filePath, source, lineIndex, suppressions, findings);
            }

            // Rule 5: BFSG-EMPTY-BUTTON
            if (tag.equals("button") && !el.hasSpreadProps()) {
                checkEmptyButton(idx, el, elements, childrenByParent, filePath, source, lineIndex, suppressions, findings);
            }

            // Rule 6: BFSG-EMPTY-LINK
            if (tag.equals("a") && !el.hasSpreadProps() && hasLinkHref(el)) {
                checkEmptyLink(idx, el, elements, childrenByParent, filePath, source, lineIndex, suppressions, findings);
            }

            // Rule 7: BFSG-CLICKABLE-DIV
            if ((tag.equals("div") || tag.equals("span")) && !el.hasSpreadProps()) {
                checkClickableDiv(el, isJsx, filePath, source, lineIndex, suppressions, findings);
            }

            // Rule 8: BFSG-POSITIVE-TABINDEX
            checkPositiveTabindex(el, isJsx, filePath, source, lineIndex, suppressions, findings);

            // Rule 9: BFSG-FORM-LABEL
            if ((tag.equals("input") || tag.equals("select") || tag.equals("textarea")) && !el.hasSpreadProps()) {
                checkFormLabel(el, elements, labelForIds, filePath, source, lineIndex, suppressions, findings);
            }

            // Rule 10: BFSG-HEADING-SKIP
            if (tag.length() == 2 && tag.charAt(0) == 'h' && tag.charAt(1) >= '1' && tag.charAt(1) <= '6') {
                int level = tag.charAt(1) - '0';
                if (level == 1) {
                    h1Count++;
                    if (h1Count > 1) {
                        addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                                BfsgRuleId.BFSG_HEADING_SKIP, BfsgSeverity.MODERATE,
                                el.openStart(), el.openEnd(),
                                "Multiple <h1> elements detected (#" + h1Count + "). Use a single primary <h1> per page/view.",
                                snippet(source, el.openStart(), el.openEnd()),
                                List.of());
                    }
                }
                if (lastHeadingLevel > 0 && level > lastHeadingLevel + 1) {
                    addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                            BfsgRuleId.BFSG_HEADING_SKIP, BfsgSeverity.MODERATE,
                            el.openStart(), el.openEnd(),
                            "Heading level skipped: <h" + lastHeadingLevel + "> followed by <h" + level
                                    + "> (expected <h" + (lastHeadingLevel + 1) + "> or shallower).",
                            snippet(source, el.openStart(), el.openEnd()),
                            List.of());
                }
                lastHeadingLevel = level;
            }

            // Rule 11: BFSG-IFRAME-TITLE
            if (tag.equals("iframe") && !el.hasSpreadProps()) {
                checkIframeTitle(el, filePath, source, lineIndex, suppressions, findings);
            }

            // Rule 12: BFSG-AUTOPLAY-MEDIA
            if ((tag.equals("video") || tag.equals("audio")) && !el.hasSpreadProps()) {
                checkAutoplayMedia(el, filePath, source, lineIndex, suppressions, findings);
            }

            // Rule 16: BFSG-ARIA-INVALID-ROLE (invalid/deprecated role OR aria-hidden="true" on focusable)
            checkAriaRoleAndHidden(el, filePath, source, lineIndex, suppressions, findings);
        }

        findings.sort(Comparator.comparingInt(BfsgFinding::startOffset));
        return findings;
    }

    private static void checkImgAlt(
            ParsedElement el, String filePath, String source, LineIndex lineIndex,
            SuppressionIndex suppressions, List<BfsgFinding> findings
    ) {
        ParsedAttribute alt = el.attr("alt");
        if (alt == null) {
            // Also accept Vue/Svelte dynamic bindings (:alt, v-bind:alt)
            if (el.hasAttr(":alt") || el.hasAttr("v-bind:alt")) {
                return;
            }
            List<QuickFixPatch> fixes = new ArrayList<>();
            QuickFixPatch descFix = insertAttributeBeforeTagClose(source, el, " alt=\"TODO: Bild beschreiben\"", "Add descriptive alt attribute");
            QuickFixPatch decoFix = insertAttributeBeforeTagClose(source, el, " alt=\"\"", "Mark image as decorative with alt=\"\"");
            if (descFix != null) fixes.add(descFix);
            if (decoFix != null) fixes.add(decoFix);

            addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                    BfsgRuleId.BFSG_IMG_ALT, BfsgSeverity.CRITICAL,
                    el.openStart(), el.openEnd(),
                    "<img> is missing an alt attribute. Provide descriptive alt text or explicit alt=\"\" if decorative.",
                    snippet(source, el.openStart(), el.openEnd()),
                    fixes);
            return;
        }
        if (alt.dynamicExpression()) {
            return;
        }
        String val = alt.value().trim();
        // Explicit alt="" is VALID for decorative images under WCAG 1.1.1!
        if (val.isEmpty()) {
            return;
        }
        if (FILENAME_ALT.matcher(val).matches() || PLACEHOLDER_ALTS.contains(val.toLowerCase(Locale.ROOT))) {
            addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                    BfsgRuleId.BFSG_IMG_ALT, BfsgSeverity.SERIOUS,
                    alt.attrStart(), alt.attrEnd(),
                    "Suspicious filename or placeholder alt text (\"" + val
                            + "\"). Replace with a meaningful description or alt=\"\" if decorative.",
                    snippet(source, el.openStart(), el.openEnd()),
                    List.of());
        }
    }

    private static void checkDocLang(
            ParsedElement el, String filePath, String source, LineIndex lineIndex,
            SuppressionIndex suppressions, List<BfsgFinding> findings
    ) {
        ParsedAttribute lang = el.attr("lang");
        if (lang == null && (el.hasAttr(":lang") || el.hasAttr("v-bind:lang"))) {
            return;
        }
        if (lang == null) {
            QuickFixPatch fix = insertAttributeBeforeTagClose(source, el, " lang=\"de\"", "Add lang=\"de\" to <html>");
            addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                    BfsgRuleId.BFSG_DOC_LANG, BfsgSeverity.SERIOUS,
                    el.openStart(), el.openEnd(),
                    "<html> element is missing a BCP-47 lang attribute (e.g. lang=\"de\" or lang=\"en\").",
                    snippet(source, el.openStart(), el.openEnd()),
                    fix != null ? List.of(fix) : List.of());
            return;
        }
        if (lang.dynamicExpression()) {
            return;
        }
        String val = lang.value().trim();
        if (!isValidBcp47(val)) {
            String expected = source.substring(lang.attrStart(), lang.attrEnd());
            QuickFixPatch fix = new QuickFixPatch(
                    "Replace invalid lang with lang=\"de\"",
                    lang.attrStart(), lang.attrEnd(), expected, "lang=\"de\""
            );
            addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                    BfsgRuleId.BFSG_DOC_LANG, BfsgSeverity.SERIOUS,
                    lang.attrStart(), lang.attrEnd(),
                    "Invalid BCP-47 lang attribute value (\"" + val + "\") on <html>.",
                    snippet(source, el.openStart(), el.openEnd()),
                    List.of(fix));
        }
    }

    private static void checkDocTitle(
            int headIdx, ParsedElement headEl, List<ParsedElement> elements,
            Map<Integer, List<Integer>> childrenByParent,
            String filePath, String source, LineIndex lineIndex,
            SuppressionIndex suppressions, List<BfsgFinding> findings
    ) {
        List<Integer> descendants = collectDescendantIndices(headIdx, childrenByParent);
        ParsedElement titleEl = null;
        for (int dIdx : descendants) {
            ParsedElement child = elements.get(dIdx);
            if (child.lowerTagName().equals("title")) {
                titleEl = child;
                break;
            }
        }
        if (titleEl == null) {
            String expected = source.substring(headEl.openStart(), headEl.openEnd());
            QuickFixPatch fix = new QuickFixPatch(
                    "Insert <title> element inside <head>",
                    headEl.openStart(), headEl.openEnd(), expected,
                    expected + "\n  <title>TODO: Seitentitel</title>"
            );
            addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                    BfsgRuleId.BFSG_DOC_TITLE, BfsgSeverity.SERIOUS,
                    headEl.openStart(), headEl.openEnd(),
                    "HTML <head> is missing a <title> element.",
                    snippet(source, headEl.openStart(), headEl.openEnd()),
                    List.of(fix));
            return;
        }
        String inner = source.substring(titleEl.innerStart(), titleEl.innerEnd()).trim();
        if (inner.isEmpty()) {
            String expected = source.substring(titleEl.openStart(), titleEl.closeEnd());
            QuickFixPatch fix = new QuickFixPatch(
                    "Populate empty <title> element",
                    titleEl.openStart(), titleEl.closeEnd(), expected,
                    "<title>TODO: Seitentitel</title>"
            );
            addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                    BfsgRuleId.BFSG_DOC_TITLE, BfsgSeverity.SERIOUS,
                    titleEl.openStart(), titleEl.closeEnd(),
                    "HTML <title> element is empty. Provide a descriptive page title.",
                    snippet(source, titleEl.openStart(), titleEl.closeEnd()),
                    List.of(fix));
        }
    }

    private static void checkViewportZoom(
            ParsedElement el, String filePath, String source, LineIndex lineIndex,
            SuppressionIndex suppressions, List<BfsgFinding> findings
    ) {
        String name = el.attrValue("name");
        if (name == null || !name.trim().equalsIgnoreCase("viewport")) {
            return;
        }
        ParsedAttribute content = el.attr("content");
        if (content == null || content.dynamicExpression()) {
            return;
        }
        String raw = content.value();
        String[] parts = raw.split(",");
        boolean blocksZoom = false;
        List<String> cleaned = new ArrayList<>();
        StringBuilder reason = new StringBuilder();

        for (String part : parts) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int eq = trimmed.indexOf('=');
            if (eq > 0) {
                String k = trimmed.substring(0, eq).trim().toLowerCase(Locale.ROOT);
                String v = trimmed.substring(eq + 1).trim().toLowerCase(Locale.ROOT);
                if (k.equals("user-scalable") && (v.equals("no") || v.equals("0") || v.equals("false"))) {
                    blocksZoom = true;
                    reason.append("user-scalable=").append(v);
                    continue;
                }
                if (k.equals("maximum-scale")) {
                    try {
                        double maxScale = Double.parseDouble(v);
                        if (maxScale < 2.0) {
                            blocksZoom = true;
                            if (!reason.isEmpty()) reason.append(", ");
                            reason.append("maximum-scale=").append(v);
                            continue;
                        }
                    } catch (NumberFormatException ignored) {
                        // ignore unparsable custom token
                    }
                }
            }
            cleaned.add(trimmed);
        }

        if (blocksZoom) {
            String fixedContent = cleaned.isEmpty() ? "width=device-width, initial-scale=1" : String.join(", ", cleaned);
            String expected = source.substring(content.valueStart(), content.valueEnd());
            QuickFixPatch fix = new QuickFixPatch(
                    "Remove zoom restriction (" + reason + ") from viewport meta",
                    content.valueStart(), content.valueEnd(), expected, fixedContent
            );
            addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                    BfsgRuleId.BFSG_VIEWPORT_ZOOM, BfsgSeverity.CRITICAL,
                    el.openStart(), el.openEnd(),
                    "<meta name=\"viewport\"> blocks user zoom (" + reason + "). Users must be able to zoom at least 200%.",
                    snippet(source, el.openStart(), el.openEnd()),
                    List.of(fix));
        }
    }

    private static void checkEmptyButton(
            int elemIdx, ParsedElement el, List<ParsedElement> elements,
            Map<Integer, List<Integer>> childrenByParent,
            String filePath, String source, LineIndex lineIndex,
            SuppressionIndex suppressions, List<BfsgFinding> findings
    ) {
        if (hasAccessibleName(elemIdx, el, elements, childrenByParent, source)) {
            return;
        }
        QuickFixPatch fix = insertAttributeBeforeTagClose(source, el, " aria-label=\"TODO: Aktion beschreiben\"", "Add aria-label to <button>");
        addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                BfsgRuleId.BFSG_EMPTY_BUTTON, BfsgSeverity.CRITICAL,
                el.openStart(), el.openEnd(),
                "<button> has no accessible name (add visible text, aria-label, aria-labelledby, or inner <img alt=\"...\">).",
                snippet(source, el.openStart(), el.closeEnd()),
                fix != null ? List.of(fix) : List.of());
    }

    private static void checkEmptyLink(
            int elemIdx, ParsedElement el, List<ParsedElement> elements,
            Map<Integer, List<Integer>> childrenByParent,
            String filePath, String source, LineIndex lineIndex,
            SuppressionIndex suppressions, List<BfsgFinding> findings
    ) {
        if (hasAccessibleName(elemIdx, el, elements, childrenByParent, source)) {
            return;
        }
        QuickFixPatch fix = insertAttributeBeforeTagClose(source, el, " aria-label=\"TODO: Linkziel beschreiben\"", "Add aria-label to <a>");
        addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                BfsgRuleId.BFSG_EMPTY_LINK, BfsgSeverity.CRITICAL,
                el.openStart(), el.openEnd(),
                "<a href=...> has no accessible name (icon-only links require aria-label, aria-labelledby, or visible/sr-only text).",
                snippet(source, el.openStart(), el.closeEnd()),
                fix != null ? List.of(fix) : List.of());
    }

    private static void checkClickableDiv(
            ParsedElement el, boolean isJsx, String filePath, String source, LineIndex lineIndex,
            SuppressionIndex suppressions, List<BfsgFinding> findings
    ) {
        boolean hasClick = el.hasAttr("onclick")
                || el.hasAttr("@click")
                || el.hasAttr("v-on:click")
                || el.hasAttr("on:click");
        if (!hasClick) {
            return;
        }
        String role = el.attrValue("role");
        boolean hasInteractiveRole = role != null && INTERACTIVE_ROLES.contains(role.trim().toLowerCase(Locale.ROOT));
        ParsedAttribute tabIndex = el.attr("tabindex");
        boolean hasKeyboardTabindex = tabIndex != null
                && (tabIndex.dynamicExpression() || "0".equals(tabIndex.value().trim()));

        if (hasInteractiveRole && hasKeyboardTabindex) {
            return;
        }

        StringBuilder insert = new StringBuilder();
        if (!hasInteractiveRole) {
            insert.append(" role=\"button\"");
        }
        if (!hasKeyboardTabindex) {
            insert.append(isJsx ? " tabIndex={0}" : " tabindex=\"0\"");
        }
        QuickFixPatch fix = insertAttributeBeforeTagClose(
                source, el, insert.toString(),
                "Add keyboard semantics (" + insert.toString().trim() + ")"
        );
        addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                BfsgRuleId.BFSG_CLICKABLE_DIV, BfsgSeverity.SERIOUS,
                el.openStart(), el.openEnd(),
                "Clickable <" + el.rawTagName() + "> lacks keyboard semantics (requires role=\"button\" and tabindex=\"0\", or use native <button>).",
                snippet(source, el.openStart(), el.openEnd()),
                fix != null ? List.of(fix) : List.of());
    }

    private static void checkPositiveTabindex(
            ParsedElement el, boolean isJsx, String filePath, String source, LineIndex lineIndex,
            SuppressionIndex suppressions, List<BfsgFinding> findings
    ) {
        ParsedAttribute tab = el.attr("tabindex");
        if (tab == null || !tab.hasValue()) {
            return;
        }
        String val = tab.value().trim();
        Integer numeric = parseIntegerOrNull(val);
        if (numeric != null && numeric > 0) {
            String expected = source.substring(tab.attrStart(), tab.attrEnd());
            String replacement = isJsx ? "tabIndex={0}" : "tabindex=\"0\"";
            QuickFixPatch fix = new QuickFixPatch(
                    "Replace positive " + expected + " with " + replacement,
                    tab.attrStart(), tab.attrEnd(), expected, replacement
            );
            addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                    BfsgRuleId.BFSG_POSITIVE_TABINDEX, BfsgSeverity.SERIOUS,
                    tab.attrStart(), tab.attrEnd(),
                    "Positive tabindex=" + numeric + " disrupts natural keyboard focus order. Use 0 or logical DOM order.",
                    snippet(source, el.openStart(), el.openEnd()),
                    List.of(fix));
        }
    }

    private static void checkFormLabel(
            ParsedElement el, List<ParsedElement> elements, Set<String> labelForIds,
            String filePath, String source, LineIndex lineIndex,
            SuppressionIndex suppressions, List<BfsgFinding> findings
    ) {
        if (el.lowerTagName().equals("input")) {
            String type = el.attrValue("type");
            if (type != null && EXCLUDED_INPUT_TYPES.contains(type.trim().toLowerCase(Locale.ROOT))) {
                return;
            }
        }
        // Check aria-label, aria-labelledby, title (including dynamic bindings)
        if (hasNonEmptyOrDynamicAttr(el, "aria-label")
                || hasNonEmptyOrDynamicAttr(el, ":aria-label")
                || hasNonEmptyOrDynamicAttr(el, "aria-labelledby")
                || hasNonEmptyOrDynamicAttr(el, ":aria-labelledby")
                || hasNonEmptyOrDynamicAttr(el, "title")) {
            return;
        }
        // Check associated <label for="id"> / <label htmlFor="id">
        ParsedAttribute idAttr = el.attr("id");
        if (idAttr != null && !idAttr.value().isBlank()) {
            if (idAttr.dynamicExpression() || labelForIds.contains(idAttr.value().trim())) {
                return;
            }
        }
        // Check wrapping ancestor <label>
        int parentIdx = el.parentIndex();
        while (parentIdx >= 0) {
            ParsedElement ancestor = elements.get(parentIdx);
            if (ancestor.lowerTagName().equals("label")) {
                return;
            }
            parentIdx = ancestor.parentIndex();
        }

        boolean hasPlaceholderOnly = hasNonEmptyOrDynamicAttr(el, "placeholder");
        String detail = hasPlaceholderOnly
                ? "<" + el.lowerTagName() + "> relies on placeholder only; placeholder is NOT an accessible label. Add <label for=\"...\"> or aria-label."
                : "<" + el.lowerTagName() + "> is missing an accessible label (<label for=\"...\">, wrapping <label>, aria-label, or aria-labelledby).";
        QuickFixPatch fix = insertAttributeBeforeTagClose(source, el, " aria-label=\"TODO: Feldname\"", "Add aria-label to <" + el.lowerTagName() + ">");
        addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                BfsgRuleId.BFSG_FORM_LABEL, BfsgSeverity.CRITICAL,
                el.openStart(), el.openEnd(),
                detail,
                snippet(source, el.openStart(), el.openEnd()),
                fix != null ? List.of(fix) : List.of());
    }

    private static void checkIframeTitle(
            ParsedElement el, String filePath, String source, LineIndex lineIndex,
            SuppressionIndex suppressions, List<BfsgFinding> findings
    ) {
        if (isAriaHiddenTrue(el)) {
            return;
        }
        if (hasNonEmptyOrDynamicAttr(el, "title")
                || hasNonEmptyOrDynamicAttr(el, ":title")
                || hasNonEmptyOrDynamicAttr(el, "aria-label")
                || hasNonEmptyOrDynamicAttr(el, "aria-labelledby")) {
            return;
        }
        QuickFixPatch fix = insertAttributeBeforeTagClose(source, el, " title=\"TODO: Eingebetteter Inhalt\"", "Add title attribute to <iframe>");
        addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                BfsgRuleId.BFSG_IFRAME_TITLE, BfsgSeverity.SERIOUS,
                el.openStart(), el.openEnd(),
                "<iframe> is missing a non-empty title attribute for screen-reader navigation.",
                snippet(source, el.openStart(), el.openEnd()),
                fix != null ? List.of(fix) : List.of());
    }

    private static void checkAutoplayMedia(
            ParsedElement el, String filePath, String source, LineIndex lineIndex,
            SuppressionIndex suppressions, List<BfsgFinding> findings
    ) {
        ParsedAttribute autoplay = el.attr("autoplay");
        if (autoplay == null) {
            return;
        }
        if (autoplay.hasValue()) {
            String v = autoplay.value().trim().toLowerCase(Locale.ROOT);
            if (v.equals("false") || v.equals("0")) {
                return;
            }
        }
        ParsedAttribute muted = el.attr("muted");
        boolean isMuted = false;
        if (muted != null) {
            if (!muted.hasValue()) {
                isMuted = true;
            } else {
                String mv = muted.value().trim().toLowerCase(Locale.ROOT);
                isMuted = !mv.equals("false") && !mv.equals("0");
            }
        }
        if (isMuted) {
            return;
        }
        QuickFixPatch fix = insertAttributeBeforeTagClose(source, el, " muted", "Add muted attribute to autoplaying <" + el.lowerTagName() + ">");
        addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                BfsgRuleId.BFSG_AUTOPLAY_MEDIA, BfsgSeverity.SERIOUS,
                el.openStart(), el.openEnd(),
                "<" + el.lowerTagName() + "> uses autoplay without muted, violating WCAG 2.2 SC 1.4.2 Audio Control.",
                snippet(source, el.openStart(), el.openEnd()),
                fix != null ? List.of(fix) : List.of());
    }

    private static void checkAriaRoleAndHidden(
            ParsedElement el, String filePath, String source, LineIndex lineIndex,
            SuppressionIndex suppressions, List<BfsgFinding> findings
    ) {
        // 1. Validate ARIA role attribute
        ParsedAttribute roleAttr = el.attr("role");
        if (roleAttr != null && roleAttr.hasValue() && !roleAttr.dynamicExpression()) {
            String rawRole = roleAttr.value().trim();
            if (!rawRole.isEmpty()) {
                for (String token : rawRole.split("\\s+")) {
                    String lower = token.toLowerCase(Locale.ROOT);
                    if (DEPRECATED_ARIA_ROLES.contains(lower)) {
                        addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                                BfsgRuleId.BFSG_ARIA_INVALID_ROLE, BfsgSeverity.SERIOUS,
                                roleAttr.attrStart(), roleAttr.attrEnd(),
                                "Deprecated WAI-ARIA role \"" + token + "\". Use a supported ARIA 1.2 role or native HTML.",
                                snippet(source, el.openStart(), el.openEnd()),
                                List.of());
                        break;
                    }
                    if (!VALID_ARIA_ROLES.contains(lower)) {
                        addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                                BfsgRuleId.BFSG_ARIA_INVALID_ROLE, BfsgSeverity.SERIOUS,
                                roleAttr.attrStart(), roleAttr.attrEnd(),
                                "Invalid WAI-ARIA role \"" + token + "\" is not defined in WAI-ARIA 1.2/1.3.",
                                snippet(source, el.openStart(), el.openEnd()),
                                List.of());
                        break;
                    }
                }
            }
        }

        // 2. Check aria-hidden="true" on focusable interactive elements
        if (isAriaHiddenTrue(el) && isFocusableElement(el)) {
            ParsedAttribute hiddenAttr = el.attr("aria-hidden");
            List<QuickFixPatch> fixes = new ArrayList<>();
            if (hiddenAttr != null) {
                int removeStart = hiddenAttr.attrStart();
                if (removeStart > el.openStart() && source.charAt(removeStart - 1) == ' ') {
                    removeStart--;
                }
                String expected = source.substring(removeStart, hiddenAttr.attrEnd());
                fixes.add(new QuickFixPatch(
                        "Remove aria-hidden=\"true\" from focusable <" + el.lowerTagName() + ">",
                        removeStart, hiddenAttr.attrEnd(), expected, ""
                ));
            }
            addIfNotSuppressed(findings, filePath, source, lineIndex, suppressions,
                    BfsgRuleId.BFSG_ARIA_INVALID_ROLE, BfsgSeverity.CRITICAL,
                    hiddenAttr != null ? hiddenAttr.attrStart() : el.openStart(),
                    hiddenAttr != null ? hiddenAttr.attrEnd() : el.openEnd(),
                    "aria-hidden=\"true\" on focusable <" + el.lowerTagName()
                            + "> creates a hidden focus stop for keyboard and screen-reader users.",
                    snippet(source, el.openStart(), el.openEnd()),
                    fixes);
        }
    }

    private static boolean hasAccessibleName(
            int elemIdx, ParsedElement el, List<ParsedElement> elements,
            Map<Integer, List<Integer>> childrenByParent, String source
    ) {
        if (hasNonEmptyOrDynamicAttr(el, "aria-label")
                || hasNonEmptyOrDynamicAttr(el, ":aria-label")
                || hasNonEmptyOrDynamicAttr(el, "aria-labelledby")
                || hasNonEmptyOrDynamicAttr(el, ":aria-labelledby")
                || hasNonEmptyOrDynamicAttr(el, "title")
                || hasNonEmptyOrDynamicAttr(el, "v-text")
                || hasNonEmptyOrDynamicAttr(el, "v-html")) {
            return true;
        }
        // Check inner text / expressions (strip nested tags first)
        String inner = source.substring(el.innerStart(), el.innerEnd());
        String textOnly = STRIP_TAGS_RE.matcher(inner).replaceAll("").trim();
        if (!textOnly.isEmpty()) {
            return true;
        }
        // Check descendant <img alt="non-empty">, <svg aria-label="...">, <svg><title>..., or nested custom component <IconText />
        List<Integer> descendants = collectDescendantIndices(elemIdx, childrenByParent);
        for (int dIdx : descendants) {
            ParsedElement d = elements.get(dIdx);
            if (d.lowerTagName().equals("img")) {
                ParsedAttribute alt = d.attr("alt");
                if (alt != null && (alt.dynamicExpression() || !alt.value().trim().isEmpty())) {
                    return true;
                }
            }
            if (d.lowerTagName().equals("svg")) {
                if (hasNonEmptyOrDynamicAttr(d, "aria-label") || hasNonEmptyOrDynamicAttr(d, "aria-labelledby")) {
                    return true;
                }
            }
            if (d.lowerTagName().equals("title")) {
                String t = source.substring(d.innerStart(), d.innerEnd()).trim();
                if (!t.isEmpty()) {
                    return true;
                }
            }
            if (hasNonEmptyOrDynamicAttr(d, "aria-label") && !isAriaHiddenTrue(d)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isInteractiveElement(ParsedElement el) {
        String tag = el.lowerTagName();
        if (tag.equals("button") || tag.equals("a") || tag.equals("select") || tag.equals("textarea")) {
            return true;
        }
        if (tag.equals("input")) {
            String type = el.attrValue("type");
            return type == null || !type.trim().equalsIgnoreCase("hidden");
        }
        String role = el.attrValue("role");
        return role != null && INTERACTIVE_ROLES.contains(role.trim().toLowerCase(Locale.ROOT));
    }

    private static boolean isFocusableElement(ParsedElement el) {
        // Explicit tabindex="-1" removes element from sequential keyboard focus
        ParsedAttribute tab = el.attr("tabindex");
        if (tab != null && tab.hasValue()) {
            Integer v = parseIntegerOrNull(tab.value().trim());
            if (v != null) {
                return v >= 0;
            }
        }
        String tag = el.lowerTagName();
        if (tag.equals("input")) {
            String type = el.attrValue("type");
            if (type != null && type.trim().equalsIgnoreCase("hidden")) {
                return false;
            }
            return !el.hasAttr("disabled");
        }
        if (tag.equals("button") || tag.equals("select") || tag.equals("textarea")) {
            return !el.hasAttr("disabled");
        }
        if (tag.equals("a") || tag.equals("area")) {
            return hasLinkHref(el);
        }
        return false;
    }

    private static boolean hasLinkHref(ParsedElement el) {
        return el.hasAttr("href") || el.hasAttr(":href") || el.hasAttr("v-bind:href");
    }

    private static boolean isAriaHiddenTrue(ParsedElement el) {
        ParsedAttribute attr = el.attr("aria-hidden");
        if (attr == null) {
            return false;
        }
        if (!attr.hasValue()) {
            return true;
        }
        String v = attr.value().trim().toLowerCase(Locale.ROOT);
        return v.equals("true") || v.equals("1");
    }

    private static boolean hasNonEmptyOrDynamicAttr(ParsedElement el, String lowerAttrName) {
        ParsedAttribute attr = el.attr(lowerAttrName);
        if (attr == null || !attr.hasValue()) {
            return false;
        }
        return attr.dynamicExpression() || !attr.value().trim().isEmpty();
    }

    private static boolean isNativeTag(ParsedElement el, String expectedLower, boolean caseSensitive) {
        return el.lowerTagName().equals(expectedLower)
                && (!caseSensitive || el.rawTagName().equals(expectedLower));
    }

    private static boolean isValidBcp47(String value) {
        if (value == null || value.isEmpty() || value.length() > 35) {
            return false;
        }
        if (!VALID_BCP47.matcher(value).matches()) {
            return false;
        }
        int dash = value.indexOf('-');
        String primary = (dash >= 0 ? value.substring(0, dash) : value).toLowerCase(Locale.ROOT);
        return !primary.equals("xx") && !primary.equals("zz");
    }

    private static Integer parseIntegerOrNull(String s) {
        if (s == null || s.isEmpty()) {
            return null;
        }
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static List<Integer> collectDescendantIndices(int rootIdx, Map<Integer, List<Integer>> childrenByParent) {
        List<Integer> out = new ArrayList<>();
        List<Integer> queue = new ArrayList<>();
        queue.add(rootIdx);
        for (int i = 0; i < queue.size(); i++) {
            int curr = queue.get(i);
            List<Integer> kids = childrenByParent.get(curr);
            if (kids != null) {
                for (int k : kids) {
                    out.add(k);
                    queue.add(k);
                }
            }
        }
        return out;
    }

    private static QuickFixPatch insertAttributeBeforeTagClose(
            String source, ParsedElement el, String attrInsertion, String description
    ) {
        int end = el.openEnd();
        if (end <= el.openStart() || end > source.length()) {
            return null;
        }
        int closeTokenStart = (el.selfClosing() && end >= 2 && source.charAt(end - 2) == '/')
                ? end - 2
                : end - 1;
        String closeToken = source.substring(closeTokenStart, end);
        // Preserve spacing before "/>" if present
        String replacement = attrInsertion + (closeToken.equals("/>") && !attrInsertion.endsWith(" ") ? " " : "") + closeToken;
        return new QuickFixPatch(description, closeTokenStart, end, closeToken, replacement);
    }

    private static String snippet(String source, int start, int end) {
        int safeStart = Math.max(0, Math.min(start, source.length()));
        int safeEnd = Math.max(safeStart, Math.min(end, source.length()));
        String raw = source.substring(safeStart, safeEnd).replace('\r', ' ').replace('\n', ' ').trim();
        return raw.length() > 160 ? raw.substring(0, 157) + "..." : raw;
    }

    private static void addIfNotSuppressed(
            List<BfsgFinding> findings,
            String filePath,
            String source,
            LineIndex lineIndex,
            SuppressionIndex suppressions,
            BfsgRuleId ruleId,
            BfsgSeverity severity,
            int startOffset,
            int endOffset,
            String message,
            String snippet,
            List<QuickFixPatch> fixes
    ) {
        int safeStart = Math.max(0, Math.min(startOffset, source.length()));
        int safeEnd = Math.max(safeStart, Math.min(endOffset, source.length()));
        int line = lineIndex.lineNumber(safeStart);
        if (suppressions.isSuppressed(line, ruleId)) {
            return;
        }
        int col = lineIndex.columnNumber(safeStart, line);
        findings.add(new BfsgFinding(
                ruleId,
                severity,
                filePath,
                safeStart,
                safeEnd,
                line,
                col,
                message,
                snippet,
                ruleId.remediation(),
                fixes
        ));
    }

    private static final class LineIndex {
        private final int[] lineStarts;

        private LineIndex(int[] lineStarts) {
            this.lineStarts = lineStarts;
        }

        static LineIndex of(String text) {
            int count = 1;
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) == '\n') {
                    count++;
                }
            }
            int[] starts = new int[count];
            starts[0] = 0;
            int idx = 1;
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) == '\n') {
                    starts[idx++] = i + 1;
                }
            }
            return new LineIndex(starts);
        }

        int lineNumber(int offset) {
            int lo = 0;
            int hi = lineStarts.length - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (lineStarts[mid] <= offset) {
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            return Math.max(1, hi + 1);
        }

        int columnNumber(int offset, int lineNumber) {
            int start = lineStarts[Math.max(0, lineNumber - 1)];
            return Math.max(1, offset - start + 1);
        }
    }
}
