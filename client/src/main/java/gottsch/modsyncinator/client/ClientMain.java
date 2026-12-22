package gottsch.modsyncinator.client;

import gottsch.modsyncinator.client.app.AppCommand;
import gottsch.modsyncinator.client.app.PackService;
import gottsch.modsyncinator.client.app.SingleInstance;
import gottsch.modsyncinator.client.launcher.CurseForgeAdapter;
import gottsch.modsyncinator.client.launcher.LauncherAdapter;
import gottsch.modsyncinator.client.launcher.PrismAdapter;
import gottsch.modsyncinator.client.ui.ClientWindow;
import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.SourceType;
import gottsch.modsyncinator.core.nbt.ServersDat;
import gottsch.modsyncinator.core.net.FileManifestSource;
import gottsch.modsyncinator.core.net.Http;
import gottsch.modsyncinator.core.net.HttpsManifestSource;
import gottsch.modsyncinator.core.net.ManifestSource;
import gottsch.modsyncinator.core.net.PackLink;
import gottsch.modsyncinator.core.sync.InstanceState;
import gottsch.modsyncinator.core.sync.SourceFetcher;
import gottsch.modsyncinator.core.sync.SyncEngine;
import gottsch.modsyncinator.core.sync.SyncResult;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

/**
 * Command line for players. The window will use the same steps.
 *
 * @author Mark Gottschling on 12/19/2026
 */
@Command(name = "modsyncinator", mixinStandardHelpOptions = true, version = "0.2.0",
        description = "Installs a server's modpack and keeps it up to date.",
        subcommands = {ClientMain.Install.class, ClientMain.Sync.class})
public final class ClientMain implements Callable<Integer> {
    static final int OK = 0;
    static final int FAILED = 1;
    /** The player has to download files by hand and then try again. */
    static final int MANUAL_DOWNLOADS = 3;
    /** The launcher has to start the game again to pick up a new loader version. */
    static final int RESTART_NEEDED = 4;
    /** The player has to do something in the CurseForge app before the pack can be played. */
    static final int CURSEFORGE_STEP_NEEDED = 5;

    enum Launcher { CURSEFORGE, PRISM }

    @Option(names = "--curseforge-dir", description = "CurseForge's minecraft folder.")
    private Path curseForgeDir = CurseForgeAdapter.defaultDataDir();

    @Option(names = "--prism-dir", description = "Prism's data folder.")
    private Path prismDir = PrismAdapter.defaultDataDir();

    @Option(names = "--downloads", description = "Where your browser saves files.")
    private Path downloads = defaultDownloads();

    /** Without a command, this opens the window. */
    @Override
    public Integer call() {
        openWindow(null);
        return OK;
    }

    /**
     * Opens the window, or hands the link to a copy of the app whose window is already open,
     * so clicking a second pack link doesn't start a second window.
     *
     * @param packLink a pack link to show first, or null
     */
    private void openWindow(String packLink) {
        Path dir = SingleInstance.defaultDir();
        SingleInstance single = null;
        try {
            single = SingleInstance.claim(dir);
            if (single == null && SingleInstance.handOver(dir, packLink)) {
                return;
            }
        } catch (IOException e) {
            // Without the lock, a second window is the worst that can happen.
            System.err.println("Couldn't check for another open window: " + e.getMessage());
        }
        ClientWindow.open(new PackService(new CurseForgeAdapter(curseForgeDir),
                new PrismAdapter(prismDir), downloads), packLink, single);
    }

    /**
     * A pack link on its own, as the system passes it when a pack page's button is clicked,
     * opens the window on that pack. Anything else is a command line.
     */
    public static void main(String[] args) {
        if (args.length == 1 && PackLink.isPackLink(args[0])) {
            new ClientMain().openWindow(args[0]);
            System.exit(OK);
        }
        // Windows starts us with the clicked link first. A link that broke out of its quotes
        // could add words of its own, so those are never read as a command.
        if (args.length > 1 && PackLink.isPackLink(args[0])) {
            System.err.println("Error: A pack link has to be given on its own.");
            System.exit(FAILED);
        }
        System.exit(commandLine().execute(args));
    }

    static CommandLine commandLine() {
        return new CommandLine(new ClientMain())
                .setCaseInsensitiveEnumValuesAllowed(true)
                .setExecutionExceptionHandler((e, command, parsed) -> {
                    if (e instanceof NoSuchFileException) {
                        command.getErr().println("Error: File not found: " + e.getMessage());
                        return FAILED;
                    }
                    if (e instanceof IOException) {
                        command.getErr().println("Error: " + (e.getMessage() != null
                                ? e.getMessage() : e.getClass().getSimpleName()));
                        return FAILED;
                    }
                    throw e;
                });
    }

    /**
     * @author Mark Gottschling on 12/19/2026
     */
    @Command(name = "install", description = "Installs a pack into CurseForge or Prism Launcher.")
    static final class Install implements Callable<Integer> {
        @Parameters(description = "The pack link or https address, or a manifest file to try out.")
        private String pack;

