package gottsch.modsyncinator.core.sync;

import gottsch.modsyncinator.core.manifest.ManifestIO;
import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.sync.InstanceState.Managed;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Makes a game folder match a manifest. Everything is downloaded and checked
 * before the first change, and a failure part way through is undone.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class SyncEngine {
    private static final String STAGING = InstanceState.FOLDER + "/staging";
    private static final String ROLLBACK = InstanceState.FOLDER + "/rollback";
    private static final String BACKUP = InstanceState.FOLDER + "/backup";
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private final FileFetcher fetcher;
    private final SyncProgress progress;

    public SyncEngine(FileFetcher fetcher, SyncProgress progress) {
        this.fetcher = fetcher;
        this.progress = progress;
    }

    public SyncResult sync(PackManifest manifest, String address, Path gameDir) throws IOException {
        Files.createDirectories(gameDir.resolve(InstanceState.FOLDER));
        try (FileChannel channel = FileChannel.open(
                gameDir.resolve(InstanceState.FOLDER + "/lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            if (tryLock(channel) == null) {
                throw new IOException("Another sync of this game folder is already running");
            }
            // Closing the channel releases the lock.
            return syncLocked(manifest, address, gameDir);
        }
    }

    private static FileLock tryLock(FileChannel channel) throws IOException {
        try {
            return channel.tryLock();
        } catch (OverlappingFileLockException e) {
            return null;
        }
    }

    private SyncResult syncLocked(PackManifest manifest, String address, Path gameDir)
            throws IOException {
        Journal.undoUnfinished(gameDir);
        InstanceState state = InstanceState.read(gameDir);
        if (state != null && !state.packId().equals(manifest.id())) {
            throw new IOException("This game folder belongs to another pack: " + state.packId());
        }
        SyncPlan plan = SyncPlanner.plan(manifest, state, gameDir);

        List<PackFile> manual = new ArrayList<>();
        List<PackFile> skipped = new ArrayList<>();
        download(plan, gameDir, manual, skipped);
        if (!manual.isEmpty()) {
            return new SyncResult(plan, manual, skipped);
        }

        InstanceState after = new InstanceState(manifest.id(), manifest.version(), address,
                managedAfter(plan, state, skipped));
        if (!plan.changesNothing() || !after.equals(state)) {
            apply(plan, skipped, after, gameDir);
        }
        deleteTree(gameDir.resolve(STAGING));
        return new SyncResult(plan, manual, skipped);
    }

    private void download(SyncPlan plan, Path gameDir, List<PackFile> manual, List<PackFile> skipped)
            throws IOException {
        Path staging = gameDir.resolve(STAGING);
        Files.createDirectories(staging);
        int done = 0;
        for (PackFile file : plan.installs()) {
            progress.downloading(file, ++done, plan.installs().size());
            Path staged = staging.resolve(file.hashes().sha512());
            // Left over from a sync that was waiting for manual downloads.
            if (Files.exists(staged) && matches(file, staged)) {
                continue;
            }
            try {
                if (!fetcher.fetch(file, staged)) {
                    (file.isRequired() ? manual : skipped).add(file);
                } else if (!matches(file, staged)) {
                    throw new IOException("The download doesn't match the manifest: " + file.path());
                }
            } catch (IOException e) {
                if (file.isRequired()) {
                    throw new IOException("Couldn't download " + file.path() + ": " + e.getMessage(), e);
                }
                skipped.add(file);
            }
        }
    }

    /** Skipped files keep their old record, so they are tried again next time. */
    private static Map<String, Managed> managedAfter(SyncPlan plan, InstanceState state,
                                                     List<PackFile> skipped) {
        Map<String, Managed> managed = new TreeMap<>(plan.managed());
        for (PackFile file : skipped) {
            Managed old = state == null ? null : state.files().get(file.path());
            if (old == null) {
                managed.remove(file.path());
            } else {
                managed.put(file.path(), old);
            }
        }
        return managed;
    }

    private void apply(SyncPlan plan, List<PackFile> skipped, InstanceState after, Path gameDir)
            throws IOException {
        // Anything here belongs to a sync that finished, since unfinished ones were undone.
        deleteTree(gameDir.resolve(ROLLBACK));
        String backup = BACKUP + "/" + LocalDateTime.now().format(STAMP);
        Set<String> keep = new HashSet<>(plan.keepCopy());
        keep.addAll(plan.quarantined());

        List<PackFile> installs = new ArrayList<>(plan.installs());
        installs.removeAll(skipped);
        List<String> paths = new ArrayList<>();
        installs.forEach(file -> paths.add(file.path()));
        paths.addAll(plan.removals());
        paths.addAll(plan.quarantined());
        paths.add(InstanceState.FILE);

        List<Journal.Step> steps = new ArrayList<>();
        for (String path : paths) {
            boolean exists = Files.exists(gameDir.resolve(path));
            String savedAt = (keep.contains(path) ? backup : ROLLBACK) + "/" + path;
            steps.add(new Journal.Step(path, exists ? savedAt : null));
        }
        new Journal(steps).write(gameDir);
        try {
            for (Journal.Step step : steps) {
                if (step.savedAt() != null) {
                    Path saved = gameDir.resolve(step.savedAt());
                    Files.createDirectories(saved.getParent());
                    Files.move(gameDir.resolve(step.path()), saved);
                }
            }
            for (PackFile file : installs) {
                Path target = gameDir.resolve(file.path());
                Files.createDirectories(target.getParent());
                // Copied, not moved: two pack files may have the same content.
                Files.copy(gameDir.resolve(STAGING).resolve(file.hashes().sha512()), target);
            }
            Files.writeString(gameDir.resolve(InstanceState.FILE), ManifestIO.GSON.toJson(after));
            Journal.complete(gameDir);
        } catch (IOException e) {
            try {
                Journal.undoUnfinished(gameDir);
            } catch (IOException undo) {
                e.addSuppressed(undo);
                throw new IOException("The sync failed and will be undone next time. "
                        + "Close Minecraft and try again: " + e, e);
            }
            throw new IOException("The sync failed and was undone. "
                    + "If Minecraft is running, close it and try again: " + e, e);
        }
        deleteTree(gameDir.resolve(ROLLBACK));
    }

    static boolean matches(PackFile file, Path onDisk) throws IOException {
        return Files.size(onDisk) == file.size()
                && FileHashes.sha512(onDisk).equals(file.hashes().sha512());
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        List<Path> paths;
        try (Stream<Path> walk = Files.walk(root)) {
            paths = walk.sorted(Comparator.reverseOrder()).toList();
        }
        for (Path path : paths) {
            Files.delete(path);
        }
    }
}
