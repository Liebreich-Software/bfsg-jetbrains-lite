package com.liebreich.bfsg.intellij;

import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.liebreich.bfsg.domain.BfsgFinding;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Project-level state holder storing the latest local BFSG project audit snapshot
 * and broadcasting updates to the BFSG Guard Tool Window.
 */
@Service(Service.Level.PROJECT)
public final class BfsgAuditService {

    public record AuditSnapshot(
            List<BfsgFinding> findings,
            int scannedFileCount,
            String generatedAtIso,
            String htmlOutputPath,
            String csvOutputPath,
            String sealSha256
    ) {
        public static final AuditSnapshot EMPTY = new AuditSnapshot(List.of(), 0, "", "", "", "");
    }

    private volatile AuditSnapshot latestSnapshot = AuditSnapshot.EMPTY;
    private final List<Consumer<AuditSnapshot>> listeners = new CopyOnWriteArrayList<>();

    public static BfsgAuditService getInstance(@NotNull Project project) {
        return project.getService(BfsgAuditService.class);
    }

    public AuditSnapshot getLatestSnapshot() {
        return latestSnapshot;
    }

    public void publishSnapshot(@NotNull AuditSnapshot snapshot) {
        this.latestSnapshot = snapshot;
        for (Consumer<AuditSnapshot> listener : listeners) {
            listener.accept(snapshot);
        }
    }

    public void addListener(@NotNull Consumer<AuditSnapshot> listener) {
        listeners.add(listener);
    }
}
