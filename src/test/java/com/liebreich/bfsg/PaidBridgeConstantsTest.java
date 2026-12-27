package com.liebreich.bfsg;

import com.liebreich.bfsg.intellij.BfsgToolWindowFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaidBridgeConstantsTest {

    @Test
    void bfsgLiteBridgeUrlsAreHttpsAttributed() {
        String audit = BfsgToolWindowFactory.BFSG_AUDIT_149_URL;
        String qf = BfsgToolWindowFactory.QUICK_FIX_39_URL;
        assertTrue(audit.startsWith("https://liebreichsoftware.com/tools/de/audit-beauftragen/?paket=bfsg-149"));
        assertTrue(audit.contains("src=jb-bfsg-lite"));
        assertTrue(qf.startsWith("https://liebreichsoftware.com/tools/de/audit-beauftragen/?paket=quick-fix-39"));
        assertTrue(qf.contains("src=jb-bfsg-lite"));
        assertFalse(audit.contains("fixpaket-48h.html"));
        assertFalse(qf.contains("fixpaket-48h.html"));
    }
}
