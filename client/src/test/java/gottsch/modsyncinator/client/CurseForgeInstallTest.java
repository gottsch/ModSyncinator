package gottsch.modsyncinator.client;

import com.google.gson.JsonObject;
import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.Hashes;
import gottsch.modsyncinator.core.manifest.PackManifest.Loader;
import gottsch.modsyncinator.core.manifest.PackManifest.Mode;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.Server;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.manifest.PackManifest.Source;
import gottsch.modsyncinator.core.manifest.PackManifest.SourceType;
import gottsch.modsyncinator.core.sync.FileHashes;
import gottsch.modsyncinator.core.sync.InstanceState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the real commands, with the CurseForge app's part of the work simulated.
 *
 * @author Mark Gottschling on 12/19/2026
 */
class CurseForgeInstallTest {
    @TempDir
    Path temp;
    private Path curseForge;
    private Path downloads;
    private Path manifest;

    @BeforeEach
    void setUp() throws IOException {
        curseForge = Files.createDirectories(temp.resolve("curseforge"));
        Files.createDirectories(curseForge.resolve("Instances"));
        downloads = Files.createDirectories(temp.resolve("downloads"));
        manifest = temp.resolve("manifest.json");
        publish("47.4.32", file("a.jar", Side.BOTH, "11"), file("server.jar", Side.SERVER, "12"),
                file("manual.jar", Side.CLIENT, null));
    }

    @Test
    void packListsOnlyThePlayersCurseForgeFiles() throws IOException {
        assertEquals(ClientMain.CURSEFORGE_STEP_NEEDED, install());
        assertEquals(Set.of("pack-curseforge.zip"), names(downloads));
        try (ZipFile zip = new ZipFile(zip().toFile())) {
            assertEquals(ManifestIO.GSON.fromJson("""
                    {"minecraft": {"version": "1.20.1",
                       "modLoaders": [{"id": "forge-47.4.32", "primary": true}]},
                     "manifestType": "minecraftModpack", "manifestVersion": 1,
                     "name": "My Pack", "version": "1", "author": "",
                     "files": [{"projectID": 7, "fileID": 11, "required": true}],
                     "overrides": "overrides"}""", JsonObject.class),
                    ManifestIO.GSON.fromJson(read(zip, "manifest.json"), JsonObject.class));
        }
    }

    @Test
    void waitsForTheImportThenAddsTheRest() throws IOException {
        install();
        Path game = importPack("forge-47.4.32");
        Files.writeString(downloads.resolve("manual.jar"), "manual.jar");

        assertEquals(ClientMain.CURSEFORGE_STEP_NEEDED, install());
        assertNull(InstanceState.read(game));

        Files.writeString(Files.createDirectories(game.resolve("mods")).resolve("a.jar"), "a.jar");
        assertEquals(ClientMain.OK, install());
        assertEquals(Set.of("a.jar", "manual.jar"), names(game.resolve("mods")));
        assertEquals(Set.of("mods/a.jar", "mods/manual.jar"),
                InstanceState.read(game).files().keySet());
        assertTrue(Files.exists(game.resolve("servers.dat")));
    }

    @Test
    void updatesReplaceFilesTheAppInstalled() throws IOException {
        install();
        Path game = importPack("forge-47.4.32");
        Path mods = Files.createDirectories(game.resolve("mods"));
        Files.writeString(mods.resolve("a.jar"), "a.jar");
        Files.writeString(mods.resolve("player.jar"), "mine");
        Files.writeString(downloads.resolve("manual.jar"), "manual.jar");
        assertEquals(ClientMain.OK, install());

        publish("47.4.32", file("a-2.jar", Side.BOTH, "21"));
        assertEquals(ClientMain.MANUAL_DOWNLOADS, sync(game));
        assertTrue(Files.exists(mods.resolve("a.jar")));
        Files.writeString(downloads.resolve("a-2.jar"), "a-2.jar");
        assertEquals(ClientMain.OK, sync(game));
        assertEquals(Set.of("a-2.jar", "player.jar"), names(mods));
    }

