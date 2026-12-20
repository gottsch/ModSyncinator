package gottsch.modsyncinator.core.net;

import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads a manifest from disk, so a server owner can try one before publishing it.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public record FileManifestSource(Path file) implements ManifestSource {

    @Override
    public String address() {
        return file.toAbsolutePath().toUri().toString();
    }

    @Override
    public PackManifest read() throws IOException {
        return ManifestIO.parse(Files.readString(file));
    }
}
