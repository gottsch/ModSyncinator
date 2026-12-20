package gottsch.modsyncinator.publisher;

import com.google.gson.JsonParseException;
import gottsch.modsyncinator.core.manifest.ManifestIO;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads which CurseForge page each jar came from, out of the record the
 * CurseForge app keeps in its instance folder. This needs no API key.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class CurseForgeInstance {
    private static final int SHA1 = 1;

    private record Instance(List<Addon> installedAddons) {}

    private record Addon(long addonID, String name, String webSiteURL, InstalledFile installedFile) {}

    private record InstalledFile(long id, List<Hash> hashes) {}

    private record Hash(int type, String value) {}

    /** A jar's name, its file page on curseforge.com, and the IDs that make up a pack. */
    public record Entry(String name, String page, String projectId, String fileId) {}

    private CurseForgeInstance() {}

    /** @return the entries by SHA-1, so a jar that was swapped out isn't matched by name */
    public static Map<String, Entry> read(Path instanceDir) throws IOException {
        Path file = instanceDir.resolve("minecraftinstance.json");
        Instance instance;
        try {
            String json = Files.readString(file);
            instance = ManifestIO.GSON.fromJson(
                    json.startsWith("\uFEFF") ? json.substring(1) : json, Instance.class);
        } catch (JsonParseException e) {
            throw new IOException("Couldn't read " + file, e);
        }
        Map<String, Entry> entries = new HashMap<>();
        if (instance == null || instance.installedAddons() == null) {
            return entries;
        }
        for (Addon addon : instance.installedAddons()) {
            InstalledFile installed = addon.installedFile();
            if (addon.webSiteURL() == null || installed == null || installed.hashes() == null) {
                continue;
            }
            String page = addon.webSiteURL() + "/files/" + installed.id();
            for (Hash hash : installed.hashes()) {
                if (hash.type() == SHA1) {
                    entries.put(hash.value(), new Entry(addon.name(), page,
                            Long.toString(addon.addonID()), Long.toString(installed.id())));
                }
            }
        }
        return entries;
    }
}