    @Test
    void syncWorksOnAFreshImportTheAppDidNotFinish() throws IOException {
        install();
        Path game = importPack("forge-47.4.32");
        Files.writeString(downloads.resolve("a.jar"), "a.jar");
        Files.writeString(downloads.resolve("manual.jar"), "manual.jar");
        assertEquals(ClientMain.OK, sync(game));
        assertEquals(Set.of("a.jar", "manual.jar"), names(game.resolve("mods")));
    }

    @Test
    void asksThePlayerToChangeTheLoaderAndNeverEditsTheAppsRecord() throws IOException {
        publish("47.4.32", file("a.jar", Side.BOTH, "11"));
        install();
        Path game = importPack("forge-47.2.0");
        Files.writeString(Files.createDirectories(game.resolve("mods")).resolve("a.jar"), "a.jar");
        String before = Files.readString(game.resolve("minecraftinstance.json"));
        assertEquals(ClientMain.CURSEFORGE_STEP_NEEDED, install());
        assertEquals(ClientMain.CURSEFORGE_STEP_NEEDED, sync(game));
        assertEquals(before, Files.readString(game.resolve("minecraftinstance.json")));
    }

    @Test
    void needsAChoiceOnlyWhenBothLaunchersExist() throws IOException {
        Path prism = Files.createDirectories(temp.resolve("prism"));
        assertEquals(ClientMain.FAILED, run("install", manifest.toString(), "--yes",
                "--curseforge-dir", curseForge.toString(), "--prism-dir", prism.toString(),
                "--downloads", downloads.toString()));
        assertFalse(Files.exists(zip()));
        assertEquals(ClientMain.CURSEFORGE_STEP_NEEDED, run("install", manifest.toString(), "--yes",
                "--curseforge-dir", curseForge.toString(),
                "--prism-dir", temp.resolve("none").toString(),
                "--downloads", downloads.toString()));
        assertTrue(Files.exists(zip()));
    }

    private int install() {
        return run("install", manifest.toString(), "--yes", "--launcher", "curseforge",
                "--curseforge-dir", curseForge.toString(), "--downloads", downloads.toString());
    }

    private int sync(Path game) {
        return run("sync", game.toString(), "--downloads", downloads.toString());
    }

    private static int run(String... args) {
        return ClientMain.commandLine().execute(args);
    }

    private Path zip() {
        return downloads.resolve("pack-curseforge.zip");
    }

    /** What the app does with the pack, apart from downloading the mods. */
    private Path importPack(String loader) throws IOException {
        Path game = Files.createDirectories(curseForge.resolve("Instances/Any Name"));
        try (ZipFile zip = new ZipFile(zip().toFile())) {
            Files.writeString(game.resolve("modsyncinator.json"),
                    read(zip, "overrides/modsyncinator.json"));
        }
        Files.writeString(game.resolve("minecraftinstance.json"),
                "\uFEFF{\"gameVersion\": \"1.20.1\", \"baseModLoader\": {\"name\": \"" + loader + "\"}}");
        return game;
    }

    private static String read(ZipFile zip, String name) throws IOException {
        return new String(zip.getInputStream(zip.getEntry(name)).readAllBytes());
    }

    private static Set<String> names(Path folder) throws IOException {
        try (var files = Files.list(folder)) {
            return files.map(f -> f.getFileName().toString()).collect(Collectors.toSet());
        }
    }

    private void publish(String forge, PackFile... files) throws IOException {
        Files.writeString(manifest, ManifestIO.write(new PackManifest(1, "pack", "My Pack", "1",
                null, "1.20.1", new Loader("forge", forge),
                List.of(new Server("S", "play.example.com")), null, null, List.of(files))));
    }

    /** A mod whose content is its name. Without a file ID, the app can't download it. */
    private PackFile file(String name, Side side, String fileId) throws IOException {
        Path jar = Files.writeString(temp.resolve("content"), name);
        return new PackFile("mods/" + name, name, side, null, Mode.ENFORCE, Files.size(jar),
                new Hashes(null, FileHashes.sha512(jar)),
                List.of(new Source(SourceType.CURSEFORGE, null,
                        "https://www.curseforge.com/minecraft/mc-mods/x/files/1",
                        fileId == null ? null : "7", fileId)));
    }
}
