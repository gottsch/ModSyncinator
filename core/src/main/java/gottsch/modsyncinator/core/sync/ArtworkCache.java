package gottsch.modsyncinator.core.sync;

import gottsch.modsyncinator.core.manifest.PackManifest.Artwork;
import gottsch.modsyncinator.core.manifest.PackManifest.ArtworkImage;
import gottsch.modsyncinator.core.net.Http;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Keeps a copy of the pack's images with the instance, so they also show offline.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class ArtworkCache {
    private static final String FOLDER = InstanceState.FOLDER + "/artwork";

    private final Http http;

    public ArtworkCache(Http http) {
        this.http = http;
    }

    /** @return the cached banner, or null if there is none */
    public static Path banner(Path gameDir) {
        return existing(bannerFile(gameDir));
    }

    /** @return the cached icon, or null if there is none */
    public static Path icon(Path gameDir) {
        return existing(iconFile(gameDir));
    }

    private static Path existing(Path file) {
        return Files.exists(file) ? file : null;
    }

    private static Path bannerFile(Path gameDir) {
        return gameDir.resolve(FOLDER + "/banner");
    }

    private static Path iconFile(Path gameDir) {
        return gameDir.resolve(FOLDER + "/icon");
    }

    /**
     * Fetches images that changed and deletes ones the pack no longer has. An image
     * that can't be fetched leaves the old one in place.
     *
     * @param address the manifest's address; the images are beside it
     * @return true if anything changed
     */
    public boolean update(Artwork artwork, String address, Path gameDir) throws IOException {
        boolean changed = update(artwork == null ? null : artwork.banner(), address,
                bannerFile(gameDir));
        changed |= update(artwork == null ? null : artwork.icon(), address, iconFile(gameDir));
        return changed;
    }

    private boolean update(ArtworkImage image, String address, Path cached) throws IOException {
        if (image == null) {
            return Files.deleteIfExists(cached);
        }
        if (matches(image, cached)) {
            return false;
        }
        Files.createDirectories(cached.getParent());
        Path temp = cached.resolveSibling(cached.getFileName() + ".part");
        try {
            URI source = URI.create(address).resolve(image.file());
            if ("file".equals(source.getScheme())) {
                Files.copy(Path.of(source), temp, StandardCopyOption.REPLACE_EXISTING);
            } else {
                http.downloadArtwork(source.toString(), temp, image.size());
            }
            if (!matches(image, temp)) {
                throw new IOException("The image doesn't match the manifest: " + source);
            }
            Files.move(temp, cached, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IllegalArgumentException e) {
            throw new IOException("Bad image address: " + image.file(), e);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static boolean matches(ArtworkImage image, Path file) throws IOException {
        return Files.exists(file) && Files.size(file) == image.size()
                && FileHashes.sha512(file).equals(image.sha512());
    }
}
