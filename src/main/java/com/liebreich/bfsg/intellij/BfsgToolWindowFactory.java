package com.liebreich.bfsg.intellij;

import com.intellij.ide.BrowserUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.table.JBTable;
import com.liebreich.bfsg.domain.BfsgFinding;
import com.liebreich.bfsg.domain.BfsgSeverity;
import org.jetbrains.annotations.NotNull;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Tool Window summarizing local BFSG &amp; WCAG 2.2 AA project audit findings with
 * 1-click evidence export and double-click navigation to exact {@code file:line:col}.
 */
public final class BfsgToolWindowFactory implements ToolWindowFactory, DumbAware {

    public static final String BFSG_AUDIT_149_URL =
            "https://liebreichsoftware.com/tools/de/audit-beauftragen/?paket=bfsg-149&src=jb-bfsg-lite";
    public static final String QUICK_FIX_39_URL =
            "https://liebreichsoftware.com/tools/de/audit-beauftragen/?paket=quick-fix-39&src=jb-bfsg-lite";

    private static final String[] COLUMNS = {
            "Severity",
            "Rule ID",
            "WCAG 2.2 / EN 301 549",
            "File",
            "Line",
            "Finding"
    };

    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        JPanel root = new JPanel(new BorderLayout(8, 8));

        JPanel topBar = new JPanel(new BorderLayout(8, 0));
        JLabel statusLabel = new JLabel(
                "BFSG & WCAG 2.2 AA Guard Lite (Free · 100% Local Zero-Egress) | Click 'Run Project Audit' to scan."
        );
        JPanel buttonBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        JButton runAuditButton = new JButton("Run Project Audit & Export HTML/CSV");
        runAuditButton.addActionListener(e -> BfsgProjectAuditAction.runProjectAudit(project));
        JButton liveUrlButton = new JButton("Free Live URL Check");
        liveUrlButton.addActionListener(e -> BrowserUtil.browse(
                "https://liebreichsoftware.com/tools/bfsg-accessibility-check/"
        ));
        JButton proButton = new JButton("BFSG Pro (#37130)");
        proButton.addActionListener(e -> BrowserUtil.browse(
                "https://plugins.jetbrains.com/plugin/37130-bfsg--wcag-2-2-aa-live-guard"
        ));
        JButton auditPackButton = new JButton("250-Page BFSG Audit (149 EUR)");
        auditPackButton.addActionListener(e -> BrowserUtil.browse(BFSG_AUDIT_149_URL));
        buttonBar.add(runAuditButton);
        buttonBar.add(liveUrlButton);
        buttonBar.add(proButton);
        buttonBar.add(auditPackButton);

        topBar.add(statusLabel, BorderLayout.CENTER);
        topBar.add(buttonBar, BorderLayout.EAST);

