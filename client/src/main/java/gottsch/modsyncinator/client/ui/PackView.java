package gottsch.modsyncinator.client.ui;

import gottsch.modsyncinator.client.app.PackChange;
import gottsch.modsyncinator.client.app.PackService;
import gottsch.modsyncinator.client.app.PackService.Status;
import gottsch.modsyncinator.client.launcher.LauncherType;
import gottsch.modsyncinator.client.launcher.PackInstance;
import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.Loader;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.manifest.PackManifest.SourceType;
import gottsch.modsyncinator.core.sync.SyncResult;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.List;
import java.util.Locale;

/**
 * One installed pack: what will change, and the button that syncs and plays it.
 *
 * @author Mark Gottschling on 12/19/2026
 */
final class PackView implements View {
    private final ClientWindow window;
    private final PackInstance pack;
    private final VBox root;
    private final Banner banner;
    private final Label title = Ui.label("", "pack-title");
    private final Label versions = Ui.label("", "pack-versions");
    private final Button main = Ui.button("", "primary", () -> {});
    private final Button edit = Ui.button("Edit", "secondary", this::askForLink);
    private final Button delete = Ui.button("Delete", "secondary", this::askToForget);
    private final Label status = Ui.wrapped("");
    private final ProgressBar progress = new ProgressBar(0);
    private final VBox details = new VBox();

    private PackManifest manifest;
    private boolean finishInstall;
    private boolean closed;
    private Timeline poll;

    /** @param finishInstall true to sync without starting the game, as the last install step */
    PackView(ClientWindow window, PackInstance pack, boolean finishInstall) {
        this.window = window;
        this.pack = pack;
        this.finishInstall = finishInstall;
        main.setGraphic(Ui.icon(Ui.PLAY));

        VBox heading = new VBox(title, versions);
        heading.getStyleClass().add("heading");
        heading.setMaxHeight(Region.USE_PREF_SIZE);
        banner = new Banner(pack.packId() == null ? "" : pack.packId());
        banner.setImage(Ui.image(PackService.banner(pack), 0));
        StackPane top = new StackPane(banner, heading);
        StackPane.setAlignment(heading, Pos.BOTTOM_LEFT);

        progress.setMaxWidth(Double.MAX_VALUE);
        VBox state = new VBox(status, progress);
        state.getStyleClass().add("state");
        HBox.setHgrow(state, Priority.ALWAYS);
        edit.setAccessibleText("Edit the pack link");
        delete.setAccessibleText("Delete the pack from ModSyncinator");
        HBox actions = new HBox(main, state, edit, delete);
        actions.getStyleClass().addAll("actions", "pack-actions");

        details.getStyleClass().add("details");
        ScrollPane scroll = new ScrollPane(details);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        root = new VBox(top, actions, scroll);
        title.setText(window.nameOf(pack));
        versions.setText(pack.launcher().label());
        check();
    }

    @Override
    public Node node() {
        return root;
    }

    @Override
    public void close() {
        closed = true;
        stopPolling();
    }

    private void busy(String text) {
        main.setText(text);
        main.setDisable(true);
        edit.setDisable(true);
        delete.setDisable(true);
    }

    private void offer(String text, Runnable action) {
        main.setText(text);
        main.setOnAction(event -> action.run());
        main.setDisable(false);
        edit.setDisable(false);
        delete.setDisable(false);
    }

    /** Lets the player point the pack at a new link, such as after the server moves it. */
    private void askForLink() {
        stopPolling();
        TextField link = new TextField(pack.address());
        link.setAccessibleText("Pack link");
        HBox.setHgrow(link, Priority.ALWAYS);
        Label problem = Ui.wrapped("", "problem");
        Button save = Ui.button("Save", "secondary", () -> {});
        Runnable change = () -> {
            problem.setText("");
            save.setDisable(true);
            save.setText("Checking…");
            window.background().run(() -> window.service().changeLink(pack, link.getText()),
                    changed -> {
                        if (!closed) {
                            window.refresh(changed, false);
                        }
                    }, message -> {
                        save.setDisable(false);
                        save.setText("Save");
                        problem.setText(message);
                    });
        };
        save.setOnAction(event -> change.run());
        link.setOnAction(event -> change.run());
        HBox line = new HBox(link, save, Ui.button("Cancel", "secondary", this::checkAgain));
        line.getStyleClass().add("actions");
        VBox card = new VBox(Ui.label("Pack link", "section"),
                Ui.wrapped("Paste the new link from your server. It has to be the same pack.",
                        "muted"), line, problem);
        card.getStyleClass().add("notice");
        details.getChildren().setAll(card);
        link.requestFocus();
        link.selectAll();
    }