        @Option(names = "--launcher",
                description = "curseforge or prism. Only needed if you have both.")
        private Launcher launcher;

        @Option(names = "--curseforge-dir",
                description = "CurseForge's minecraft folder, if it isn't the usual one.")
        private Path curseForgeDir = CurseForgeAdapter.defaultDataDir();

        @Option(names = "--prism-dir", description = "Prism's data folder, if it isn't the usual one.")
        private Path prismDir = PrismAdapter.defaultDataDir();

        @Option(names = "--downloads", description = "Where your browser saves files.")
        private Path downloads = defaultDownloads();

        @Option(names = "--yes", description = "Don't ask before installing.")
        private boolean yes;

        @Override
        public Integer call() throws IOException {
            CurseForgeAdapter curseForge = new CurseForgeAdapter(curseForgeDir);
            LauncherAdapter prism = new PrismAdapter(prismDir);
            boolean useCurseForge = choose(curseForge.isInstalled(), prism.isInstalled());
            String launcherName = useCurseForge ? curseForge.name() : prism.name();
            Http http = new Http();
            String address;
            try {
                address = PackLink.address(pack);
            } catch (IllegalArgumentException e) {
                throw new IOException(e.getMessage(), e);
            }
            ManifestSource source = address.contains("://")
                    ? new HttpsManifestSource(address, http)
                    : new FileManifestSource(Path.of(address));
            PackManifest manifest = source.read();
            if (!yes && !confirm(manifest, source.address(), launcherName)) {
                System.out.println("Nothing was installed.");
                return FAILED;
            }
            return useCurseForge
                    ? installToCurseForge(curseForge, manifest, source.address(), http)
                    : installToPrism(prism, manifest, source.address(), http);
        }

        /** @return true for CurseForge, false for Prism */
        private boolean choose(boolean hasCurseForge, boolean hasPrism) throws IOException {
            if (launcher == null && hasCurseForge && hasPrism) {
                throw new IOException("You have both CurseForge and Prism Launcher. "
                        + "Add --launcher curseforge or --launcher prism");
            }
            boolean curseForge = launcher == null ? hasCurseForge : launcher == Launcher.CURSEFORGE;
            if (curseForge ? !hasCurseForge : !hasPrism) {
                throw new IOException(launcher == null ? "No supported launcher was found"
                        : curseForge ? "CurseForge wasn't found in " + curseForgeDir
                        : "Prism Launcher wasn't found in " + prismDir);
            }
            return curseForge;
        }

        private int installToCurseForge(CurseForgeAdapter curseForge, PackManifest manifest,
                                        String address, Http http) throws IOException {
            Optional<Path> instance = curseForge.findInstance(manifest, address);
            if (instance.isEmpty()) {
                Path zip = PackService.curseForgePack(manifest, downloads);
                CurseForgeAdapter.writePack(manifest, address, zip);
                System.out.println("Created " + zip);
                if (curseForge.hasProfileNamed(manifest.name())) {
                    System.out.println("CurseForge already has a profile named \""
                            + manifest.name() + "\". Rename that one first, so you can tell "
                            + "them apart.");
                }
                System.out.println("1. In CurseForge, import that file as a new Minecraft profile.");
                System.out.println("2. Wait until it has downloaded all "
                        + CurseForgeAdapter.filesForApp(manifest).size() + " mods.");
                System.out.println("3. Run this command again to finish.");
                return CURSEFORGE_STEP_NEEDED;
            }
            Path gameDir = instance.get();
            List<PackFile> missing = CurseForgeAdapter.missingFiles(manifest, gameDir);
            if (InstanceState.read(gameDir) == null && !missing.isEmpty()) {
                System.out.println("CurseForge hasn't downloaded these " + missing.size()
                        + " files yet:");
                missing.forEach(file -> System.out.println("  - " + file.name()));
                System.out.println("Wait for it to finish, then run this again. If it has finished "
                        + "without them, run: sync \"" + gameDir + "\"");
                return CURSEFORGE_STEP_NEEDED;
            }
            int result = syncFolder(manifest, address, gameDir, http, downloads);
            if (result != OK) {
                return result;
            }
            if (askForVersionChange(gameDir, manifest)) {
                return CURSEFORGE_STEP_NEEDED;
            }
            System.out.println("Ready to play in CurseForge: " + gameDir.getFileName());
            return OK;
        }

        private int installToPrism(LauncherAdapter prism, PackManifest manifest, String address,
                                   Http http) throws IOException {
            List<String> syncCommand = AppCommand.sync();
            Path gameDir = prism.prepareInstance(manifest, address, syncCommand);
            int result = syncFolder(manifest, address, gameDir, http, downloads);
            if (result != OK) {
                return result;
            }
            System.out.println("Installed to " + gameDir);
            if (syncCommand.isEmpty()) {
                System.out.println("The pack won't update by itself, because this isn't the "
                        + "installed app. To update it, run: sync \"" + gameDir + "\"");
            }
            return OK;
        }

