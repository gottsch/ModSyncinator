package gottsch.modsyncinator.client.app;

import java.nio.file.Path;
import java.util.List;

/**
 * How a launcher can start this app.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class AppCommand {
    private static final String CLI = "ModSyncinatorCli";

    private AppCommand() {}

    /** Empty during development, when there is no fixed program to call. */
    public static List<String> sync() {
        String app = System.getProperty("jpackage.app-path");
        return app == null ? List.of() : List.of(mainProgram(app), "sync");
    }

    /** The command line version would flash up a console window before each game. */
    static String mainProgram(String app) {
        Path program = Path.of(app);
        String name = program.getFileName().toString();
        return name.startsWith(CLI) ? program.resolveSibling(
                "ModSyncinator" + name.substring(CLI.length())).toString() : app;
    }
}
