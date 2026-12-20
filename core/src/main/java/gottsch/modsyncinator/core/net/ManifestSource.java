package gottsch.modsyncinator.core.net;

import gottsch.modsyncinator.core.manifest.PackManifest;

import java.io.IOException;

/**
 * Where a manifest is read from. HTTPS is the only kind for now; a Minecraft
 * server could be another.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public interface ManifestSource {

    /** The address to store, so the same pack can be synced again later. */
    String address();

    /**
     * @throws gottsch.modsyncinator.core.manifest.ManifestException if it was read but is invalid
     * @throws IOException if it can't be reached
     */
    PackManifest read() throws IOException;
}
