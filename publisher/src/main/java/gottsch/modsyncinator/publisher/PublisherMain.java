package gottsch.modsyncinator.publisher;

import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.manifest.PackManifest.SourceType;
import gottsch.modsyncinator.core.net.Http;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Command line for server owners.
 *
 * @author Mark Gottschling on 12/19/2026
 */
@Command(name = "modsyncinator-publisher", mixinStandardHelpOptions = true, version = "0.1.0",
        description = "Builds the manifest that ModSyncinator clients sync from.",
        subcommands = {PublisherMain.Init.class, PublisherMain.Build.class})
public final class PublisherMain {

    public static void main(String[] args) {
        System.exit(commandLine().execute(args));
    }

    static CommandLine commandLine() {
        return new CommandLine(new PublisherMain())
                .setExecutionExceptionHandler((e, command, parsed) -> {
                    if (e instanceof NoSuchFileException) {
                        command.getErr().println("Error: File not found: " + e.getMessage());
                        return 1;
                    }
                    if (e instanceof IOException) {
                        command.getErr().println("Error: " + e.getMessage());
                        return 1;
                    }
                    throw e;
                });
    }

    /**
     * @author Mark Gottschling on 12/19/2026
     */
    @Command(name = "init", description = "Writes an example pack.json to edit.")
    static final class Init implements Callable<Integer> {
        @Parameters(arity = "0..1", defaultValue = "pack.json", description = "File to create.")
        private Path file;

        @Override
        public Integer call() throws IOException {
            if (Files.exists(file)) {
                throw new IOException(file + " already exists");
            }
            Files.writeString(file, ManifestIO.GSON.toJson(PublisherConfig.example()) + "\n",
                    StandardOpenOption.CREATE_NEW);
            System.out.println("Wrote " + file);
            return 0;
        }
    }

    /**
     * @author Mark Gottschling on 12/19/2026
     */
    @Command(name = "build", description = "Builds manifest.json from a server's mods folder.")
    static final class Build implements Callable<Integer> {
        @Option(names = "--config", defaultValue = "pack.json",
                description = "Your pack settings (default: ${DEFAULT-VALUE}).")
        private Path configFile;

        @Option(names = "--mods", required = true, description = "The server's mods folder.")
        private Path mods;

        @Option(names = "--client-mods",
                description = "Folder of extra mods that only players need.")
        private Path clientMods;

        @Option(names = "--curseforge-instance",
                description = "CurseForge app instance with the same mods, for their CurseForge pages and IDs.")
        private Path curseForgeInstance;

        @Option(names = "--out", defaultValue = "manifest.json",
                description = "Manifest to write (default: ${DEFAULT-VALUE}).")
        private Path out;

        @Override
        public Integer call() throws IOException {
            PublisherConfig config = PublisherConfig.read(configFile);
            Map<String, CurseForgeInstance.Entry> curseForge = curseForgeInstance == null
                    ? Map.of() : CurseForgeInstance.read(curseForgeInstance);
            ManifestBuilder builder = new ManifestBuilder(config,
                    configFile.toAbsolutePath().getParent(), new ModrinthCatalog(new Http()), curseForge);
            ManifestBuilder.Result result = builder.build(mods, clientMods);

            List<PackFile> files = result.manifest().files();
            print("Server only, players won't get these", files.stream()
                    .filter(f -> f.side() == Side.SERVER).map(PackFile::path).toList());
            print("Client only", files.stream()
                    .filter(f -> f.side() == Side.CLIENT).map(PackFile::path).toList());
            print("Not matched to a CurseForge file", files.stream()
                    .filter(f -> f.path().startsWith("mods/") && f.sources().stream()
                            .noneMatch(s -> s.type() == SourceType.CURSEFORGE))
                    .map(PackFile::path).toList());
            print("Only on CurseForge, so manual outside the CurseForge app", files.stream()
                    .filter(f -> f.side() != Side.SERVER && f.sources().stream()
                            .allMatch(s -> s.type() == SourceType.CURSEFORGE))
                    .map(PackFile::path).toList());
            print("No download found. Add a url, page or skip override to " + configFile,
                    result.unresolved().stream().map(u -> u.fileName() + (u.suggestion() == null ? ""
                            : "\n      Modrinth may have another build: " + u.suggestion())).toList());
            print("Problems", result.problems());

            if (!result.isUsable()) {
                System.out.println("Nothing was written.");
                return 1;
            }
            Path folder = out.toAbsolutePath().normalize().getParent();
            for (Path image : builder.images()) {
                Path published = folder.resolve(image.getFileName());
                if (!published.equals(image.toAbsolutePath().normalize())) {
                    Files.copy(image, published, StandardCopyOption.REPLACE_EXISTING);
                }
                System.out.println("Publish this image beside the manifest: " + published);
            }
            Files.writeString(out, ManifestIO.write(result.manifest()));
            System.out.println("Wrote " + out + " with " + files.size() + " files.");
            return 0;
        }

        private static void print(String heading, List<String> lines) {
            if (!lines.isEmpty()) {
                System.out.println(heading + " (" + lines.size() + "):");
                lines.forEach(line -> System.out.println("  - " + line));
                System.out.println();
            }
        }
    }
}
