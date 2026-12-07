package uz.inha.donatikovai;

import javafx.application.Application;

/**
 * JVM entry point for JavaFX 21 (non-Application wrapper to avoid module-path startup errors).
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        Application.launch(MainApp.class, args);
    }
}
