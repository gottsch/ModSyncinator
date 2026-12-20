package gottsch.modsyncinator.client.launcher;

import com.google.gson.JsonParseException;
import gottsch.modsyncinator.core.manifest.ManifestIO;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Small file that remembers which pack an instance is for, even if the player
 * renames the instance.
 *
 * @author Mark Gottschling on 12/19/2026
 */
record PackMarker(String packId, String address) {
    static final String FILE = "modsyncinator.json";

    String toJson() {
        return ManifestIO.GSON.toJson(this);
    }

    /** @return null if there is no usable marker in the folder */
    static PackMarker read(Path folder) throws IOException {
        Path file = folder.resolve(FILE);
        if (!Files.exists(file)) {
            return null;
        }
        try {
            return ManifestIO.GSON.fromJson(Files.readString(file), PackMarker.class);
        } catch (JsonParseException e) {
            // Someone edited it; treat the instance as not ours.
            return null;
        }
    }
}
