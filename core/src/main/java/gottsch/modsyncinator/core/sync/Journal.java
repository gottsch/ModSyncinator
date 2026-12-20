package gottsch.modsyncinator.core.sync;

import com.google.gson.JsonParseException;
import gottsch.modsyncinator.core.manifest.ManifestIO;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Written before a sync changes anything, so that a sync cut short by an error,
 * a crash or a power cut can be undone. Deleting it is what completes a sync.
 *
 * @author Mark Gottschling on 12/19/2026
 */
record Journal(List<Step> steps) {
    static final String FILE = InstanceState.FOLDER + "/journal.json";

    /**
     * One file being changed.
     *
     * @param savedAt where the original is moved to, or null if there was none
     */
    record Step(String path, String savedAt) {}

    void write(Path gameDir) throws IOException {
        Path file = gameDir.resolve(FILE);
        Path temp = file.resolveSibling("journal.tmp");
        Files.writeString(temp, ManifestIO.GSON.toJson(this));
        Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
    }

    static void complete(Path gameDir) throws IOException {
        Files.delete(gameDir.resolve(FILE));
    }

    /** Puts everything back as it was before an unfinished sync, if there was one. */
    static void undoUnfinished(Path gameDir) throws IOException {
        Path file = gameDir.resolve(FILE);
        if (!Files.exists(file)) {
            return;
        }
        Journal journal;
        try {
            journal = ManifestIO.GSON.fromJson(Files.readString(file), Journal.class);
        } catch (JsonParseException e) {
            throw new IOException("The sync journal is damaged: " + file, e);
        }
        for (Step step : journal.steps()) {
            Path target = gameDir.resolve(step.path());
            if (step.savedAt() == null) {
                if (Files.exists(target)) {
                    Files.delete(target);
                }
                continue;
            }
            Path saved = gameDir.resolve(step.savedAt());
            // If it isn't there, the sync stopped before moving it; the original is in place.
            if (Files.exists(saved)) {
                Files.move(saved, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        Files.delete(file);
    }
}
