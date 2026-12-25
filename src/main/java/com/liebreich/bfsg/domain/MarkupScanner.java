package com.liebreich.bfsg.domain;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic, offset-exact markup tokenizer for HTML, JSX/TSX, Vue SFC, Svelte, Twig, Blade,
 * PHP, ERB, Nunjucks, Handlebars, FreeMarker, and JSP templates.
 * <p>
 * Handles HTML comments, JSX comments, {@code <script>} bodies, {@code <style>} blocks,
 * nested JSX {@code {expression}} attribute values (including arrow functions {@code =>}),
 * JSX spread props ({@code {...props}}), and parent/child nesting for label &amp; content checks.
 */
public final class MarkupScanner {

    private MarkupScanner() {
    }

    public record ParsedAttribute(
            String name,
            String lowerName,
            String value,
            boolean hasValue,
            boolean dynamicExpression,
            int attrStart,
            int attrEnd,
            int valueStart,
            int valueEnd
    ) {
    }

    public record ParsedElement(
            String rawTagName,
            String lowerTagName,
            int openStart,
            int openEnd,
            int innerStart,
            int innerEnd,
            int closeEnd,
            boolean selfClosing,
            boolean hasSpreadProps,
            int parentIndex,
            List<ParsedAttribute> attributes,
            Map<String, ParsedAttribute> attrByLowerName
    ) {
        public ParsedAttribute attr(String lowerName) {
            return attrByLowerName.get(lowerName);
        }

        public boolean hasAttr(String lowerName) {
            return attrByLowerName.containsKey(lowerName);
        }

        public String attrValue(String lowerName) {
            ParsedAttribute a = attrByLowerName.get(lowerName);
            return a != null ? a.value() : null;
        }
    }

    public record StyleBlock(int contentStart, int contentEnd, String cssText) {
    }

    public record ScanResult(List<ParsedElement> elements, List<StyleBlock> styleBlocks) {
    }

    private static final java.util.Set<String> VOID_TAGS = java.util.Set.of(
            "area", "base", "br", "col", "embed", "hr", "img", "input",
            "link", "meta", "param", "source", "track", "wbr"
    );

    private static final class MutableElement {
        final int index;
        final String rawTagName;
        final String lowerTagName;
        final int openStart;
        final int openEnd;
        int innerStart;
        int innerEnd;
        int closeEnd;
        final boolean selfClosing;
        final boolean hasSpreadProps;
        final int parentIndex;
        final List<ParsedAttribute> attributes;
        final Map<String, ParsedAttribute> attrMap;

        MutableElement(
                int index,
                String rawTagName,
                String lowerTagName,
                int openStart,
                int openEnd,
                boolean selfClosing,
                boolean hasSpreadProps,
                int parentIndex,
                List<ParsedAttribute> attributes
        ) {
            this.index = index;
            this.rawTagName = rawTagName;
            this.lowerTagName = lowerTagName;
            this.openStart = openStart;
            this.openEnd = openEnd;
            this.innerStart = openEnd;
            this.innerEnd = openEnd;
            this.closeEnd = openEnd;
            this.selfClosing = selfClosing;
            this.hasSpreadProps = hasSpreadProps;
            this.parentIndex = parentIndex;
            this.attributes = List.copyOf(attributes);
            Map<String, ParsedAttribute> map = new LinkedHashMap<>();
            for (ParsedAttribute a : attributes) {
                map.putIfAbsent(a.lowerName(), a);
            }
            this.attrMap = Map.copyOf(map);
        }

        ParsedElement toImmutable() {
            return new ParsedElement(
                    rawTagName, lowerTagName, openStart, openEnd,
                    innerStart, innerEnd, closeEnd,
                    selfClosing, hasSpreadProps, parentIndex,
                    attributes, attrMap
            );
        }
    }

