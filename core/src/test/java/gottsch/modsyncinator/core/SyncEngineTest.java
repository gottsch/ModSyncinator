package gottsch.modsyncinator.core;

import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.Hashes;
import gottsch.modsyncinator.core.manifest.PackManifest.Loader;
import gottsch.modsyncinator.core.manifest.PackManifest.Mode;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.PlayerMods;
import gottsch.modsyncinator.core.manifest.PackManifest.Policy;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.manifest.PackManifest.Source;
import gottsch.modsyncinator.core.manifest.PackManifest.SourceType;
import gottsch.modsyncinator.core.net.Http;
import gottsch.modsyncinator.core.sync.FileFetcher;
import gottsch.modsyncinator.core.sync.FileHashes;
import gottsch.modsyncinator.core.sync.InstanceState;
import gottsch.modsyncinator.core.sync.SourceFetcher;
import gottsch.modsyncinator.core.sync.SyncEngine;
import gottsch.modsyncinator.core.sync.SyncResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Mark Gottschling on 12/19/2026
 */
class SyncEngineTest {
    @TempDir
    Path temp;
    private Path game;
    private final Map<String, String> remote = new HashMap<>();
    private final List<String> fetched = new ArrayList<>();
    private final FileFetcher fetcher = (file, target) -> {
        fetched.add(file.path());
        String content = remote.get(file.hashes().sha512());
        if (content == null) {
            return false;
        }
        Files.writeString(target, content);
        return true;
    };

    @BeforeEach
    void setUp() throws IOException {
        game = Files.createDirectories(temp.resolve("game"));
    }

    @Test
    void addsUpdatesAndRemovesOnlyItsOwnFiles() throws IOException {
        put("mods/player.jar", "player");
        sync(file("mods/a.jar", "a1"), file("mods/b.jar", "b1"));
        sync(file("mods/a.jar", "a2"), file("mods/c.jar", "c1"));

        assertEquals(Map.of("mods/a.jar", "a2", "mods/c.jar", "c1", "mods/player.jar", "player"),
                contents());
        assertEquals(List.of(), backups());
    }

    @Test
    void secondSyncDownloadsNothing() throws IOException {
        sync(file("mods/a.jar", "a1"));
        fetched.clear();
        assertTrue(sync(file("mods/a.jar", "a1")).plan().changesNothing());
        assertEquals(List.of(), fetched);
    }

    @Test
    void renamingOnlyTheCaseLeavesOneCopy() throws IOException {
        sync(file("mods/Mod.jar", "v1"));
        sync(file("mods/mod.jar", "v2"));
        assertEquals(List.of("v2"), List.copyOf(contents().values()));
    }

    @Test
    void skipsServerOnlyFiles() throws IOException {
        sync(file("mods/s.jar", "s", Side.SERVER, Mode.ENFORCE, true));
        assertEquals(Map.of(), contents());
    }

    @Test
    void backsUpFilesThePlayerChangedBeforeReplacingOrRemovingThem() throws IOException {
        sync(file("config/a.toml", "a1"), file("config/b.toml", "b1"));
        put("config/a.toml", "my a");
        put("config/b.toml", "my b");
        sync(file("config/a.toml", "a1"));

        assertEquals(Map.of("config/a.toml", "a1"), contents());
        assertEquals(List.of("my a", "my b"), backups());
    }

    @Test
    void seededFilesAreWrittenOnceAndThenLeftAlone() throws IOException {
        PackFile v1 = file("config/a.toml", "v1", Side.BOTH, Mode.SEED, true);
        PackFile v2 = file("config/a.toml", "v2", Side.BOTH, Mode.SEED, true);
        sync(v1);
        put("config/a.toml", "mine");
        sync(v2);
        assertEquals("mine", contents().get("config/a.toml"));
        Files.delete(game.resolve("config/a.toml"));
        sync(v2);
        assertEquals(Map.of(), contents());
        put("config/a.toml", "again");
        sync();
        assertEquals("again", contents().get("config/a.toml"));
    }

    @Test
    void changesNothingWhileManualDownloadsAreMissing() throws IOException {
        sync(file("mods/a.jar", "a1"));
        PackFile manual = file("mods/cf.jar", "cf");
        remote.remove(manual.hashes().sha512());

        SyncResult result = sync(file("mods/a.jar", "a2"), manual);
        assertFalse(result.isComplete());
        assertEquals(List.of(manual), result.manualDownloads());
        assertEquals(Map.of("mods/a.jar", "a1"), contents());

        remote.put(manual.hashes().sha512(), "cf");
        fetched.clear();
        assertTrue(sync(file("mods/a.jar", "a2"), manual).isComplete());
        assertEquals(List.of("mods/cf.jar"), fetched, "a.jar was already staged");
        assertEquals(Map.of("mods/a.jar", "a2", "mods/cf.jar", "cf"), contents());
    }

    @Test
    void refusesADownloadWithTheWrongContent() throws IOException {
        PackFile bad = file("mods/a.jar", "good");
        remote.put(bad.hashes().sha512(), "evil");
        assertThrows(IOException.class, () -> sync(bad));
        assertEquals(Map.of(), contents());
    }

    @Test
    void missingOptionalFileDoesNotStopTheSyncAndIsRetried() throws IOException {
        PackFile optional = file("mods/o.jar", "o", Side.BOTH, Mode.ENFORCE, false);
        remote.clear();
        PackFile a = file("mods/a.jar", "a");
        SyncResult result = sync(optional, a);
        assertEquals(List.of(optional), result.skipped());
        assertEquals(Map.of("mods/a.jar", "a"), contents());
        remote.put(optional.hashes().sha512(), "o");
        sync(optional, a);
        assertEquals("o", contents().get("mods/o.jar"));
    }

