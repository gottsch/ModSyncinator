package gottsch.modsyncinator.core.sync;

import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Gets one pack file. The engine checks the result, so an implementation
 * doesn't have to.
 *
 * @author Mark Gottschling on 12/19/2026
 */
@FunctionalInterface
public interface FileFetcher {

    /**
     * @return false if the player has to download the file themselves
     * @throws IOException if every automatic source failed
     */
    boolean fetch(PackFile file, Path target) throws IOException;
}
