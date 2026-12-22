package gottsch.modsyncinator.client.app;

import gottsch.modsyncinator.client.launcher.CurseForgeAdapter;
import gottsch.modsyncinator.client.launcher.LauncherType;
import gottsch.modsyncinator.client.launcher.PackInstance;
import gottsch.modsyncinator.client.launcher.PackRecords;
import gottsch.modsyncinator.client.launcher.PrismAdapter;
import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.nbt.ServersDat;
import gottsch.modsyncinator.core.net.FileManifestSource;
import gottsch.modsyncinator.core.net.Http;
import gottsch.modsyncinator.core.net.HttpsManifestSource;
import gottsch.modsyncinator.core.net.ManifestSource;
import gottsch.modsyncinator.core.net.PackLink;
import gottsch.modsyncinator.core.sync.ArtworkCache;
import gottsch.modsyncinator.core.sync.InstanceState;
import gottsch.modsyncinator.core.sync.SourceFetcher;
import gottsch.modsyncinator.core.sync.SyncEngine;
import gottsch.modsyncinator.core.sync.SyncPlanner;
import gottsch.modsyncinator.core.sync.SyncProgress;
import gottsch.modsyncinator.core.sync.SyncResult;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Everything the window can do with packs. Installed packs are found by looking in
 * the launchers, so there is no list of our own that could get out of step.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class PackService {
    private final CurseForgeAdapter curseForge;
    private final PrismAdapter prism;
    private final Path downloads;
    private final Http http = new Http();

    /**
     * What a pack needs before it can be played.
     *
     * @param installedVersion null if it was never synced
     * @param waitingFor files the CurseForge app is still downloading
     * @param needsVersionChange true if the player has to change versions in CurseForge
     */
    public record Status(PackManifest manifest, String installedVersion, List<PackChange> changes,
                         List<PackFile> waitingFor, boolean needsVersionChange) {}

    public PackService(CurseForgeAdapter curseForge, PrismAdapter prism, Path downloads) {
        this.curseForge = curseForge;
        this.prism = prism;
        this.downloads = downloads;
    }

    public Path downloads() {
        return downloads;
    }

    public List<LauncherType> launchers() {
        List<LauncherType> found = new ArrayList<>();
        if (curseForge.isInstalled()) {
            found.add(LauncherType.CURSEFORGE);
        }
        if (prism.isInstalled()) {
            found.add(LauncherType.PRISM);
        }
        return found;
    }

    public List<PackInstance> installed() throws IOException {
        List<PackInstance> packs = new ArrayList<>();
        if (curseForge.isInstalled()) {
            packs.addAll(curseForge.packs());
        }
        if (prism.isInstalled()) {
            packs.addAll(prism.packs());
        }
        packs.sort(Comparator.comparing(PackInstance::name, String.CASE_INSENSITIVE_ORDER));
        return packs;
    }

    /** @param address an https address, a file address, or the path of a manifest file */
    public ManifestSource source(String address) throws IOException {
        try {
            if (address.startsWith("file:")) {
                return new FileManifestSource(Path.of(URI.create(address)));
            }
            if (!address.contains("://") && Files.isRegularFile(Path.of(address))) {
                return new FileManifestSource(Path.of(address));
            }
        } catch (IllegalArgumentException e) {
            throw new IOException("That isn't a pack link", e);
        }
        if (!address.startsWith("https://")) {
            throw new IOException("A pack link starts with https://");
        }
        return new HttpsManifestSource(address, http);
    }

    public Status check(PackInstance pack) throws IOException {
        PackManifest manifest = source(pack.address()).read();
        InstanceState state = InstanceState.read(pack.gameDir());
        boolean inCurseForge = pack.launcher() == LauncherType.CURSEFORGE;
        return new Status(manifest, state == null ? null : state.packVersion(),
                PackChange.describe(SyncPlanner.plan(manifest, state, pack.gameDir())),
                inCurseForge && state == null
                        ? CurseForgeAdapter.missingFiles(manifest, pack.gameDir()) : List.of(),
                inCurseForge && CurseForgeAdapter.needsVersionChange(pack.gameDir(), manifest));
    }

    /** Nothing is changed if the result lists manual downloads. */
    public SyncResult sync(PackInstance pack, PackManifest manifest, SyncProgress progress)
            throws IOException {
        SyncResult result = new SyncEngine(new SourceFetcher(http, downloads), progress)
                .sync(manifest, pack.address(), pack.gameDir());
        if (result.isComplete()) {
            if (manifest.servers() != null) {
                ServersDat.add(pack.gameDir(), manifest.servers());
            }
            if (pack.launcher() == LauncherType.PRISM) {
                prism.updateVersions(pack.gameDir(), manifest);
            }
        }
        return result;
    }

    /** Fetches the pack's banner and icon if they changed. */
    public boolean updateArtwork(PackInstance pack, PackManifest manifest) throws IOException {
        return new ArtworkCache(http).update(manifest.artwork(), pack.address(), pack.gameDir());
    }

    /** @return the pack's own banner, or null */
    public static Path banner(PackInstance pack) {
        return ArtworkCache.banner(pack.gameDir());
    }

    /** @return the pack's own icon, or null */
    public static Path icon(PackInstance pack) {
        return ArtworkCache.icon(pack.gameDir());
    }

    /** Files from the list that the player hasn't saved to the downloads folder yet. */
    public List<PackFile> notDownloaded(List<PackFile> files) throws IOException {
        SourceFetcher fetcher = new SourceFetcher(http, downloads);
        List<PackFile> missing = new ArrayList<>();
        for (PackFile file : files) {
            if (!fetcher.isInDownloads(file)) {
                missing.add(file);
            }
        }
        return missing;
    }

    public PackInstance createInPrism(PackManifest manifest, String address) throws IOException {
        Path gameDir = prism.prepareInstance(manifest, address, AppCommand.sync());
        return prism.packs().stream().filter(pack -> pack.gameDir().equals(gameDir))
                .findFirst().orElseThrow(() -> new IOException("Couldn't create " + gameDir));
    }

    /** The profile the player imported from {@link #writeCurseForgePack}, once it exists. */
    public Optional<PackInstance> findInCurseForge(PackManifest manifest, String address)
            throws IOException {
        Optional<Path> gameDir = curseForge.findInstance(manifest, address);
        return gameDir.isEmpty() ? Optional.empty() : curseForge.packs().stream()
                .filter(pack -> pack.gameDir().equals(gameDir.get())).findFirst();
    }

    /** True if CurseForge already has a profile with the pack's name. */
    public boolean isNameTakenInCurseForge(PackManifest manifest) throws IOException {
        return curseForge.hasProfileNamed(manifest.name());
    }

    /** @return the pack for the player to import */
    public Path writeCurseForgePack(PackManifest manifest, String address) throws IOException {
        Files.createDirectories(downloads);
        Path zip = curseForgePack(manifest, downloads);
        CurseForgeAdapter.writePack(manifest, address, zip);
        return zip;
    }

    public static Path curseForgePack(PackManifest manifest, Path folder) {
        return folder.resolve(manifest.id() + "-curseforge.zip").toAbsolutePath();
    }

    /**
     * Points an installed pack at a new link, once the link is checked to be the same pack.
     *
     * @return the pack as it is now
     */
    public PackInstance changeLink(PackInstance pack, String link) throws IOException {
        String address;
        try {
            address = PackLink.address(link);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
        ManifestSource source = source(address);
        PackManifest manifest = source.read();
        if (pack.packId() != null && !pack.packId().equals(manifest.id())) {
            throw new IOException("That link is for a different pack, " + manifest.name()
                    + ". To play it as well, add it as a new pack.");
        }
        return source.address().equals(pack.address()) ? pack
                : PackRecords.relink(pack, source.address());
    }

    /** Takes the pack off ModSyncinator's list. The launcher's profile is kept. */
    public void forget(PackInstance pack) throws IOException {
        PackRecords.forget(pack);
    }

    /** @return false if the launcher's program wasn't found, so the player has to open it */
    public boolean play(PackInstance pack) throws IOException {
        return pack.launcher() == LauncherType.CURSEFORGE ? LauncherPrograms.openCurseForge()
                : LauncherPrograms.playInPrism(PrismAdapter.instanceId(pack.gameDir()));
    }
}
