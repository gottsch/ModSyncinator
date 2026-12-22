package gottsch.modsyncinator.client.ui;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;

import java.util.Random;

/**
 * The pack's own banner, or a blocky landscape drawn from its id if it has none.
 * The publisher's PackPage draws the same landscape, so change them together.
 *
 * @author Mark Gottschling on 12/19/2026
 */
final class Banner extends Pane {
    private static final double HEIGHT = 170;
    private static final int BLOCK = 12;
    private static final Color SKY = Color.web("#085041");
    private static final Color SUN = Color.web("#fac775");
    private static final Color FAR_HILLS = Color.web("#0f6e56");
    private static final Color NEAR_HILLS = Color.web("#04342c");

    private final Canvas canvas = new Canvas();
    /** Keeps the pack's name readable on a bright image. */
    private static final LinearGradient SHADE = new LinearGradient(0, 0, 0, 1, true,
            CycleMethod.NO_CYCLE, new Stop(0.25, Color.TRANSPARENT),
            new Stop(1, Color.color(0, 0, 0, 0.75)));

    private final int seed;
    private Image image;

    Banner(String packId) {
        seed = packId.hashCode();
        setMinHeight(HEIGHT);
        setPrefHeight(HEIGHT);
        setMaxHeight(HEIGHT);
        setMinWidth(0);
        canvas.setManaged(false);
        canvas.setHeight(HEIGHT);
        getChildren().add(canvas);
        widthProperty().addListener((property, before, width) -> draw(width.doubleValue()));
    }

    /** @param image null for the drawn landscape */
    void setImage(Image image) {
        this.image = image;
        draw(getWidth());
    }

    private void draw(double width) {
        if (width <= 0) {
            return;
        }
        canvas.setWidth(width);
        GraphicsContext g = canvas.getGraphicsContext2D();
        if (image != null) {
            // Fills the banner and trims whatever sticks out, equally on both sides.
            double scale = Math.max(width / image.getWidth(), HEIGHT / image.getHeight());
            double w = width / scale;
            double h = HEIGHT / scale;
            g.clearRect(0, 0, width, HEIGHT);
            g.drawImage(image, (image.getWidth() - w) / 2, (image.getHeight() - h) / 2, w, h,
                    0, 0, width, HEIGHT);
            g.setFill(SHADE);
            g.fillRect(0, 0, width, HEIGHT);
            return;
        }
        g.setFill(SKY);
        g.fillRect(0, 0, width, HEIGHT);
        g.setFill(SUN);
        g.fillRect(width - 140, 28, 36, 36);
        hills(g, width, FAR_HILLS, new Random(seed), 4, 8);
        hills(g, width, NEAR_HILLS, new Random(seed + 1L), 2, 5);
    }

    private static void hills(GraphicsContext g, double width, Color color, Random random,
                              int lowest, int highest) {
        g.setFill(color);
        int height = (lowest + highest) / 2;
        for (int x = 0; x < width; ) {
            int columns = 2 + random.nextInt(4);
            height = Math.clamp(height + random.nextInt(5) - 2, lowest, highest);
            g.fillRect(x, HEIGHT - height * BLOCK, columns * BLOCK, height * BLOCK);
            x += columns * BLOCK;
        }
    }
}
