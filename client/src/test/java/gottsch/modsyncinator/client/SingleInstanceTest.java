package gottsch.modsyncinator.client;

import gottsch.modsyncinator.client.app.SingleInstance;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A second copy of the app hands its pack link to the first instead of opening a window.
 *
 * @author Mark Gottschling on 12/21/2026
 */
class SingleInstanceTest {
    private static final String LINK =
            "modsyncinator://add?pack=https%3A%2F%2Fexample.com%2Fmanifest.json";

    @Test
    void aSecondCopyHandsItsLinkToTheFirst(@TempDir Path dir) throws Exception {
        try (SingleInstance first = SingleInstance.claim(dir)) {
            assertNotNull(first);
            BlockingQueue<Optional<String>> received = new LinkedBlockingQueue<>();
            first.listen(link -> received.add(Optional.ofNullable(link)));

            assertNull(SingleInstance.claim(dir), "only one copy has the window");
            assertTrue(SingleInstance.handOver(dir, LINK));
            assertEquals(Optional.of(LINK), received.poll(5, TimeUnit.SECONDS));

            // Opened without a link, the second copy only brings the window forward.
            assertTrue(SingleInstance.handOver(dir, null));
            assertEquals(Optional.empty(), received.poll(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void aLinkWithoutTheTokenIsIgnored(@TempDir Path dir) throws Exception {
        try (SingleInstance first = SingleInstance.claim(dir)) {
            assertNotNull(first);
            BlockingQueue<Optional<String>> received = new LinkedBlockingQueue<>();
            first.listen(link -> received.add(Optional.ofNullable(link)));
            int port = Integer.parseInt(
                    Files.readAllLines(dir.resolve("window.port")).get(0).trim());

            try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
                socket.setSoTimeout(5000);
                socket.getOutputStream().write(("wrong\n" + LINK + "\n")
                        .getBytes(StandardCharsets.UTF_8));
                String answer = new BufferedReader(new InputStreamReader(
                        socket.getInputStream(), StandardCharsets.UTF_8)).readLine();
                assertNull(answer, "the window closes the connection without taking the link");
            }
            assertNull(received.poll(500, TimeUnit.MILLISECONDS));
        }
    }

    @Test
    void theNextCopyGetsTheWindowOnceTheFirstCloses(@TempDir Path dir) throws Exception {
        SingleInstance first = SingleInstance.claim(dir);
        assertNotNull(first);
        first.listen(link -> { });
        first.close();

        assertFalse(SingleInstance.handOver(dir, LINK), "nothing is listening any more");
        try (SingleInstance next = SingleInstance.claim(dir)) {
            assertNotNull(next);
        }
    }
}
