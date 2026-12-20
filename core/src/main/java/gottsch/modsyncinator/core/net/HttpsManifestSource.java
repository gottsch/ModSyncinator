package gottsch.modsyncinator.core.net;

import gottsch.modsyncinator.core.manifest.ManifestException;
import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest;

import java.io.IOException;

/**
 * Reads a manifest from a web host such as GitHub Pages.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public record HttpsManifestSource(String address, Http http) implements ManifestSource {
    private static final int MAX_BYTES = 5 * 1024 * 1024;

    @Override
    public PackManifest read() throws IOException {
        if (DownloadHosts.httpsHost(address) == null) {
            throw new ManifestException("The pack address must start with https://");
        }
        return ManifestIO.parse(http.getText(address, MAX_BYTES));
    }
}
