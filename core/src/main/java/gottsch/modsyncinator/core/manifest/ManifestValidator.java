package gottsch.modsyncinator.core.manifest;

import gottsch.modsyncinator.core.manifest.PackManifest.ArtworkImage;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.Source;
import gottsch.modsyncinator.core.manifest.PackManifest.SourceType;
import gottsch.modsyncinator.core.net.DownloadHosts;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Checks a manifest before anything acts on it.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class ManifestValidator {
    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,63}");
    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]{0,63}");
    private static final Pattern SHA1 = Pattern.compile("[0-9a-f]{40}");
    private static final Pattern SHA512 = Pattern.compile("[0-9a-f]{128}");
    private static final Pattern IMAGE =
            Pattern.compile("(?i)[a-z0-9][a-z0-9._-]{0,99}\\.(png|jpe?g)");
    private static final Pattern NUMBER = Pattern.compile("[0-9]{1,18}");
    private static final Set<String> LOADERS = Set.of("forge", "neoforge", "fabric");

    private ManifestValidator() {}

    public static List<String> validate(PackManifest m) {
        List<String> problems = new ArrayList<>();
        if (m == null) {
            return List.of("it is empty");
        }
        if (m.schemaVersion() != PackManifest.CURRENT_SCHEMA) {
            return List.of("schema version " + m.schemaVersion()
                    + " is not supported; a newer ModSyncinator may be needed");
        }
        require(problems, matches(ID, m.id()),
                "id must be lower-case letters, digits, - or _");
        require(problems, text(m.name()), "name is missing");
        require(problems, text(m.version()), "version is missing");
        require(problems, matches(VERSION, m.minecraft()), "minecraft version is missing or invalid");
        require(problems, m.loader() != null && m.loader().type() != null
                        && LOADERS.contains(m.loader().type())
                        && matches(VERSION, m.loader().version()),
                "loader must be forge, neoforge or fabric, with a version");
        if (m.servers() != null) {
            for (var server : m.servers()) {
                require(problems, server != null && text(server.name()) && text(server.address()),
                        "every server needs a name and an address");
            }
        }
        if (m.policy() != null) {
            require(problems, m.policy().playerMods() != null,
                    "policy.playerMods must be open, allowlist or strict");
        }
        if (m.artwork() != null) {
            validateImage("artwork.banner", m.artwork().banner(), problems);
            validateImage("artwork.icon", m.artwork().icon(), problems);
        }
        if (m.files() == null) {
            problems.add("files is missing");
            return problems;
        }
        Set<String> seen = new HashSet<>();
        for (PackFile file : m.files()) {
            validateFile(file, seen, problems);
        }
        return problems;
    }

    private static void validateImage(String name, ArtworkImage image, List<String> problems) {
        if (image == null) {
            return;
        }
        require(problems, matches(IMAGE, image.file()),
                name + " must be the name of a .png or .jpg file beside the manifest");
        require(problems, image.size() > 0 && image.size() <= ArtworkImage.MAX_SIZE,
                name + " must be at most 5 MB");
        require(problems, matches(SHA512, image.sha512()), name + " needs a valid sha512");
    }

    private static void validateFile(PackFile f, Set<String> seen, List<String> problems) {
        if (f == null || !PackPaths.isSafe(f.path())) {
            problems.add("unsafe file path: " + (f == null ? null : f.path()));
            return;
        }
        String at = f.path() + ": ";
        require(problems, seen.add(PackPaths.key(f.path())), at + "listed more than once");
        require(problems, f.side() != null, at + "side must be client, server or both");
        require(problems, f.mode() != null, at + "mode must be enforce or seed");
        require(problems, f.size() >= 0, at + "size is invalid");
        require(problems, f.hashes() != null && matches(SHA512, f.hashes().sha512()),
                at + "sha512 is missing or invalid");
        require(problems, f.hashes() == null || f.hashes().sha1() == null
                || matches(SHA1, f.hashes().sha1()), at + "sha1 is invalid");
        if (f.sources() == null || f.sources().isEmpty()) {
            problems.add(at + "has no source");
            return;
        }
        for (Source s : f.sources()) {
            if (s == null || s.type() == null) {
                problems.add(at + "has an unknown source type");
            } else if (s.type() == SourceType.CURSEFORGE) {
                require(problems, DownloadHosts.isCurseForgePage(s.page()),
                        at + "page must be an https curseforge.com link");
                require(problems, optionalNumber(s.projectId()) && optionalNumber(s.versionId()),
                        at + "CurseForge IDs must be numbers");
            } else {
                require(problems, DownloadHosts.isAllowed(s.url()),
                        at + "download address is not on an allowed host: " + s.url());
            }
        }
    }

    private static void require(List<String> problems, boolean ok, String problem) {
        if (!ok) {
            problems.add(problem);
        }
    }

    private static boolean optionalNumber(String s) {
        return s == null || NUMBER.matcher(s).matches();
    }

    private static boolean text(String s) {
        return s != null && !s.isBlank() && s.chars().noneMatch(Character::isISOControl);
    }

    private static boolean matches(Pattern pattern, String s) {
        return s != null && pattern.matcher(s).matches();
    }
}
