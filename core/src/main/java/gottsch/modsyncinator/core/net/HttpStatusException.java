package gottsch.modsyncinator.core.net;

import java.io.IOException;

/**
 * Thrown when a server answers with something other than success.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public class HttpStatusException extends IOException {
    private static final long serialVersionUID = 1L;
    private final int status;

    public HttpStatusException(int status, String url) {
        super("HTTP " + status + " from " + url);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