    /** Takes the pack off the list. The launcher's profile and its mods stay. */
    private void askToForget() {
        stopPolling();
        String name = window.nameOf(pack);
        String launcher = pack.launcher().label();
        Label problem = Ui.wrapped("", "problem");
        Button confirm = Ui.button("Delete from ModSyncinator", "secondary", () -> {});
        confirm.setOnAction(event -> {
            confirm.setDisable(true);
            window.background().run(() -> {
                window.service().forget(pack);
                return true;
            }, done -> window.refresh(null, false), message -> {
                confirm.setDisable(false);
                problem.setText(message);
            });
        });
        HBox line = new HBox(confirm, Ui.button("Cancel", "secondary", this::checkAgain));
        line.getStyleClass().add("actions");
        VBox card = new VBox(Ui.label("Delete " + name + " from ModSyncinator?", "section"),
                Ui.wrapped("ModSyncinator will stop listing and updating it. Your " + launcher
                        + " profile and its mods stay, and you can still play it from "
                        + launcher + ".", "muted"),
                Ui.wrapped("To get updates again later, add the pack with its link.", "muted"),
                line, problem);
        card.getStyleClass().add("notice");
        details.getChildren().setAll(card);
    }

    private void checkAgain() {
        manifest = null;
        details.getChildren().clear();
        check();
    }

    private void say(String text) {
        status.getStyleClass().remove("problem");
        status.setText(text);
    }

    private void sayProblem(String text) {
        say(text);
        status.getStyleClass().add("problem");
    }

    private void progress(double value) {
        new Timeline(new KeyFrame(Duration.millis(250),
                new KeyValue(progress.progressProperty(), value))).play();
    }

    private void poll(Runnable step) {
        stopPolling();
        poll = new Timeline(new KeyFrame(Duration.seconds(2), event -> step.run()));
        poll.setCycleCount(Animation.INDEFINITE);
        poll.play();
    }

    private void stopPolling() {
        if (poll != null) {
            poll.stop();
            poll = null;
        }
    }

    private void check() {
        if (manifest == null) {
            busy("Checking…");
            say("Checking for updates…");
        }
        window.background().run(() -> window.service().check(pack), this::show, problem -> {
            if (closed) {
                return;
            }
            stopPolling();
            offer("Play anyway", this::play);
            sayProblem("Couldn't check for updates, so your mods may be out of date. " + problem);
            details.getChildren().setAll(Ui.button("Check again", "secondary", this::checkAgain));
        });
    }

    private void show(Status found) {
        if (closed) {
            return;
        }
        if (manifest == null) {
            updateArtwork(found.manifest());
        }
        manifest = found.manifest();
        title.setText(manifest.name());
        versions.setText("Minecraft " + manifest.minecraft() + ", "
                + loaderName(manifest.loader()) + " " + manifest.loader().version()
                + "  •  " + pack.launcher().label());
        window.learnName(pack, manifest.name());

        if (!found.waitingFor().isEmpty()) {
            waitForCurseForge(found.waitingFor().size());
        } else if (finishInstall) {
            sync(false);
        } else {
            ready(found);
        }
    }

    private void updateArtwork(PackManifest latest) {
        window.artwork().run(() -> window.service().updateArtwork(pack, latest), changed -> {
            if (changed) {
                window.listPacks();
                if (!closed) {
                    banner.setImage(Ui.image(PackService.banner(pack), 0));
                }
            }
        }, problem -> System.err.println("Couldn't get the pack's artwork: " + problem));
    }

    private void ready(Status found) {
        stopPolling();
        List<PackChange> changes = found.changes();
        boolean current = changes.isEmpty();
        offer(pack.launcher() == LauncherType.PRISM ? "Sync and play"
                : "Sync and open CurseForge", () -> sync(true));
        progress(current ? 1 : 0);
        say(current ? "Up to date, version " + manifest.version()
                : "Update ready: " + count(changes.size(), "change"));
        details.getChildren().clear();
        if (found.needsVersionChange()) {
            details.getChildren().add(versionNotice());
        }
        if (current) {
            details.getChildren().add(Ui.wrapped(
                    "Nothing to change. Your own mods and settings are left alone.", "muted"));
            return;
        }
        details.getChildren().add(Ui.label("What's changing", "section"));
        for (PackChange change : changes) {
            details.getChildren().add(Ui.row(change.name(), change.detail(), tag(change.kind())));
        }
    }

    private static Label tag(PackChange.Kind kind) {
        return switch (kind) {
            case UPDATE -> Ui.tag("Update", "tag-plain");
            case ADD -> Ui.tag("Add", "tag-good");
            case REMOVE -> Ui.tag("Remove", "tag-plain");
            case SET_ASIDE -> Ui.tag("Set aside", "tag-warning");
        };
    }

