package com.liebreich.bfsg.intellij;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.liebreich.bfsg.domain.BfsgAnalyzer;
import com.liebreich.bfsg.domain.BfsgEvidenceExporter;
import com.liebreich.bfsg.domain.BfsgFileFilter;
import com.liebreich.bfsg.domain.BfsgFinding;
import com.liebreich.bfsg.domain.BfsgSeverity;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Project-wide local Zero-Egress BFSG / WCAG 2.2 AA audit action.
 * Scans eligible UI templates &amp; CSS files locally, updates the BFSG Guard Tool Window,
 * and exports a deterministic HTML + OWASP-hardened CSV + Markdown + SHA-256 Compliance Evidence Pack.
 */
public final class BfsgProjectAuditAction extends AnAction implements DumbAware {

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(@NotNull AnActionEvent e) {
        e.getPresentation().setEnabledAndVisible(e.getProject() != null);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        if (project != null) {
            runProjectAudit(project);
        }
    }

    public static void runProjectAudit(@NotNull Project project) {
        if (!MarketplaceLicenseGuard.isExecutionPermitted()) {
            Messages.showWarningDialog(
                    project,
                    "A valid JetBrains Marketplace license (or 30-day free trial) for BFSG & WCAG 2.2 AA Live Guard is required.",
                    "BFSG Guard License Required"
            );
            return;
        }

        new Task.Backgroundable(project, "BFSG Guard Lite: Running Local WCAG 2.2 AA Project Audit", true) {
            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                indicator.setIndeterminate(false);
                indicator.setText("Collecting UI template and CSS files...");

                String basePath = project.getBasePath();
                List<VirtualFile> candidates = ReadAction.nonBlocking(() -> {
                    List<VirtualFile> found = new ArrayList<>();
                    ProjectFileIndex.getInstance(project).iterateContent(vFile -> {
                        if (indicator.isCanceled()) {
                            return false;
                        }
                        if (!vFile.isDirectory()) {
                            String rel = toRelativePath(basePath, vFile);
                            if (BfsgFileFilter.isScannable(rel, vFile.getLength(), vFile.getFileType().isBinary())) {
                                found.add(vFile);
                            }
                        }
                        return true;
                    });
                    return found;
                }).expireWith(project).executeSynchronously();
                if (candidates == null) {
                    return;
                }

                String nowIso = Instant.now().toString();
                List<BfsgFinding> allFindings = new ArrayList<>();
                int scannedCount = 0;

                for (int i = 0; i < candidates.size(); i++) {
                    if (indicator.isCanceled()) {
                        return;
                    }
                    VirtualFile vFile = candidates.get(i);
                    String relPath = toRelativePath(basePath, vFile);
                    indicator.setFraction((double) (i + 1) / Math.max(1, candidates.size()));
                    indicator.setText2("Scanning " + relPath);

                    String content = ReadAction.nonBlocking(() -> {
                        if (!vFile.isValid()) {
                            return null;
                        }
                        try {
                            return VfsUtilCore.loadText(vFile);
                        } catch (IOException ex) {
                            return null;
                        }
                    }).expireWith(project).executeSynchronously();
                    if (content == null || content.isBlank()) {
                        continue;
                    }
                    scannedCount++;
                    allFindings.addAll(BfsgAnalyzer.analyze(relPath, content));
                }

                BfsgEvidenceExporter.EvidencePack pack = BfsgEvidenceExporter.generate(
                        allFindings,
                        project.getName(),
                        scannedCount,
                        nowIso
                );

                String htmlPathStr = "";
                String csvPathStr = "";
                String sealPathStr = "";
                String writeError = null;
                if (basePath != null && !basePath.isBlank()) {
                    try {
                        Path reportsDir = Path.of(basePath, "bfsg-reports");
                        Files.createDirectories(reportsDir);
                        Path htmlPath = reportsDir.resolve(pack.htmlFilename());
                        Path csvPath = reportsDir.resolve(pack.csvFilename());
                        Path mdPath = reportsDir.resolve(pack.markdownFilename());
                        Path sealPath = reportsDir.resolve(pack.sealFilename());
                        Files.writeString(htmlPath, pack.htmlContent(), StandardCharsets.UTF_8);
                        Files.writeString(csvPath, pack.csvContent(), StandardCharsets.UTF_8);
                        Files.writeString(mdPath, pack.markdownContent(), StandardCharsets.UTF_8);
                        Files.writeString(sealPath, pack.seal().toJson(), StandardCharsets.UTF_8);
                        htmlPathStr = htmlPath.toString();
                        csvPathStr = csvPath.toString();
                        sealPathStr = sealPath.toString();
                    } catch (IOException ex) {
                        writeError = ex.getMessage();
                    }
                }

                BfsgAuditService.AuditSnapshot snapshot = new BfsgAuditService.AuditSnapshot(
                        List.copyOf(allFindings),
                        scannedCount,
                        nowIso,
                        htmlPathStr,
                        csvPathStr,
                        pack.seal().manifestSha256()
                );
                BfsgAuditService.getInstance(project).publishSnapshot(snapshot);

                final int finalScanned = scannedCount;
                final String finalHtml = htmlPathStr;
                final String finalCsv = csvPathStr;
                final String finalSeal = sealPathStr;
                final String finalWriteError = writeError;
                final int critical = pack.bySeverity().getOrDefault(BfsgSeverity.CRITICAL, 0);
                final int serious = pack.bySeverity().getOrDefault(BfsgSeverity.SERIOUS, 0);
                final int moderate = pack.bySeverity().getOrDefault(BfsgSeverity.MODERATE, 0);

                ApplicationManager.getApplication().invokeLater(() -> {
                    ToolWindow toolWindow = ToolWindowManager.getInstance(project).getToolWindow("BFSG Guard Lite");
                    if (toolWindow != null) {
                        toolWindow.show(null);
                    }

                    StringBuilder summary = new StringBuilder();
                    summary.append("BFSG Guard Lite Local Static Audit Complete (Free · Zero-Egress)\n\n");
                    summary.append("Scanned UI files: ").append(finalScanned).append('\n');
                    summary.append("Findings: ").append(allFindings.size())
                            .append(" (Critical: ").append(critical)
                            .append(", Serious: ").append(serious)
                            .append(", Moderate: ").append(moderate).append(")\n");
                    summary.append("Seal Manifest SHA-256: ").append(pack.seal().manifestSha256()).append('\n');
                    if (finalWriteError != null) {
                        summary.append("\nReport write warning: ").append(finalWriteError);
                    } else if (!finalHtml.isEmpty()) {
                        summary.append("\nHTML Evidence Report: ").append(finalHtml);
                        summary.append("\nOWASP-Safe CSV: ").append(finalCsv);
                        summary.append("\nSHA-256 Seal JSON: ").append(finalSeal);
                    }
                    summary.append("\n\nScope Notice: ").append(BfsgEvidenceExporter.SCOPE_DISCLAIMER);

                    Messages.showInfoMessage(project, summary.toString(), "BFSG Guard Lite Audit Summary");
                });
            }
        }.queue();
    }

    static String toRelativePath(String basePath, VirtualFile vFile) {
        String fullPath = vFile.getPath();
        if (basePath != null && fullPath.startsWith(basePath)) {
            String rel = fullPath.substring(basePath.length());
            if (rel.startsWith("/") || rel.startsWith("\\")) {
                return rel.substring(1);
            }
            return rel;
        }
        return vFile.getName();
    }
}
