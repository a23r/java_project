package uz.inha.donatikovai;

import javafx.application.Application;

/**
 * Техническая точка входа в настольное JavaFX-приложение DonatikovAI.
 *
 * <p>В файле {@code pom.xml} (плагин {@code javafx-maven-plugin}) указано:
 * {@code <mainClass>uz.inha.donatikovai.Launcher</mainClass>}, а не {@link MainApp}.
 * Это обязательный приём для JavaFX 11+ (в нашем проекте используется JavaFX 21.0.6):
 * если главный класс напрямую наследует {@link Application} и запускается через classpath
 * (например, из IDE или из собранного Fat JAR без флагов {@code --module-path}),
 * JVM выполняет проверку модулей до входа в {@code main} и падает с ошибкой
 * {@code Error: JavaFX runtime components are missing, and are required to run this application}.</p>
 *
 * <p>Класс {@code Launcher} НЕ наследует {@link Application}, поэтому JVM спокойно
 * запускает его метод {@link #main(String[])}, а уже внутри него вызывается
 * {@link Application#launch(Class, String...)}, который корректно инициализирует
 * платформу JavaFX и передаёт управление в {@link MainApp#start(javafx.stage.Stage)}.</p>
 */
public final class Launcher {

    /**
     * Приватный конструктор запрещает создание экземпляров утилитарного класса-запускателя.
     * Все вызовы происходят статически через {@link #main(String[])}.
     */
    private Launcher() {
        // Экземпляры Launcher не нужны: класс служит только точкой входа JVM.
    }

    /**
     * Главная точка входа JVM для приложения DonatikovAI.
     *
     * <p>Связь с другими слоями:
     * {@code pom.xml (javafx:run)} -> {@link Launcher#main(String[])}
     * -> {@link Application#launch(Class, String...)}
     * -> запуск потока JavaFX Application Thread (FXAT)
     * -> создание объекта {@link MainApp} и вызов {@link MainApp#start(javafx.stage.Stage)}.</p>
     *
     * @param args аргументы командной строки, передаваемые при запуске программы
     */
    public static void main(String[] args) {
        // Делегируем запуск платформе JavaFX: метод Application.launch(...) сам поднимает
        // JavaFX Runtime, создаёт поток JavaFX Application Thread (FXAT), инстанцирует
        // класс MainApp и вызывает у него методы жизненного цикла init() и start(Stage).
        Application.launch(MainApp.class, args);
    }
}
