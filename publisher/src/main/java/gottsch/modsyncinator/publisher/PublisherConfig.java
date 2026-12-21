package gottsch.modsyncinator.publisher;

import com.google.gson.JsonParseException;
import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest.Loader;
import gottsch.modsyncinator.core.manifest.PackManifest.Mode;
import gottsch.modsyncinator.core.manifest.PackManifest.PlayerMods;
import gottsch.modsyncinator.core.manifest.PackManifest.Policy;
import gottsch.modsyncinator.core.manifest.PackManifest.Server;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.sync.SyncPlanner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the server owner writes by hand (pack.json); the rest of the manifest is
 * worked out from the jars.
 *
 * @param overrides corrections, keyed by a file name pattern such as "jei-*.jar"
 * @param extraFiles files that aren't mods, such as configs
 * @param page settings for the pack page, or null for the usual ones
 *
 * @author Mark Gottschling on 12/19/2026
 */
public record PublisherConfig(
        String id,
        String name,
        String version,
        String minecraft,
        Loader loader,
        List<Server> servers,
        Policy policy,
        Artwork artwork,
        Map<String, Override> overrides,
        List<ExtraFile> extraFiles,
        Page page) {

    /**
     * Images for the window, as paths relative to pack.json. Either may be left out.
     *
     * @param banner wide image, shown about 4.5 times as wide as it is high
     * @param icon square image
     */
    public record Artwork(String banner, String icon) {}

    /**
     * @param download where players get ModSyncinator, if not its usual download page
     * @param write false to leave the pack page out
     */
    public record Page(String download, Boolean write) {
        public boolean isWritten() {
            return write == null || write;
        }
    }

    /**
     * Any part may be left out.
     *
     * @param url a direct download, for jars that aren't on Modrinth
     * @param page a CurseForge file page, for jars that are only there
     * @param skip leaves the jar out of the manifest
     */
    public record Override(Side side, Boolean required, String url, String page, boolean skip) {}

    /**
     * @param path where it goes in the game folder
     * @param file the local copy, relative to pack.json
     * @param url where players download it
     */
    public record ExtraFile(String path, String file, String url, Side side, Mode mode) {}

    public static PublisherConfig read(Path file) throws IOException {
        try {
            PublisherConfig config =
                    ManifestIO.GSON.fromJson(Files.readString(file), PublisherConfig.class);
            if (config == null) {
                throw new IOException(file + " is empty");
            }
            return config;
        } catch (JsonParseException e) {
            throw new IOException(file + " is not valid: " + e.getMessage(), e);
        }
    }

    public static PublisherConfig example() {
        Map<String, Override> overrides = new LinkedHashMap<>();
        overrides.put("example-server-only-*.jar",
                new Override(Side.SERVER, null, null, null, false));
        return new PublisherConfig("my-pack", "My Pack", "1.0.0", "1.20.1",
                new Loader("forge", "47.4.10"),
                List.of(new Server("My Server", "play.example.com")),
                new Policy(PlayerMods.OPEN, List.of(), List.of()),
                null, overrides, List.of(), null);
    }

    /**
     * The example, named after a launcher profile, with no game or loader so that build
     * takes them from the profile.
     */
    static PublisherConfig fromProfile(String profileName, PublisherConfig example) {
        String name = profileName == null || profileName.isBlank() ? example.name()
                : profileName.strip();
        String id = name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        return new PublisherConfig(id.isEmpty() ? example.id() : id, name, example.version(),
                null, null, example.servers(), example.policy(), null, example.overrides(),
                example.extraFiles(), null);
    }

    /** This config with the game version and loader filled in where pack.json leaves them out. */
    public PublisherConfig withGame(String minecraft, Loader loader) {
        return new PublisherConfig(id, name, version,
                this.minecraft != null ? this.minecraft : minecraft,
                this.loader != null ? this.loader : loader,
                servers, policy, artwork, overrides, extraFiles, page);
    }

    /** The first override whose pattern matches, or null. */
    Override overrideFor(String fileName) {
        if (overrides == null) {
            return null;
        }
        return overrides.entrySet().stream()
                .filter(e -> SyncPlanner.globMatches(e.getKey(), fileName))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }
}
