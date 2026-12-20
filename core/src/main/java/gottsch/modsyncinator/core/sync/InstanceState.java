package gottsch.modsyncinator.core.sync;

import com.google.gson.JsonParseException;
import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest.Mode;
import gottsch.modsyncinator.core.manifest.PackPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * What ModSyncinator installed in one game folder. Only files listed here are
 * ever updated or removed.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public record InstanceState(
        String packId,
        String packVersion,
        String manifestAddress,
        Map<String, Managed> files) {

    /** Folder inside the game folder that holds everything we keep. */
    public static final String FOLDER = ".modsyncinator";
    public static final String FILE = FOLDER + "/state.json";

    /** A file we installed, with the hash it had at the time. */
    public record Managed(String sha512, Mode mode) {}

    /** Reads the state, or returns null if this folder was never synced. */
    public static InstanceState read(Path gameDir) throws IOException {
        Path file = gameDir.resolve(FILE);
        if (!Files.exists(file)) {
            return null;
        }
        InstanceState state;
        try {
            state = ManifestIO.GSON.fromJson(Files.readString(file), InstanceState.class);
        } catch (JsonParseException e) {
            throw new IOException("The sync record is damaged: " + file, e);
        }
        if (state == null || state.packId() == null || state.files() == null
                || !state.files().keySet().stream().allMatch(PackPaths::isSafe)) {
            throw new IOException("The sync record is damaged: " + file);
        }
        return state;
    }
}