    public static ScanResult scan(String source) {
        List<MutableElement> elements = new ArrayList<>();
        List<StyleBlock> styleBlocks = new ArrayList<>();
        if (source == null || source.isEmpty()) {
            return new ScanResult(List.of(), List.of());
        }

        Deque<MutableElement> openStack = new ArrayDeque<>();
        int len = source.length();
        int i = 0;

        while (i < len) {
            char ch = source.charAt(i);

            // Skip JSX block comments {/* ... */}
            if (ch == '{' && i + 2 < len && source.charAt(i + 1) == '/' && source.charAt(i + 2) == '*') {
                int end = source.indexOf("*/}", i + 3);
                i = (end >= 0) ? end + 3 : len;
                continue;
            }

            if (ch != '<') {
                i++;
                continue;
            }

            // HTML comment <!-- ... -->
            if (source.startsWith("<!--", i)) {
                int end = source.indexOf("-->", i + 4);
                i = (end >= 0) ? end + 3 : len;
                continue;
            }

            // Server-side PHP / ERB / JSP tags: <?...?> or <%...%>
            if (i + 1 < len && source.charAt(i + 1) == '?') {
                int end = source.indexOf("?>", i + 2);
                i = (end >= 0) ? end + 2 : len;
                continue;
            }
            if (i + 1 < len && source.charAt(i + 1) == '%') {
                int end = source.indexOf("%>", i + 2);
                i = (end >= 0) ? end + 2 : len;
                continue;
            }

            // DOCTYPE or CDATA <! ... >
            if (i + 1 < len && source.charAt(i + 1) == '!') {
                int end = source.indexOf('>', i + 2);
                i = (end >= 0) ? end + 1 : len;
                continue;
            }

            // Closing tag </tag>
            if (i + 1 < len && source.charAt(i + 1) == '/') {
                int nameStart = i + 2;
                int p = nameStart;
                while (p < len && isTagNameChar(source.charAt(p))) {
                    p++;
                }
                if (p == nameStart) {
                    i++;
                    continue;
                }
                String closeTagLower = source.substring(nameStart, p).toLowerCase(Locale.ROOT);
                while (p < len && Character.isWhitespace(source.charAt(p))) {
                    p++;
                }
                if (p < len && source.charAt(p) == '>') {
                    int closeEnd = p + 1;
                    // Find matching open element in stack
                    MutableElement matched = findMatchingOpen(openStack, closeTagLower);
                    if (matched != null) {
                        while (!openStack.isEmpty()) {
                            MutableElement popped = openStack.pop();
                            popped.innerEnd = i;
                            popped.closeEnd = closeEnd;
                            if (popped == matched) {
                                break;
                            }
                        }
                    }
                    i = closeEnd;
                    continue;
                }
                i++;
                continue;
            }

            // Opening tag <tagName ...>
            if (i + 1 < len && isTagNameStart(source.charAt(i + 1))) {
                int tagStart = i;
                int p = i + 1;
                while (p < len && isTagNameChar(source.charAt(p))) {
                    p++;
                }
                String rawTagName = source.substring(i + 1, p);
                String lowerTagName = rawTagName.toLowerCase(Locale.ROOT);

                // Guard against TypeScript generics or math expressions like `a < b` or `Map<String, Int>`
                if (p < len) {
                    char afterName = source.charAt(p);
                    if (!Character.isWhitespace(afterName) && afterName != '>' && afterName != '/') {
                        i++;
                        continue;
                    }
                }

                // Parse attributes until unquoted/unbraced `>` or `/>`
                List<ParsedAttribute> attrs = new ArrayList<>();
                boolean hasSpreadProps = false;
                boolean selfClosing = false;
                int tagEnd = -1;

                while (p < len) {
                    while (p < len && Character.isWhitespace(source.charAt(p))) {
                        p++;
                    }
                    if (p >= len) {
                        break;
                    }
                    char c = source.charAt(p);
                    if (c == '>') {
                        tagEnd = p + 1;
                        break;
                    }
                    if (c == '/' && p + 1 < len && source.charAt(p + 1) == '>') {
                        selfClosing = true;
                        tagEnd = p + 2;
                        break;
                    }
                    // JSX spread props {...props}
                    if (c == '{') {
                        int braceEnd = skipBalancedBraces(source, p);
                        String expr = source.substring(p, braceEnd);
                        if (expr.contains("...")) {
                            hasSpreadProps = true;
                        }
                        p = braceEnd;
                        continue;
                    }
                    // Stray `<` inside malformed TS generic -> abort tag parse
                    if (c == '<') {
                        tagEnd = -1;
                        break;
                    }

                    // Attribute name (allow :, @, ., -, _ for Vue/Svelte/Alpine/ARIA)
                    int attrStart = p;
                    while (p < len && isAttrNameChar(source.charAt(p))) {
                        p++;
                    }
                    if (p == attrStart) {
                        // Unexpected character (e.g. comma inside TS generic `Record<string, number>`)
                        tagEnd = -1;
                        break;
                    }
                    String attrName = source.substring(attrStart, p);
                    String attrLower = attrName.toLowerCase(Locale.ROOT);

                    int afterNamePos = p;
                    while (p < len && Character.isWhitespace(source.charAt(p))) {
                        p++;
                    }
                    if (p < len && source.charAt(p) == '=') {
                        p++; // consume '='
                        while (p < len && Character.isWhitespace(source.charAt(p))) {
                            p++;
                        }
                        if (p >= len) {
                            break;
                        }
                        char valQuote = source.charAt(p);
                        if (valQuote == '"' || valQuote == '\'') {
                            int valContentStart = p + 1;
                            int q = valContentStart;
                            while (q < len && source.charAt(q) != valQuote) {
                                if (source.charAt(q) == '\\' && q + 1 < len) {
                                    q += 2;
                                } else {
                                    q++;
                                }
                            }
                            int valContentEnd = Math.min(q, len);
                            String val = source.substring(valContentStart, valContentEnd);
                            p = (q < len) ? q + 1 : len;
                            boolean isDyn = isTemplateDynamicValue(val);
                            attrs.add(new ParsedAttribute(
                                    attrName, attrLower, val, true, isDyn,
                                    attrStart, p, valContentStart, valContentEnd
                            ));
                        } else if (valQuote == '{') {
                            int exprStart = p;
                            int exprEnd = skipBalancedBraces(source, p);
                            String inner = (exprEnd > exprStart + 1)
                                    ? source.substring(exprStart + 1, exprEnd - 1).trim()
                                    : "";
                            p = exprEnd;
                            // Detect simple string literal inside JSX braces: alt={"hello"} or alt={""}
                            String unquoted = unwrapSimpleJsString(inner);
                            boolean isDyn = (unquoted == null);
                            String effectiveVal = unquoted != null ? unquoted : inner;
                            attrs.add(new ParsedAttribute(
                                    attrName, attrLower, effectiveVal, true, isDyn,
                                    attrStart, p, exprStart, exprEnd
                            ));
                        } else {
                            // Unquoted HTML attribute value
                            int valStart = p;
                            while (p < len && !Character.isWhitespace(source.charAt(p))
                                    && source.charAt(p) != '>'
                                    && !(source.charAt(p) == '/' && p + 1 < len && source.charAt(p + 1) == '>')) {
                                p++;
                            }
                            String val = source.substring(valStart, p);
                            attrs.add(new ParsedAttribute(
                                    attrName, attrLower, val, true, isTemplateDynamicValue(val),
                                    attrStart, p, valStart, p
                            ));
                        }
                    } else {
                        // Boolean attribute (e.g., muted, autoplay, disabled)
                        attrs.add(new ParsedAttribute(
                                attrName, attrLower, "", false, false,
                                attrStart, afterNamePos, afterNamePos, afterNamePos
                        ));
                    }
                }

                if (tagEnd < 0) {
                    i++;
                    continue;
                }

                boolean effectivelySelfClosing = selfClosing || VOID_TAGS.contains(lowerTagName);
                int parentIdx = openStack.isEmpty() ? -1 : openStack.peek().index;
                MutableElement elem = new MutableElement(
                        elements.size(),
                        rawTagName,
                        lowerTagName,
                        tagStart,
                        tagEnd,
                        effectivelySelfClosing,
                        hasSpreadProps,
                        parentIdx,
                        attrs
                );
                elements.add(elem);

                // Special raw-text elements: <script> and <style>
                if (!effectivelySelfClosing && (lowerTagName.equals("script") || lowerTagName.equals("style"))) {
                    int closeTagPos = findClosingTagCaseInsensitive(source, lowerTagName, tagEnd);
                    if (closeTagPos >= 0) {
                        int closeTagEnd = source.indexOf('>', closeTagPos);
                        elem.innerStart = tagEnd;
                        elem.innerEnd = closeTagPos;
                        elem.closeEnd = (closeTagEnd >= 0) ? closeTagEnd + 1 : len;
                        if (lowerTagName.equals("style")) {
                            styleBlocks.add(new StyleBlock(tagEnd, closeTagPos, source.substring(tagEnd, closeTagPos)));
                        }
                        i = elem.closeEnd;
                        continue;
                    }
                }

                if (!effectivelySelfClosing) {
                    openStack.push(elem);
                }
                i = tagEnd;
                continue;
            }

            i++;
        }

        // Close any unclosed tags at EOF
        while (!openStack.isEmpty()) {
            MutableElement unclosed = openStack.pop();
            unclosed.innerEnd = len;
            unclosed.closeEnd = len;
        }

        List<ParsedElement> immutable = new ArrayList<>(elements.size());
        for (MutableElement me : elements) {
            immutable.add(me.toImmutable());
        }
        return new ScanResult(immutable, styleBlocks);
    }

