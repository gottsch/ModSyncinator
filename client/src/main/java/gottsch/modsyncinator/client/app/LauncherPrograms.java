package gottsch.modsyncinator.client.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Starts the launchers' own programs.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class LauncherPrograms {

    private LauncherPrograms() {}

    /** CurseForge has no documented way to start a profile, so this only opens the app. */
    public static boolean openCurseForge() throws IOException {
        if (isMac()) {
            return start("open", "-a", "CurseForge");
        }
        return startWindowsProgram("CurseForge Windows/CurseForge.exe");
    }

    /** Starts the game; Prism runs our sync once more on the way. */
    public static boolean playInPrism(String instanceId) throws IOException {
        if (isMac()) {
            return start("open", "-a", "Prism Launcher", "--args", "--launch", instanceId);
        }
        if (isWindows()) {
            return startWindowsProgram("PrismLauncher/prismlauncher.exe", "--launch", instanceId);
        }
        for (String folder : System.getenv().getOrDefault("PATH", "").split(":")) {
            Path program = Path.of(folder, "prismlauncher");
            if (Files.isExecutable(program)) {
                return start(program.toString(), "--launch", instanceId);
            }
        }
        return false;
    }

    private static boolean startWindowsProgram(String path, String... args) throws IOException {
        String local = System.getenv("LOCALAPPDATA");
        if (!isWindows() || local == null) {
            return false;
        }
        Path program = Path.of(local, "Programs").resolve(path);
        if (!Files.isRegularFile(program)) {
            return false;
        }
        List<String> command = new ArrayList<>(List.of(program.toString()));
        command.addAll(List.of(args));
        return start(command.toArray(String[]::new));
    }

    private static boolean start(String... command) throws IOException {
        // Discarded, because a program whose output nobody reads can hang.
        new ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        return true;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
    }

    private static boolean isMac() {
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("mac");
    }
}
