package gottsch.modsyncinator.publisher;

import com.google.gson.JsonParseException;
import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest.Loader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads which CurseForge page each jar came from, out of the record the
 * CurseForge app keeps in its instance folder. This needs no API key.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class CurseForgeInstance {
    private static final int SHA1 = 1;

    private record Instance(String name, String gameVersion, BaseModLoader baseModLoader,
                            List<Addon> installedAddons) {}

    record BaseModLoader(String name, String minecraftVersion) {}

    private record Addon(long addonID, String name, String webSiteURL, InstalledFile installedFile) {}

    private record InstalledFile(long id, List<Hash> hashes, List<String> gameVersion) {}

    private record Hash(int type, String value) {}

    /**
     * A jar's name, its file page on curseforge.com, and the IDs that make up a pack.
     *
     * @param clientOnly CurseForge tags the file for the client and not the server
     */
    public record Entry(String name, String page, String projectId, String fileId,
                        boolean clientOnly) {

        public Entry(String name, String page, String projectId, String fileId) {
            this(name, page, projectId, fileId, false);
        }
    }

    /**
     * A CurseForge app profile, enough to build a pack from.
     *
     * @param loader null if the profile has no mod loader
     * @param entries by SHA-1
     */
    public record Profile(String name, String minecraft, Loader loader, Map<String, Entry> entries) {}

    private CurseForgeInstance() {}

    /** @return the entries by SHA-1, so a jar that was swapped out isn't matched by name */
    public static Map<String, Entry> read(Path instanceDir) throws IOException {
        return readProfile(instanceDir).entries();
    }

    public static Profile readProfile(Path instanceDir) throws IOException {
        Path file = instanceDir.resolve("minecraftinstance.json");
        if (!Files.isRegularFile(file)) {
            throw new IOException(instanceDir + " isn't a CurseForge profile folder: it has no "
                    + "minecraftinstance.json");
        }
        Instance instance;
        try {
            String json = Files.readString(file);
            instance = ManifestIO.GSON.fromJson(
                    json.startsWith("\uFEFF") ? json.substring(1) : json, Instance.class);
        } catch (JsonParseException e) {
            throw new IOException("Couldn't read " + file, e);
        }
        if (instance == null) {
            throw new IOException(file + " is empty");
        }
        return new Profile(instance.name(), instance.gameVersion(),
                loader(instance.baseModLoader(), instance.gameVersion()), entries(instance));
    }

    /**
     * CurseForge names the loader like forge-47.4.32, neoforge-21.1.197 or
     * fabric-0.16.10-1.21.1.
     */
    static Loader loader(BaseModLoader base, String minecraft) {
        if (base == null || base.name() == null) {
            return null;
        }
        String name = base.name();
        int dash = name.indexOf('-');
        if (dash <= 0 || dash == name.length() - 1) {
            return null;
        }
        String type = name.substring(0, dash).toLowerCase(Locale.ROOT);
        String version = name.substring(dash + 1);
        String game = base.minecraftVersion() != null ? base.minecraftVersion() : minecraft;
        if (game != null && version.endsWith("-" + game)) {
            version = version.substring(0, version.length() - game.length() - 1);
        }
        return new Loader(type, version);
    }

    private static Map<String, Entry> entries(Instance instance) {
        Map<String, Entry> entries = new HashMap<>();
        if (instance.installedAddons() == null) {
            return entries;
        }
        for (Addon addon : instance.installedAddons()) {
            InstalledFile installed = addon.installedFile();
            if (addon.webSiteURL() == null || installed == null || installed.hashes() == null) {
                continue;
            }
            String page = addon.webSiteURL() + "/files/" + installed.id();
            List<String> tags = installed.gameVersion() == null ? List.of() : installed.gameVersion();
            boolean clientOnly = tags.contains("Client") && !tags.contains("Server");
            for (Hash hash : installed.hashes()) {
                if (hash.type() == SHA1) {
                    entries.put(hash.value(), new Entry(addon.name(), page,
                            Long.toString(addon.addonID()), Long.toString(installed.id()),
                            clientOnly));
                }
            }
        }
        return entries;
    }
}
