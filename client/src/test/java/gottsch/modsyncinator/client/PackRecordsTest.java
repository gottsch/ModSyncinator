package gottsch.modsyncinator.client;

import gottsch.modsyncinator.client.launcher.CurseForgeAdapter;
import gottsch.modsyncinator.client.launcher.PackInstance;
import gottsch.modsyncinator.client.launcher.PackRecords;
import gottsch.modsyncinator.client.launcher.PrismAdapter;
import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.Loader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Mark Gottschling on 12/20/2026
 */
class PackRecordsTest {
    private static final String OLD = "https://old.example.com/manifest.json";
    private static final String NEW = "https://new.example.com/manifest.json";

    @TempDir
    Path data;

    @Test
    void relinksAPrismPackAndKeepsItsId() throws IOException {
        PrismAdapter prism = new PrismAdapter(data);
        prism.prepareInstance(pack(), OLD, List.of());
        PackInstance before = prism.packs().get(0);

        PackInstance after = PackRecords.relink(before, NEW);
        assertEquals(NEW, after.address());
        assertEquals(List.of(after), prism.packs());
        assertEquals("pack", prism.packs().get(0).packId());
    }

    @Test
    void forgettingAPrismPackKeepsTheInstanceButDropsOurSyncStep() throws IOException {
        PrismAdapter prism = new PrismAdapter(data);
        Path game = prism.prepareInstance(pack(), OLD,
                List.of("C:\\Users\\me\\AppData\\Local\\ModSyncinator\\ModSyncinator.exe", "sync"));
        Path config = game.resolveSibling("instance.cfg");
        Files.writeString(config, Files.readString(config) + "JvmArgs=-Xmx6G\n");

        PackRecords.forget(prism.packs().get(0));
        assertEquals(List.of(), prism.packs());
        assertTrue(Files.exists(game.resolveSibling("mmc-pack.json")));
        assertTrue(Files.exists(game.resolveSibling("modsyncinator.json.removed")));
        String left = Files.readString(config);
        assertFalse(left.contains("PreLaunchCommand"));
        assertTrue(left.contains("OverrideCommands=false"));
        assertTrue(left.contains("JvmArgs=-Xmx6G"));
        assertTrue(left.contains("name="));
    }

    @Test
    void forgettingAPrismPackKeepsThePlayersOwnCommands() throws IOException {
        PrismAdapter prism = new PrismAdapter(data);
        Path game = prism.prepareInstance(pack(), OLD,
                List.of("C:/ModSyncinator/ModSyncinator.exe", "sync"));
        Path config = game.resolveSibling("instance.cfg");
        Files.writeString(config, Files.readString(config) + "PostExitCommand=\"backup.bat\"\n");

        PackRecords.forget(prism.packs().get(0));
        String left = Files.readString(config);
        assertFalse(left.contains("PreLaunchCommand"));
        assertTrue(left.contains("OverrideCommands=true"));
        assertTrue(left.contains("PostExitCommand=\"backup.bat\""));
    }

    @Test
    void forgettingLeavesAPreLaunchCommandThatIsNotOurs() throws IOException {
        PrismAdapter prism = new PrismAdapter(data);
        Path game = prism.prepareInstance(pack(), OLD, List.of());
        Path config = game.resolveSibling("instance.cfg");
        Files.writeString(config, Files.readString(config)
                + "OverrideCommands=true\nPreLaunchCommand=\"packwiz.bat\"\n");

        PackRecords.forget(prism.packs().get(0));
        String left = Files.readString(config);
        assertTrue(left.contains("PreLaunchCommand=\"packwiz.bat\""));
        assertTrue(left.contains("OverrideCommands=true"));
    }

    @Test
    void relinksAndForgetsACurseForgeProfile() throws IOException {
        Path instance = data.resolve("Instances/My Pack");
        Files.createDirectories(instance.resolve("mods"));
        Files.writeString(instance.resolve("minecraftinstance.json"), "{}");
        Files.writeString(instance.resolve("modsyncinator.json"),
                "{\"packId\": \"pack\", \"address\": \"" + OLD + "\"}");
        Files.writeString(instance.resolve("mods/a.jar"), "jar");
        CurseForgeAdapter curseForge = new CurseForgeAdapter(data);

        PackInstance after = PackRecords.relink(curseForge.packs().get(0), NEW);
        assertEquals(List.of(after), curseForge.packs());

        PackRecords.forget(after);
        assertEquals(List.of(), curseForge.packs());
        assertTrue(Files.exists(instance.resolve("mods/a.jar")));
        assertTrue(Files.exists(instance.resolve("minecraftinstance.json")));
    }

    private static PackManifest pack() {
        return new PackManifest(1, "pack", "Pack", "1", null, "1.20.1",
                new Loader("forge", "47.4.10"), List.of(), null, null, List.of());
    }
}
