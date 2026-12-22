package gottsch.modsyncinator.client.launcher;

import com.google.gson.JsonParseException;
import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.manifest.PackManifest.Source;
import gottsch.modsyncinator.core.manifest.PackManifest.SourceType;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The CurseForge app. Only the app may download CurseForge files, so it has to
 * create the instance itself: we write a pack for the player to import, then find
 * the result by the marker we put in the pack. The app's own records are only
 * ever read, never written.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class CurseForgeAdapter {
    private static final String RECORD = "minecraftinstance.json";

    private final Path dataDir;

    /** The parts of the app's instance record we need. */
    private record Instance(String name, String gameVersion, ModLoader baseModLoader,
                            String installDate) {}

    private record ModLoader(String name) {}

    /** @param dataDir the app's "minecraft" folder, which holds Instances */
    public CurseForgeAdapter(Path dataDir) {
        this.dataDir = dataDir;
    }

    /** Where the app keeps its data, unless the player chose another folder. */
    public static Path defaultDataDir() {
        Path home = Path.of(System.getProperty("user.home"));
        boolean mac = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("mac");
        return home.resolve(mac ? "Documents/curseforge/minecraft" : "curseforge/minecraft");
    }

    public String name() {
        return "CurseForge";
    }

    public boolean isInstalled() {
        return Files.isDirectory(dataDir.resolve("Instances"));
    }

    /**
     * Finds the instance the player imported from our pack. It is also the game folder.
     * If they imported the pack more than once, this is the newest one.
     */
    public Optional<Path> findInstance(PackManifest manifest, String address) throws IOException {
        Path newest = null;
        Instant newestDate = null;
        for (PackInstance pack : packs()) {
            if (!manifest.id().equals(pack.packId()) || !address.equals(pack.address())) {
                continue;
            }
            Instant date = installDate(pack.gameDir());
            if (newest == null || date.isAfter(newestDate)) {
                newest = pack.gameDir();
                newestDate = date;
            }
        }
        return Optional.ofNullable(newest);
    }

    /** True if the app already has a profile with this name, whoever made it. */
    public boolean hasProfileNamed(String name) throws IOException {
        for (Path folder : folders()) {
            Instance instance = readable(folder);
            if (instance != null && (name.equalsIgnoreCase(instance.name())
                    || name.equalsIgnoreCase(folder.getFileName().toString()))) {
                return true;
            }
        }
        return false;
    }

    /** @return when the app made the instance, or the earliest time if it doesn't say */
    private static Instant installDate(Path gameDir) {
        Instance instance = readable(gameDir);
        try {
            return instance == null || instance.installDate() == null
                    ? Instant.MIN : Instant.parse(instance.installDate());
        } catch (DateTimeException e) {
            return Instant.MIN;
        }
    }

    /** @return null if the folder has no record, or one that can't be read */
    private static Instance readable(Path gameDir) {
        try {
            return Files.exists(gameDir.resolve(RECORD)) ? read(gameDir) : null;
        } catch (IOException e) {
            // One broken profile shouldn't stop the others from working.
            return null;
        }
    }

    private static Instance read(Path gameDir) throws IOException {
        Path file = gameDir.resolve(RECORD);
        try {
            String json = Files.readString(file);
            return ManifestIO.GSON.fromJson(
                    json.startsWith("\uFEFF") ? json.substring(1) : json, Instance.class);
        } catch (JsonParseException e) {
            throw new IOException("Couldn't read " + file, e);
        }
    }

    private List<Path> folders() throws IOException {
        try (Stream<Path> list = Files.list(dataDir.resolve("Instances"))) {
            return list.filter(Files::isDirectory).sorted().toList();
        }
    }

    /** Every instance that was imported from one of our packs. */
    public List<PackInstance> packs() throws IOException {
        List<PackInstance> packs = new ArrayList<>();
        for (Path folder : folders()) {
            PackMarker marker = owns(folder) ? PackMarker.read(folder) : null;
            if (marker != null && marker.address() != null) {
                packs.add(new PackInstance(LauncherType.CURSEFORGE, folder.getFileName().toString(),
                        folder, marker.packId(), marker.address()));
            }
        }
        return packs;
    }

    public static boolean owns(Path gameDir) {
        return Files.exists(gameDir.resolve(RECORD))
                && Files.exists(gameDir.resolve(PackMarker.FILE));
    }

    /** @return the manifest address the instance was imported with, or null */
    public static String addressOf(Path gameDir) throws IOException {
        PackMarker marker = owns(gameDir) ? PackMarker.read(gameDir) : null;
        return marker == null ? null : marker.address();
    }

    /** The files the app downloads itself when it imports the pack. */
    public static List<PackFile> filesForApp(PackManifest manifest) {
        return manifest.files().stream()
                .filter(file -> file.side() != Side.SERVER && appSource(file).isPresent())
                .toList();
    }

    /** Files the app should have downloaded but hasn't, such as while it is still importing. */
    public static List<PackFile> missingFiles(PackManifest manifest, Path gameDir) {
        return filesForApp(manifest).stream()
                .filter(file -> !Files.exists(gameDir.resolve(file.path())))
                .toList();
    }

    /** Writes a pack in the format the CurseForge app exports and imports. */
    public static void writePack(PackManifest manifest, String address, Path zip)
            throws IOException {
        Path temp = zip.resolveSibling(zip.getFileName() + ".part");
        try {
            try (OutputStream out = Files.newOutputStream(temp);
                 ZipOutputStream pack = new ZipOutputStream(out)) {
                write(pack, "manifest.json", ManifestIO.GSON.toJson(packJson(manifest)));
                write(pack, "overrides/" + PackMarker.FILE,
                        new PackMarker(manifest.id(), address).toJson());
            }
            Files.move(temp, zip, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void write(ZipOutputStream pack, String name, String text) throws IOException {
        pack.putNextEntry(new ZipEntry(name));
        pack.write(text.getBytes(StandardCharsets.UTF_8));
        pack.closeEntry();
    }

    private record PackJson(MinecraftJson minecraft, String manifestType, int manifestVersion,
                            String name, String version, String author, List<FileJson> files,
                            String overrides) {}

    private record MinecraftJson(String version, List<LoaderJson> modLoaders) {}

    private record LoaderJson(String id, boolean primary) {}

    private record FileJson(long projectID, long fileID, boolean required) {}

    private static PackJson packJson(PackManifest manifest) {
        List<FileJson> files = new ArrayList<>();
        for (PackFile file : filesForApp(manifest)) {
            Source source = appSource(file).orElseThrow();
            // Always required: the app adds other files switched off, under another name.
            files.add(new FileJson(Long.parseLong(source.projectId()),
                    Long.parseLong(source.versionId()), true));
        }
        return new PackJson(
                new MinecraftJson(manifest.minecraft(),
                        List.of(new LoaderJson(loaderId(manifest), true))),
                "minecraftModpack", 1, manifest.name(), manifest.version(), "", files,
                "overrides");
    }

    private static Optional<Source> appSource(PackFile file) {
        return file.sources().stream()
                .filter(s -> s.type() == SourceType.CURSEFORGE
                        && s.projectId() != null && s.versionId() != null)
                .findFirst();
    }

    private static String loaderId(PackManifest manifest) {
        return manifest.loader().type() + "-" + manifest.loader().version();
    }

    /**
     * True if the instance runs another Minecraft or loader version than the pack.
     * Only the player can change that, in the app.
     */
    public static boolean needsVersionChange(Path gameDir, PackManifest manifest)
            throws IOException {
        Instance instance = read(gameDir);
        if (instance == null || instance.baseModLoader() == null
                || instance.baseModLoader().name() == null) {
            return true;
        }
        // Fabric's name also has the Minecraft version at the end.
        String name = instance.baseModLoader().name();
        boolean sameLoader = name.equals(loaderId(manifest))
                || name.equals(loaderId(manifest) + "-" + manifest.minecraft());
        return !sameLoader || !manifest.minecraft().equals(instance.gameVersion());
    }
}
