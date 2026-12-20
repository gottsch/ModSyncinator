package gottsch.modsyncinator.client.launcher;

import gottsch.modsyncinator.core.manifest.PackManifest;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Knows how one launcher stores its instances.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public interface LauncherAdapter {

    /** Name to show the player. */
    String name();

    boolean isInstalled();

    /**
     * Finds the instance this pack was installed to before, or creates one.
     *
     * @param address the manifest's address, which tells packs with the same id apart
     * @param syncCommand program and arguments to run before each launch; the game
     *                    folder is added to the end. Empty for no automatic sync.
     * @return the instance's game folder
     */
    Path prepareInstance(PackManifest manifest, String address, List<String> syncCommand)
            throws IOException;

    /**
     * Sets the instance's Minecraft and loader versions to the pack's.
     *
     * @return true if they were different
     */
    boolean updateVersions(Path gameDir, PackManifest manifest) throws IOException;

    /** True if this launcher owns the game folder. */
    boolean owns(Path gameDir);
}
