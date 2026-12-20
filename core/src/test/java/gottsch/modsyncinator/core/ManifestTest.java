package gottsch.modsyncinator.core;

import gottsch.modsyncinator.core.manifest.ManifestException;
import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackPaths;
import gottsch.modsyncinator.core.net.DownloadHosts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Mark Gottschling on 12/19/2026
 */
class ManifestTest {
    private static final String VALID = """
            {"schemaVersion": 1, "id": "pack", "name": "Pack", "version": "1",
             "minecraft": "1.20.1", "loader": {"type": "forge", "version": "47.4.10"},
             "files": [{"path": "mods/a.jar", "side": "both", "mode": "enforce", "size": 1,
               "hashes": {"sha512": "%s"},
               "sources": [{"type": "modrinth", "url": "https://cdn.modrinth.com/a.jar"}]}]}
            """.formatted("a".repeat(128));

    @Test
    void survivesARoundTrip() throws ManifestException {
        PackManifest manifest = ManifestIO.parse(VALID);
        assertTrue(manifest.files().get(0).isRequired());
        assertEquals(manifest, ManifestIO.parse(ManifestIO.write(manifest)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "mods/../../evil.exe", "../evil", "/mods/a.jar", "C:/mods/a.jar", "mods\\..\\a",
            "mods//a.jar", "mods/a.jar.", "mods/a.jar ", "mods/con.jar", "mods/a.jar:stream",
            "mods", "saves/world/level.dat", "options.txt", ".modsyncinator/state.json", "mods/."})
    void rejectsUnsafePaths(String path) {
        assertFalse(PackPaths.isSafe(path));
        assertThrows(ManifestException.class, () -> ManifestIO.parse(
                VALID.replace("mods/a.jar", path.replace("\\", "\\\\"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://cdn.modrinth.com/a", "https://evil.com/a", "https://cdn.modrinth.com.evil.com/a",
            "https://cdn.modrinth.com@evil.com/a", "https://github.com:8443/a",
            "file:///c:/a", "https://edge.forgecdn.net/files/1/2/a.jar", "not a url"})
    void rejectsOtherDownloadHosts(String url) {
        assertFalse(DownloadHosts.isAllowed(url));
        assertThrows(ManifestException.class,
                () -> ManifestIO.parse(VALID.replace("https://cdn.modrinth.com/a.jar", url)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "[]", "{", "{}", "\"text\""})
    void rejectsThingsThatAreNotManifests(String json) {
        assertThrows(ManifestException.class, () -> ManifestIO.parse(json));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"schemaVersion\": 1>\"schemaVersion\": 2", "\"both\">\"sideways\"",
            "\"modrinth\">\"torrent\"", "\"1.20.1\">\"../1\"", "\"forge\">\"liteloader\""})
    void rejectsNewerSchemasAndUnknownValues(String change) {
        String[] parts = change.split(">");
        assertThrows(ManifestException.class,
                () -> ManifestIO.parse(VALID.replace(parts[0], parts[1])));
    }
}