    @Test
    void undoesEverythingWhenAChangeFails() throws IOException {
        sync(file("mods/a.jar", "a1"), file("mods/old.jar", "old"));
        // A file where the pack needs a folder makes the last install fail.
        put("config/sub", "in the way");
        assertThrows(IOException.class,
                () -> sync(file("mods/a.jar", "a2"), file("config/sub/x.toml", "x")));
        assertEquals(Map.of("mods/a.jar", "a1", "mods/old.jar", "old", "config/sub", "in the way"),
                contents());
        assertFalse(Files.exists(game.resolve(".modsyncinator/journal.json")));
        assertEquals(2, InstanceState.read(game).files().size());
    }

    @Test
    void undoesASyncThatWasCutShort() throws IOException {
        sync(file("mods/a.jar", "a1"), file("mods/b.jar", "b1"));
        // As left by a crash: a.jar replaced, new.jar added, b.jar not reached yet.
        put(".modsyncinator/rollback/mods/a.jar", "a1");
        put("mods/a.jar", "half");
        put("mods/new.jar", "half");
        put(".modsyncinator/journal.json", """
                {"steps": [
                  {"path": "mods/a.jar", "savedAt": ".modsyncinator/rollback/mods/a.jar"},
                  {"path": "mods/new.jar"},
                  {"path": "mods/b.jar", "savedAt": ".modsyncinator/rollback/mods/b.jar"}
                ]}""");
        assertTrue(sync(file("mods/a.jar", "a1"), file("mods/b.jar", "b1")).plan().changesNothing());
        assertEquals(Map.of("mods/a.jar", "a1", "mods/b.jar", "b1"), contents());
    }

    @Test
    void refusesAnotherPacksFolder() throws IOException {
        sync(file("mods/a.jar", "a"));
        PackManifest other = manifest("other", null, List.of());
        assertThrows(IOException.class, () -> engine().sync(other, "x", game));
        assertEquals("a", contents().get("mods/a.jar"));
    }

    @Test
    void quarantinesPlayerModsThePolicyForbids() throws IOException {
        put("mods/Minimap-1.jar", "map");
        put("mods/xray-2.jar", "xray");
        put("mods/notes.txt", "notes");
        Policy open = new Policy(PlayerMods.OPEN, null, List.of("XRAY*"));
        engine().sync(manifest("pack", open, List.of()), "x", game);
        assertEquals(Map.of("mods/Minimap-1.jar", "map", "mods/notes.txt", "notes"), contents());

        Policy allow = new Policy(PlayerMods.ALLOWLIST, List.of("minimap*"), null);
        engine().sync(manifest("pack", allow, List.of()), "x", game);
        assertTrue(contents().containsKey("mods/Minimap-1.jar"));

        Policy strict = new Policy(PlayerMods.STRICT, null, null);
        engine().sync(manifest("pack", strict, List.of()), "x", game);
        assertEquals(Map.of("mods/notes.txt", "notes"), contents());
        assertEquals(List.of("map", "xray"), backups());
    }

    @Test
    void picksUpAManualDownloadByContentNotName() throws IOException {
        PackFile wanted = file("mods/cf.jar", "cf");
        Path downloads = Files.createDirectories(temp.resolve("downloads"));
        FileFetcher real = new SourceFetcher(new Http(), downloads);
        Path target = temp.resolve("target");
        assertFalse(real.fetch(wanted, target));
        Files.writeString(downloads.resolve("cf (1).jar"), "cf");
        assertTrue(real.fetch(wanted, target));
        assertEquals("cf", Files.readString(target));
    }

    private SyncEngine engine() {
        return new SyncEngine(fetcher, (file, number, total) -> {});
    }

    private SyncResult sync(PackFile... files) throws IOException {
        return engine().sync(manifest("pack", null, List.of(files)), "https://example.com/m", game);
    }

    private static PackManifest manifest(String id, Policy policy, List<PackFile> files) {
        return new PackManifest(1, id, "Pack", "1", null, "1.20.1",
                new Loader("forge", "47.4.10"), List.of(), policy, null, files);
    }

    private PackFile file(String path, String content) throws IOException {
        return file(path, content, Side.BOTH, Mode.ENFORCE, true);
    }

    private PackFile file(String path, String content, Side side, Mode mode, boolean required)
            throws IOException {
        Path scratch = temp.resolve("scratch");
        Files.writeString(scratch, content);
        String hash = FileHashes.sha512(scratch);
        remote.put(hash, content);
        Source source = new Source(SourceType.CURSEFORGE, null,
                "https://www.curseforge.com/x", null, null);
        return new PackFile(path, path, side, required, mode, content.length(),
                new Hashes(null, hash), List.of(source));
    }

    private void put(String path, String content) throws IOException {
        Path file = game.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    /** Everything in the game folder except our own records. */
    private Map<String, String> contents() throws IOException {
        Map<String, String> result = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(game)) {
            for (Path p : walk.filter(Files::isRegularFile).toList()) {
                String path = game.relativize(p).toString().replace('\\', '/');
                if (!path.startsWith(InstanceState.FOLDER)) {
                    result.put(path, Files.readString(p));
                }
            }
        }
        return result;
    }

    private List<String> backups() throws IOException {
        Path root = game.resolve(".modsyncinator/backup");
        if (!Files.exists(root)) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : walk.filter(Files::isRegularFile).toList()) {
                result.add(Files.readString(p));
            }
        }
        result.sort(null);
        return result;
    }
}
