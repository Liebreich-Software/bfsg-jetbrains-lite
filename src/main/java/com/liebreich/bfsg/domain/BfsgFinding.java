package com.liebreich.bfsg.domain;

import java.util.List;
import java.util.Objects;

/**
 * Immutable accessibility finding produced by the deterministic BFSG / WCAG 2.2 AA analyzer.
 */
public record BfsgFinding(
        BfsgRuleId ruleId,
        BfsgSeverity severity,
        String filePath,
        int startOffset,
        int endOffset,
        int lineNumber,
        int columnNumber,
        String message,
        String snippet,
        String remediation,
        List<QuickFixPatch> quickFixes
) {
    public BfsgFinding {
        Objects.requireNonNull(ruleId, "ruleId");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(filePath, "filePath");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(snippet, "snippet");
        Objects.requireNonNull(remediation, "remediation");
        quickFixes = quickFixes == null ? List.of() : List.copyOf(quickFixes);
        if (startOffset < 0 || endOffset < startOffset) {
            throw new IllegalArgumentException("Invalid finding offsets: " + startOffset + ".." + endOffset);
        }
    }

    public String ruleCode() {
        return ruleId.code();
    }

    public String wcagCriterion() {
        return ruleId.wcagCriterion();
    }

    public String en301549Clause() {
        return ruleId.en301549Clause();
    }
}
