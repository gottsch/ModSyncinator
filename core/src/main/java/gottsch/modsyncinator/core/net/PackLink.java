package gottsch.modsyncinator.core.net;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * The link a pack page uses to open ModSyncinator: {@code modsyncinator://add?pack=<address>},
 * where the address is the pack's https manifest address. Any web page can send a player
 * such a link, so it only ever names a pack; installing still needs the player's yes.
 *
 * @author Mark Gottschling on 12/20/2026
 */
public final class PackLink {
    public static final String SCHEME = "modsyncinator";
    private static final String PREFIX = SCHEME + "://add?pack=";
    /** Well beyond any real address, but stops a page from handing over megabytes. */
    private static final int MAX_LENGTH = 2048;

    private PackLink() {}

    /** The link that opens the pack at this https address. */
    public static String of(String address) {
        requireHttps(address);
        return PREFIX + URLEncoder.encode(address, StandardCharsets.UTF_8);
    }

    public static boolean isPackLink(String text) {
        return text != null && text.trim().toLowerCase(Locale.ROOT).startsWith(SCHEME + ":");
    }

    /**
     * The pack's https address from a pack link. Anything that isn't a pack link is returned
     * trimmed but otherwise as it is, so a pasted manifest address keeps working.
     *
     * @throws IllegalArgumentException if it is a pack link, but not a valid one
     */
    public static String address(String text) {
        String link = text.trim();
        if (!isPackLink(link)) {
            return link;
        }
        if (link.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("That pack link is too long");
        }
        URI uri;
        try {
            uri = new URI(link);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("That isn't a pack link", e);
        }
        if (!"add".equalsIgnoreCase(uri.getHost()) || !(uri.getPath() == null
                || uri.getPath().isEmpty() || uri.getPath().equals("/"))) {
            throw new IllegalArgumentException("That isn't a pack link");
        }
        String address = null;
        String query = uri.getRawQuery() == null ? "" : uri.getRawQuery();
        for (String part : query.split("&")) {
            if (part.startsWith("pack=")) {
                if (address != null) {
                    throw new IllegalArgumentException("That pack link names more than one pack");
                }
                address = URLDecoder.decode(part.substring(5), StandardCharsets.UTF_8);
            }
        }
        if (address == null) {
            throw new IllegalArgumentException("That pack link doesn't name a pack");
        }
        requireHttps(address);
        return address;
    }

    /** The same rule the manifest reader uses: https, with no port or login. */
    private static void requireHttps(String address) {
        if (DownloadHosts.httpsHost(address) == null) {
            throw new IllegalArgumentException(
                    "A pack's address has to be a plain https:// address, without a port");
        }
    }
}
