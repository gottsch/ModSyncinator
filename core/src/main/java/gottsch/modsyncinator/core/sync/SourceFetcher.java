package gottsch.modsyncinator.core.sync;

import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.Source;
import gottsch.modsyncinator.core.manifest.PackManifest.SourceType;
import gottsch.modsyncinator.core.net.Http;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.stream.Stream;

/**
 * Tries each source in order. CurseForge files are never downloaded directly,
 * because that needs an API key we can't ship. Instead the player gets them from
 * the official page and we pick them up from their downloads folder.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class SourceFetcher implements FileFetcher {
    private final Http http;
    private final Path downloads;

    /** @param downloads the player's downloads folder, or null to not look there */
    public SourceFetcher(Http http, Path downloads) {
        this.http = http;
        this.downloads = downloads;
    }

    @Override
    public boolean fetch(PackFile file, Path target) throws IOException {
        IOException failure = null;
        boolean manual = false;
        for (Source source : file.sources()) {
            if (source.type() == SourceType.CURSEFORGE) {
                manual = true;
                continue;
            }
            try {
                http.download(source.url(), target, file.size());
                if (SyncEngine.matches(file, target)) {
                    return true;
                }
                failure = new IOException("The download doesn't match the manifest: " + source.url());
            } catch (IOException e) {
                failure = e;
            }
        }
        if (manual) {
            return copyFromDownloads(file, target);
        }
        throw failure != null ? failure : new IOException("No source for " + file.path());
    }

    public boolean isInDownloads(PackFile file) throws IOException {
        return findInDownloads(file) != null;
    }

    private boolean copyFromDownloads(PackFile file, Path target) throws IOException {
        Path found = findInDownloads(file);
        if (found == null) {
            return false;
        }
        Files.copy(found, target, StandardCopyOption.REPLACE_EXISTING);
        return true;
    }

    /** Compares by content, since browsers rename duplicates to "name (1).jar". */
    private Path findInDownloads(PackFile file) throws IOException {
        if (downloads == null || !Files.isDirectory(downloads)) {
            return null;
        }
        List<Path> candidates;
        try (Stream<Path> files = Files.list(downloads)) {
            candidates = files.filter(Files::isRegularFile).toList();
        }
        for (Path candidate : candidates) {
            try {
                if (SyncEngine.matches(file, candidate)) {
                    return candidate;
                }
            } catch (IOException e) {
                // Unreadable or still being written by the browser; not our file yet.
            }
        }
        return null;
    }
}
