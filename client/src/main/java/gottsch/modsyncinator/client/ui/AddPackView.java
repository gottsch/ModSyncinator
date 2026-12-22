package gottsch.modsyncinator.client.ui;

import gottsch.modsyncinator.client.app.LauncherPrograms;
import gottsch.modsyncinator.client.launcher.CurseForgeAdapter;
import gottsch.modsyncinator.client.launcher.LauncherType;
import gottsch.modsyncinator.client.launcher.PackInstance;
import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.net.ManifestSource;
import gottsch.modsyncinator.core.net.PackLink;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Adds a pack: paste the link, check what it is, and choose a launcher.
 *
 * @author Mark Gottschling on 12/19/2026
 */
final class AddPackView implements View {
    private final ClientWindow window;
    private final VBox page = new VBox();
    private final ScrollPane root = new ScrollPane(page);
    private final Label problem = Ui.wrapped("", "problem");
    private boolean closed;
    private Timeline poll;

    private record Found(PackManifest manifest, String address, List<PackInstance> installed) {}

    /** @param nameTaken true if CurseForge already has a profile with the pack's name */
    private record Import(Path zip, boolean nameTaken) {}

    AddPackView(ClientWindow window) {
        this(window, null);
    }

    /** @param packLink a link to check right away, as when a pack page opened the app */
    AddPackView(ClientWindow window, String packLink) {
        this.window = window;
        page.getStyleClass().add("page");
        root.setFitToWidth(true);
        root.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        askForLink(packLink);
    }

    @Override
    public Node node() {
        return root;
    }

    @Override
    public void close() {
        closed = true;
        if (poll != null) {
            poll.stop();
        }
    }

    private void askForLink() {
        askForLink(null);
    }

    private void askForLink(String start) {
        problem.setText("");
        TextField link = new TextField(start == null ? "" : start);
        link.setPromptText("https://example.com/manifest.json");
        link.setAccessibleText("Pack link");
        HBox.setHgrow(link, Priority.ALWAYS);
        Button next = Ui.button("Continue", "primary", () -> {});
        Runnable look = () -> {
            String address = link.getText().trim();
            if (address.isEmpty()) {
                problem.setText("Paste a pack link first.");
                return;
            }
            problem.setText("");
            busy(next, "Checking…");
            window.background().run(() -> find(address), this::confirm, message -> {
                free(next, "Continue");
                problem.setText(message);
            });
        };
        next.setOnAction(event -> look.run());
        link.setOnAction(event -> look.run());
        page.getChildren().setAll(Ui.label("Add a pack", "page-title"),
                Ui.wrapped("Paste the pack link you got from your server.", "muted"),
                line(link, next), problem);
        if (start != null) {
            look.run();
        }
    }

