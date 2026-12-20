package gottsch.modsyncinator.client.ui;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Small building blocks shared by the pages.
 *
 * @author Mark Gottschling on 12/19/2026
 */
final class Ui {
    static final String PLAY = "M3 1 L15 9 L3 17 Z";
    static final String PLUS = "M7 0 H9 V7 H16 V9 H9 V16 H7 V9 H0 V7 H7 Z";
    private static final int TILE_COLORS = 6;
    /** Must match .tile in window.css. */
    private static final double TILE = 34;

    private Ui() {}

    static Label label(String text, String... styles) {
        Label label = new Label(text);
        label.getStyleClass().addAll(styles);
        return label;
    }

    static Label wrapped(String text, String... styles) {
        Label label = label(text, styles);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    static Button button(String text, String style, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().setAll("button", style);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(event -> action.run());
        return button;
    }

    static Button iconButton(String path, String description, String style, Runnable action) {
        Button button = button("", style, action);
        button.setGraphic(icon(path));
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.setAccessibleText(description);
        return button;
    }

    static SVGPath icon(String path) {
        SVGPath icon = new SVGPath();
        icon.setContent(path);
        icon.getStyleClass().add("icon");
        return icon;
    }

    /** Colored square with the name's first letter. The same name always looks the same. */
    static Node tile(String name) {
        String letter = name.codePoints().filter(Character::isLetterOrDigit).limit(1)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString().toUpperCase(Locale.ROOT);
        StackPane tile = new StackPane(label(letter, "tile-letter"));
        tile.getStyleClass().addAll("tile",
                "tile-" + Math.floorMod(name.hashCode(), TILE_COLORS));
        return tile;
    }

    static Node tile(Image image) {
        ImageView view = new ImageView(image);
        view.setFitWidth(TILE);
        view.setFitHeight(TILE);
        Rectangle corners = new Rectangle(TILE, TILE);
        corners.setArcWidth(16);
        corners.setArcHeight(16);
        view.setClip(corners);
        return view;
    }

    /**
     * @param size how large it is needed, or 0 for the image's own size
     * @return null if there is no file, or it isn't an image
     */
    static Image image(Path file, double size) {
        if (file == null) {
            return null;
        }
        Image image = new Image(file.toUri().toString(), size, size, false, true);
        return image.isError() ? null : image;
    }

    static HBox row(String name, String detail, Node end) {
        VBox text = new VBox(label(name, "row-title"), label(detail, "muted", "small"));
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(tile(name), text, end);
        row.getStyleClass().add("row");
        return row;
    }

    static Label tag(String text, String style) {
        Label tag = label(text, "tag", style);
        tag.setMinWidth(Region.USE_PREF_SIZE);
        return tag;
    }

    static Region spacer() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }
}
