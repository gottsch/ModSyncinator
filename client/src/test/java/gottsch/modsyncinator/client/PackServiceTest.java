package gottsch.modsyncinator.client;

import gottsch.modsyncinator.client.app.PackChange;
import gottsch.modsyncinator.client.app.PackChange.Kind;
import gottsch.modsyncinator.client.app.PackService;
import gottsch.modsyncinator.client.app.PackService.Status;
import gottsch.modsyncinator.client.launcher.CurseForgeAdapter;
import gottsch.modsyncinator.client.launcher.LauncherType;
import gottsch.modsyncinator.client.launcher.PackInstance;
import gottsch.modsyncinator.client.launcher.PrismAdapter;
import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.Artwork;
import gottsch.modsyncinator.core.manifest.PackManifest.ArtworkImage;
import gottsch.modsyncinator.core.manifest.PackManifest.Hashes;
import gottsch.modsyncinator.core.manifest.PackManifest.Loader;
import gottsch.modsyncinator.core.manifest.PackManifest.Mode;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.manifest.PackManifest.Source;
import gottsch.modsyncinator.core.manifest.PackManifest.SourceType;
import gottsch.modsyncinator.core.sync.FileHashes;
import gottsch.modsyncinator.core.sync.SyncPlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The steps behind the window, without opening it.
 *
 * @author Mark Gottschling on 12/19/2026
 */
class PackServiceTest {
    @TempDir
    Path temp;
    private Path curseForge;
    private Path prism;
    private Path downloads;
    private Path manifestFile;
    private Artwork artwork;
    private PackService service;

    @BeforeEach
    void setUp() throws IOException {
        curseForge = temp.resolve("curseforge");
        prism = temp.resolve("prism");
        downloads = Files.createDirectories(temp.resolve("downloads"));
        manifestFile = temp.resolve("manifest.json");
        service = new PackService(new CurseForgeAdapter(curseForge), new PrismAdapter(prism),
                downloads);
    }

    @Test
    void offersOnlyLaunchersThatAreInstalled() throws IOException {
        assertEquals(List.of(), service.launchers());
        assertEquals(List.of(), service.installed());
        Files.createDirectories(prism);
        assertEquals(List.of(LauncherType.PRISM), service.launchers());
        Files.createDirectories(curseForge.resolve("Instances"));
        assertEquals(List.of(LauncherType.CURSEFORGE, LauncherType.PRISM), service.launchers());
    }

    @Test
    void installsAndUpdatesInPrism() throws IOException {
        Files.createDirectories(prism);
        String address = publish("1", file("mod-1.20.1-1.0.jar"), file("gone-1.jar"));
        PackInstance pack = service.createInPrism(service.source(address).read(), address);
        assertEquals(List.of(pack), service.installed());
        Status fresh = service.check(pack);
        assertNull(fresh.installedVersion());
        assertEquals(2, fresh.changes().size());
        assertTrue(fresh.waitingFor().isEmpty());

        var result = service.sync(pack, fresh.manifest(), (file, number, total) -> {});
        assertEquals(2, result.manualDownloads().size());
        assertEquals(2, service.notDownloaded(result.manualDownloads()).size());
        save("mod-1.20.1-1.0.jar");
        assertEquals(1, service.notDownloaded(result.manualDownloads()).size());
        save("gone-1.jar");
        assertTrue(service.sync(pack, fresh.manifest(), (file, number, total) -> {}).isComplete());
        assertEquals(List.of(), service.check(pack).changes());

        publish("2", file("mod-1.20.1-2.0.jar"), file("new.jar"));
        Status update = service.check(pack);
        assertEquals("1", update.installedVersion());
        assertEquals(List.of(Kind.UPDATE, Kind.ADD, Kind.REMOVE),
                update.changes().stream().map(PackChange::kind).toList());
    }

    @Test
    void waitsForCurseForgeOnlyUntilTheFirstSync() throws IOException {
        Files.createDirectories(curseForge.resolve("Instances"));
        String address = publish("1", file("a.jar"));
        PackManifest manifest = service.source(address).read();
        Path zip = service.writeCurseForgePack(manifest, address);
        assertTrue(Files.exists(zip));
        assertTrue(service.findInCurseForge(manifest, address).isEmpty());

        Path game = Files.createDirectories(curseForge.resolve("Instances/Mine/mods")).getParent();
        Files.writeString(game.resolve("modsyncinator.json"),
                "{\"packId\": \"pack\", \"address\": \"" + address + "\"}");
        Files.writeString(game.resolve("minecraftinstance.json"),
                "{\"gameVersion\": \"1.20.1\", \"baseModLoader\": {\"name\": \"forge-47.2.0\"}}");
        PackInstance pack = service.findInCurseForge(manifest, address).orElseThrow();
        assertEquals("Mine", pack.name());
        assertEquals(1, service.check(pack).waitingFor().size());
        assertTrue(service.check(pack).needsVersionChange());

        Files.writeString(game.resolve("mods/a.jar"), "a.jar");
        assertTrue(service.check(pack).waitingFor().isEmpty());
        assertTrue(service.sync(pack, manifest, (file, number, total) -> {}).isComplete());
        Files.delete(game.resolve("mods/a.jar"));
        assertTrue(service.check(pack).waitingFor().isEmpty());
    }

