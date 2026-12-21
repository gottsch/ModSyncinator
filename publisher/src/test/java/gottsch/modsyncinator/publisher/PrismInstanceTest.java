package gottsch.modsyncinator.publisher;

import gottsch.modsyncinator.core.manifest.PackManifest.Loader;
import gottsch.modsyncinator.core.sync.FileHashes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Mark Gottschling on 12/21/2026
 */
class PrismInstanceTest {
    @TempDir
    Path instance;

    @Test
    void readsTheGameAndTheModRecords() throws IOException {
        Files.writeString(instance.resolve("instance.cfg"), "InstanceType=OneSix\nname=My Pack\n");
        Files.writeString(instance.resolve("mmc-pack.json"), """
                {"components": [{"uid": "org.lwjgl3", "version": "3.3.1"},
                  {"uid": "net.minecraft", "version": "1.20.1"},
                  {"uid": "net.minecraftforge", "version": "47.4.32"}], "formatVersion": 1}""");
        Path mods = Files.createDirectories(instance.resolve("minecraft/mods/.index")).getParent();
        Files.writeString(mods.resolve("jei.jar"), "jei");
        Files.writeString(mods.resolve("sodium.jar"), "sodium");
        Files.writeString(mods.resolve("swapped.jar"), "new contents");

        Files.writeString(mods.resolve(".index/jei.pw.toml"), """
                filename = "jei.jar"
                name = "Just Enough Items"
                side = "both"
                x-prismlauncher-loaders = [ "forge" ]
                x-prismlauncher-dependencies = [
                \t{ addonId = "1", type = "required" },
                ]

                [download]
                hash = "%s"
                hash-format = "sha1"
                mode = "metadata:curseforge"
                url = ""

                [update]
                [update.curseforge]
                file-id = 4712866
                project-id = 238222
                """.formatted(FileHashes.sha1(mods.resolve("jei.jar"))));
        Files.writeString(mods.resolve(".index/dynamic-lights.pw.toml"), """
                filename = "sodium.jar"
                name = "Dynamic \\"Lights\\""
                side = "client"

                [download]
                hash = "%s"
                hash-format = "sha512"
                mode = "url"
                url = "https://cdn.modrinth.com/data/x/versions/y/sodium.jar"

                [update.modrinth]
                mod-id = "abc"
                version = "def"
                """.formatted(FileHashes.sha512(mods.resolve("sodium.jar"))));
        Files.writeString(mods.resolve(".index/swapped.pw.toml"), """
                filename = "swapped.jar"
                name = "Swapped"
                [download]
                hash = "0000"
                hash-format = "sha1"
                [update.curseforge]
                file-id = 1
                project-id = 2
                """);
        Files.writeString(mods.resolve(".index/gone.pw.toml"), """
                filename = "gone.jar"
                [update.curseforge]
                file-id = 1
                project-id = 2
                """);

        CurseForgeInstance.Profile profile = PrismInstance.read(instance);
        assertEquals("My Pack", profile.name());
        assertEquals("1.20.1", profile.minecraft());
        assertEquals(new Loader("forge", "47.4.32"), profile.loader());

        Map<String, CurseForgeInstance.Entry> entries = profile.entries();
        assertEquals(2, entries.size(), entries.toString());
        assertEquals(new CurseForgeInstance.Entry("Just Enough Items",
                        "https://www.curseforge.com/minecraft/mc-mods/jei/files/4712866",
                        "238222", "4712866", false),
                entries.get(FileHashes.sha1(mods.resolve("jei.jar"))));
        CurseForgeInstance.Entry lights = entries.get(FileHashes.sha1(mods.resolve("sodium.jar")));
        assertEquals("Dynamic \"Lights\"", lights.name());
        assertTrue(lights.clientOnly());
        assertNull(lights.page());
        assertFalse(entries.containsKey(FileHashes.sha1(mods.resolve("swapped.jar"))));
    }

    @Test
    void readsTheOtherLoadersAndAHiddenGameFolder() throws IOException {
        Files.writeString(instance.resolve("mmc-pack.json"), """
                {"components": [{"uid": "net.minecraft", "version": "1.21.1"},
                  {"uid": "net.neoforged", "version": "21.1.197"}]}""");
        Files.createDirectories(instance.resolve(".minecraft/mods"));
        CurseForgeInstance.Profile profile = PrismInstance.read(instance);
        assertEquals(new Loader("neoforge", "21.1.197"), profile.loader());
        assertEquals(instance.getFileName().toString(), profile.name());
        assertEquals(instance.resolve(".minecraft"), PrismInstance.gameDir(instance));
        assertTrue(profile.entries().isEmpty());
    }

    @Test
    void readsPrismsLiteralStrings() {
        // As Prism 9 writes them.
        Map<String, String> values = PrismInstance.Toml.read("""
                filename = 'gottschcore-1.20.1-2.10.0.jar'
                name = 'GottschCore'
                side = 'both'
                x-prismlauncher-dependencies = []
                x-prismlauncher-loaders = [ 'forge', ']' ]
                x-prismlauncher-lock-update = false

                [download]
                hash-format = 'sha512'
                mode = 'url'

                [update.curseforge]
                file-id = 4712866
                project-id = 238222
                """);
        assertEquals("gottschcore-1.20.1-2.10.0.jar", values.get("filename"));
        assertEquals("GottschCore", values.get("name"));
        assertEquals("false", values.get("x-prismlauncher-lock-update"));
        assertEquals("sha512", values.get("download.hash-format"));
        assertEquals("238222", values.get("update.curseforge.project-id"));
        assertFalse(values.containsKey("x-prismlauncher-loaders"));
    }

    @Test
    void refusesAFolderThatIsNotAnInstance() {
        assertThrows(IOException.class, () -> PrismInstance.read(instance));
    }

    @Test
    void namesTheNewPackAfterTheProfile() {
        PublisherConfig config = PublisherConfig.fromProfile("Gottschlandia Test!",
                PublisherConfig.example());
        assertEquals("gottschlandia-test", config.id());
        assertEquals("Gottschlandia Test!", config.name());
        assertNull(config.minecraft());
        assertNull(config.loader());
    }
}
