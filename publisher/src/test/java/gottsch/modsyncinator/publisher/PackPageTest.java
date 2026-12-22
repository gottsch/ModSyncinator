package gottsch.modsyncinator.publisher;

import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.Artwork;
import gottsch.modsyncinator.core.manifest.PackManifest.ArtworkImage;
import gottsch.modsyncinator.core.manifest.PackManifest.Hashes;
import gottsch.modsyncinator.core.manifest.PackManifest.Loader;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.Server;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.manifest.PackManifest.Source;
import gottsch.modsyncinator.core.manifest.PackManifest.SourceType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Mark Gottschling on 12/20/2026
 */
class PackPageTest {

    @Test
    void showsThePack() {
        String html = PackPage.render(pack("Gottschlandia", null), "manifest.json", null);
        assertTrue(PackPage.isOurs(html));
        assertTrue(html.contains("<h1>Gottschlandia</h1>"));
        assertTrue(html.contains("Minecraft 1.20.1 &middot; Forge 47.4.32"));
        assertTrue(html.contains("play.example.com"));
        assertTrue(html.contains(PackPage.DEFAULT_DOWNLOAD));
        assertTrue(html.contains("<svg"), "draws the hills without a banner");
        assertFalse(html.contains("<circle"), "the landscape is blocky, like the app's");
    }

    @Test
    void listsOnlyTheModsPlayersGet() {
        String html = PackPage.render(pack("Pack", null), "manifest.json", null);
        assertTrue(html.contains("2 mods"));
        assertTrue(html.contains(
                "<a href=\"https://www.curseforge.com/minecraft/mc-mods/jei/files/1\""));
        assertTrue(html.contains("<a href=\"https://modrinth.com/mod/AANobbMI\""));
        assertTrue(html.contains("players only"));
        assertFalse(html.contains("Server Tool"));
    }

    @Test
    void escapesWhatTheOwnerWrote() {
        String html = PackPage.render(pack("<script>alert('x')</script>", null),
                "manifest.json", null);
        assertFalse(html.contains("<script>alert"));
        assertTrue(html.contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;"));
    }

    @Test
    void keepsTheManifestNameInsideTheScript() {
        String html = PackPage.render(pack("Pack", null), "a\"</script><b>.json", null);
        assertFalse(html.contains("</script><b>"));
    }

    @Test
    void usesThePacksArtwork() {
        Artwork art = new Artwork(new ArtworkImage("banner.png", 1, "a"),
                new ArtworkImage("icon.png", 1, "b"));
        String html = PackPage.render(pack("Pack", art), "manifest.json", null);
        assertTrue(html.contains("src=\"banner.png\""));
        assertTrue(html.contains("src=\"icon.png\""));
        assertFalse(html.contains("<svg"));
    }

    @Test
    void refusesADownloadThatIsNotHttps() {
        assertThrows(IllegalArgumentException.class, () -> PackPage.render(pack("Pack", null),
                "manifest.json", "javascript:alert(1)"));
    }

    private static PackManifest pack(String name, Artwork artwork) {
        Hashes hashes = new Hashes("a", "b");
        return new PackManifest(PackManifest.CURRENT_SCHEMA, "pack", name, "2.0.2", null,
                "1.20.1", new Loader("forge", "47.4.32"),
                List.of(new Server("Test", "play.example.com")), null, artwork, List.of(
                new PackFile("mods/jei.jar", "Just Enough Items", Side.BOTH, null, null, 1, hashes,
                        List.of(new Source(SourceType.CURSEFORGE, null,
                                "https://www.curseforge.com/minecraft/mc-mods/jei/files/1",
                                "1", "1"))),
                new PackFile("mods/sodium.jar", "Sodium", Side.CLIENT, null, null, 1, hashes,
                        List.of(new Source(SourceType.MODRINTH,
                                "https://cdn.modrinth.com/sodium.jar", null, "AANobbMI", "x"))),
                new PackFile("mods/tool.jar", "Server Tool", Side.SERVER, null, null, 1, hashes,
                        List.of(new Source(SourceType.MODRINTH,
                                "https://cdn.modrinth.com/tool.jar", null, "BBBBBBBB", "y")))));
    }
}
