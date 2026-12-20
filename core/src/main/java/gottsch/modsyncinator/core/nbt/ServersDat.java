package gottsch.modsyncinator.core.nbt;

import gottsch.modsyncinator.core.manifest.PackManifest.Server;
import gottsch.modsyncinator.core.nbt.Nbt.ListValue;
import gottsch.modsyncinator.core.nbt.Nbt.Root;
import gottsch.modsyncinator.core.nbt.Nbt.Tag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Adds servers to Minecraft's multiplayer list without disturbing the others.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class ServersDat {
    private static final String SERVERS = "servers";

    private ServersDat() {}

    /**
     * Adds each server whose address isn't listed yet.
     *
     * @return how many were added; if none, the file isn't touched
     */
    public static int add(Path gameDir, List<Server> servers) throws IOException {
        Path file = gameDir.resolve("servers.dat");
        boolean exists = Files.exists(file);
        Root root = exists
                ? Nbt.read(Files.readAllBytes(file))
                : new Root("", new Tag(Nbt.COMPOUND, new LinkedHashMap<String, Tag>()));
        Tag current = root.tag().compound().get(SERVERS);
        List<Tag> items = current == null
                ? new ArrayList<>() : new ArrayList<>(current.list().items());

        int added = 0;
        for (Server server : servers) {
            if (!isListed(items, server.address())) {
                Map<String, Tag> entry = new LinkedHashMap<>();
                entry.put("hidden", new Tag(Nbt.BYTE, (byte) 0));
                entry.put("ip", Tag.string(server.address()));
                entry.put("name", Tag.string(server.name()));
                items.add(new Tag(Nbt.COMPOUND, entry));
                added++;
            }
        }
        if (added == 0) {
            return 0;
        }
        root.tag().compound().put(SERVERS,
                new Tag(Nbt.LIST, new ListValue(Nbt.COMPOUND, items)));
        Files.createDirectories(gameDir);
        Path temp = gameDir.resolve("servers.dat.modsyncinator");
        Files.write(temp, Nbt.write(root));
        if (exists) {
            // The same backup name the game uses.
            Files.copy(file, gameDir.resolve("servers.dat_old"), StandardCopyOption.REPLACE_EXISTING);
        }
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        return added;
    }

    private static boolean isListed(List<Tag> items, String address) throws IOException {
        for (Tag item : items) {
            Tag ip = item.compound().get("ip");
            if (ip != null && normalize(String.valueOf(ip.value())).equals(normalize(address))) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String address) {
        String s = address.trim().toLowerCase(Locale.ROOT);
        return s.endsWith(":25565") ? s.substring(0, s.length() - 6) : s;
    }
}
