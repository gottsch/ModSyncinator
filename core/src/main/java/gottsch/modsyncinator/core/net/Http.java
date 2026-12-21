package gottsch.modsyncinator.core.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.Predicate;

/**
 * Small HTTPS client that checks every redirect and caps every response size.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public class Http {
    public static final String USER_AGENT = "ModSyncinator/0.1.0";
    private static final int MAX_REDIRECTS = 5;
    private static final Predicate<String> ANY_HTTPS = url -> DownloadHosts.httpsHost(url) != null;

    private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    /** Reads text from any https address. */
    public String getText(String url, int maxBytes) throws IOException {
        try (InputStream in = open(url, ANY_HTTPS)) {
            return readText(in, maxBytes);
        }
    }

    public String postJson(String url, String json, int maxBytes) throws IOException {
        HttpRequest request = request(url)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        HttpResponse<InputStream> response = send(request);
        try (InputStream in = response.body()) {
            if (response.statusCode() != 200) {
                throw new HttpStatusException(response.statusCode(), url);
            }
            return readText(in, maxBytes);
        }
    }

    /** Downloads a mod file, only from the allowed hosts. */
    public void download(String url, Path target, long maxBytes) throws IOException {
        download(url, target, maxBytes, DownloadHosts::isAllowed);
    }

    /** Downloads a pack's image. It is beside the manifest, which can be on any https host. */
    public void downloadArtwork(String url, Path target, long maxBytes) throws IOException {
        download(url, target, maxBytes, ANY_HTTPS);
    }

    private void download(String url, Path target, long maxBytes, Predicate<String> allowed)
            throws IOException {
        try (InputStream in = open(url, allowed);
             OutputStream out = Files.newOutputStream(target)) {
            byte[] buffer = new byte[64 * 1024];
            long total = 0;
            for (int n; (n = in.read(buffer)) != -1; ) {
                total += n;
                if (total > maxBytes) {
                    throw new IOException("The file is larger than the manifest says: " + url);
                }
                out.write(buffer, 0, n);
            }
        }
    }

    private InputStream open(String url, Predicate<String> allowed) throws IOException {
        String current = url;
        for (int i = 0; i <= MAX_REDIRECTS; i++) {
            if (!allowed.test(current)) {
                throw new IOException("Refusing to download from " + current);
            }
            HttpResponse<InputStream> response = send(request(current).GET().build());
            int status = response.statusCode();
            if (status == 200) {
                return response.body();
            }
            response.body().close();
            String location = response.headers().firstValue("Location").orElse(null);
            if (status / 100 != 3 || location == null) {
                throw new HttpStatusException(status, current);
            }
            try {
                current = URI.create(current).resolve(location).toString();
            } catch (IllegalArgumentException e) {
                throw new IOException("Bad redirect from " + current, e);
            }
        }
        throw new IOException("Too many redirects from " + url);
    }

    private static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(60))
                .header("User-Agent", USER_AGENT);
    }

    private HttpResponse<InputStream> send(HttpRequest request) throws IOException {
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (java.net.ConnectException | java.net.http.HttpTimeoutException e) {
            // Java leaves the message out of a refused connection, so players saw "null".
            throw new IOException("Couldn't reach " + request.uri().getHost()
                    + ". Check your internet connection, or try again later.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        }
    }

    private static String readText(InputStream in, int maxBytes) throws IOException {
        byte[] bytes = in.readNBytes(maxBytes + 1);
        if (bytes.length > maxBytes) {
            throw new IOException("The response is too large");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