    @Test
    void findsTheNewestOfSeveralImports() throws IOException {
        String address = publish("1", file("a.jar"));
        PackManifest manifest = service.source(address).read();
        profile("My Pack", "My Pack", "2026-12-20T03:01:55.719521Z", address);
        profile("My Pack (1)", "My Pack", "2026-12-22T12:55:16.9109152Z", address);
        profile("My Pack (2)", "My Pack", "not a date", address);
        assertEquals("My Pack (1)",
                service.findInCurseForge(manifest, address).orElseThrow().name());
    }

    @Test
    void noticesAProfileWithThePacksName() throws IOException {
        PackManifest manifest = service.source(publish("1", file("a.jar"))).read();
        profile("Other", "Other", null, null);
        Path broken = Files.createDirectories(curseForge.resolve("Instances/Broken"));
        Files.writeString(broken.resolve("minecraftinstance.json"), "{");
        assertFalse(service.isNameTakenInCurseForge(manifest));
        profile("Renamed later", "my pack", null, null);
        assertTrue(service.isNameTakenInCurseForge(manifest));
    }

    /** A CurseForge profile, which is only ours if it has an address. */
    private void profile(String folder, String name, String installDate, String address)
            throws IOException {
        Path game = Files.createDirectories(curseForge.resolve("Instances").resolve(folder));
        Files.writeString(game.resolve("minecraftinstance.json"), "{\"name\": \"" + name + "\""
                + (installDate == null ? "" : ", \"installDate\": \"" + installDate + "\"") + "}");
        if (address != null) {
            Files.writeString(game.resolve("modsyncinator.json"),
                    "{\"packId\": \"pack\", \"address\": \"" + address + "\"}");
        }
    }

    @Test
    void artworkDoesNotGetInTheWayOfSyncing() throws IOException {
        Files.createDirectories(prism);
        Path icon = Files.writeString(temp.resolve("icon.png"), "icon");
        artwork = new Artwork(null, new ArtworkImage("icon.png", 4, FileHashes.sha512(icon)));
        String address = publish("1", file("a.jar"));
        PackManifest manifest = service.source(address).read();
        PackInstance pack = service.createInPrism(manifest, address);
        assertNull(PackService.icon(pack));
        assertTrue(service.updateArtwork(pack, manifest));
        save("a.jar");
        assertTrue(service.sync(pack, manifest, (file, number, total) -> {}).isComplete());
        assertEquals("icon", Files.readString(PackService.icon(pack)));
        assertFalse(service.updateArtwork(pack, manifest));
        assertEquals(List.of(), service.check(pack).changes());
    }

    @Test
    void refusesLinksThatAreNotHttps() {
        for (String bad : List.of("http://example.com/m.json", "example.com", "C:\\no<pe>",
                "ftp://example.com/m.json", "file:relative")) {
            assertThrows(IOException.class, () -> service.source(bad), bad);
        }
    }

    @Test
    void pairsFilesOfTheSameMod() {
        SyncPlan plan = new SyncPlan(
                List.of(named("mods/treasure2-1.20.1-4.2.3.jar", "Treasure2"),
                        named("mods/treasure2_loot-1.20.1-1.0.jar", "Loot")),
                List.of("mods/treasure2-1.20.1-4.0.3.jar", "mods/journeymap-forge-1.20.1-6.0.jar"),
                List.of("mods/cheat.jar"), List.of(), Map.of());
        assertEquals(List.of(
                new PackChange(Kind.UPDATE, "Treasure2", "New file: treasure2-1.20.1-4.2.3.jar"),
                new PackChange(Kind.ADD, "Loot", "treasure2_loot-1.20.1-1.0.jar"),
                new PackChange(Kind.REMOVE, "journeymap-forge-1.20.1-6.0.jar",
                        "No longer in the pack"),
                new PackChange(Kind.SET_ASIDE, "cheat.jar",
                        "Not allowed by this pack. A copy is kept.")),
                PackChange.describe(plan));
    }

    private String publish(String version, PackFile... files) throws IOException {
        Files.writeString(manifestFile, ManifestIO.write(new PackManifest(1, "pack", "My Pack",
                version, null, "1.20.1", new Loader("forge", "47.4.32"), List.of(), null,
                artwork, List.of(files))));
        return service.source(manifestFile.toString()).address();
    }

    private void save(String name) throws IOException {
        Files.writeString(downloads.resolve(name), name);
    }

    private static PackFile named(String path, String name) {
        return new PackFile(path, name, Side.BOTH, null, Mode.ENFORCE, 0, null, List.of());
    }

    /** A mod whose content is its name, and that only CurseForge has. */
    private PackFile file(String name) throws IOException {
        Path jar = Files.writeString(temp.resolve("content"), name);
        return new PackFile("mods/" + name, name, Side.BOTH, null, Mode.ENFORCE, Files.size(jar),
                new Hashes(null, FileHashes.sha512(jar)),
                List.of(new Source(SourceType.CURSEFORGE, null,
                        "https://www.curseforge.com/minecraft/mc-mods/x/files/1", "7", "11")));
    }
}
