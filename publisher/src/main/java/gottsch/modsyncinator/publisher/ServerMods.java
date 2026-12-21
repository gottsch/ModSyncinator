package gottsch.modsyncinator.publisher;

import gottsch.modsyncinator.core.sync.FileHashes;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Read-only view of the jars in a server's mods folder.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public interface ServerMods {

    /** File name to size in bytes. Subfolders and disabled mods are left out. */
    Map<String, Long> sizes() throws IOException;

    String sha512(String fileName) throws IOException;

    static boolean isJar(String fileName) {
        return fileName.toLowerCase(Locale.ROOT).endsWith(".jar");
    }

    /**
     * A folder on this computer, such as a backup or a local server.
     *
     * @author Mark Gottschling on 12/19/2026
     */
    record Folder(Path folder) implements ServerMods {
        @Override
        public Map<String, Long> sizes() throws IOException {
            List<Path> jars;
            try (Stream<Path> list = Files.list(folder)) {
                jars = list.filter(Files::isRegularFile)
                        .filter(f -> isJar(f.getFileName().toString())).toList();
            }
            Map<String, Long> sizes = new TreeMap<>();
            for (Path jar : jars) {
                sizes.put(jar.getFileName().toString(), Files.size(jar));
            }
            return sizes;
        }

        @Override
        public String sha512(String fileName) throws IOException {
            return FileHashes.sha512(folder.resolve(fileName));
        }
    }
}
