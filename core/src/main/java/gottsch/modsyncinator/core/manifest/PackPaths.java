package gottsch.modsyncinator.core.manifest;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides which paths a pack may write to. A manifest comes from the internet,
 * so anything that could leave the game folder, or touch the player's saves and
 * settings, is refused.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class PackPaths {
    private static final Set<String> ROOTS = Set.of(
            "mods", "config", "defaultconfigs", "resourcepacks", "shaderpacks",
            "datapacks", "kubejs", "scripts", "patchouli_books");
    private static final Pattern ILLEGAL = Pattern.compile("[\\\\:*?\"<>|\\p{Cntrl}]");
    private static final Pattern RESERVED =
            Pattern.compile("(?i)(con|prn|aux|nul|com[0-9]|lpt[0-9])(\\..*)?");

    private PackPaths() {}

    public static boolean isSafe(String path) {
        if (path == null || ILLEGAL.matcher(path).find()) {
            return false;
        }
        String[] parts = path.split("/", -1);
        if (parts.length < 2 || !ROOTS.contains(parts[0])) {
            return false;
        }
        for (String part : parts) {
            // Windows drops trailing dots and spaces, so "x. " would alias "x".
            // This also rejects empty parts, "." and "..".
            if (part.isBlank() || part.endsWith(".") || part.endsWith(" ")
                    || RESERVED.matcher(part).matches()) {
                return false;
            }
        }
        return true;
    }

    /** Key that treats paths as equal when a case-insensitive disk would. */
    public static String key(String path) {
        return path.toLowerCase(Locale.ROOT);
    }
}
