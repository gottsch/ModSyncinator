package gottsch.modsyncinator.core.manifest;

import com.google.gson.annotations.SerializedName;

import java.util.List;

/**
 * Describes one modpack: what it runs on, and every file a player needs.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public record PackManifest(
        int schemaVersion,
        String id,
        String name,
        String version,
        String published,
        String minecraft,
        Loader loader,
        List<Server> servers,
        Policy policy,
        Artwork artwork,
        List<PackFile> files) {

    public static final int CURRENT_SCHEMA = 1;

    /** Mod loader; type is forge, neoforge or fabric. */
    public record Loader(String type, String version) {}

    /** Entry for the multiplayer list. */
    public record Server(String name, String address) {}

    /** What happens to mods the player added. Allow and deny are file name globs. */
    public record Policy(PlayerMods playerMods, List<String> allow, List<String> deny) {}

    /** Images for the window. Either may be null. */
    public record Artwork(ArtworkImage banner, ArtworkImage icon) {}

    /**
     * @param file name of an image beside the manifest
     */
    public record ArtworkImage(String file, long size, String sha512) {
        public static final long MAX_SIZE = 5 * 1024 * 1024;
    }

    /** One file in the pack. Required is null when omitted, which means true. */
    public record PackFile(
            String path,
            String name,
            Side side,
            Boolean required,
            Mode mode,
            long size,
            Hashes hashes,
            List<Source> sources) {

        public boolean isRequired() {
            return required == null || required;
        }
    }

    public record Hashes(String sha1, String sha512) {}

    /**
     * Where a file comes from. CurseForge sources have a page instead of a url, and
     * their versionId is the CurseForge file ID.
     */
    public record Source(
            SourceType type,
            String url,
            String page,
            String projectId,
            String versionId) {}

    public enum Side {
        @SerializedName("client") CLIENT,
        @SerializedName("server") SERVER,
        @SerializedName("both") BOTH
    }

    public enum Mode {
        /** Keep the file identical to the pack. */
        @SerializedName("enforce") ENFORCE,
        /** Write it once, then leave the player's changes alone. */
        @SerializedName("seed") SEED
    }

    public enum SourceType {
        @SerializedName("modrinth") MODRINTH,
        @SerializedName("direct") DIRECT,
        @SerializedName("curseforge") CURSEFORGE
    }

    public enum PlayerMods {
        @SerializedName("open") OPEN,
        @SerializedName("allowlist") ALLOWLIST,
        @SerializedName("strict") STRICT
    }
}
