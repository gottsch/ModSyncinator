package gottsch.modsyncinator.core.sync;

import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.Mode;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.PlayerMods;
import gottsch.modsyncinator.core.manifest.PackManifest.Policy;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.manifest.PackPaths;
import gottsch.modsyncinator.core.sync.InstanceState.Managed;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Compares the manifest, our record of past syncs and the disk, and decides what
 * to change. It never writes anything.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class SyncPlanner {

    private SyncPlanner() {}

    public static SyncPlan plan(PackManifest manifest, InstanceState state, Path gameDir)
            throws IOException {
        Map<String, Managed> before = state == null ? Map.of() : state.files();
        List<PackFile> installs = new ArrayList<>();
        List<String> removals = new ArrayList<>();
        List<String> keepCopy = new ArrayList<>();
        Map<String, Managed> managed = new TreeMap<>();
        Map<String, String> packPaths = new HashMap<>();

        for (PackFile file : manifest.files()) {
            if (file.side() == Side.SERVER) {
                continue;
            }
            String path = file.path();
            packPaths.put(PackPaths.key(path), path);
            managed.put(path, new Managed(file.hashes().sha512(), file.mode()));

            Path onDisk = gameDir.resolve(path);
            boolean exists = Files.exists(onDisk);
            if (file.mode() == Mode.SEED) {
                // A player who deleted a seeded file meant to, so it stays deleted.
                if (!exists && !before.containsKey(path)) {
                    installs.add(file);
                }
                continue;
            }
            if (!exists) {
                installs.add(file);
                continue;
            }
            String current = currentHash(onDisk, path);
            if (!current.equals(file.hashes().sha512())) {
                installs.add(file);
                if (!isOurs(before.get(path), current)) {
                    keepCopy.add(path);
                }
            }
        }

        for (var entry : before.entrySet()) {
            String path = entry.getKey();
            Path onDisk = gameDir.resolve(path);
            if (entry.getValue().mode() == Mode.SEED || !Files.exists(onDisk)
                    || isSameFile(onDisk, packPaths.get(PackPaths.key(path)), gameDir)) {
                continue;
            }
            removals.add(path);
            if (!isOurs(entry.getValue(), currentHash(onDisk, path))) {
                keepCopy.add(path);
            }
        }

        Set<String> known = new HashSet<>(packPaths.keySet());
        before.keySet().forEach(path -> known.add(PackPaths.key(path)));
        List<String> quarantined = disallowedMods(manifest.policy(), known, gameDir);
        return new SyncPlan(installs, removals, quarantined, keepCopy, managed);
    }

    /** True if the pack still has this file, even if only the case of its name changed. */
    private static boolean isSameFile(Path onDisk, String packPath, Path gameDir)
            throws IOException {
        if (packPath == null) {
            return false;
        }
        Path other = gameDir.resolve(packPath);
        return Files.exists(other) && Files.isSameFile(onDisk, other);
    }

    private static boolean isOurs(Managed managed, String currentHash) {
        return managed != null && currentHash.equals(managed.sha512());
    }

    private static String currentHash(Path onDisk, String path) throws IOException {
        if (!Files.isRegularFile(onDisk)) {
            throw new IOException("Expected a file but found a folder: " + path);
        }
        return FileHashes.sha512(onDisk);
    }

    private static List<String> disallowedMods(Policy policy, Set<String> known, Path gameDir)
            throws IOException {
        Path mods = gameDir.resolve("mods");
        if (policy == null || !Files.isDirectory(mods)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(mods)) {
            return files.filter(Files::isRegularFile)
                    .map(f -> f.getFileName().toString())
                    .filter(name -> name.toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .filter(name -> !known.contains(PackPaths.key("mods/" + name)))
                    .filter(name -> !isAllowed(policy, name))
                    .map(name -> "mods/" + name)
                    .sorted()
                    .toList();
        }
    }

    private static boolean isAllowed(Policy policy, String name) {
        if (matchesAny(policy.deny(), name)) {
            return false;
        }
        return policy.playerMods() == PlayerMods.OPEN
                || policy.playerMods() == PlayerMods.ALLOWLIST && matchesAny(policy.allow(), name);
    }

    private static boolean matchesAny(List<String> globs, String name) {
        return globs != null && globs.stream().anyMatch(glob -> globMatches(glob, name));
    }

    /** Matches a file name against a pattern where * is any text and ? any character. */
    public static boolean globMatches(String glob, String name) {
        StringBuilder regex = new StringBuilder();
        for (char c : glob.toCharArray()) {
            regex.append(c == '*' ? ".*" : c == '?' ? "." : Pattern.quote(String.valueOf(c)));
        }
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE).matcher(name).matches();
    }
}
