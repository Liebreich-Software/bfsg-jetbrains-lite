package com.liebreich.bfsg.intellij;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vcs.CheckinProjectPanel;
import com.intellij.openapi.vcs.changes.CommitContext;
import com.intellij.openapi.vcs.checkin.CheckinHandler;
import com.intellij.openapi.vcs.checkin.CheckinHandlerFactory;
import com.intellij.openapi.vcs.ui.RefreshableOnComponent;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.components.JBCheckBox;
import com.liebreich.bfsg.domain.BfsgAnalyzer;
import com.liebreich.bfsg.domain.BfsgFileFilter;
import com.liebreich.bfsg.domain.BfsgFinding;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Pre-Commit BFSG / WCAG 2.2 AA Blocker Gate integrated into the JetBrains Commit Tool Window.
 * Catches CRITICAL and SERIOUS accessibility blockers before they enter Git history — 100% locally.
 */
public final class BfsgCheckinHandlerFactory extends CheckinHandlerFactory {

    @Override
    public @NotNull CheckinHandler createHandler(
            @NotNull CheckinProjectPanel panel,
            @NotNull CommitContext commitContext
    ) {
        return new BfsgCheckinHandler(panel);
    }

    private static final class BfsgCheckinHandler extends CheckinHandler {
        private final CheckinProjectPanel panel;
        private boolean enabled = true;

        private BfsgCheckinHandler(CheckinProjectPanel panel) {
            this.panel = panel;
        }

        @Override
        public @Nullable RefreshableOnComponent getBeforeCheckinConfigurationPanel() {
            JBCheckBox checkBox = new JBCheckBox(
                    "Check staged UI files with BFSG & WCAG 2.2 AA Guard Lite (Free · Zero-Egress)",
                    enabled
            );
            return new RefreshableOnComponent() {
                @Override
                public JComponent getComponent() {
                    return checkBox;
                }

                @Override
                public void saveState() {
                    enabled = checkBox.isSelected();
                }

                @Override
                public void restoreState() {
                    checkBox.setSelected(enabled);
                }
            };
        }

        @Override
        public ReturnResult beforeCheckin() {
            if (!enabled || !MarketplaceLicenseGuard.isExecutionPermitted()) {
                return ReturnResult.COMMIT;
            }

            Project project = panel.getProject();
            String basePath = project.getBasePath();
            Collection<VirtualFile> files = panel.getVirtualFiles();

            List<BfsgFinding> blockers = new ArrayList<>();
            for (VirtualFile vFile : files) {
                if (vFile == null || vFile.isDirectory() || !vFile.isValid()) {
                    continue;
                }
                String relPath = BfsgProjectAuditAction.toRelativePath(basePath, vFile);
                if (!BfsgFileFilter.isScannable(relPath, vFile.getLength(), vFile.getFileType().isBinary())) {
                    continue;
                }

                String content = ReadAction.compute(() -> {
                    try {
                        return VfsUtilCore.loadText(vFile);
                    } catch (IOException ex) {
                        return null;
                    }
                });
                if (content == null || content.isBlank()) {
                    continue;
                }

                for (BfsgFinding finding : BfsgAnalyzer.analyze(relPath, content)) {
                    if (finding.severity().isPreCommitBlocker()) {
                        blockers.add(finding);
                    }
                }
            }

            if (blockers.isEmpty()) {
                return ReturnResult.COMMIT;
            }

            StringBuilder msg = new StringBuilder();
            msg.append("BFSG & WCAG 2.2 AA Guard Lite detected ")
                    .append(blockers.size())
                    .append(" CRITICAL/SERIOUS accessibility blocker(s) in files selected for commit:\n\n");

            int previewLimit = Math.min(10, blockers.size());
            for (int i = 0; i < previewLimit; i++) {
                BfsgFinding f = blockers.get(i);
                msg.append("- [").append(f.severity().name()).append("] ")
                        .append(f.filePath()).append(':').append(f.lineNumber())
                        .append(" — ").append(f.ruleCode())
                        .append(" (").append(f.wcagCriterion()).append(")\n");
            }
            if (blockers.size() > previewLimit) {
                msg.append("... and ").append(blockers.size() - previewLimit).append(" more blocker(s).\n");
            }
            msg.append("\nCancel commit to resolve with Alt+Enter Quick-Fixes?");

            int choice = Messages.showYesNoDialog(
                    project,
                    msg.toString(),
                    "BFSG Lite Pre-Commit Accessibility Gate",
                    "Cancel Commit (Recommended)",
                    "Commit Anyway",
                    Messages.getWarningIcon()
            );
            return (choice == Messages.YES) ? ReturnResult.CANCEL : ReturnResult.COMMIT;
        }
    }
}
