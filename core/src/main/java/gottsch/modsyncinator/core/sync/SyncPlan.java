package gottsch.modsyncinator.core.sync;

import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;

import java.util.List;
import java.util.Map;

/**
 * The changes one sync will make.
 *
 * @param installs files to add or replace
 * @param removals files that left the pack
 * @param quarantined player mods that the pack's policy doesn't allow
 * @param keepCopy paths whose current content isn't ours, so it is backed up first
 * @param managed what the state will list once the sync is done
 *
 * @author Mark Gottschling on 12/19/2026
 */
public record SyncPlan(
        List<PackFile> installs,
        List<String> removals,
        List<String> quarantined,
        List<String> keepCopy,
        Map<String, InstanceState.Managed> managed) {

    public boolean changesNothing() {
        return installs.isEmpty() && removals.isEmpty() && quarantined.isEmpty();
    }
}
