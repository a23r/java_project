package uz.inha.donatikovai;

import javafx.application.Application;

/**
 * Technical entry point for the DonatikovAI JavaFX desktop application.
 *
 * <p>In {@code pom.xml} (the {@code javafx-maven-plugin}), the configured main class is
 * {@code <mainClass>uz.inha.donatikovai.Launcher</mainClass>} rather than {@link MainApp}.
 * This is a standard requirement for JavaFX 11+ (this project uses JavaFX 21.0.6):
 * if the main class directly extends {@link Application} and is launched via the classpath
 * (for example, from an IDE or an uber/fat JAR without {@code --module-path} flags),
 * the JVM performs a module check before entering {@code main} and fails with
 * {@code Error: JavaFX runtime components are missing, and are required to run this application}.</p>
 *
 * <p>{@code Launcher} does NOT extend {@link Application}, so the JVM invokes
 * {@link #main(String[])} cleanly, which then delegates to
 * {@link Application#launch(Class, String...)} to initialize the JavaFX runtime
 * and hand control over to {@link MainApp#start(javafx.stage.Stage)}.</p>
 */
public final class Launcher {

    /**
     * Private constructor prevents instantiation of this utility launcher class.
     * All invocations happen statically via {@link #main(String[])}.
     */
    private Launcher() {
        // Launcher instances are not needed: the class only serves as the JVM entry point.
    }

    /**
     * Main JVM entry point for the DonatikovAI application.
     *
     * <p>Flow across layers:
     * {@code pom.xml (javafx:run)} -> {@link Launcher#main(String[])}
     * -> {@link Application#launch(Class, String...)}
     * -> starts the JavaFX Application Thread (FXAT)
     * -> instantiates {@link MainApp} and invokes {@link MainApp#start(javafx.stage.Stage)}.</p>
     *
     * @param args command-line arguments passed when launching the application
     */
    public static void main(String[] args) {
        // Delegate startup to the JavaFX platform: Application.launch(...) initializes the
        // JavaFX Runtime, starts the JavaFX Application Thread (FXAT), instantiates MainApp,
        // and calls its init() and start(Stage) lifecycle methods.
        Application.launch(MainApp.class, args);
    }
}
