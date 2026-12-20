package gottsch.modsyncinator.core.sync;

import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;

import java.util.List;

/**
 * How a sync ended. If any manual downloads are listed, nothing was changed.
 *
 * @param skipped optional files that couldn't be downloaded
 *
 * @author Mark Gottschling on 12/19/2026
 */
public record SyncResult(SyncPlan plan, List<PackFile> manualDownloads, List<PackFile> skipped) {

    public boolean isComplete() {
        return manualDownloads.isEmpty();
    }
}
