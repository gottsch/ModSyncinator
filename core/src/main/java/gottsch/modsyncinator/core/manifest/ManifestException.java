package gottsch.modsyncinator.core.manifest;

import java.io.IOException;

/**
 * Thrown when a manifest was read but can't be trusted or understood.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public class ManifestException extends IOException {
    private static final long serialVersionUID = 1L;

    public ManifestException(String message) {
        super(message);
    }
}
