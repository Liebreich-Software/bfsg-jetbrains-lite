package com.liebreich.bfsg.intellij;

/**
 * Free 0-MoR Lite edition: no Marketplace license descriptor, no account, and
 * zero network calls — local WCAG 2.2 AA / BFSG inspection is unconditionally enabled.
 */
public final class MarketplaceLicenseGuard {

    public enum LicenseState {
        LICENSED
    }

    private MarketplaceLicenseGuard() {
    }

    public static LicenseState inspectLocalLicenseState() {
        return LicenseState.LICENSED;
    }

    public static boolean isExecutionPermitted() {
        return true;
    }
}
