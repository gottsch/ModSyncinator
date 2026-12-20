package gottsch.modsyncinator.publisher;

import gottsch.modsyncinator.core.manifest.PackManifest.Side;

import java.io.IOException;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;

/**
 * Looks up mods in an online catalog.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public interface ModCatalog {

    /** A catalog file that is identical to a local jar. Side is null if unknown. */
    record Match(String name, Side side, String projectId, String versionId, String url) {}

    /** Finds identical files. Jars that aren't in the catalog are left out. */
    Map<String, Match> findBySha1(Collection<String> hashes) throws IOException;

    /**
     * Looks for a different build of the same mod version.
     *
     * @return a link for the server owner to check, if there is one
     */
    Optional<String> findSameVersion(String modId, String fileName, String loader, String minecraft)
            throws IOException;
}
