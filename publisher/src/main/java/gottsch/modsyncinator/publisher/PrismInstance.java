package gottsch.modsyncinator.publisher;

import com.google.gson.JsonParseException;
import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest.Loader;
import gottsch.modsyncinator.core.sync.FileHashes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Reads a Prism Launcher instance: its game and loader versions from mmc-pack.json, and,
 * for each mod installed through Prism's mod browser, the record Prism keeps in
 * mods/.index. Those records give a mod's CurseForge IDs and its side, with no API key.
 *
 * @author Mark Gottschling on 12/21/2026
 */
public final class PrismInstance {
    private static final Pattern SLUG = Pattern.compile("[a-z0-9][a-z0-9_-]*");
    private static final Map<String, String> LOADERS = Map.of(
            "net.minecraftforge", "forge",
            "net.neoforged", "neoforge",
            "net.fabricmc.fabric-loader", "fabric");

    private record MmcPack(List<Component> components) {}

    private record Component(String uid, String version) {}

    private PrismInstance() {}

    /** The instance's game folder, which Prism calls minecraft or .minecraft. */
    public static Path gameDir(Path instanceDir) {
        Path visible = instanceDir.resolve("minecraft");
        return Files.isDirectory(visible) ? visible : instanceDir.resolve(".minecraft");
    }

    public static CurseForgeInstance.Profile read(Path instanceDir) throws IOException {
        Path packFile = instanceDir.resolve("mmc-pack.json");
        if (!Files.isRegularFile(packFile)) {
            throw new IOException(instanceDir + " isn't a Prism instance folder: it has no "
                    + "mmc-pack.json");
        }
        MmcPack pack;
        try {
            pack = ManifestIO.GSON.fromJson(Files.readString(packFile), MmcPack.class);
        } catch (JsonParseException e) {
            throw new IOException("Couldn't read " + packFile, e);
        }
        String minecraft = null;
        Loader loader = null;
        if (pack != null && pack.components() != null) {
            for (Component component : pack.components()) {
                if ("net.minecraft".equals(component.uid())) {
                    minecraft = component.version();
                } else if (LOADERS.containsKey(component.uid()) && component.version() != null) {
                    loader = new Loader(LOADERS.get(component.uid()), component.version());
                }
            }
        }
        return new CurseForgeInstance.Profile(name(instanceDir), minecraft, loader,
                entries(gameDir(instanceDir).resolve("mods")));
    }

    /** The name the player gave the instance in Prism. */
    private static String name(Path instanceDir) throws IOException {
        Path cfg = instanceDir.resolve("instance.cfg");
        if (Files.isRegularFile(cfg)) {
            for (String line : Files.readAllLines(cfg, StandardCharsets.UTF_8)) {
                if (line.startsWith("name=")) {
                    return line.substring("name=".length()).strip();
                }
            }
        }
        return instanceDir.getFileName().toString();
    }

    /**
     * Mod records by the SHA-1 of the jar on disk. A record whose jar is gone, or was
     * replaced by a different file, is left out.
     */
    static Map<String, CurseForgeInstance.Entry> entries(Path mods) throws IOException {
        Map<String, CurseForgeInstance.Entry> entries = new HashMap<>();
        Path index = mods.resolve(".index");
        if (!Files.isDirectory(index)) {
            return entries;
        }
        List<Path> records;
        try (Stream<Path> list = Files.list(index)) {
            records = list.filter(f -> f.getFileName().toString().endsWith(".pw.toml")).toList();
        }
        for (Path record : records) {
            Map<String, String> values = Toml.read(Files.readString(record));
            String fileName = values.get("filename");
            if (fileName == null || fileName.contains("/") || fileName.contains("\\")) {
                continue;
            }
            Path jar = mods.resolve(fileName);
            if (!Files.isRegularFile(jar)) {
                continue;
            }
            String sha1 = FileHashes.sha1(jar);
            if (!sameFile(jar, sha1, values.get("download.hash-format"),
                    values.get("download.hash"))) {
                continue;
            }
            boolean clientOnly = "client".equalsIgnoreCase(values.get("side"));
            String name = values.getOrDefault("name", fileName);
            String projectId = values.get("update.curseforge.project-id");
            String fileId = values.get("update.curseforge.file-id");
            String slug = record.getFileName().toString();
            slug = slug.substring(0, slug.length() - ".pw.toml".length()).toLowerCase(Locale.ROOT);
            if (projectId != null && fileId != null && SLUG.matcher(slug).matches()) {
                entries.put(sha1, new CurseForgeInstance.Entry(name,
                        "https://www.curseforge.com/minecraft/mc-mods/" + slug + "/files/" + fileId,
                        projectId, fileId, clientOnly));
            } else {
                // Not from CurseForge: no page, but the side still counts.
                entries.put(sha1, new CurseForgeInstance.Entry(name, null, null, null, clientOnly));
            }
        }
        return entries;
    }

