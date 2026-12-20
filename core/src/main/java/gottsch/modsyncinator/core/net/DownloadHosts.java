package gottsch.modsyncinator.core.net;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * The hosts mod files may come from. Redirects are checked against it as well.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class DownloadHosts {
    private static final Set<String> HOSTS = Set.of(
            "cdn.modrinth.com",
            "github.com",
            "raw.githubusercontent.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "gitlab.com");

    private DownloadHosts() {}

    public static boolean isAllowed(String url) {
        String host = httpsHost(url);
        return host != null && HOSTS.contains(host);
    }

    public static boolean isCurseForgePage(String url) {
        String host = httpsHost(url);
        return "curseforge.com".equals(host) || "www.curseforge.com".equals(host);
    }

    /** Lower-case host of a plain https address, or null if it is anything else. */
    static String httpsHost(String url) {
        if (url == null) {
            return null;
        }
        try {
            URI uri = URI.create(url);
            boolean plain = "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null
                    && uri.getUserInfo() == null
                    && (uri.getPort() == -1 || uri.getPort() == 443);
            return plain ? uri.getHost().toLowerCase(Locale.ROOT) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
