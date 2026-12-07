package uz.inha.donatikovai.ui;

import javafx.scene.Node;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

/**
 * Monochrome Lucide-style vector icons (SVGPath) for DonatikovAI.
 */
public final class Icons {

    private Icons() {
    }

    public static Node plus(double size) {
        return strokeIcon("M12 5v14 M5 12h14", size);
    }

    public static Node arrowUp(double size) {
        return strokeIcon("M12 19V5 M5 12l7-7 7 7", size, 2.0);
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
                        + "a2 2 0 1 1-2.83-2.83l-.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09 "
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

    public static Node eye(double size) {
        return strokeIcon("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7z M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z", size);
    }

    public static Node eyeOff(double size) {
        return strokeIcon("M17.94 17.94A10.07 10.07 0 0 1 12 20c-6.5 0-10-8-10-8a18.45 18.45 0 0 1 5.06-5.94 M9.9 4.24A9.12 9.12 0 0 1 12 4c6.5 0 10 8 10 8a18.5 18.5 0 0 1-2.16 3.19 M1 1l22 22", size);
    }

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
        box.setMouseTransparent(true);
        return box;
    }
}
