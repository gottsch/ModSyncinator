package gottsch.modsyncinator.core;

import gottsch.modsyncinator.core.manifest.ManifestValidator;
import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.Artwork;
import gottsch.modsyncinator.core.manifest.PackManifest.ArtworkImage;
import gottsch.modsyncinator.core.manifest.PackManifest.Loader;
import gottsch.modsyncinator.core.net.Http;
import gottsch.modsyncinator.core.sync.ArtworkCache;
import gottsch.modsyncinator.core.sync.FileHashes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Mark Gottschling on 12/19/2026
 */
class ArtworkCacheTest {
    private static final String HASH = "a".repeat(128);

    @TempDir
    Path temp;
    private final ArtworkCache cache = new ArtworkCache(new Http());

    @Test
    void copiesImagesFromBesideTheManifestAndFollowsChanges() throws IOException {
        Path game = temp.resolve("game");
        String address = temp.resolve("manifest.json").toUri().toString();
        Artwork first = new Artwork(image("banner.png", "one"), image("icon.png", "icon"));
        assertNull(ArtworkCache.banner(game));
        assertTrue(cache.update(first, address, game));
        assertFalse(cache.update(first, address, game));
        assertEquals("one", Files.readString(ArtworkCache.banner(game)));

        assertTrue(cache.update(new Artwork(image("banner.png", "two"), null), address, game));
        assertEquals("two", Files.readString(ArtworkCache.banner(game)));
        assertNull(ArtworkCache.icon(game));
        assertTrue(cache.update(null, address, game));
        assertNull(ArtworkCache.banner(game));
    }

    @Test
    void keepsTheOldImageWhenTheNewOneIsWrong() throws IOException {
        Path game = temp.resolve("game");
        String address = temp.resolve("manifest.json").toUri().toString();
        cache.update(new Artwork(image("banner.png", "good"), null), address, game);
        Artwork wrong = new Artwork(new ArtworkImage("banner.png", 4, HASH), null);
        assertThrows(IOException.class, () -> cache.update(wrong, address, game));
        assertEquals("good", Files.readString(ArtworkCache.banner(game)));
        try (var files = Files.list(ArtworkCache.banner(game).getParent())) {
            assertEquals(1, files.count());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"../banner.png", "a/banner.png", "https://example.com/b.png",
            "//example.com/b.png", "banner.svg", "banner", ".png", "a\\b.png", "b.png?x"})
    void refusesAnythingButAPlainImageName(String name) {
        assertFalse(problems(new ArtworkImage(name, 10, HASH)).isEmpty());
    }

    @Test
    void checksSizeAndHash() {
        assertEquals(List.of(), problems(new ArtworkImage("My-banner_2.JPG", 10, HASH)));
        assertFalse(problems(new ArtworkImage("b.png", 0, HASH)).isEmpty());
        assertFalse(problems(new ArtworkImage("b.png", ArtworkImage.MAX_SIZE + 1, HASH)).isEmpty());
        assertFalse(problems(new ArtworkImage("b.png", 10, null)).isEmpty());
    }

    private static List<String> problems(ArtworkImage banner) {
        return ManifestValidator.validate(new PackManifest(1, "pack", "Pack", "1", null, "1.20.1",
                new Loader("forge", "47.4.10"), null, null, new Artwork(banner, null), List.of()));
    }

    private ArtworkImage image(String name, String content) throws IOException {
        Path file = Files.writeString(temp.resolve(name), content);
        return new ArtworkImage(name, Files.size(file), FileHashes.sha512(file));
    }
}
