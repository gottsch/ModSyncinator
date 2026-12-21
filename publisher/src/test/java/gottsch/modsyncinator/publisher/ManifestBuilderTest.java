package gottsch.modsyncinator.publisher;

import gottsch.modsyncinator.core.manifest.PackManifest.Loader;
import gottsch.modsyncinator.core.manifest.PackManifest.Mode;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.manifest.PackManifest.SourceType;
import gottsch.modsyncinator.core.sync.FileHashes;
import gottsch.modsyncinator.publisher.ManifestBuilder.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Mark Gottschling on 12/19/2026
 */
class ManifestBuilderTest {
    private static final String PAGE = "https://www.curseforge.com/minecraft/mc-mods/x/files/1";

    @TempDir
    Path temp;
    private Path server;
    private Path client;
    private static PublisherConfig.Artwork artwork;
    private final Map<String, ModCatalog.Match> online = new HashMap<>();
    private final ModCatalog catalog = new ModCatalog() {
        @Override
        public Map<String, Match> findBySha1(Collection<String> hashes) {
            Map<String, Match> found = new HashMap<>(online);
            found.keySet().retainAll(hashes);
            return found;
        }

        @Override
        public Optional<String> findSameVersion(String modId, String file, String loader, String mc) {
            return modId.equals("geckolib") ? Optional.of("near match") : Optional.empty();
        }
    };

    @BeforeEach
    void setUp() throws IOException {
        artwork = null;
        server = Files.createDirectories(temp.resolve("server"));
        client = Files.createDirectories(temp.resolve("client"));
    }

    @Test
    void takesNameSideAndSourceFromTheCatalog() throws IOException {
        publish(jar(server, "a.jar"), "Mod A", Side.SERVER);
        publish(jar(server, "b.jar"), "Mod B", null);
        jar(server, "off.jar.disabled");

        Result result = build(Map.of(), Map.of());
        assertTrue(result.isUsable(), result.toString());
        assertEquals(List.of("mods/a.jar", "mods/b.jar"),
                result.manifest().files().stream().map(PackFile::path).toList());
        assertEquals("Mod A", file(result, "a.jar").name());
        assertEquals(Side.SERVER, file(result, "a.jar").side());
        assertEquals(Side.BOTH, file(result, "b.jar").side());
    }

    @Test
    void clientFolderIsClientOnlyUnlessTheServerHasTheJarToo() throws IOException {
        publish(jar(client, "map.jar"), "Map", Side.BOTH);
        publish(jar(client, "both.jar"), "Both", Side.BOTH);
        jar(server, "both.jar");
        Result result = build(Map.of(), Map.of());
        assertEquals(Side.CLIENT, file(result, "map.jar").side());
        assertEquals(Side.BOTH, file(result, "both.jar").side());
    }

