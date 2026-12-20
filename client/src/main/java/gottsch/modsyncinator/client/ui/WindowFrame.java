package gottsch.modsyncinator.client.ui;

import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * Our own title bar and window edges, in place of the system's.
 *
 * @author Mark Gottschling on 12/19/2026
 */
final class WindowFrame extends StackPane {
    private static final double EDGE = 6;
    /** Must match the radius of .window-border in window.css. */
    private static final double CORNER = 12;

    private final Stage stage;
    private final Rectangle shape = new Rectangle();
    private final Region border = new Region();
    /** Where the window was before it was maximized, or null if it isn't. */
    private Rectangle2D restore;
    private double grabX;
    private double grabY;
    private Rectangle2D grabbed;
    private Cursor edge = Cursor.DEFAULT;

    WindowFrame(Stage stage, Node content) {
        this.stage = stage;
        BorderPane page = new BorderPane(content);
        page.setTop(titleBar());
        page.getStyleClass().add("window");
        // On top of the page, so nothing in a corner can cover it.
        border.getStyleClass().add("window-border");
        border.setMouseTransparent(true);
        getChildren().addAll(page, border);
        getStyleClass().add("window-frame");

        shape.widthProperty().bind(widthProperty());
        shape.heightProperty().bind(heightProperty());
        setClip(shape);
        roundCorners(true);
    }

    /** A maximized window fills the screen, so it has square corners and no border. */
    private void roundCorners(boolean round) {
        shape.setArcWidth(round ? 2 * CORNER : 0);
        shape.setArcHeight(round ? 2 * CORNER : 0);
        border.setVisible(round);
    }

    private Node titleBar() {
        HBox bar = new HBox(
                Ui.label("ModSyncinator", "app-name"), Ui.spacer(),
                titleButton("M0 5 H10 V6 H0 Z", "Minimize", "title-button",
                        () -> stage.setIconified(true)),
                titleButton("M0 0 H10 V1 H0 Z M0 9 H10 V10 H0 Z M0 1 H1 V9 H0 Z M9 1 H10 V9 H9 Z",
                        "Maximize", "title-button", this::toggleMaximized),
                titleButton("M0 1 L1 0 L5 4 L9 0 L10 1 L6 5 L10 9 L9 10 L5 6 L1 10 L0 9 L4 5 Z",
                        "Close", "close-button", stage::close));
        bar.getStyleClass().add("title-bar");
        bar.setOnMousePressed(this::grab);
        bar.setOnMouseDragged(event -> {
            if (restore == null && grabbed != null && event.isPrimaryButtonDown()) {
                stage.setX(grabbed.getMinX() + event.getScreenX() - grabX);
                stage.setY(grabbed.getMinY() + event.getScreenY() - grabY);
            }
        });
        bar.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
                toggleMaximized();
            }
        });
        return bar;
    }

    private static Button titleButton(String icon, String name, String style, Runnable action) {
        Button button = Ui.iconButton(icon, name, style, action);
        button.setFocusTraversable(false);
        return button;
    }

    private void toggleMaximized() {
        if (restore != null) {
            place(restore);
            restore = null;
            roundCorners(true);
            return;
        }
        restore = bounds();
        roundCorners(false);
        // The window's middle decides which screen it belongs to.
        double x = stage.getX() + stage.getWidth() / 2;
        double y = stage.getY() + stage.getHeight() / 2;
        place(Screen.getScreens().stream().filter(s -> s.getBounds().contains(x, y)).findFirst()
                .orElse(Screen.getPrimary()).getVisualBounds());
    }

    private Rectangle2D bounds() {
        return new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
    }

    private void place(Rectangle2D bounds) {
        stage.setX(bounds.getMinX());
        stage.setY(bounds.getMinY());
        stage.setWidth(bounds.getWidth());
        stage.setHeight(bounds.getHeight());
    }

    private void grab(MouseEvent event) {
        grabX = event.getScreenX();
        grabY = event.getScreenY();
        grabbed = bounds();
    }

    /** Lets the player resize the window by its edges. */
    void watchEdges(Scene scene) {
        scene.addEventFilter(MouseEvent.MOUSE_MOVED, event -> {
            edge = restore != null ? Cursor.DEFAULT : edgeAt(event.getSceneX(), event.getSceneY());
            scene.setCursor(edge);
        });
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (edge != Cursor.DEFAULT) {
                grab(event);
                event.consume();
            }
        });
        scene.addEventFilter(MouseEvent.MOUSE_DRAGGED, event -> {
            if (edge != Cursor.DEFAULT && grabbed != null) {
                dragEdge(event.getScreenX() - grabX, event.getScreenY() - grabY);
                event.consume();
            }
        });
    }

    private Cursor edgeAt(double x, double y) {
        boolean left = x < EDGE;
        boolean right = x > getWidth() - EDGE;
        if (y < EDGE) {
            return left ? Cursor.NW_RESIZE : right ? Cursor.NE_RESIZE : Cursor.N_RESIZE;
        }
        if (y > getHeight() - EDGE) {
            return left ? Cursor.SW_RESIZE : right ? Cursor.SE_RESIZE : Cursor.S_RESIZE;
        }
        return left ? Cursor.W_RESIZE : right ? Cursor.E_RESIZE : Cursor.DEFAULT;
    }

    private void dragEdge(double dx, double dy) {
        boolean west = edge == Cursor.W_RESIZE || edge == Cursor.NW_RESIZE
                || edge == Cursor.SW_RESIZE;
        boolean east = edge == Cursor.E_RESIZE || edge == Cursor.NE_RESIZE
                || edge == Cursor.SE_RESIZE;
        boolean north = edge == Cursor.N_RESIZE || edge == Cursor.NW_RESIZE
                || edge == Cursor.NE_RESIZE;
        boolean south = edge == Cursor.S_RESIZE || edge == Cursor.SW_RESIZE
                || edge == Cursor.SE_RESIZE;
        double width = Math.max(stage.getMinWidth(),
                grabbed.getWidth() + (east ? dx : west ? -dx : 0));
        double height = Math.max(stage.getMinHeight(),
                grabbed.getHeight() + (south ? dy : north ? -dy : 0));
        place(new Rectangle2D(west ? grabbed.getMaxX() - width : grabbed.getMinX(),
                north ? grabbed.getMaxY() - height : grabbed.getMinY(), width, height));
    }
}
