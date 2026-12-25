# BFSG & WCAG 2.2 AA Guard Lite (JetBrains IDEs)

**100% Free · 100% Local Zero-Egress · Zero Account Required**

`BFSG & WCAG 2.2 AA Guard Lite` (`com.liebreich.bfsg.lite`) is the free JetBrains Marketplace companion plugin for [BFSG & WCAG 2.2 AA Live Guard Pro](https://plugins.jetbrains.com/plugin/37130-bfsg--wcag-2-2-aa-live-guard). It runs 16 deterministic WCAG 2.2 AA / EN 301 549 / German BFSG accessibility rules strictly inside your local JVM across IntelliJ IDEA, WebStorm, PhpStorm, PyCharm, Rider, GoLand, RubyMine, and RustRover (`since-build 242`, compatible with `2026.x+`).

## Features (100% Local JVM, Zero Network Egress)
- **16 Deterministic Rules:** Missing `alt`, BCP-47 `lang`, `<title>`, heading skips, `<iframe>` title, empty buttons/links, clickable `<div>`, positive `tabindex`, form labels, invalid ARIA roles, viewport zoom lock, autoplay media, `outline: none`, exact sRGB WCAG 2.2 AA contrast + 1-click nearest-AA hex solver, and WCAG 2.2 SC 2.5.8 24px target size.
- **Multi-Framework Coverage:** `.html`, `.htm`, `.jsx`, `.tsx`, `.vue`, `.svelte`, `.twig`, `.blade.php`, `.php`, `.erb`, `.njk`, `.hbs`, `.ftl`, `.jsp`, `.css`.
- **Pre-Commit BFSG Blocker Gate** inside the JetBrains Commit Tool Window.
- **Compliance Evidence Pack:** Local HTML report, OWASP-safe CSV, Markdown summary, and SHA-256 `BFSG_JETBRAINS_EVIDENCE_SEAL_V1`.

## Install
1. **JetBrains Marketplace:** Search `BFSG & WCAG 2.2 AA Guard Lite` inside **Settings → Plugins → Marketplace**.
2. **Manual Disk Install (GitHub Release):** Download `bfsg-jetbrains-lite-1.0.0.zip` from [Releases](https://github.com/Liebreich-Software/bfsg-jetbrains-lite/releases) → **Settings → Plugins → ⚙️ → Install Plugin from Disk…**

## Live URL Check & Upgrade
- **Free Live BFSG URL Checker:** [liebreichsoftware.com/tools/bfsg-accessibility-check/](https://liebreichsoftware.com/tools/bfsg-accessibility-check/)
- **Team & Enterprise IDE Seats:** [BFSG & WCAG 2.2 AA Live Guard Pro on JetBrains Marketplace (#37130)](https://plugins.jetbrains.com/plugin/37130-bfsg--wcag-2-2-aa-live-guard)
- **250-Page BFSG Audit Pack:** 149 EUR Endpreis gemäß § 19 UStG (keine Umsatzsteuer ausgewiesen) at [liebreichsoftware.com/tools/de/audit-beauftragen/?paket=bfsg-149](https://liebreichsoftware.com/tools/de/audit-beauftragen/?paket=bfsg-149)

## Build & Verify
```bash
python3 scripts/verify_zero_egress.py
python3 scripts/verify_plugin_integrity.py
gradle test buildPlugin
```
