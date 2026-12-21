package gottsch.modsyncinator.publisher;

import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * How a server's mods differ from the pack. All lists hold file names.
 *
 * @param matching how many mods are the same on both
 * @param missing in the pack, but not on the server
 * @param extra on the server, but not in the pack, so players don't get them
 * @param different same name, other contents
 * @param clientOnly on the server, although the pack says only players need them
 * @author Mark Gottschling on 12/19/2026
 */
public record ServerCheck(
        int matching,
        List<String> missing,
        List<String> extra,
        List<String> different,
        List<String> clientOnly) {

    private static final String MODS = "mods/";

    public boolean isMatch() {
        return missing.isEmpty() && extra.isEmpty() && different.isEmpty() && clientOnly.isEmpty();
    }

    /** @param full reads every jar to compare its contents, rather than only its size */
    public static ServerCheck compare(PackManifest manifest, ServerMods mods, boolean full)
            throws IOException {
        Map<String, Long> onServer = new TreeMap<>(mods.sizes());
        List<String> missing = new ArrayList<>();
        List<String> different = new ArrayList<>();
        List<String> clientOnly = new ArrayList<>();
        int matching = 0;
        for (PackFile file : manifest.files()) {
            String name = file.path().substring(file.path().lastIndexOf('/') + 1);
            if (!file.path().equals(MODS + name) || !ServerMods.isJar(name)) {
                continue;
            }
            Long size = onServer.remove(name);
            if (file.side() == Side.CLIENT) {
                if (size != null) {
                    clientOnly.add(name);
                }
            } else if (size == null) {
                missing.add(name);
            } else if (size != file.size()
                    || full && !mods.sha512(name).equals(file.hashes().sha512())) {
                different.add(name);
            } else {
                matching++;
            }
        }
        return new ServerCheck(matching, missing, List.copyOf(onServer.keySet()), different,
                clientOnly);
    }
}
