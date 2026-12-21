package gottsch.modsyncinator.publisher;

import java.io.Console;
import java.io.IOException;
import java.util.Locale;

/**
 * Asks the login questions in the terminal, without showing the password.
 *
 * @author Mark Gottschling on 12/19/2026
 */
final class ConsolePrompt implements SftpMods.Prompt {
    private final Console console;

    ConsolePrompt() throws IOException {
        console = System.console();
        if (console == null) {
            throw new IOException("Run this in a terminal, so it can ask for your password.");
        }
    }

    @Override
    public boolean trusts(String host, String fingerprint) {
        console.printf("First connection to %s. Its fingerprint is:%n  %s%n", host, fingerprint);
        String answer = console.readLine("Trust this server from now on? (y/n) ");
        return answer != null && answer.strip().toLowerCase(Locale.ROOT).startsWith("y");
    }

    @Override
    public String password(SftpAddress address) {
        char[] password = console.readPassword("Password for %s (not saved): ", address.user());
        return password == null || password.length == 0 ? null : new String(password);
    }
}