        DefaultTableModel tableModel = new DefaultTableModel(COLUMNS, 0) {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        JBTable table = new JBTable(tableModel);
        table.setAutoCreateRowSorter(true);

        List<BfsgFinding> displayedFindings = new ArrayList<>();
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2) {
                    return;
                }
                int viewRow = table.getSelectedRow();
                if (viewRow < 0) {
                    return;
                }
                int modelRow = table.convertRowIndexToModel(viewRow);
                if (modelRow < 0 || modelRow >= displayedFindings.size()) {
                    return;
                }
                navigateToFinding(project, displayedFindings.get(modelRow));
            }
        });

        JPanel findingBridgeBar = new JPanel(new BorderLayout(8, 0));
        findingBridgeBar.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        JLabel findingBridgeLabel = new JLabel(
                "BFSG / WCAG 2.2 AA findings detected. Optional click-only checks (zero automatic network calls):"
        );
        JPanel findingBridgeBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton bfsgAuditBtn = new JButton("BFSG-Audit (€149)");
        bfsgAuditBtn.setToolTipText(
                "Optional 250-page BFSG / WCAG 2.2 AA audit pack (€149 — Steuerbefreiung für Kleinunternehmer gemäß § 19 UStG.)"
        );
        JButton quickFixBtn = new JButton("Quick-Fix Check (€39)");
        quickFixBtn.setToolTipText(
                "Optional targeted quick-fix check (€39 — Steuerbefreiung für Kleinunternehmer gemäß § 19 UStG.)"
        );
        bfsgAuditBtn.addActionListener(e -> BrowserUtil.browse(BFSG_AUDIT_149_URL));
        quickFixBtn.addActionListener(e -> BrowserUtil.browse(QUICK_FIX_39_URL));
        findingBridgeBtns.add(quickFixBtn);
        findingBridgeBtns.add(bfsgAuditBtn);
        findingBridgeBar.add(findingBridgeLabel, BorderLayout.CENTER);
        findingBridgeBar.add(findingBridgeBtns, BorderLayout.EAST);
        findingBridgeBar.setVisible(false);

        table.getSelectionModel().addListSelectionListener(ev -> {
            if (ev.getValueIsAdjusting()) {
                return;
            }
            int viewRow = table.getSelectedRow();
            if (viewRow < 0) {
                return;
            }
            int modelRow = table.convertRowIndexToModel(viewRow);
            if (modelRow >= 0 && modelRow < displayedFindings.size()) {
                BfsgFinding sel = displayedFindings.get(modelRow);
                findingBridgeLabel.setText("Selected [" + sel.ruleCode() + "] — optional click-only checks (0 automatic network calls):");
            }
        });

        root.add(topBar, BorderLayout.NORTH);
        root.add(new JBScrollPane(table), BorderLayout.CENTER);
        root.add(findingBridgeBar, BorderLayout.SOUTH);

        Runnable render = () -> {
            BfsgAuditService.AuditSnapshot snap = BfsgAuditService.getInstance(project).getLatestSnapshot();
            tableModel.setRowCount(0);
            displayedFindings.clear();
            displayedFindings.addAll(snap.findings());

            long critical = snap.findings().stream().filter(f -> f.severity() == BfsgSeverity.CRITICAL).count();
            long serious = snap.findings().stream().filter(f -> f.severity() == BfsgSeverity.SERIOUS).count();
            long moderate = snap.findings().stream().filter(f -> f.severity() == BfsgSeverity.MODERATE).count();

            for (BfsgFinding f : snap.findings()) {
                tableModel.addRow(new Object[]{
                        f.severity().name(),
                        f.ruleCode(),
                        f.wcagCriterion(),
                        f.filePath(),
                        f.lineNumber(),
                        f.message()
                });
            }

            if (snap.generatedAtIso().isEmpty()) {
                findingBridgeBar.setVisible(false);
                statusLabel.setText("BFSG & WCAG 2.2 AA Guard Lite (Free · 100% Local Zero-Egress) | Ready.");
            } else {
                String shortSeal = snap.sealSha256().length() >= 12
                        ? snap.sealSha256().substring(0, 12)
                        : snap.sealSha256();
                statusLabel.setText("UI Files: " + snap.scannedFileCount()
                        + " | Findings: " + snap.findings().size()
                        + " (Critical: " + critical + ", Serious: " + serious + ", Moderate: " + moderate + ")"
                        + " | Seal SHA-256: " + shortSeal + "...");
                if (!snap.findings().isEmpty()) {
                    findingBridgeLabel.setText("Found " + snap.findings().size()
                            + " BFSG / WCAG finding(s) (Critical: " + critical + ", Serious: " + serious
                            + "). Optional click-only checks (0 automatic network calls):");
                    findingBridgeBar.setVisible(true);
                } else {
                    findingBridgeBar.setVisible(false);
                }
            }
        };

        BfsgAuditService service = BfsgAuditService.getInstance(project);
        service.addListener(snapshot -> ApplicationManager.getApplication().invokeLater(render));
        render.run();

        Content content = ContentFactory.getInstance().createContent(root, "BFSG Audit Summary", false);
        toolWindow.getContentManager().addContent(content);
    }

    private static void navigateToFinding(Project project, BfsgFinding finding) {
        String basePath = project.getBasePath();
        if (basePath == null || basePath.isBlank()) {
            return;
        }
        Path fullPath = Path.of(basePath, finding.filePath());
        VirtualFile vFile = LocalFileSystem.getInstance().findFileByNioFile(fullPath);
        if (vFile != null && vFile.isValid()) {
            int line = Math.max(0, finding.lineNumber() - 1);
            int col = Math.max(0, finding.columnNumber() - 1);
            new OpenFileDescriptor(project, vFile, line, col).navigate(true);
        }
    }
}
