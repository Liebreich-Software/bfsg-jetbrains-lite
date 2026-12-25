package com.liebreich.bfsg.domain;

/**
 * Severity classification aligned with BarrierPulse / axe-core / BFSG remediation priority.
 */
public enum BfsgSeverity {
    CRITICAL("Critical", 3),
    SERIOUS("Serious", 2),
    MODERATE("Moderate", 1);

    private final String displayName;
    private final int rank;

    BfsgSeverity(String displayName, int rank) {
        this.displayName = displayName;
        this.rank = rank;
    }

    public String displayName() {
        return displayName;
    }

    public int rank() {
        return rank;
    }

    /**
     * Critical and Serious findings represent high-impact accessibility blockers
     * gated by the Pre-Commit BFSG CheckinHandler.
     */
    public boolean isPreCommitBlocker() {
        return this == CRITICAL || this == SERIOUS;
    }
}
