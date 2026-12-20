package gottsch.modsyncinator.publisher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.net.Http;
import gottsch.modsyncinator.core.net.HttpStatusException;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Modrinth's public API, which needs no key.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class ModrinthCatalog implements ModCatalog {
    private static final String API = "https://api.modrinth.com/v2/";
    private static final int MAX_BYTES = 64 * 1024 * 1024;

    private final Http http;

    public ModrinthCatalog(Http http) {
        this.http = http;
    }

    @Override
    public Map<String, Match> findBySha1(Collection<String> hashes) throws IOException {
        if (hashes.isEmpty()) {
            return Map.of();
        }
        JsonObject body = new JsonObject();
        JsonArray list = new JsonArray();
        hashes.forEach(list::add);
        body.add("hashes", list);
        body.addProperty("algorithm", "sha1");
        JsonObject versions = parse(http.postJson(API + "version_files", body.toString(), MAX_BYTES))
                .getAsJsonObject();
        Map<String, String> names = projectNames(versions);

        Map<String, Match> matches = new HashMap<>();
        for (var entry : versions.entrySet()) {
            JsonObject version = entry.getValue().getAsJsonObject();
            String projectId = version.get("project_id").getAsString();
            for (JsonElement element : version.getAsJsonArray("files")) {
                JsonObject file = element.getAsJsonObject();
                String sha1 = file.getAsJsonObject("hashes").get("sha1").getAsString();
                if (sha1.equals(entry.getKey())) {
                    matches.put(sha1, new Match(names.get(projectId),
                            side(text(version, "environment")), projectId,
                            version.get("id").getAsString(), file.get("url").getAsString()));
                }
            }
        }
        return matches;
    }

    private Map<String, String> projectNames(JsonObject versions) throws IOException {
        JsonArray ids = new JsonArray();
        versions.entrySet().forEach(e -> ids.add(e.getValue().getAsJsonObject().get("project_id")));
        Map<String, String> names = new HashMap<>();
        if (!ids.isEmpty()) {
            String json = http.getText(API + "projects?ids=" + encode(ids.toString()), MAX_BYTES);
            for (JsonElement project : parse(json).getAsJsonArray()) {
                names.put(text(project.getAsJsonObject(), "id"),
                        text(project.getAsJsonObject(), "title"));
            }
        }
        return names;
    }

    /**
     * Only clear-cut labels count. Leaving out a mod that the client needs stops
     * the player from joining, while an unneeded one does no harm.
     */
    static Side side(String environment) {
        if (environment == null) {
            return null;
        }
        return switch (environment) {
            case "client_only", "client_only_server_optional" -> Side.CLIENT;
            case "server_only", "dedicated_server_only" -> Side.SERVER;
            case "unknown" -> null;
            default -> Side.BOTH;
        };
    }

    @Override
    public Optional<String> findSameVersion(String modId, String fileName, String loader,
                                            String minecraft) throws IOException {
        String json;
        try {
            json = http.getText(API + "project/" + encode(modId) + "/version"
                    + "?loaders=" + encode("[\"" + loader + "\"]")
                    + "&game_versions=" + encode("[\"" + minecraft + "\"]"), MAX_BYTES);
        } catch (HttpStatusException e) {
            if (e.status() == 404) {
                return Optional.empty();
            }
            throw e;
        }
        for (JsonElement element : parse(json).getAsJsonArray()) {
            JsonObject version = element.getAsJsonObject();
            for (JsonElement file : version.getAsJsonArray("files")) {
                if (fileName.equalsIgnoreCase(text(file.getAsJsonObject(), "filename"))
                        || fileName.contains("-" + text(version, "version_number") + ".jar")) {
                    return Optional.of("https://modrinth.com/mod/" + modId + "/version/"
                            + text(version, "id"));
                }
            }
        }
        return Optional.empty();
    }

    private static String text(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private static JsonElement parse(String json) throws IOException {
        try {
            return JsonParser.parseString(json);
        } catch (JsonParseException e) {
            throw new IOException("Modrinth sent an unreadable answer", e);
        }
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