        private static boolean confirm(PackManifest manifest, String address,
                                       String launcherName) throws IOException {
            System.out.println(manifest.name() + " " + manifest.version() + " for Minecraft "
                    + manifest.minecraft() + " (" + manifest.loader().type() + " "
                    + manifest.loader().version() + ")");
            System.out.println("From: " + address);
            System.out.println("Mods are programs. Only install packs from people you trust.");
            System.out.print("Install it into " + launcherName + "? [y/N] ");
            System.out.flush();
            String answer = new BufferedReader(
                    new InputStreamReader(System.in, Charset.defaultCharset())).readLine();
            return answer != null && answer.trim().equalsIgnoreCase("y");
        }
    }

    /**
     * @author Mark Gottschling on 12/19/2026
     */
    @Command(name = "sync", description = "Updates an installed pack. Launchers run this before the game.")
    static final class Sync implements Callable<Integer> {
        @Parameters(description = "The instance's game folder.")
        private Path gameDir;

        @Option(names = "--downloads", description = "Where your browser saves files.")
        private Path downloads = defaultDownloads();

        @Override
        public Integer call() throws IOException {
            gameDir = gameDir.toAbsolutePath().normalize();
            InstanceState state = InstanceState.read(gameDir);
            // A pack imported into CurseForge has no record until its first sync.
            String address = state == null
                    ? CurseForgeAdapter.addressOf(gameDir) : state.manifestAddress();
            if (address == null) {
                throw new IOException("No pack is installed in " + gameDir);
            }
            Http http = new Http();
            ManifestSource source = address.startsWith("file:")
                    ? new FileManifestSource(Path.of(URI.create(address)))
                    : new HttpsManifestSource(address, http);
            PackManifest manifest;
            try {
                manifest = source.read();
            } catch (IOException e) {
                // Being offline, or a mistake by the server owner, shouldn't stop anyone playing.
                if (state == null) {
                    throw e;
                }
                System.out.println("Couldn't check for updates, so the pack stays at version "
                        + state.packVersion() + ": " + e.getMessage());
                return OK;
            }
            int result = syncFolder(manifest, address, gameDir, http, downloads);
            if (result == OK && CurseForgeAdapter.owns(gameDir)) {
                return askForVersionChange(gameDir, manifest) ? CURSEFORGE_STEP_NEEDED : OK;
            }
            LauncherAdapter launcher = new PrismAdapter(PrismAdapter.defaultDataDir());
            if (result == OK && launcher.owns(gameDir)
                    && launcher.updateVersions(gameDir, manifest)) {
                System.out.println("The pack moved to " + manifest.loader().type() + " "
                        + manifest.loader().version() + ". Please launch it again.");
                return RESTART_NEEDED;
            }
            return result;
        }
    }

    private static boolean askForVersionChange(Path gameDir, PackManifest manifest)
            throws IOException {
        if (!CurseForgeAdapter.needsVersionChange(gameDir, manifest)) {
            return false;
        }
        System.out.println("In CurseForge, change the profile " + gameDir.getFileName()
                + " to Minecraft " + manifest.minecraft() + " and " + manifest.loader().type()
                + " " + manifest.loader().version() + " before you play.");
        return true;
    }

    private static int syncFolder(PackManifest manifest, String address, Path gameDir, Http http,
                                  Path downloads) throws IOException {
        SyncEngine engine = new SyncEngine(new SourceFetcher(http, downloads),
                (file, number, total) -> System.out.println(
                        "[" + number + "/" + total + "] " + file.path()));
        SyncResult result = engine.sync(manifest, address, gameDir);
        for (PackFile file : result.skipped()) {
            System.out.println("Skipped an optional file: " + file.name());
        }
        if (!result.isComplete()) {
            System.out.println("Download these " + result.manualDownloads().size()
                    + " files from CurseForge to " + downloads + ", then run this again:");
            for (PackFile file : result.manualDownloads()) {
                String page = file.sources().stream()
                        .filter(s -> s.type() == SourceType.CURSEFORGE)
                        .map(PackManifest.Source::page).findFirst().orElseThrow();
                System.out.println("  - " + file.name() + ": " + page);
            }
            return MANUAL_DOWNLOADS;
        }
        if (manifest.servers() != null) {
            ServersDat.add(gameDir, manifest.servers());
        }
        System.out.println(result.plan().changesNothing()
                ? manifest.name() + " is up to date."
                : manifest.name() + " is now at version " + manifest.version() + ": "
                        + result.plan().installs().size() + " files installed, "
                        + result.plan().removals().size() + " removed.");
        return OK;
    }

    private static Path defaultDownloads() {
        return Path.of(System.getProperty("user.home"), "Downloads");
    }
}
