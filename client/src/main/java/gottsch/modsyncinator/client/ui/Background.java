package gottsch.modsyncinator.client.ui;

import javafx.application.Platform;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Does slow work off the window's thread, one job at a time, and reports back on it.
 *
 * @author Mark Gottschling on 12/19/2026
 */
final class Background {
    private final ExecutorService worker;

    /** @param mayBeCutOff true if closing the window needn't wait for this work */
    Background(String name, boolean mayBeCutOff) {
        worker = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(mayBeCutOff);
            return thread;
        });
    }

    /** @param failed gets a message for the player */
    <T> void run(Callable<T> work, Consumer<T> done, Consumer<String> failed) {
        if (worker.isShutdown()) {
            return;
        }
        worker.execute(() -> {
            try {
                T result = work.call();
                Platform.runLater(() -> done.accept(result));
            } catch (NoSuchFileException e) {
                Platform.runLater(() -> failed.accept("File not found: " + e.getMessage()));
            } catch (IOException e) {
                Platform.runLater(() -> failed.accept(e.getMessage() != null
                        ? e.getMessage() : "Something went wrong: " + e));
            } catch (Exception e) {
                e.printStackTrace();
                Platform.runLater(() -> failed.accept("Something went wrong: " + e));
            }
        });
    }

    /** Lets a running sync finish, so closing the window can't cut it off half way. */
    void finish() {
        worker.shutdown();
        try {
            worker.awaitTermination(10, TimeUnit.MINUTES);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
