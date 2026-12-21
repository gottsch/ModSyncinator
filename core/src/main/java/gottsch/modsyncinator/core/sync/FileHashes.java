package gottsch.modsyncinator.core.sync;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Hashes files on disk.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class FileHashes {

    private FileHashes() {}

    public static String sha1(Path file) throws IOException {
        return hash(file, "SHA-1");
    }

    public static String sha512(Path file) throws IOException {
        return hash(file, "SHA-512");
    }

    public static String sha512(InputStream in) throws IOException {
        return hash(in, "SHA-512");
    }

    private static String hash(Path file, String algorithm) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return hash(in, algorithm);
        }
    }

    private static String hash(InputStream in, String algorithm) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance(algorithm);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        byte[] buffer = new byte[64 * 1024];
        for (int n; (n = in.read(buffer)) != -1; ) {
            digest.update(buffer, 0, n);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