    private static boolean sameFile(Path jar, String sha1, String format, String hash)
            throws IOException {
        if (format == null || hash == null) {
            return true;
        }
        return switch (format.toLowerCase(Locale.ROOT)) {
            case "sha1" -> hash.equalsIgnoreCase(sha1);
            case "sha512" -> hash.equalsIgnoreCase(FileHashes.sha512(jar));
            default -> true;
        };
    }

    /**
     * Just enough TOML for Prism's mod records: tables, and keys with string, number or
     * boolean values, flattened to "table.key". Arrays and inline tables are skipped.
     *
     * @author Mark Gottschling on 12/21/2026
     */
    static final class Toml {
        private Toml() {}

        static Map<String, String> read(String text) {
            Map<String, String> values = new HashMap<>();
            String table = "";
            int depth = 0;
            for (String raw : text.split("\\R")) {
                String line = raw.strip();
                if (depth > 0) {
                    depth += brackets(line);
                    continue;
                }
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                if (line.startsWith("[") && line.endsWith("]") && !line.startsWith("[[")) {
                    table = unquote(line.substring(1, line.length() - 1).strip()) + ".";
                    continue;
                }
                int equals = line.indexOf('=');
                if (equals <= 0) {
                    continue;
                }
                String key = unquote(line.substring(0, equals).strip());
                String value = line.substring(equals + 1).strip();
                if (value.startsWith("[") || value.startsWith("{")) {
                    depth = brackets(value);
                    continue;
                }
                values.put(table + key, value.startsWith("\"") ? string(value)
                        : value.startsWith("'") ? literal(value) : bare(value));
            }
            return values;
        }

        private static int brackets(String text) {
            int depth = 0;
            char quote = 0;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (quote == '"' && c == '\\') {
                    i++;
                } else if (quote != 0) {
                    if (c == quote) {
                        quote = 0;
                    }
                } else if (c == '"' || c == '\'') {
                    quote = c;
                } else if (c == '[' || c == '{') {
                    depth++;
                } else if (c == ']' || c == '}') {
                    depth--;
                }
            }
            return depth;
        }

        private static String unquote(String key) {
            return key.startsWith("\"") ? string(key) : key.startsWith("'") ? literal(key) : key;
        }

        /** A 'literal string', which has no escapes. */
        private static String literal(String value) {
            int end = value.indexOf('\'', 1);
            return end < 0 ? value.substring(1) : value.substring(1, end);
        }

        private static String bare(String value) {
            int comment = value.indexOf('#');
            return (comment >= 0 ? value.substring(0, comment) : value).strip();
        }

        private static String string(String value) {
            StringBuilder out = new StringBuilder();
            for (int i = 1; i < value.length(); i++) {
                char c = value.charAt(i);
                if (c == '"') {
                    break;
                }
                if (c == '\\' && i + 1 < value.length()) {
                    char next = value.charAt(++i);
                    switch (next) {
                        case 'n' -> out.append('\n');
                        case 't' -> out.append('\t');
                        case 'u' -> {
                            if (i + 4 < value.length()) {
                                out.append((char) Integer.parseInt(value.substring(i + 1, i + 5), 16));
                                i += 4;
                            }
                        }
                        default -> out.append(next);
                    }
                } else {
                    out.append(c);
                }
            }
            return out.toString();
        }
    }
}
