package gottsch.modsyncinator.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import gottsch.modsyncinator.client.launcher.PrismAdapter;
import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.Loader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Mark Gottschling on 12/19/2026
 */
class PrismAdapterTest {
    private static final String ADDRESS = "https://example.com/manifest.json";

    @TempDir
    Path data;
    private PrismAdapter prism;

    @BeforeEach
    void setUp() {
        prism = new PrismAdapter(data);
    }

    @Test
    void createsAnInstanceWithVersionsAndSyncCommand() throws IOException {
        Path game = prism.prepareInstance(pack("47.4.10"), ADDRESS,
                List.of("C:\\Program Files\\ModSyncinator\\ModSyncinator.exe", "sync"));
        assertEquals(data.resolve("instances/pack/minecraft"), game);
        assertTrue(prism.owns(game));
        assertEquals("""
                [General]
                ConfigVersion=1.2
                InstanceType=OneSix
                name="My \\"Pack\\""
                OverrideCommands=true
                PreLaunchCommand="\\"C:/Program Files/ModSyncinator/ModSyncinator.exe\\" \
                \\"sync\\" \\"$INST_MC_DIR\\""
                """, Files.readString(data.resolve("instances/pack/instance.cfg")));
        JsonArray components = components(game);
        assertEquals("net.minecraft", uid(components, 0));
        assertEquals("net.minecraftforge", uid(components, 1));
        assertEquals("47.4.10", components.get(1).getAsJsonObject().get("version").getAsString());
    }

    @Test
    void reusesItsOwnInstanceEvenIfRenamedButNeverSomeoneElses() throws IOException {
        Files.createDirectories(data.resolve("instances/pack"));
        Path game = prism.prepareInstance(pack("1"), ADDRESS, List.of());
        assertEquals(data.resolve("instances/pack-2/minecraft"), game);

        Files.move(data.resolve("instances/pack-2"), data.resolve("instances/renamed"));
        assertEquals(data.resolve("instances/renamed/minecraft"),
                prism.prepareInstance(pack("1"), ADDRESS, List.of()));
        assertNotEquals(data.resolve("instances/renamed/minecraft"),
                prism.prepareInstance(pack("1"), "https://other.example.com/m.json", List.of()));
    }

    @Test
    void updatesOnlyTheVersionsThePackControls() throws IOException {
        Path game = prism.prepareInstance(pack("47.2.0"), ADDRESS, List.of());
        assertFalse(prism.updateVersions(game, pack("47.2.0")));
        Path file = game.resolveSibling("mmc-pack.json");
        JsonObject json = ManifestIO.GSON.fromJson(Files.readString(file), JsonObject.class);
        JsonObject extra = new JsonObject();
        extra.addProperty("uid", "org.lwjgl3");
        extra.addProperty("version", "3.3.1");
        json.getAsJsonArray("components").add(extra);
        Files.writeString(file, json.toString());

        assertFalse(prism.updateVersions(game, pack("47.2.0")));
        assertTrue(prism.updateVersions(game, pack("47.4.10")));
        assertTrue(components(game).toString().contains("3.3.1"));
        assertTrue(components(game).toString().contains("47.4.10"));
        assertFalse(components(game).toString().contains("47.2.0"));
    }

    @Test
    void followsTheInstanceFolderSetting() throws IOException {
        Path custom = data.resolve("my games");
        Files.writeString(data.resolve("prismlauncher.cfg"),
                "[General]\nInstanceDir=" + custom.toString().replace("\\", "\\\\") + "\n");
        assertEquals(custom.resolve("pack/minecraft"),
                prism.prepareInstance(pack("1"), ADDRESS, List.of()));
    }

    private static JsonArray components(Path game) throws IOException {
        return ManifestIO.GSON.fromJson(Files.readString(game.resolveSibling("mmc-pack.json")),
                JsonObject.class).getAsJsonArray("components");
    }

    private static String uid(JsonArray components, int index) {
        return components.get(index).getAsJsonObject().get("uid").getAsString();
    }

    private static PackManifest pack(String forge) {
        return new PackManifest(1, "pack", "My \"Pack\"", "1", null, "1.20.1",
                new Loader("forge", forge), List.of(), null, null, List.of());
    }
}
