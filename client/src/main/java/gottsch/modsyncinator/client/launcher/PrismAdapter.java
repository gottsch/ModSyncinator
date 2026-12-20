package gottsch.modsyncinator.client.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Prism Launcher. An instance is a folder with instance.cfg (settings) and
 * mmc-pack.json (versions); Prism downloads the game and loader itself.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class PrismAdapter implements LauncherAdapter {
    private static final String PACK = "mmc-pack.json";
    private static final Map<String, String> LOADER_UIDS = Map.of(
            "forge", "net.minecraftforge",
            "neoforge", "net.neoforged",
            "fabric", "net.fabricmc.fabric-loader");

    private final Path dataDir;

    public PrismAdapter(Path dataDir) {
        this.dataDir = dataDir;
    }

    /** Where Prism keeps its data unless it is a portable, Scoop or custom install. */
    public static Path defaultDataDir() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        Path home = Path.of(System.getProperty("user.home"));
        if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            return (appData == null ? home.resolve("AppData/Roaming") : Path.of(appData))
                    .resolve("PrismLauncher");
        }
        if (os.contains("mac")) {
            return home.resolve("Library/Application Support/PrismLauncher");
        }
        Path flatpak = home.resolve(
                ".var/app/org.prismlauncher.PrismLauncher/data/PrismLauncher");
        Path normal = home.resolve(".local/share/PrismLauncher");
        return !Files.isDirectory(normal) && Files.isDirectory(flatpak) ? flatpak : normal;
    }

    @Override
    public String name() {
        return "Prism Launcher";
    }

    @Override
    public boolean isInstalled() {
        return Files.isDirectory(dataDir);
    }

    @Override
    public Path prepareInstance(PackManifest manifest, String address, List<String> syncCommand)
            throws IOException {
        Path instances = instancesDir();
        Files.createDirectories(instances);
        PackMarker marker = new PackMarker(manifest.id(), address);
        Path instance = find(instances, marker);
        if (instance == null) {
            instance = create(instances, manifest, marker, syncCommand);
        }
        Path gameDir = gameDir(instance);
        updateVersions(gameDir, manifest);
        Files.createDirectories(gameDir);
        return gameDir;
    }

    private static Path create(Path instances, PackManifest manifest, PackMarker marker,
                               List<String> syncCommand) throws IOException {
        Path instance = instances.resolve(manifest.id());
        for (int i = 2; Files.exists(instance); i++) {
            instance = instances.resolve(manifest.id() + "-" + i);
        }
        Files.createDirectories(instance);
        Files.writeString(instance.resolve(PackMarker.FILE), marker.toJson());
        Files.writeString(instance.resolve("instance.cfg"), config(manifest.name(), syncCommand));

        JsonObject pack = new JsonObject();
        pack.add("components", new JsonArray());
        pack.addProperty("formatVersion", 1);
        Files.writeString(instance.resolve(PACK), ManifestIO.GSON.toJson(pack));
        return instance;
    }

    private static String config(String name, List<String> syncCommand) {
        StringBuilder config = new StringBuilder("[General]\nConfigVersion=1.2\n")
                .append("InstanceType=OneSix\n")
                .append("name=").append(quote(name)).append('\n');
        if (!syncCommand.isEmpty()) {
            // Forward slashes work on Windows too, and avoid a layer of escaping.
            String command = syncCommand.stream()
                    .map(part -> '"' + part.replace('\\', '/') + '"')
                    .collect(Collectors.joining(" ", "", " \"$INST_MC_DIR\""));
            config.append("OverrideCommands=true\n")
                    .append("PreLaunchCommand=").append(quote(command)).append('\n');
        }
        return config.toString();
    }

    /** Quotes a value the way Qt settings files expect. */
    private static String quote(String value) {
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    /** Every instance we created. */
    public List<PackInstance> packs() throws IOException {
        List<PackInstance> packs = new ArrayList<>();
        Path instances = instancesDir();
        if (!Files.isDirectory(instances)) {
            return packs;
        }
        List<Path> folders;
        try (Stream<Path> list = Files.list(instances)) {
            folders = list.filter(Files::isDirectory).sorted().toList();
        }
        for (Path folder : folders) {
            PackMarker marker = Files.exists(folder.resolve(PACK)) ? PackMarker.read(folder) : null;
            if (marker != null && marker.address() != null) {
                packs.add(new PackInstance(LauncherType.PRISM, folder.getFileName().toString(),
                        gameDir(folder), marker.packId(), marker.address()));
            }
        }
        return packs;
    }

    /** What Prism calls the instance on its command line. */
    public static String instanceId(Path gameDir) {
        return gameDir.getParent().getFileName().toString();
    }

    private static Path find(Path instances, PackMarker wanted) throws IOException {
        List<Path> folders;
        try (Stream<Path> list = Files.list(instances)) {
            folders = list.filter(Files::isDirectory).sorted().toList();
        }
        for (Path folder : folders) {
            if (wanted.equals(PackMarker.read(folder))) {
                return folder;
            }
        }
        return null;
    }

    @Override
    public boolean updateVersions(Path gameDir, PackManifest manifest) throws IOException {
        Map<String, String> versions = new LinkedHashMap<>();
        versions.put("net.minecraft", manifest.minecraft());
        versions.put(LOADER_UIDS.get(manifest.loader().type()), manifest.loader().version());

        Path file = gameDir.resolveSibling(PACK);
        JsonObject pack;
        JsonArray components;
        try {
            pack = ManifestIO.GSON.fromJson(Files.readString(file), JsonObject.class);
            components = pack.getAsJsonArray("components");
        } catch (JsonParseException | ClassCastException | NullPointerException e) {
            throw new IOException("Couldn't read " + file, e);
        }
        // The player's own components are kept, but a second loader would clash.
        JsonArray updated = new JsonArray();
        for (JsonElement element : components) {
            String uid = element.getAsJsonObject().get("uid").getAsString();
            if (!versions.containsKey(uid) && !LOADER_UIDS.containsValue(uid)) {
                updated.add(element);
            }
        }
        boolean changed = components.size() != updated.size() + versions.size();
        for (JsonElement element : components) {
            JsonObject component = element.getAsJsonObject();
            String wanted = versions.get(component.get("uid").getAsString());
            changed |= wanted != null && (!component.has("version")
                    || !wanted.equals(component.get("version").getAsString()));
        }
        if (!changed) {
            return false;
        }
        versions.forEach((uid, version) -> {
            JsonObject component = new JsonObject();
            component.addProperty("uid", uid);
            component.addProperty("version", version);
            if (uid.equals("net.minecraft")) {
                component.addProperty("important", true);
            }
            updated.add(component);
        });
        pack.add("components", updated);
        Path temp = file.resolveSibling(PACK + ".modsyncinator");
        Files.writeString(temp, ManifestIO.GSON.toJson(pack));
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        return true;
    }

    @Override
    public boolean owns(Path gameDir) {
        return Files.exists(gameDir.resolveSibling(PackMarker.FILE))
                && Files.exists(gameDir.resolveSibling(PACK));
    }

    /** Same rule as Prism: "minecraft", unless only ".minecraft" exists. */
    private static Path gameDir(Path instance) {
        Path hidden = instance.resolve(".minecraft");
        Path normal = instance.resolve("minecraft");
        return Files.exists(hidden) && !Files.exists(normal) ? hidden : normal;
    }

    /** The folder can be changed in Prism's settings. */
    private Path instancesDir() throws IOException {
        Path settings = dataDir.resolve("prismlauncher.cfg");
        if (Files.exists(settings)) {
            for (String line : Files.readAllLines(settings)) {
                if (line.startsWith("InstanceDir=")) {
                    String value = line.substring("InstanceDir=".length()).trim();
                    if (value.length() > 1 && value.startsWith("\"") && value.endsWith("\"")) {
                        value = value.substring(1, value.length() - 1);
                    }
                    return dataDir.resolve(value.replace("\\\\", "\\"));
                }
            }
        }
        return dataDir.resolve("instances");
    }
}
