package gottsch.modsyncinator.core.manifest;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.util.List;

/**
 * Converts manifests to and from JSON. Reading always validates.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class ManifestIO {
    public static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private ManifestIO() {}

    public static PackManifest parse(String json) throws ManifestException {
        PackManifest manifest;
        try {
            manifest = GSON.fromJson(json, PackManifest.class);
        } catch (JsonParseException e) {
            throw new ManifestException("The manifest is not valid JSON: " + e.getMessage());
        }
        List<String> problems = ManifestValidator.validate(manifest);
        if (!problems.isEmpty()) {
            throw new ManifestException("The manifest is invalid: " + String.join("; ", problems));
        }
        return manifest;
    }

    public static String write(PackManifest manifest) {
        return GSON.toJson(manifest) + "\n";
    }
}
