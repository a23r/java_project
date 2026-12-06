package uz.inha.donatikovai.ui;

import javafx.scene.Node;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;

import java.io.InputStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Monochrome Lucide-style vector icons (SVGPath) and bundled font loader for DonatikovAI.
 *
 * <p>Uses a uniform 24x24 viewBox scaled to 16px (or a requested size) with a consistent
 * 1.5px stroke so icons inherit their color cleanly from CSS across Light and Dark themes.</p>
 */
public final class Icons {

    private static final AtomicBoolean FONTS_LOADED = new AtomicBoolean(false);

    private static final List<String> BUNDLED_FONTS = List.of(
            "/fonts/Geist-Regular.otf",
            "/fonts/Geist-Medium.otf",
            "/fonts/Geist-SemiBold.otf",
            "/fonts/Geist-Bold.otf",
            "/fonts/JetBrainsMono-Regular.ttf",
            "/fonts/JetBrainsMono-Medium.ttf",
            "/fonts/JetBrainsMono-Bold.ttf"
    );

    private Icons() {
    }

    /**
     * Loads bundled Geist and JetBrains Mono fonts once per JVM lifecycle so JavaFX CSS
     * can reference single family names ("Geist", "JetBrains Mono") reliably on every OS.
     */
    public static void ensureFontsLoaded() {
        if (!FONTS_LOADED.compareAndSet(false, true)) {
            return;
        }
        for (String resourcePath : BUNDLED_FONTS) {
            try (InputStream stream = Icons.class.getResourceAsStream(resourcePath)) {
                if (stream != null) {
                    Font.loadFont(stream, 13.0);
                }
            } catch (Exception ignored) {
                // Safe fallback to JVM default font if a font resource is unavailable.
            }
        }
    }

    public static Node panelLeft(double size) {
        return strokeIcon("M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z M9 3v18", size);
    }

    public static Node plus(double size) {
        return strokeIcon("M12 5v14 M5 12h14", size);
    }

    public static Node search(double size) {
        return strokeIcon("M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16z M21 21l-4.35-4.35", size);
    }

    public static Node globe(double size) {
        return strokeIcon(
                "M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20z "
                        + "M2 12h20 "
                        + "M12 2a15.3 15.3 0 0 1 4 10 15.3 15.3 0 0 1-4 10 15.3 15.3 0 0 1-4-10 15.3 15.3 0 0 1 4-10z",
                size);
    }

    public static Node pencil(double size) {
        return strokeIcon("M17 3a2.85 2.85 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5Z", size);
    }

    public static Node trash(double size) {
        return strokeIcon("M3 6h18 M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6 M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2", size);
    }

    public static Node arrowUp(double size) {
        return strokeIcon("M12 19V5 M5 12l7-7 7 7", size, 2.0);
    }

    public static Node arrowUpRight(double size) {
        return strokeIcon("M7 17L17 7 M7 7h10v10", size, 1.6);
    }

    public static Node copy(double size) {
        return strokeIcon("M9 9h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2V11a2 2 0 0 1 2-2z M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1", size);
    }

    public static Node check(double size) {
        return strokeIcon("M20 6 9 17l-5-5", size, 1.8);
    }

    public static Node settings(double size) {
        return strokeIcon(
                "M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z "
                        + "M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 "
                        + "1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06 "
                        + "a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09 "
                        + "A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06 "
                        + "a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 "
                        + "1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9 "
                        + "a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z",
                size);
    }

    public static Node barChart(double size) {
        return strokeIcon("M18 20V10 M12 20V4 M6 20v-6", size);
    }

    public static Node download(double size) {
        return strokeIcon("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4 M7 10l5 5 5-5 M12 15V3", size);
    }

    public static Node sun(double size) {
        return strokeIcon(
                "M12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8z "
                        + "M12 2v2 M12 20v2 M4.93 4.93l1.41 1.41 M17.66 17.66l1.41 1.41 "
                        + "M2 12h2 M20 12h2 M6.34 17.66l-1.41 1.41 M19.07 4.93l-1.41 1.41",
                size);
    }

    public static Node moon(double size) {
        return strokeIcon("M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z", size);
    }

    public static Node eye(double size) {
        return strokeIcon("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7z M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z", size);
    }

    public static Node eyeOff(double size) {
        return strokeIcon("M17.94 17.94A10.07 10.07 0 0 1 12 20c-6.5 0-10-8-10-8a18.45 18.45 0 0 1 5.06-5.94 M9.9 4.24A9.12 9.12 0 0 1 12 4c6.5 0 10 8 10 8a18.5 18.5 0 0 1-2.16 3.19 M1 1l22 22", size);
    }

    public static Node alertTriangle(double size) {
        return strokeIcon("M10.29 3.86 1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z M12 9v4 M12 17h.01", size);
    }

    public static Node terminal(double size) {
        return strokeIcon("M4 17l6-6-6-6 M12 19h8", size);
    }

    /**
     * Flat geometric DonatikovAI monogram (minimal D-router glyph).
     */
    public static Node brandMark(double size) {
        return strokeIcon("M5 4.5h6a7.5 7.5 0 0 1 0 15H5V4.5z M9.5 12h4", size, 1.75);
    }

    private static Node strokeIcon(String pathData, double size) {
        return strokeIcon(pathData, size, 1.6);
    }

    private static Node strokeIcon(String pathData, double size, double strokeWidth) {
        SVGPath svg = new SVGPath();
        svg.setContent(pathData);
        svg.setFill(Color.TRANSPARENT);
        svg.setStrokeLineCap(StrokeLineCap.ROUND);
        svg.setStrokeLineJoin(StrokeLineJoin.ROUND);
        svg.setStrokeWidth(strokeWidth);
        svg.getStyleClass().add("icon-svg");

        double scale = size / 24.0;
        svg.setScaleX(scale);
        svg.setScaleY(scale);

        StackPane box = new StackPane(svg);
        box.setMinSize(size, size);
        box.setPrefSize(size, size);
        box.setMaxSize(size, size);
        box.getStyleClass().add("icon-box");
        box.setMouseTransparent(true);
        return box;
    }
}