    private Found find(String link) throws IOException {
        String address;
        try {
            address = PackLink.address(link);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
        ManifestSource source = window.service().source(address);
        PackManifest manifest = source.read();
        List<PackInstance> installed = new ArrayList<>();
        if (window.service().launchers().contains(LauncherType.CURSEFORGE)) {
            // First, so the newest import is the one that opens.
            window.service().findInCurseForge(manifest, source.address())
                    .ifPresent(installed::add);
        }
        installed.addAll(window.service().installed());
        return new Found(manifest, source.address(), installed);
    }

    private void confirm(Found found) {
        if (closed) {
            return;
        }
        PackManifest pack = found.manifest();
        long files = pack.files().stream().filter(f -> f.side() != Side.SERVER).count();
        VBox card = new VBox(Ui.label(pack.name(), "page-title"),
                Ui.wrapped("Version " + pack.version() + " for Minecraft " + pack.minecraft()
                        + ", " + PackView.loaderName(pack.loader()) + " "
                        + pack.loader().version() + "  •  " + PackView.count(files, "file")),
                Ui.wrapped("From " + found.address(), "muted", "small"));
        card.getStyleClass().add("notice");

        ToggleGroup choice = new ToggleGroup();
        HBox options = line();
        for (LauncherType launcher : window.service().launchers()) {
            ToggleButton option = new ToggleButton(launcher.label());
            option.getStyleClass().setAll("choice");
            option.setUserData(launcher);
            option.setToggleGroup(choice);
            option.setSelected(choice.getSelectedToggle() == null);
            options.getChildren().add(option);
        }
        Button install = Ui.button("Install", "primary", () -> {});
        install.setOnAction(event -> {
            if (choice.getSelectedToggle() == null) {
                problem.setText("Choose a launcher first.");
            } else {
                install(found, (LauncherType) choice.getSelectedToggle().getUserData(), install);
            }
        });
        problem.setText("");
        page.getChildren().setAll(Ui.label("Install this pack?", "section"), card,
                Ui.wrapped("Mods are programs. Only install packs from people you trust.", "muted"),
                Ui.label("Install into", "section"), options,
                line(install, Ui.button("Cancel", "secondary", this::askForLink)), problem);
        if (options.getChildren().isEmpty()) {
            install.setDisable(true);
            problem.setText("No launcher was found. Install CurseForge or Prism Launcher, open it "
                    + "once, then try again.");
        }
    }

    private void install(Found found, LauncherType launcher, Button install) {
        Optional<PackInstance> existing = found.installed().stream()
                .filter(p -> p.launcher() == launcher && p.address().equals(found.address())
                        && found.manifest().id().equals(p.packId())).findFirst();
        if (existing.isPresent()) {
            window.refresh(existing.get(), false);
            return;
        }
        problem.setText("");
        busy(install, "Installing…");
        if (launcher == LauncherType.PRISM) {
            window.background().run(
                    () -> window.service().createInPrism(found.manifest(), found.address()),
                    pack -> window.refresh(pack, true), message -> failed(install, message));
        } else {
            window.background().run(
                    () -> new Import(
                            window.service().writeCurseForgePack(found.manifest(), found.address()),
                            window.service().isNameTakenInCurseForge(found.manifest())),
                    pack -> showImportSteps(found, pack), message -> failed(install, message));
        }
    }

    private void failed(Button install, String message) {
        free(install, "Install");
        problem.setText(message);
    }

    private void showImportSteps(Found found, Import pack) {
        if (closed) {
            return;
        }
        Path zip = pack.zip();
        int mods = CurseForgeAdapter.filesForApp(found.manifest()).size();
        page.getChildren().setAll(Ui.label("Import it into CurseForge", "page-title"),
                Ui.wrapped("Only the CurseForge app can download its mods, so it has to import "
                        + "the pack.", "muted"),
                step(1, "In CurseForge, create a custom Minecraft profile and choose to import one."),
                step(2, "Pick " + zip.getFileName() + " in " + zip.getParent() + "."),
                step(3, "Come back here. This page continues by itself while CurseForge downloads "
                        + PackView.count(mods, "mod") + "."),
                line(Ui.button("Open CurseForge", "primary", this::openCurseForge),
                        Ui.button("Show the file", "secondary",
                                () -> window.showFolder(zip.getParent()))),
                problem);
        if (pack.nameTaken()) {
            VBox warning = new VBox(Ui.wrapped("CurseForge already has a profile named \""
                    + found.manifest().name() + "\". Rename that one in CurseForge before you "
                    + "import, so you can tell them apart."));
            warning.getStyleClass().add("notice");
            page.getChildren().add(2, warning);
        }
        poll = new Timeline(new KeyFrame(Duration.seconds(2), event -> window.background().run(
                () -> window.service().findInCurseForge(found.manifest(), found.address()),
                imported -> {
                    if (!closed && imported.isPresent()) {
                        poll.stop();
                        window.refresh(imported.get(), true);
                    }
                }, problem::setText)));
        poll.setCycleCount(Animation.INDEFINITE);
        poll.play();
    }

    private void openCurseForge() {
        window.background().run(LauncherPrograms::openCurseForge, opened -> problem.setText(
                opened ? "" : "CurseForge wasn't found, so open it yourself."), problem::setText);
    }

    private static Node step(int number, String text) {
        Label what = Ui.wrapped(text);
        HBox.setHgrow(what, Priority.ALWAYS);
        HBox step = new HBox(Ui.label(Integer.toString(number), "step-number"), what);
        step.getStyleClass().add("row");
        return step;
    }

    private static HBox line(Node... nodes) {
        HBox line = new HBox(nodes);
        line.getStyleClass().add("actions");
        return line;
    }

    private static void busy(Button button, String text) {
        button.setText(text);
        button.setDisable(true);
    }

    private static void free(Button button, String text) {
        button.setText(text);
        button.setDisable(false);
    }
}
