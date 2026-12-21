package gottsch.modsyncinator.publisher;

/**
 * Where to log in, written as {@code user@host:port} with an optional {@code sftp://}.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public record SftpAddress(String user, String host, int port) {
    private static final int DEFAULT_PORT = 22;

    public static SftpAddress parse(String text) {
        String rest = text.strip();
        if (rest.regionMatches(true, 0, "sftp://", 0, 7)) {
            rest = rest.substring(7);
        }
        if (rest.endsWith("/")) {
            rest = rest.substring(0, rest.length() - 1);
        }
        // Some hosts use an email address as the user name.
        int at = rest.lastIndexOf('@');
        String user = at < 0 ? "" : rest.substring(0, at);
        String host = rest.substring(at + 1);
        if (user.contains(":")) {
            throw new IllegalArgumentException(
                    "Leave the password out of the address. You'll be asked for it.");
        }
        int port = DEFAULT_PORT;
        int colon = host.indexOf(':');
        if (colon >= 0) {
            try {
                port = Integer.parseInt(host.substring(colon + 1));
            } catch (NumberFormatException e) {
                port = -1;
            }
            host = host.substring(0, colon);
        }
        if (user.isEmpty() || !host.matches("[A-Za-z0-9.-]+") || port < 1 || port > 65535) {
            throw new IllegalArgumentException("The SFTP address should look like user@host:port");
        }
        return new SftpAddress(user, host, port);
    }
}
