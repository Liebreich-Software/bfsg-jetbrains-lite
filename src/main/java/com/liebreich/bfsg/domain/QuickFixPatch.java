package com.liebreich.bfsg.domain;

import java.util.Objects;

/**
 * Deterministic, pure-Java source text edit used by JetBrains {@code IntentionAction} quick-fixes
 * and verified directly in unit tests without requiring an IDE runtime.
 */
public record QuickFixPatch(
        String description,
        int startOffset,
        int endOffset,
        String expectedSlice,
        String replacement
) {
    public QuickFixPatch {
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(expectedSlice, "expectedSlice");
        Objects.requireNonNull(replacement, "replacement");
        if (startOffset < 0 || endOffset < startOffset) {
            throw new IllegalArgumentException("Invalid patch offsets: " + startOffset + ".." + endOffset);
        }
    }

    /**
     * Applies this patch to {@code source} if the target span still matches {@code expectedSlice}.
     * Returns {@code null} if the document changed underneath.
     */
    public String applyTo(String source) {
        if (source == null || endOffset > source.length()) {
            return null;
        }
        String current = source.substring(startOffset, endOffset);
        if (!current.equals(expectedSlice)) {
            return null;
        }
        return source.substring(0, startOffset) + replacement + source.substring(endOffset);
    }
}