    private Node versionNotice() {
        VBox notice = new VBox(Ui.label("Change the version in CurseForge", "section"),
                Ui.wrapped("This pack needs Minecraft " + manifest.minecraft() + " with "
                        + loaderName(manifest.loader()) + " " + manifest.loader().version()
                        + ". Open the profile " + pack.name()
                        + " in CurseForge and change it there before you play.", "muted"));
        notice.getStyleClass().add("notice");
        return notice;
    }

    /** The app is still downloading the mods of a pack that was just imported. */
    private void waitForCurseForge(int missing) {
        long total = manifest.files().stream().filter(f -> f.side() != Side.SERVER).count();
        busy("Waiting…");
        progress((double) (total - missing) / total);
        say("CurseForge is downloading the mods: " + (total - missing) + " of " + total);
        if (poll != null) {
            return;
        }
        details.getChildren().setAll(
                Ui.wrapped("This page continues by itself once they're all there. If CurseForge "
                        + "has finished but some are still missing, get the rest another way.",
                        "muted"),
                Ui.button("Get the missing mods", "secondary", () -> sync(false)));
        poll(this::check);
    }

    private void sync(boolean thenPlay) {
        finishInstall = false;
        stopPolling();
        details.getChildren().clear();
        busy("Syncing…");
        progress(0);
        say("Checking your mods…");
        window.background().run(() -> window.service().sync(pack, manifest,
                (file, number, total) -> Platform.runLater(() -> {
                    progress((number - 1.0) / total);
                    say("Getting " + file.name() + " (" + number + " of " + total + ")");
                })), result -> finished(result, thenPlay), problem -> {
            if (!closed) {
                offer("Try again", () -> sync(thenPlay));
                progress(0);
                sayProblem(problem);
            }
        });
    }

    private void finished(SyncResult result, boolean thenPlay) {
        if (closed) {
            return;
        }
        if (!result.isComplete()) {
            askForDownloads(result.manualDownloads(), thenPlay);
            return;
        }
        window.background().run(() -> window.service().check(pack), found -> {
            if (closed) {
                return;
            }
            ready(found);
            if (found.needsVersionChange()) {
                say("Synced. One more step in CurseForge:");
            } else if (thenPlay) {
                play();
            } else {
                say("Ready to play, version " + manifest.version());
            }
        }, this::sayProblem);
    }

    private void play() {
        window.background().run(() -> window.service().play(pack), started -> {
            if (!closed) {
                say(!started ? "Open " + pack.launcher().label() + " to play"
                        : pack.launcher() == LauncherType.PRISM ? "Starting Minecraft in Prism…"
                        : "Press Play on " + pack.name() + " in CurseForge");
            }
        }, this::sayProblem);
    }

    /** CurseForge files can't be downloaded for the player, so help them do it quickly. */
    private void askForDownloads(List<PackFile> files, boolean thenPlay) {
        busy("Waiting…");
        VBox rows = new VBox();
        rows.getStyleClass().add("rows");
        details.getChildren().setAll(
                Ui.label("Download these from CurseForge", "section"),
                Ui.wrapped("Open each page and save the file to " + window.service().downloads()
                        + ". The sync continues by itself once they're all there.", "muted"),
                rows);
        listDownloads(rows, files, files);
        poll(() -> window.background().run(() -> window.service().notDownloaded(files), missing -> {
            if (closed || poll == null) {
                return;
            }
            if (missing.isEmpty()) {
                sync(thenPlay);
            } else {
                listDownloads(rows, files, missing);
            }
        }, this::sayProblem));
    }

    private void listDownloads(VBox rows, List<PackFile> files, List<PackFile> missing) {
        // Rebuilding unchanged rows would steal the focus from the button being used.
        if (missing.equals(rows.getUserData())) {
            return;
        }
        rows.setUserData(missing);
        progress((double) (files.size() - missing.size()) / files.size());
        say(count(missing.size(), "mod") + " left to download by hand");
        rows.getChildren().clear();
        for (PackFile file : files) {
            String page = file.sources().stream().filter(s -> s.type() == SourceType.CURSEFORGE)
                    .map(PackManifest.Source::page).findFirst().orElseThrow();
            Node end = missing.contains(file)
                    ? Ui.button("Open page", "secondary", () -> window.browse(page))
                    : Ui.tag("Found", "tag-good");
            rows.getChildren().add(Ui.row(file.name(),
                    file.path().substring(file.path().lastIndexOf('/') + 1), end));
        }
    }

    static String loaderName(Loader loader) {
        return loader.type().equals("neoforge") ? "NeoForge"
                : loader.type().substring(0, 1).toUpperCase(Locale.ROOT)
                        + loader.type().substring(1);
    }

    static String count(long number, String thing) {
        return number + " " + thing + (number == 1 ? "" : "s");
    }
}
