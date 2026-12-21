package gottsch.modsyncinator.client.app;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Consumer;

/**
 * Keeps the window to one copy of the app. The first copy holds a lock file and listens on a
 * port only this computer can reach. A later copy, as a clicked pack link starts, hands its
 * link to the first and closes, so the player gets one window.
 *
 * <p>The port's address is written beside the lock with a random token, in a folder only the
 * player can read, so another user on the computer can't send links to this player's window.
 * The window still asks before it installs anything a link names.
 *
 * @author Mark Gottschling on 12/21/2026
 */
public final class SingleInstance implements AutoCloseable {
    private static final String LOCK = "window.lock";
    private static final String ADDRESS = "window.port";
    private static final String ACCEPTED = "ok";
    /** Far longer than any pack link. */
    private static final int MAX_LINE = 8192;

    private final FileChannel channel;
    private final FileLock lock;
    private final ServerSocket server;
    private final String token;
    private volatile boolean closed;

    private SingleInstance(FileChannel channel, FileLock lock, ServerSocket server, String token) {
        this.channel = channel;
        this.lock = lock;
        this.server = server;
        this.token = token;
    }

    /** Where the lock and the port's address are kept for this player. */
    public static Path defaultDir() {
        String local = System.getenv("LOCALAPPDATA");
        if (local != null && !local.isBlank()) {
            return Path.of(local, "gottsch", "ModSyncinator");
        }
        return Path.of(System.getProperty("user.home"), ".modsyncinator");
    }

    /**
     * Becomes the copy that owns the window, if no other copy does.
     *
     * @return this copy's claim, or null if another copy already has the window
     */
    public static SingleInstance claim(Path dir) throws IOException {
        Files.createDirectories(dir);
        FileChannel channel = FileChannel.open(dir.resolve(LOCK),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock;
        try {
            lock = channel.tryLock();
        } catch (OverlappingFileLockException e) {
            // Held elsewhere in this same program, as in tests.
            lock = null;
        }
        if (lock == null) {
            channel.close();
            return null;
        }
        ServerSocket server = null;
        try {
            server = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
            String token = HexFormat.of().formatHex(randomBytes());
            writeAddress(dir, server.getLocalPort(), token);
            return new SingleInstance(channel, lock, server, token);
        } catch (IOException | RuntimeException e) {
            if (server != null) {
                server.close();
            }
            lock.release();
            channel.close();
            throw e;
        }
    }

    private static byte[] randomBytes() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    private static void writeAddress(Path dir, int port, String token) throws IOException {
        Path temp = Files.createTempFile(dir, "window", ".tmp");
        try {
            onlyForThisUser(temp);
            Files.writeString(temp, port + "\n" + token + "\n", StandardCharsets.UTF_8);
            try {
                Files.move(temp, dir.resolve(ADDRESS), StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, dir.resolve(ADDRESS), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void onlyForThisUser(Path file) throws IOException {
        // Windows keeps LOCALAPPDATA to its user already.
        if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        }
    }

    /**
     * Hands a link to the copy that has the window.
     *
     * @param link the pack link, or null just to bring the window forward
     * @return true if that copy took it, false if none answered
     */
    public static boolean handOver(Path dir, String link) {
        // The other copy may have taken the lock a moment ago and not written its port yet.
        long giveUp = System.currentTimeMillis() + 5000;
        while (true) {
            try {
                List<String> lines = Files.readAllLines(dir.resolve(ADDRESS), StandardCharsets.UTF_8);
                if (lines.size() >= 2 && send(Integer.parseInt(lines.get(0).trim()),
                        lines.get(1).trim(), link)) {
                    return true;
                }
            } catch (IOException | NumberFormatException e) {
                // Not written yet, or that copy is closing. Try again until giving up.
            }
            if (System.currentTimeMillis() > giveUp) {
                return false;
            }
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    private static boolean send(int port, String token, String link) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 2000);
            // The other copy may still be opening its window.
            socket.setSoTimeout(15000);
            OutputStream out = socket.getOutputStream();
            out.write((token + "\n" + (link == null ? "" : link) + "\n")
                    .getBytes(StandardCharsets.UTF_8));
            out.flush();
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            return ACCEPTED.equals(in.readLine());
        }
    }

    /**
     * Starts taking links from later copies, on a thread of its own.
     *
     * @param received gets each link, or null when a copy only wants the window shown
     */
    public void listen(Consumer<String> received) {
        Thread thread = new Thread(() -> {
            while (!closed) {
                try (Socket socket = server.accept()) {
                    socket.setSoTimeout(5000);
                    BufferedReader in = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                    String sentToken = readLine(in);
                    String link = readLine(in);
                    if (!token.equals(sentToken) || link == null) {
                        continue;
                    }
                    socket.getOutputStream().write((ACCEPTED + "\n")
                            .getBytes(StandardCharsets.UTF_8));
                    received.accept(link.isEmpty() ? null : link);
                } catch (SocketTimeoutException e) {
                    // A copy that connected and said nothing.
                } catch (IOException e) {
                    if (!closed) {
                        System.err.println("Couldn't take a link from another copy: " + e);
                    }
                }
            }
        }, "single-instance");
        thread.setDaemon(true);
        thread.start();
    }

    /** One line, or null if it is missing or too long to be a pack link. */
    private static String readLine(BufferedReader in) throws IOException {
        StringBuilder line = new StringBuilder();
        int c;
        while ((c = in.read()) != -1 && c != '\n') {
            if (line.length() >= MAX_LINE) {
                return null;
            }
            line.append((char) c);
        }
        if (c == -1 && line.isEmpty()) {
            return null;
        }
        return line.toString().strip();
    }

    /** Lets the next copy that starts have the window. */
    @Override
    public void close() throws IOException {
        closed = true;
        try {
            server.close();
        } finally {
            try {
                lock.release();
            } finally {
                channel.close();
            }
        }
    }
}
