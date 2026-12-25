package com.liebreich.bfsg.domain;

/**
 * Deterministic catalog of 16 BFSG / WCAG 2.2 AA / EN 301 549 static accessibility rules.
 */
public enum BfsgRuleId {
    BFSG_IMG_ALT(
            "BFSG-IMG-ALT",
            "Missing or Filename-Only Image Alt Text",
            "WCAG 2.2 SC 1.1.1 Non-text Content (Level A)",
            "EN 301 549 § 9.1.1.1 / BFSG",
            BfsgSeverity.CRITICAL,
            "Provide concise alternative text describing the image purpose, or explicit alt=\"\" for purely decorative images."
    ),
    BFSG_DOC_LANG(
            "BFSG-DOC-LANG",
            "Missing or Invalid HTML Document Language",
            "WCAG 2.2 SC 3.1.1 Language of Page (Level A)",
            "EN 301 549 § 9.3.1.1 / BFSG",
            BfsgSeverity.SERIOUS,
            "Declare a valid BCP-47 language tag on <html>, such as lang=\"de\" or lang=\"en\"."
    ),
    BFSG_DOC_TITLE(
            "BFSG-DOC-TITLE",
            "Missing or Empty Document Title",
            "WCAG 2.2 SC 2.4.2 Page Titled (Level A)",
            "EN 301 549 § 9.2.4.2 / BFSG",
            BfsgSeverity.SERIOUS,
            "Add a descriptive, non-empty <title> element inside <head>."
    ),
    BFSG_VIEWPORT_ZOOM(
            "BFSG-VIEWPORT-ZOOM",
            "Viewport Meta Blocks Pinch-to-Zoom",
            "WCAG 2.2 SC 1.4.4 Resize Text (Level AA) / SC 1.4.10 Reflow (Level AA)",
            "EN 301 549 § 9.1.4.4 / BFSG",
            BfsgSeverity.CRITICAL,
            "Remove user-scalable=no and maximum-scale caps below 2.0 so users can zoom up to at least 200%."
    ),
    BFSG_EMPTY_BUTTON(
            "BFSG-EMPTY-BUTTON",
            "Button Without Accessible Name",
            "WCAG 2.2 SC 4.1.2 Name, Role, Value (Level A)",
            "EN 301 549 § 9.4.1.2 / BFSG",
            BfsgSeverity.CRITICAL,
            "Provide visible text, aria-label, aria-labelledby, or a child <img alt=\"...\"> inside <button>."
    ),
    BFSG_EMPTY_LINK(
            "BFSG-EMPTY-LINK",
            "Link Without Accessible Name",
            "WCAG 2.2 SC 2.4.4 Link Purpose (Level A) / SC 4.1.2 Name, Role, Value (Level A)",
            "EN 301 549 § 9.2.4.4 / BFSG",
            BfsgSeverity.CRITICAL,
            "Provide descriptive link text, aria-label, aria-labelledby, or an inner <img alt=\"...\">."
    ),
    BFSG_CLICKABLE_DIV(
            "BFSG-CLICKABLE-DIV",
            "Clickable Non-Semantic Element Without Keyboard Semantics",
            "WCAG 2.2 SC 2.1.1 Keyboard (Level A) / SC 4.1.2 Name, Role, Value (Level A)",
            "EN 301 549 § 9.2.1.1 / BFSG",
            BfsgSeverity.SERIOUS,
            "Prefer a native <button> or <a>; if a <div>/<span> must handle clicks, add role=\"button\", tabindex=\"0\", and keyboard handlers."
    ),
    BFSG_POSITIVE_TABINDEX(
            "BFSG-POSITIVE-TABINDEX",
            "Positive tabindex Disrupts Natural Focus Order",
            "WCAG 2.2 SC 2.4.3 Focus Order (Level A)",
            "EN 301 549 § 9.2.4.3 / BFSG",
            BfsgSeverity.SERIOUS,
            "Replace positive tabindex values with tabindex=\"0\" (or remove tabindex) and rely on logical DOM order."
    ),
    BFSG_FORM_LABEL(
            "BFSG-FORM-LABEL",
            "Form Control Missing Accessible Label",
            "WCAG 2.2 SC 1.3.1 Info and Relationships (Level A) / SC 3.3.2 Labels or Instructions (Level A)",
            "EN 301 549 § 9.1.3.1 & § 9.3.3.2 / BFSG",
            BfsgSeverity.CRITICAL,
            "Associate a <label for=\"...\"> (or JSX htmlFor), wrap in <label>, or provide aria-label / aria-labelledby. Placeholder alone is not a label."
    ),
    BFSG_HEADING_SKIP(
            "BFSG-HEADING-SKIP",
            "Skipped Heading Level or Multiple <h1> Elements",
            "WCAG 2.2 SC 1.3.1 Info and Relationships (Level A)",
            "EN 301 549 § 9.1.3.1 / BFSG",
            BfsgSeverity.MODERATE,
            "Maintain sequential heading hierarchy without skipping levels (e.g. h1 -> h2 -> h3) and use a single primary <h1> per document."
    ),
    BFSG_IFRAME_TITLE(
            "BFSG-IFRAME-TITLE",
            "Iframe Missing Non-Empty Title Attribute",
            "WCAG 2.2 SC 4.1.2 Name, Role, Value (Level A)",
            "EN 301 549 § 9.4.1.2 / BFSG",
            BfsgSeverity.SERIOUS,
            "Add a concise, descriptive title attribute (or aria-label) to every non-hidden <iframe>."
    ),
    BFSG_AUTOPLAY_MEDIA(
            "BFSG-AUTOPLAY-MEDIA",
            "Autoplaying Audio/Video Without muted Attribute",
            "WCAG 2.2 SC 1.4.2 Audio Control (Level A) / SC 2.2.2 Pause, Stop, Hide (Level A)",
            "EN 301 549 § 9.1.4.2 / BFSG",
            BfsgSeverity.SERIOUS,
            "Add muted (and controls) to autoplaying <video>/<audio> elements, or disable autoplay."
    ),
    BFSG_OUTLINE_NONE(
            "BFSG-OUTLINE-NONE",
            "Focus Outline Removed Without Visible Replacement",
            "WCAG 2.2 SC 2.4.7 Focus Visible (Level AA)",
            "EN 301 549 § 9.2.4.7 / BFSG",
            BfsgSeverity.SERIOUS,
            "Never remove focus outlines unless a clear replacement focus indicator (e.g. :focus-visible with outline, border, or box-shadow) is provided."
    ),
    BFSG_LOW_CONTRAST(
            "BFSG-LOW-CONTRAST",
            "Text Color Contrast Fails WCAG 2.2 AA Minimum",
            "WCAG 2.2 SC 1.4.3 Contrast (Minimum) (Level AA)",
            "EN 301 549 § 9.1.4.3 / BFSG",
            BfsgSeverity.SERIOUS,
            "Ensure at least 4.5:1 contrast ratio for normal text (3.0:1 for large text >= 24px or >= 18.66px bold)."
    ),
    BFSG_TARGET_SIZE(
            "BFSG-TARGET-SIZE",
            "Interactive Control Target Size Below 24x24px Minimum",
            "WCAG 2.2 SC 2.5.8 Target Size (Minimum) (Level AA)",
            "EN 301 549 (WCAG 2.2 AA Alignment) / BFSG",
            BfsgSeverity.SERIOUS,
            "Ensure interactive controls have at least 24x24 CSS pixel hit area (width/height or min-width/min-height/padding)."
    ),
    BFSG_ARIA_INVALID_ROLE(
            "BFSG-ARIA-INVALID-ROLE",
            "Invalid/Deprecated ARIA Role or aria-hidden=\"true\" on Focusable Element",
            "WCAG 2.2 SC 4.1.2 Name, Role, Value (Level A)",
            "EN 301 549 § 9.4.1.2 / BFSG",
            BfsgSeverity.CRITICAL,
            "Use only valid, non-deprecated WAI-ARIA roles and never place aria-hidden=\"true\" on focusable interactive elements."
    );

    private final String code;
    private final String title;
    private final String wcagCriterion;
    private final String en301549Clause;
    private final BfsgSeverity defaultSeverity;
    private final String remediation;

    BfsgRuleId(
            String code,
            String title,
            String wcagCriterion,
            String en301549Clause,
            BfsgSeverity defaultSeverity,
            String remediation
    ) {
        this.code = code;
        this.title = title;
        this.wcagCriterion = wcagCriterion;
        this.en301549Clause = en301549Clause;
        this.defaultSeverity = defaultSeverity;
        this.remediation = remediation;
    }

    public String code() {
        return code;
    }

    public String title() {
        return title;
    }

    public String wcagCriterion() {
        return wcagCriterion;
    }

    public String en301549Clause() {
        return en301549Clause;
    }

    public BfsgSeverity defaultSeverity() {
        return defaultSeverity;
    }

    public String remediation() {
        return remediation;
    }
}