    @Test
    void reportsJarsWithoutADownloadAndSuggestsANearMatch() throws IOException {
        Path jar = server.resolve("geckolib.jar");
        try (OutputStream out = Files.newOutputStream(jar); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("META-INF/mods.toml"));
            zip.write("[[mods]]\n  modId = \"geckolib\" #id\n".getBytes(StandardCharsets.UTF_8));
        }
        jar(server, "mystery.jar");
        Result result = build(Map.of(), Map.of());
        assertFalse(result.isUsable());
        assertEquals("near match", result.unresolved().get(0).suggestion());
        assertNull(result.unresolved().get(1).suggestion());
    }

    @Test
    void overridesCorrectSideAddSourcesAndSkip() throws IOException {
        publish(jar(server, "a-1.jar"), "Mod A", Side.SERVER);
        jar(server, "mine-1.jar");
        jar(server, "cf-1.jar");
        jar(server, "skip-1.jar");
        Result result = build(Map.of(
                "a-*.jar", new PublisherConfig.Override(Side.BOTH, false, null, null, false),
                "mine-*.jar", new PublisherConfig.Override(null, null,
                        "https://github.com/x/y/releases/download/1/mine-1.jar", null, false),
                "cf-*.jar", new PublisherConfig.Override(null, null, null, PAGE, false),
                "skip-*.jar", new PublisherConfig.Override(null, null, null, null, true)), Map.of());
        assertTrue(result.isUsable(), result.toString());
        assertEquals(3, result.manifest().files().size());
        assertEquals(Side.BOTH, file(result, "a-1.jar").side());
        assertFalse(file(result, "a-1.jar").isRequired());
        assertEquals(SourceType.DIRECT, file(result, "mine-1.jar").sources().get(0).type());
        assertEquals(PAGE, file(result, "cf-1.jar").sources().get(0).page());
    }

    @Test
    void curseForgeIsTheMainSource() throws IOException {
        String hash = jar(server, "a.jar");
        publish(hash, "Modrinth name", Side.CLIENT);
        Result result = build(Map.of(),
                Map.of(hash, new CurseForgeInstance.Entry("CurseForge name", PAGE, "12", "34")));
        assertTrue(result.isUsable(), result.toString());
        PackFile file = file(result, "a.jar");
        assertEquals(List.of(SourceType.CURSEFORGE, SourceType.MODRINTH),
                file.sources().stream().map(s -> s.type()).toList());
        assertEquals("CurseForge name", file.name());
        assertEquals("12", file.sources().get(0).projectId());
        assertEquals("34", file.sources().get(0).versionId());
        // The owner has it on the server, whatever Modrinth calls it.
        assertEquals(Side.BOTH, file.side());
    }

    @Test
    void rejectsCurseForgeIdsThatAreNotNumbers() throws IOException {
        String hash = jar(server, "a.jar");
        Result result = build(Map.of(),
                Map.of(hash, new CurseForgeInstance.Entry("A", PAGE, "../x", "34")));
        assertFalse(result.isUsable());
    }

    @Test
    void readsFilePagesFromACurseForgeInstance() throws IOException {
        Files.writeString(temp.resolve("minecraftinstance.json"), """
                \uFEFF{"installedAddons": [{"addonID": 7, "name": "A", "webSiteURL": "https://www.curseforge.com/a",
                  "installedFile": {"id": 42, "hashes": [{"type": 2, "value": "md5"},
                    {"type": 1, "value": "abc"}]}}, {"name": "B"}]}""");
        assertEquals(Map.of("abc", new CurseForgeInstance.Entry(
                        "A", "https://www.curseforge.com/a/files/42", "7", "42")),
                CurseForgeInstance.read(temp));
    }

    @Test
    void readsACurseForgeProfile() throws IOException {
        Files.writeString(temp.resolve("minecraftinstance.json"), """
                {"name": "Pack", "gameVersion": "1.20.1",
                 "baseModLoader": {"name": "forge-47.4.32", "minecraftVersion": "1.20.1"},
                 "installedAddons": [{"addonID": 7, "name": "A", "webSiteURL": "https://www.curseforge.com/a",
                  "installedFile": {"id": 42, "gameVersion": ["1.20.1", "Forge", "Client"],
                    "hashes": [{"type": 1, "value": "abc"}]}}]}""");
        CurseForgeInstance.Profile profile = CurseForgeInstance.readProfile(temp);
        assertEquals("Pack", profile.name());
        assertEquals("1.20.1", profile.minecraft());
        assertEquals(new Loader("forge", "47.4.32"), profile.loader());
        assertTrue(profile.entries().get("abc").clientOnly());
    }

    @Test
    void namesLoadersTheWayTheManifestDoes() {
        assertEquals(new Loader("neoforge", "21.1.197"), CurseForgeInstance.loader(
                new CurseForgeInstance.BaseModLoader("neoforge-21.1.197", "1.21.1"), "1.21.1"));
        assertEquals(new Loader("fabric", "0.16.10"), CurseForgeInstance.loader(
                new CurseForgeInstance.BaseModLoader("fabric-0.16.10-1.21.1", null), "1.21.1"));
        assertNull(CurseForgeInstance.loader(null, "1.21.1"));
    }

    @Test
    void aProfileModTaggedForTheClientIsClientOnly() throws IOException {
        String clientHash = jar(server, "client.jar");
        String bothHash = jar(server, "both.jar");
        Result result = new ManifestBuilder(config(Map.of(), List.of()), temp, catalog, Map.of(
                clientHash, new CurseForgeInstance.Entry("C", PAGE, "1", "2", true),
                bothHash, new CurseForgeInstance.Entry("B", PAGE, "3", "4", false)))
                .buildFromProfile(server, null);
        assertTrue(result.isUsable(), result.toString());
        assertEquals(Side.CLIENT, file(result, "client.jar").side());
        assertEquals(Side.BOTH, file(result, "both.jar").side());
    }

    @Test
    void packJsonAndTheProfileHaveToAgreeOnTheGame() {
        CurseForgeInstance.Profile profile = new CurseForgeInstance.Profile("P", "1.20.1",
                new Loader("forge", "47.4.32"), Map.of());
        PublisherConfig noGame = new PublisherConfig("p", "P", "1", null, null, List.of(), null,
                null, null, null, null);
        assertNull(PublisherMain.Build.gameMismatch(noGame, profile));
        PublisherConfig filled = noGame.withGame(profile.minecraft(), profile.loader());
        assertEquals("1.20.1", filled.minecraft());
        assertEquals(new Loader("forge", "47.4.32"), filled.loader());
        // config() says Forge 47.4.10.
        assertTrue(PublisherMain.Build.gameMismatch(config(Map.of(), List.of()), profile)
                .contains("47.4.10"));
        assertTrue(PublisherMain.Build.gameMismatch(new PublisherConfig("p", "P", "1", "1.21.1",
                null, List.of(), null, null, null, null, null), profile).contains("1.21.1"));
    }

    @Test
    void extraFilesAreSeededByDefault() throws IOException {
        Files.writeString(temp.resolve("x.toml"), "x");
        Result result = new ManifestBuilder(config(Map.of(), List.of(new PublisherConfig.ExtraFile(
                "config/x.toml", "x.toml", "https://raw.githubusercontent.com/x/y/main/x.toml", null, null))),
                temp, catalog, Map.of()).build(server, null);
        assertTrue(result.isUsable(), result.toString());
        assertEquals(Mode.SEED, result.manifest().files().get(0).mode());
    }

    @Test
    void describesArtworkAndRejectsFilesThatAreNotImages() throws IOException {
        Path banner = temp.resolve("art/banner.png");
        Files.createDirectories(banner.getParent());
        ImageIO.write(new BufferedImage(4, 2, BufferedImage.TYPE_INT_RGB), "png", banner.toFile());
        artwork = new PublisherConfig.Artwork("art/banner.png", null);
        Result result = build(Map.of(), Map.of());
        assertTrue(result.isUsable(), result.toString());
        assertEquals("banner.png", result.manifest().artwork().banner().file());
        assertEquals(FileHashes.sha512(banner), result.manifest().artwork().banner().sha512());
        assertNull(result.manifest().artwork().icon());

        Files.writeString(temp.resolve("banner.png"), "not an image");
        artwork = new PublisherConfig.Artwork("art/banner.png", "banner.png");
        assertEquals(2, build(Map.of(), Map.of()).problems().size());
    }

    @Test
    void theExampleConfigIsValid() throws IOException {
        Result result = new ManifestBuilder(PublisherConfig.example(), temp, catalog, Map.of())
                .build(server, null);
        assertEquals(List.of(), result.problems());
    }

    private Result build(Map<String, PublisherConfig.Override> overrides,
                         Map<String, CurseForgeInstance.Entry> curseForge) throws IOException {
        return new ManifestBuilder(config(overrides, null), temp, catalog, curseForge)
                .build(server, client);
    }

    private static PublisherConfig config(Map<String, PublisherConfig.Override> overrides,
                                          List<PublisherConfig.ExtraFile> extraFiles) {
        return new PublisherConfig("pack", "Pack", "1", "1.20.1", new Loader("forge", "47.4.10"),
                List.of(), null, artwork, overrides, extraFiles, null);
    }

    private static PackFile file(Result result, String name) {
        return result.manifest().files().stream()
                .filter(f -> f.path().equals("mods/" + name)).findFirst().orElseThrow();
    }

    /** Creates a jar whose content is its name, and returns its SHA-1. */
    private static String jar(Path folder, String name) throws IOException {
        Path file = folder.resolve(name);
        Files.writeString(file, name);
        return FileHashes.sha1(file);
    }

    private void publish(String sha1, String name, Side side) {
        online.put(sha1, new ModCatalog.Match(name, side, "p", "v", "https://cdn.modrinth.com/" + sha1));
    }
}