    private static MutableElement findMatchingOpen(Deque<MutableElement> stack, String closeTagLower) {
        for (MutableElement me : stack) {
            if (me.lowerTagName.equals(closeTagLower)) {
                return me;
            }
        }
        return null;
    }

    private static int findClosingTagCaseInsensitive(String source, String tagLower, int fromIndex) {
        String needle = "</" + tagLower;
        int len = source.length();
        int idx = fromIndex;
        while (idx < len) {
            int found = indexOfIgnoreCase(source, needle, idx);
            if (found < 0) {
                return -1;
            }
            int after = found + needle.length();
            if (after < len) {
                char c = source.charAt(after);
                if (c == '>' || Character.isWhitespace(c)) {
                    return found;
                }
            }
            idx = found + 2;
        }
        return -1;
    }

    private static int indexOfIgnoreCase(String haystack, String needleLower, int fromIndex) {
        int max = haystack.length() - needleLower.length();
        for (int i = fromIndex; i <= max; i++) {
            boolean match = true;
            for (int j = 0; j < needleLower.length(); j++) {
                if (Character.toLowerCase(haystack.charAt(i + j)) != needleLower.charAt(j)) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return i;
            }
        }
        return -1;
    }

    private static int skipBalancedBraces(String s, int openBracePos) {
        int depth = 0;
        int len = s.length();
        int i = openBracePos;
        char inQuote = 0;
        while (i < len) {
            char c = s.charAt(i);
            if (inQuote != 0) {
                if (c == '\\' && i + 1 < len) {
                    i += 2;
                    continue;
                }
                if (c == inQuote) {
                    inQuote = 0;
                }
                i++;
                continue;
            }
            if (c == '"' || c == '\'' || c == '`') {
                inQuote = c;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i + 1;
                }
            }
            i++;
        }
        return len;
    }

    private static String unwrapSimpleJsString(String inner) {
        if (inner.length() >= 2) {
            char first = inner.charAt(0);
            char last = inner.charAt(inner.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                String body = inner.substring(1, inner.length() - 1);
                if (!body.contains(String.valueOf(first))) {
                    return body;
                }
            }
        }
        return null;
    }

    private static boolean isTemplateDynamicValue(String val) {
        if (val == null) {
            return false;
        }
        return val.contains("{{")
                || val.contains("<?")
                || val.contains("<%")
                || val.contains("${")
                || val.contains("#{");
    }

    private static boolean isTagNameStart(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private static boolean isTagNameChar(char c) {
        return isTagNameStart(c) || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == ':' || c == '.';
    }

    private static boolean isAttrNameChar(char c) {
        return isTagNameChar(c) || c == '@' || c == '#';
    }
}
