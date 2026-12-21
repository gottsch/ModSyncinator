package gottsch.modsyncinator.publisher;

import gottsch.modsyncinator.core.manifest.ManifestValidator;
import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.Artwork;
import gottsch.modsyncinator.core.manifest.PackManifest.ArtworkImage;
import gottsch.modsyncinator.core.manifest.PackManifest.Hashes;
import gottsch.modsyncinator.core.manifest.PackManifest.Mode;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.manifest.PackManifest.Source;
import gottsch.modsyncinator.core.manifest.PackManifest.SourceType;
import gottsch.modsyncinator.core.sync.FileHashes;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Turns mod folders into a manifest.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class ManifestBuilder {
    private static final Pattern MOD_ID =
            Pattern.compile("(?m)^\\s*modId\\s*=\\s*[\"']([a-z0-9_-]+)[\"']");

    private final PublisherConfig config;
    private final Path configDir;
    private final ModCatalog catalog;
    private final Map<String, CurseForgeInstance.Entry> curseForge;

    /** A jar with no known download, and possibly a near match to use instead. */
    public record Unresolved(String fileName, String suggestion) {}

    /**
     * @param problems reasons the manifest can't be used, apart from unresolved jars
     */
    public record Result(PackManifest manifest, List<Unresolved> unresolved, List<String> problems) {

        public boolean isUsable() {
            return unresolved.isEmpty() && problems.isEmpty();
        }
    }

    private record Jar(Path file, String sha1, boolean clientOnly) {
        String fileName() {
            return file.getFileName().toString();
        }
    }

    public ManifestBuilder(PublisherConfig config, Path configDir, ModCatalog catalog,
                           Map<String, CurseForgeInstance.Entry> curseForge) {
        this.config = config;
        this.configDir = configDir;
        this.catalog = catalog;
        this.curseForge = curseForge;
    }

    /** @param clientMods folder of mods the server doesn't have, or null */
    public Result build(Path serverMods, Path clientMods) throws IOException {
        Map<String, Jar> jars = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (clientMods != null) {
            listJars(clientMods, true).forEach(jar -> jars.put(jar.fileName(), jar));
        }
        // A jar in both folders counts as a server mod.
        listJars(serverMods, false).forEach(jar -> jars.put(jar.fileName(), jar));
        return build(jars);
    }

    /**
     * Builds from a launcher profile's mods folder, which holds the players' mods. A mod the
     * profile's records mark for the client alone is client only; the server needs the rest.
     *
     * @param clientMods folder of more mods only players need, or null
     */
    public Result buildFromProfile(Path profileMods, Path clientMods) throws IOException {
        Map<String, Jar> jars = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (clientMods != null) {
            listJars(clientMods, true).forEach(jar -> jars.put(jar.fileName(), jar));
        }
        for (Jar jar : listJars(profileMods, false)) {
            CurseForgeInstance.Entry entry = curseForge.get(jar.sha1());
            jars.put(jar.fileName(), entry != null && entry.clientOnly()
                    ? new Jar(jar.file(), jar.sha1(), true) : jar);
        }
        return build(jars);
    }

    private Result build(Map<String, Jar> jars) throws IOException {

        Map<String, ModCatalog.Match> matches =
                catalog.findBySha1(jars.values().stream().map(Jar::sha1).distinct().toList());
        List<PackFile> files = new ArrayList<>();
        List<Unresolved> unresolved = new ArrayList<>();
        for (Jar jar : jars.values()) {
            PublisherConfig.Override override = config.overrideFor(jar.fileName());
            if (override != null && override.skip()) {
                continue;
            }
            ModCatalog.Match match = matches.get(jar.sha1());
            CurseForgeInstance.Entry entry = curseForge.get(jar.sha1());
            List<Source> sources = sources(override, match, entry);
            if (sources.isEmpty()) {
                unresolved.add(new Unresolved(jar.fileName(), suggest(jar)));
                continue;
            }
            String name = entry != null && entry.name() != null ? entry.name()
                    : match != null && match.name() != null ? match.name() : jar.fileName();
            files.add(new PackFile("mods/" + jar.fileName(), name, side(jar, override, match),
                    override == null ? null : override.required(), Mode.ENFORCE,
                    Files.size(jar.file()),
                    new Hashes(jar.sha1(), FileHashes.sha512(jar.file())), sources));
        }
        addExtraFiles(files);
        files.sort(Comparator.comparing(PackFile::path, String.CASE_INSENSITIVE_ORDER));

        PackManifest manifest = new PackManifest(PackManifest.CURRENT_SCHEMA, config.id(),
                config.name(), config.version(),
                Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                config.minecraft(), config.loader(), config.servers(), config.policy(),
                artwork(), files);
        List<String> problems = new ArrayList<>(ManifestValidator.validate(manifest));
        List<Path> images = images();
        for (Path image : images) {
            if (!isImage(image)) {
                problems.add(image + " isn't a readable PNG or JPEG image");
            }
        }
        if (images.size() == 2 && !images.get(0).equals(images.get(1))
                && images.get(0).getFileName().equals(images.get(1).getFileName())) {
            problems.add("the banner and icon need different file names");
        }
        return new Result(manifest, unresolved, problems);
    }

    /** The artwork's local files, which have to be published beside the manifest. */
    public List<Path> images() {
        PublisherConfig.Artwork artwork = config.artwork();
        return artwork == null ? List.of() : Stream.of(artwork.banner(), artwork.icon())
                .filter(Objects::nonNull).map(configDir::resolve).toList();
    }

    private Artwork artwork() throws IOException {
        PublisherConfig.Artwork artwork = config.artwork();
        return artwork == null ? null
                : new Artwork(image(artwork.banner()), image(artwork.icon()));
    }

    private ArtworkImage image(String path) throws IOException {
        if (path == null) {
            return null;
        }
        Path file = configDir.resolve(path);
        return new ArtworkImage(file.getFileName().toString(), Files.size(file),
                FileHashes.sha512(file));
    }

    private static boolean isImage(Path file) throws IOException {
        return ImageIO.read(file.toFile()) != null;
    }

    private static List<Jar> listJars(Path folder, boolean clientOnly) throws IOException {
        List<Path> files;
        try (Stream<Path> list = Files.list(folder)) {
            files = list.filter(Files::isRegularFile)
                    .filter(f -> f.toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .toList();
        }
        List<Jar> jars = new ArrayList<>();
        for (Path file : files) {
            jars.add(new Jar(file, FileHashes.sha1(file), clientOnly));
        }
        return jars;
    }

    /** CurseForge is the main source; the others are there for when it can't be used. */
    private static List<Source> sources(PublisherConfig.Override override, ModCatalog.Match match,
                                        CurseForgeInstance.Entry entry) {
        List<Source> sources = new ArrayList<>();
        if (override != null && override.page() != null) {
            sources.add(new Source(SourceType.CURSEFORGE, null, override.page(), null, null));
        } else if (entry != null && entry.page() != null) {
            sources.add(new Source(SourceType.CURSEFORGE, null, entry.page(),
                    entry.projectId(), entry.fileId()));
        }
        if (override != null && override.url() != null) {
            sources.add(new Source(SourceType.DIRECT, override.url(), null, null, null));
        }
        if (match != null) {
            sources.add(new Source(SourceType.MODRINTH, match.url(), null,
                    match.projectId(), match.versionId()));
        }
        return sources;
    }

    private static Side side(Jar jar, PublisherConfig.Override override, ModCatalog.Match match) {
        if (override != null && override.side() != null) {
            return override.side();
        }
        if (jar.clientOnly()) {
            return Side.CLIENT;
        }
        // Modrinth calls some libraries client only that other server mods need, so a mod the
        // server already has is only client only if the owner says so.
        return match != null && match.side() == Side.SERVER ? Side.SERVER : Side.BOTH;
    }

    private void addExtraFiles(List<PackFile> files) throws IOException {
        if (config.extraFiles() == null) {
            return;
        }
        for (PublisherConfig.ExtraFile extra : config.extraFiles()) {
            Path local = configDir.resolve(extra.file());
            files.add(new PackFile(extra.path(), extra.path(),
                    extra.side() == null ? Side.BOTH : extra.side(), null,
                    extra.mode() == null ? Mode.SEED : extra.mode(), Files.size(local),
                    new Hashes(FileHashes.sha1(local), FileHashes.sha512(local)),
                    List.of(new Source(SourceType.DIRECT, extra.url(), null, null, null))));
        }
    }

    private String suggest(Jar jar) throws IOException {
        Optional<String> modId = modId(jar.file());
        if (modId.isEmpty() || config.loader() == null) {
            return null;
        }
        return catalog.findSameVersion(modId.get(), jar.fileName(), config.loader().type(),
                config.minecraft()).orElse(null);
    }

    private static Optional<String> modId(Path jar) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (String name : List.of("META-INF/mods.toml", "META-INF/neoforge.mods.toml")) {
                ZipEntry entry = zip.getEntry(name);
                if (entry != null) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        Matcher matcher = MOD_ID.matcher(
                                new String(in.readAllBytes(), StandardCharsets.UTF_8));
                        return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
                    }
                }
            }
        } catch (IOException e) {
            // Only used for a suggestion, so an odd jar simply doesn't get one.
        }
        return Optional.empty();
    }
}
