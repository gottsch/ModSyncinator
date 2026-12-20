package gottsch.modsyncinator.client.app;

import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.sync.SyncPlan;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * One line of "what's changing", worded for the player.
 *
 * @param name the mod's name, or its file name if that's all we know
 *
 * @author Mark Gottschling on 12/19/2026
 */
public record PackChange(Kind kind, String name, String detail) {
    private static final Pattern VERSION = Pattern.compile("[-_ +.]+(v|mc)?\\d.*",
            Pattern.CASE_INSENSITIVE);

    /**
     * What happens to the file. SET_ASIDE is a player's own mod the pack forbids.
     */
    public enum Kind { UPDATE, ADD, REMOVE, SET_ASIDE }

    /** Pairs a removed file with the added file that replaces it, so it reads as one update. */
    public static List<PackChange> describe(SyncPlan plan) {
        Map<String, String> removed = new HashMap<>();
        for (String path : plan.removals()) {
            removed.put(modKey(path), path);
        }
        List<PackChange> changes = new ArrayList<>();
        List<PackChange> added = new ArrayList<>();
        for (PackFile file : plan.installs()) {
            String old = removed.remove(modKey(file.path()));
            if (old == null) {
                added.add(new PackChange(Kind.ADD, file.name(), fileName(file.path())));
            } else {
                changes.add(new PackChange(Kind.UPDATE, file.name(), "New file: "
                        + fileName(file.path())));
            }
        }
        changes.addAll(added);
        for (String path : plan.removals()) {
            if (removed.containsValue(path)) {
                changes.add(new PackChange(Kind.REMOVE, fileName(path), "No longer in the pack"));
            }
        }
        for (String path : plan.quarantined()) {
            changes.add(new PackChange(Kind.SET_ASIDE, fileName(path),
                    "Not allowed by this pack. A copy is kept."));
        }
        return changes;
    }

    private static String fileName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /** The path without its version, which stays the same from one release to the next. */
    private static String modKey(String path) {
        int name = path.lastIndexOf('/') + 1;
        return path.substring(0, name)
                + VERSION.matcher(path.substring(name)).replaceFirst("").toLowerCase(Locale.ROOT);
    }
}
