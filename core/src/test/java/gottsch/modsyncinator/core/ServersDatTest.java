package gottsch.modsyncinator.core;

import gottsch.modsyncinator.core.manifest.PackManifest.Server;
import gottsch.modsyncinator.core.nbt.Nbt;
import gottsch.modsyncinator.core.nbt.Nbt.ListValue;
import gottsch.modsyncinator.core.nbt.Nbt.Root;
import gottsch.modsyncinator.core.nbt.Nbt.Tag;
import gottsch.modsyncinator.core.nbt.ServersDat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * @author Mark Gottschling on 12/19/2026
 */
class ServersDatTest {
    private static final Server SERVER = new Server("Gottschlandia", "play.example.com");

    @TempDir
    Path game;

    @Test
    void createsTheFileAndAddsAServerOnce() throws IOException {
        assertEquals(1, ServersDat.add(game, List.of(SERVER)));
        assertEquals(0, ServersDat.add(game, List.of(new Server("X", "PLAY.example.com:25565"))));
        assertEquals(1, servers().size());
    }

    @Test
    void keepsExistingServersAndUnknownTags() throws IOException {
        Map<String, Tag> old = new LinkedHashMap<>();
        old.put("ip", Tag.string("old.example.com"));
        old.put("future", new Tag((byte) 11, new Number[]{1, -2}));
        old.put("decimal", new Tag((byte) 6, 0x7ff0000000000001L));
        Map<String, Tag> top = new LinkedHashMap<>();
        top.put("servers", new Tag(Nbt.LIST,
                new ListValue(Nbt.COMPOUND, List.of(new Tag(Nbt.COMPOUND, old)))));
        byte[] before = Nbt.write(new Root("", new Tag(Nbt.COMPOUND, top)));
        Files.write(game.resolve("servers.dat"), before);

        ServersDat.add(game, List.of(SERVER));
        assertEquals(2, servers().size());
        assertArrayEquals(new Number[]{1, -2},
                (Number[]) servers().get(0).compound().get("future").value());
        assertArrayEquals(before, Files.readAllBytes(game.resolve("servers.dat_old")));
        assertArrayEquals(before, Nbt.write(Nbt.read(before)));
    }

    @Test
    void leavesADamagedFileAlone() throws IOException {
        byte[] damaged = {10, 0, 0, 9, 0, 7, 's'};
        Files.write(game.resolve("servers.dat"), damaged);
        assertThrows(IOException.class, () -> ServersDat.add(game, List.of(SERVER)));
        assertArrayEquals(damaged, Files.readAllBytes(game.resolve("servers.dat")));
    }

    /** Set MODSYNCINATOR_SERVERS_DAT to real files, separated by semicolons. Only reads them. */
    @Test
    @EnabledIfEnvironmentVariable(named = "MODSYNCINATOR_SERVERS_DAT", matches = ".+")
    void realFilesSurviveARoundTrip() throws IOException {
        for (String path : System.getenv("MODSYNCINATOR_SERVERS_DAT").split(";")) {
            byte[] bytes = Files.readAllBytes(Path.of(path));
            assertArrayEquals(bytes, Nbt.write(Nbt.read(bytes)), path);
        }
    }

    private List<Tag> servers() throws IOException {
        return Nbt.read(Files.readAllBytes(game.resolve("servers.dat")))
                .tag().compound().get("servers").list().items();
    }
}
