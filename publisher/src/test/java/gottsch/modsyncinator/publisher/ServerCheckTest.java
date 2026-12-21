package gottsch.modsyncinator.publisher;

import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.Hashes;
import gottsch.modsyncinator.core.manifest.PackManifest.Loader;
import gottsch.modsyncinator.core.manifest.PackManifest.Mode;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.sync.FileHashes;
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.sftp.server.SftpSubsystemFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs against a real SFTP server on this computer.
 *
 * @author Mark Gottschling on 12/19/2026
 */
class ServerCheckTest {
    private static final String TEST_LOGIN = "test-only";

    @TempDir
    Path temp;
    private final AtomicInteger passwordsReceived = new AtomicInteger();
    private Path mods;
    private Path knownHosts;
    private SshServer server;

    @BeforeEach
    void setUp() throws IOException {
        mods = Files.createDirectories(temp.resolve("home/mods"));
        knownHosts = temp.resolve("settings/known_hosts");
        start("key1", 0);
    }

    @AfterEach
    void tearDown() throws IOException {
        server.stop(true);
    }

    @Test
    void findsEveryKindOfDifferenceOverSftp() throws IOException {
        put("same.jar", "same");
        put("odd [1]+name.jar", "odd");
        put("server-only.jar", "server");
        put("resized.jar", "longer than before");
        put("edited.jar", "BBBB");
        put("extra.jar", "extra");
        put("minimap.jar", "map");
        put("old.jar.disabled", "off");
        Files.createDirectories(mods.resolve("folder.jar"));
        PackManifest pack = pack(file("same.jar", "same", Side.BOTH),
                file("odd [1]+name.jar", "odd", Side.BOTH),
                file("server-only.jar", "server", Side.SERVER),
                file("resized.jar", "before", Side.BOTH), file("edited.jar", "AAAA", Side.BOTH),
                file("gone.jar", "gone", Side.BOTH), file("minimap.jar", "map", Side.CLIENT),
                file("shaders.jar", "client", Side.CLIENT));
        try (SftpMods sftp = open(new Answers(true, TEST_LOGIN))) {
            assertEquals(new ServerCheck(4, List.of("gone.jar"), List.of("extra.jar"),
                            List.of("resized.jar"), List.of("minimap.jar")),
                    ServerCheck.compare(pack, sftp, false));
            ServerCheck full = ServerCheck.compare(pack, sftp, true);
            assertEquals(List.of("resized.jar", "edited.jar"), full.different());
            assertEquals(3, full.matching());
            assertFalse(full.isMatch());
            assertEquals(full, ServerCheck.compare(pack, new ServerMods.Folder(mods), true));
        }
    }

    @Test
    void asksToTrustAServerOnlyOnceAndNeverSavesThePassword() throws IOException {
        Answers answers = new Answers(true, TEST_LOGIN);
        open(answers).close();
        open(answers).close();
        assertEquals(1, answers.trustQuestions);
        assertEquals(2, answers.passwordQuestions);
        assertFalse(Files.readString(knownHosts).isBlank());
        assertFalse(Files.readString(knownHosts).contains(TEST_LOGIN));
    }

    @Test
    void sendsNoPasswordToAnUntrustedOrChangedServer() throws IOException {
        Answers refuses = new Answers(false, TEST_LOGIN);
        assertThrows(IOException.class, () -> open(refuses));
        assertEquals(0, refuses.passwordQuestions);

        open(new Answers(true, TEST_LOGIN)).close();
        int port = server.getPort();
        server.stop(true);
        passwordsReceived.set(0);
        start("key2", port);
        Answers changed = new Answers(true, TEST_LOGIN);
        IOException e = assertThrows(IOException.class, () -> open(changed));
        assertTrue(e.getMessage().contains("identity has changed"), e.getMessage());
        assertEquals(0, changed.trustQuestions + changed.passwordQuestions
                + passwordsReceived.get());
    }

    @Test
    void explainsAWrongPasswordAndAWrongFolder() throws IOException {
        IOException login = assertThrows(IOException.class, () -> open(new Answers(true, "wrong")));
        assertTrue(login.getMessage().contains("didn't accept"), login.getMessage());
        IOException none = assertThrows(IOException.class, () -> open(new Answers(true, null)));
        assertTrue(none.getMessage().contains("no password"), none.getMessage());
        try (SftpMods sftp = SftpMods.open(address(), "minecraft/mods", knownHosts,
                new Answers(true, TEST_LOGIN))) {
            IOException e = assertThrows(IOException.class, sftp::sizes);
            assertTrue(e.getMessage().endsWith("folders: mods"), e.getMessage());
        }
    }

    @Test
    void readsAddresses() {
        assertEquals(new SftpAddress("owner.1234", "node1.example.com", 2022),
                SftpAddress.parse("sftp://owner.1234@node1.example.com:2022/"));
        assertEquals(new SftpAddress("me@example.com", "host", 22),
                SftpAddress.parse("me@example.com@host"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"host:22", "user@", "@host", "user@host:", "user@host:99999",
            "user:secret@host:22", "user@host/folder"})
    void refusesBadAddressesWithoutRepeatingThem(String address) {
        String message = assertThrows(IllegalArgumentException.class,
                () -> SftpAddress.parse(address)).getMessage();
        assertFalse(message.contains("secret"));
    }

    private void start(String key, int port) throws IOException {
        server = SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");
        server.setPort(port);
        server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider(temp.resolve(key)));
        server.setPasswordAuthenticator((user, password, session) -> {
            passwordsReceived.incrementAndGet();
            return "owner".equals(user) && TEST_LOGIN.equals(password);
        });
        server.setSubsystemFactories(List.of(new SftpSubsystemFactory.Builder().build()));
        server.setFileSystemFactory(new VirtualFileSystemFactory(temp.resolve("home")));
        server.start();
    }

    private SftpAddress address() {
        return new SftpAddress("owner", "127.0.0.1", server.getPort());
    }

    private SftpMods open(Answers answers) throws IOException {
        return SftpMods.open(address(), "mods", knownHosts, answers);
    }

    private void put(String name, String content) throws IOException {
        Files.writeString(mods.resolve(name), content);
    }

    private static PackFile file(String name, String content, Side side) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        return new PackFile("mods/" + name, name, side, null, Mode.ENFORCE, bytes.length,
                new Hashes(null, FileHashes.sha512(new ByteArrayInputStream(bytes))), List.of());
    }

    private static PackManifest pack(PackFile... files) {
        List<PackFile> all = new ArrayList<>(List.of(files));
        all.add(new PackFile("config/some.toml", "some.toml", Side.BOTH, null, Mode.SEED, 1,
                new Hashes(null, null), List.of()));
        return new PackManifest(1, "pack", "Pack", "1", null, "1.20.1",
                new Loader("forge", "47.4.10"), null, null, null, all);
    }

    /**
     * @author Mark Gottschling on 12/19/2026
     */
    private static final class Answers implements SftpMods.Prompt {
        private final boolean trust;
        private final String password;
        private int trustQuestions;
        private int passwordQuestions;

        private Answers(boolean trust, String password) {
            this.trust = trust;
            this.password = password;
        }

        @Override
        public boolean trusts(String host, String fingerprint) {
            trustQuestions++;
            return trust;
        }

        @Override
        public String password(SftpAddress address) {
            passwordQuestions++;
            return password;
        }
    }
}
