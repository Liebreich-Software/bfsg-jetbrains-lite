package com.liebreich.bfsg.domain;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses inline suppression comments so teams can explicitly document audited exceptions:
 * <ul>
 *     <li>{@code <!-- bfsg-ignore: BFSG-IMG-ALT -->}</li>
 *     <li>{@code {/* bfsg-ignore: BFSG-CLICKABLE-DIV, BFSG-LOW-CONTRAST *&#47;}}</li>
 *     <li>{@code // bfsg-ignore: BFSG-OUTLINE-NONE}</li>
 *     <li>{@code /* bfsg-ignore: ALL *&#47;}</li>
 * </ul>
 * A suppression comment applies to its own line and the immediately following line.
 */
public final class SuppressionIndex {

    private static final Pattern DIRECTIVE = Pattern.compile(
            "(?:<!--|/\\*|//|\\{/\\*)\\s*bfsg-ignore\\s*:\\s*([A-Za-z0-9_,\\s-]+?)(?:-->|\\*/\\}|\\*/|$)",
            Pattern.CASE_INSENSITIVE
    );

    private final Map<Integer, Set<String>> suppressedByLine;

    private SuppressionIndex(Map<Integer, Set<String>> suppressedByLine) {
        this.suppressedByLine = suppressedByLine;
    }

    public static SuppressionIndex parse(String text) {
        Map<Integer, Set<String>> map = new HashMap<>();
        if (text == null || text.isEmpty()) {
            return new SuppressionIndex(map);
        }
        String[] lines = text.split("\r?\n", -1);
        for (int i = 0; i < lines.length; i++) {
            int lineNumber = i + 1;
            Matcher m = DIRECTIVE.matcher(lines[i]);
            while (m.find()) {
                String list = m.group(1);
                String[] tokens = list.split("[,\\s]+");
                for (String rawToken : tokens) {
                    String token = rawToken.trim().toUpperCase(Locale.ROOT);
                    if (token.isEmpty()) {
                        continue;
                    }
                    // Applies to same line and immediately next line
                    map.computeIfAbsent(lineNumber, k -> new HashSet<>()).add(token);
                    map.computeIfAbsent(lineNumber + 1, k -> new HashSet<>()).add(token);
                }
            }
        }
        return new SuppressionIndex(map);
    }

    public boolean isSuppressed(int lineNumber, BfsgRuleId ruleId) {
        Set<String> tokens = suppressedByLine.get(lineNumber);
        if (tokens == null || tokens.isEmpty()) {
            return false;
        }
        return tokens.contains("ALL")
                || tokens.contains(ruleId.code().toUpperCase(Locale.ROOT))
                || tokens.contains(ruleId.name().toUpperCase(Locale.ROOT));
    }
}
