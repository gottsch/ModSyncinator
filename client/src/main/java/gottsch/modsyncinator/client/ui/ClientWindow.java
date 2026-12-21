package gottsch.modsyncinator.client.ui;

import gottsch.modsyncinator.client.app.PackService;
import gottsch.modsyncinator.client.app.SingleInstance;
import gottsch.modsyncinator.client.launcher.PackInstance;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * The main window: the player's packs on the left, and the current page beside them.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class ClientWindow extends Application {
    /** JavaFX creates the window itself, so this is the only way to hand it something. */
    private static PackService startWith;
    private static String startLink;
    private static SingleInstance startSingle;

    private final PackService service = startWith;
    /** A pack link to show when the window opens, or null. */
    private String packLink = startLink;
    /** This copy's hold on the window, or null if it couldn't get one. */
    private final SingleInstance single = startSingle;
    private Stage stage;
    private final Background background = new Background("pack-work", false);
    /** Separate, so a slow image can't hold up a sync. */
    private final Background artwork = new Background("artwork", true);
    private final VBox packList = new VBox();
    private final BorderPane content = new BorderPane();
    /** Pack names by manifest address, learned as packs are opened. */
    private final Map<String, String> names = new HashMap<>();
    private List<PackInstance> packs = List.of();
    private PackInstance selected;
    private View view;

    /** Shows the window and returns once it is closed and its work is done. */
    public static void open(PackService service) {
        open(service, null);
    }

    /**
     * Shows the window and returns once it is closed and its work is done.
     *
     * @param packLink a pack link to open the window on, or null
     */
    public static void open(PackService service, String packLink) {
        open(service, packLink, null);
    }

    /**
     * Shows the window and returns once it is closed and its work is done.
     *
     * @param packLink a pack link to open the window on, or null
     * @param single this copy's hold on the window, so later copies can hand it their links;
     *               or null
     */
    public static void open(PackService service, String packLink, SingleInstance single) {
        startWith = service;
        startLink = packLink;
        startSingle = single;
        launch(ClientWindow.class);
    }

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        ScrollPane scroll = new ScrollPane(packList);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        Button add = Ui.button("Add a pack", "nav", this::showAddPack);
        StackPane plus = new StackPane(Ui.icon(Ui.PLUS));
        plus.getStyleClass().addAll("tile", "tile-plain");
        add.setGraphic(plus);
        add.setMaxWidth(Double.MAX_VALUE);
        VBox sidebar = new VBox(
                Ui.label("Your packs", "muted", "small", "sidebar-title"), scroll, add);
        sidebar.getStyleClass().add("sidebar");
        content.setLeft(sidebar);

        WindowFrame frame = new WindowFrame(stage, content);
        Scene scene = new Scene(frame, 980, 660, Color.TRANSPARENT);
        scene.getStylesheets().add(
                ClientWindow.class.getResource("window.css").toExternalForm());
        frame.watchEdges(scene);
        stage.initStyle(StageStyle.TRANSPARENT);
        stage.setTitle("ModSyncinator");
        stage.getIcons().addAll(appIcons());
        stage.setMinWidth(800);
        stage.setMinHeight(540);
        stage.setScene(scene);
        stage.show();
        if (packLink != null) {
            String link = packLink;
            packLink = null;
            showAddPack(link);
            background.run(service::installed, found -> {
                packs = found;
                listPacks();
            }, problem -> System.err.println("Couldn't list the installed packs: " + problem));
        } else {
            refresh(null, false);
        }
        if (single != null) {
            single.listen(link -> Platform.runLater(() -> receive(link)));
        }
    }

    /**
     * A link from a later copy of the app, as when the player clicks a second pack link.
     *
     * @param link the pack link, or null if that copy only wanted the window shown
     */
    private void receive(String link) {
        stage.setIconified(false);
        stage.show();
        // Windows won't let a program in the background take the front on its own; being on
        // top for a moment gets the window seen.
        stage.setAlwaysOnTop(true);
        stage.setAlwaysOnTop(false);
        stage.toFront();
        stage.requestFocus();
        if (link != null) {
            showAddPack(link);
        }
    }

    @Override
    public void stop() {
        // Let a copy started from here on open its own window, even while work finishes below.
        if (single != null) {
            try {
                single.close();
            } catch (IOException e) {
                System.err.println("Couldn't let go of the window: " + e.getMessage());
            }
        }
        if (view != null) {
            view.close();
        }
        background.finish();
    }

    /** Several sizes, so Windows can pick a sharp one for the title bar and the taskbar. */
    private static List<Image> appIcons() {
        return Stream.of(16, 32, 48, 64, 128, 256)
                .map(size -> ClientWindow.class.getResource("icon-" + size + ".png"))
                .filter(Objects::nonNull)
                .map(url -> new Image(url.toExternalForm()))
                .toList();
    }

    PackService service() {
        return service;
    }

    Background background() {
        return background;
    }

    Background artwork() {
        return artwork;
    }

    /** Opens a web page in the player's browser. */
    void browse(String address) {
        getHostServices().showDocument(address);
    }

    void showFolder(Path folder) {
        browse(folder.toUri().toString());
    }

    /**
     * Looks for packs again, then opens one.
     *
     * @param open the pack to open, or null for the first
     * @param finishInstall true to sync it right away
     */
    void refresh(PackInstance open, boolean finishInstall) {
        background.run(service::installed, found -> {
            packs = found;
            if (open != null) {
                showPack(open, finishInstall);
            } else if (found.isEmpty()) {
                showAddPack();
            } else {
                showPack(found.get(0), false);
            }
        }, problem -> {
            System.err.println("Couldn't list the installed packs: " + problem);
            showAddPack();
        });
    }

    private void showPack(PackInstance pack, boolean finishInstall) {
        selected = pack;
        show(new PackView(this, pack, finishInstall));
    }

    private void showAddPack() {
        selected = null;
        show(new AddPackView(this));
    }

    private void showAddPack(String link) {
        selected = null;
        show(new AddPackView(this, link));
    }

    private void show(View next) {
        if (view != null) {
            view.close();
        }
        view = next;
        content.setCenter(next.node());
        listPacks();
    }

    String nameOf(PackInstance pack) {
        return names.getOrDefault(pack.address(), pack.name());
    }

    void learnName(PackInstance pack, String name) {
        if (!name.equals(names.put(pack.address(), name))) {
            listPacks();
        }
    }

    void listPacks() {
        packList.getChildren().clear();
        for (PackInstance pack : packs) {
            String name = nameOf(pack);
            // Larger than shown, so it stays sharp on scaled displays.
            Image icon = Ui.image(PackService.icon(pack), 96);
            HBox line = new HBox(icon == null ? Ui.tile(name) : Ui.tile(icon), new VBox(Ui.label(name),
                    Ui.label(pack.launcher().label(), "muted", "small")));
            line.getStyleClass().add("nav-line");
            Button button = Ui.button("", "nav", () -> showPack(pack, false));
            button.setGraphic(line);
            button.setAccessibleText(name + " in " + pack.launcher().label());
            button.setMinWidth(0);
            button.setMaxWidth(Double.MAX_VALUE);
            if (pack.equals(selected)) {
                button.getStyleClass().add("selected");
            }
            packList.getChildren().add(button);
        }
    }
}
