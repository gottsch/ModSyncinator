package gottsch.modsyncinator.core.sync;

import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;

/**
 * Told about each file before it is downloaded.
 *
 * @author Mark Gottschling on 12/19/2026
 */
@FunctionalInterface
public interface SyncProgress {

    /** @param number which file this is, starting at 1 */
    void downloading(PackFile file, int number, int total);
}
