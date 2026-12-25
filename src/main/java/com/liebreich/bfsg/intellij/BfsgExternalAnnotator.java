package com.liebreich.bfsg.intellij;

import com.intellij.lang.annotation.AnnotationBuilder;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.ExternalAnnotator;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.liebreich.bfsg.domain.BfsgAnalyzer;
import com.liebreich.bfsg.domain.BfsgEvidenceExporter;
import com.liebreich.bfsg.domain.BfsgFileFilter;
import com.liebreich.bfsg.domain.BfsgFinding;
import com.liebreich.bfsg.domain.BfsgSeverity;
import com.liebreich.bfsg.domain.QuickFixPatch;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Universal zero-egress {@link ExternalAnnotator} running on {@code Language.ANY}
 * ({@code language=""}) via {@code com.intellij.modules.platform} ONLY.
 * <p>
 * Filters strictly by supported UI extensions in {@link #collectInformation(PsiFile)} so
 * non-UI files incur near-zero overhead, runs all 16 deterministic BFSG / WCAG 2.2 AA rules
 * off-EDT in {@link #doAnnotate(BfsgAnnotatorInput)}, and attaches exact editor highlights,
 * WCAG/EN 301 549 tooltips, and 1-click {@link BfsgQuickFixAction} fixes in {@link #apply}.
 */
public final class BfsgExternalAnnotator
        extends ExternalAnnotator<BfsgExternalAnnotator.BfsgAnnotatorInput, List<BfsgFinding>>
        implements DumbAware {

    public record BfsgAnnotatorInput(String filePath, String text) {
    }

    @Override
    public @Nullable BfsgAnnotatorInput collectInformation(@NotNull PsiFile file) {
        if (!MarketplaceLicenseGuard.isExecutionPermitted()) {
            return null;
        }
        VirtualFile vFile = file.getVirtualFile();
        String path = (vFile != null) ? vFile.getPath() : file.getName();
        boolean binary = (vFile != null) && vFile.getFileType().isBinary();
        long length = (vFile != null) ? vFile.getLength() : file.getTextLength();

        if (!BfsgFileFilter.isScannable(path, length, binary)) {
            return null;
        }
        String text = file.getText();
        if (text == null || text.isBlank()) {
            return null;
        }
        return new BfsgAnnotatorInput(path, text);
    }

    @Override
    public @Nullable BfsgAnnotatorInput collectInformation(
            @NotNull PsiFile file,
            @NotNull Editor editor,
            boolean hasErrors
    ) {
        return collectInformation(file);
    }

    @Override
    public @Nullable List<BfsgFinding> doAnnotate(BfsgAnnotatorInput collectedInfo) {
        if (collectedInfo == null) {
            return null;
        }
        return BfsgAnalyzer.analyze(collectedInfo.filePath(), collectedInfo.text());
    }

    @Override
    public void apply(
            @NotNull PsiFile file,
            List<BfsgFinding> findings,
            @NotNull AnnotationHolder holder
    ) {
        if (findings == null || findings.isEmpty()) {
            return;
        }
        int textLen = file.getTextLength();
        for (BfsgFinding finding : findings) {
            int start = Math.max(0, Math.min(finding.startOffset(), textLen));
            int end = Math.max(start, Math.min(finding.endOffset(), textLen));
            if (end <= start && start < textLen) {
                end = start + 1;
            }
            if (start >= textLen) {
                continue;
            }
            HighlightSeverity severity = mapSeverity(finding.severity());
            String shortMsg = "[" + finding.ruleCode() + "] " + finding.message();
            String tooltip = buildHtmlTooltip(finding);

            AnnotationBuilder builder = holder.newAnnotation(severity, shortMsg)
                    .range(new TextRange(start, end))
                    .tooltip(tooltip);
            for (QuickFixPatch patch : finding.quickFixes()) {
                builder = builder.withFix(new BfsgQuickFixAction(patch));
            }
            builder.create();
        }
    }

    private static HighlightSeverity mapSeverity(BfsgSeverity severity) {
        return switch (severity) {
            case CRITICAL -> HighlightSeverity.ERROR;
            case SERIOUS -> HighlightSeverity.WARNING;
            case MODERATE -> HighlightSeverity.WEAK_WARNING;
        };
    }

    private static String buildHtmlTooltip(BfsgFinding f) {
        return "<html><b>[" + BfsgEvidenceExporter.escapeHtml(f.ruleCode()) + "] "
                + BfsgEvidenceExporter.escapeHtml(f.ruleId().title()) + "</b><br>"
                + BfsgEvidenceExporter.escapeHtml(f.message()) + "<br><br>"
                + "<b>Standard:</b> " + BfsgEvidenceExporter.escapeHtml(f.wcagCriterion())
                + " · " + BfsgEvidenceExporter.escapeHtml(f.en301549Clause()) + "<br>"
                + "<b>Fix:</b> " + BfsgEvidenceExporter.escapeHtml(f.remediation())
                + "<br><i>Suppress with &lt;!-- bfsg-ignore: "
                + BfsgEvidenceExporter.escapeHtml(f.ruleCode()) + " --&gt;</i></html>";
    }
}
