package gottsch.modsyncinator.client.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Changes what ModSyncinator remembers about an installed pack. The launcher's profile and
 * the game files are never touched, except for the sync step we added to a Prism instance.
 *
 * @author Mark Gottschling on 12/20/2026
 */
public final class PackRecords {
    /** What the marker is renamed to when a pack is removed, so it can be put back by hand. */
    static final String REMOVED = PackMarker.FILE + ".removed";

    private PackRecords() {}

    /** Points the pack at another manifest address. The pack id stays the same. */
    public static PackInstance relink(PackInstance pack, String address) throws IOException {
        Path file = markerFile(pack);
        PackMarker marker = PackMarker.read(file.getParent());
        if (marker == null) {
            throw new IOException("ModSyncinator's record of this pack is missing: " + file);
        }
        PackMarker updated = new PackMarker(marker.packId(), address);
        Path temp = file.resolveSibling(PackMarker.FILE + ".new");
        Files.writeString(temp, updated.toJson());
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        return new PackInstance(pack.launcher(), pack.name(), pack.gameDir(), pack.packId(),
                address);
    }

    /**
     * Stops ModSyncinator listing and syncing the pack. The profile and its mods stay as
     * they are and keep working in the launcher.
     */
    public static void forget(PackInstance pack) throws IOException {
        Path file = markerFile(pack);
        if (pack.launcher() == LauncherType.PRISM) {
            // Prism won't start the game if a pre-launch command fails, so ours has to go.
            removeSyncCommand(file.resolveSibling("instance.cfg"));
        }
        if (Files.exists(file)) {
            Files.move(file, file.resolveSibling(REMOVED), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Path markerFile(PackInstance pack) {
        return pack.launcher() == LauncherType.PRISM
                ? pack.gameDir().resolveSibling(PackMarker.FILE)
                : pack.gameDir().resolve(PackMarker.FILE);
    }

    /** Removes the pre-launch command we wrote, and leaves any the player set alone. */
    static void removeSyncCommand(Path config) throws IOException {
        if (!Files.exists(config)) {
            return;
        }
        List<String> lines = Files.readAllLines(config);
        List<String> kept = new ArrayList<>();
        boolean removed = false;
        for (String line : lines) {
            if (line.startsWith("PreLaunchCommand=") && isOurs(line)) {
                removed = true;
            } else {
                kept.add(line);
            }
        }
        if (!removed) {
            return;
        }
        boolean otherCommands = kept.stream().anyMatch(line ->
                (line.startsWith("PostExitCommand=") || line.startsWith("WrapperCommand="))
                        && !line.substring(line.indexOf('=') + 1).replace("\"", "").isBlank());
        if (!otherCommands) {
            kept.replaceAll(line -> line.startsWith("OverrideCommands=")
                    ? "OverrideCommands=false" : line);
        }
        Path temp = config.resolveSibling("instance.cfg.modsyncinator");
        Files.write(temp, kept);
        Files.move(temp, config, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Our command runs "sync" on the instance's game folder; see PrismAdapter. */
    private static boolean isOurs(String line) {
        String value = line.toLowerCase(java.util.Locale.ROOT);
        return value.contains("modsyncinator") && value.contains("sync")
                && value.contains("$inst_mc_dir");
    }
}
