package uz.inha.donatikovai;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;
import uz.inha.donatikovai.api.LlmProvider;
import uz.inha.donatikovai.api.ProviderFactory;
import uz.inha.donatikovai.db.ChatRepository;
import uz.inha.donatikovai.db.DatabaseManager;
import uz.inha.donatikovai.db.MySqlChatRepository;
import uz.inha.donatikovai.exception.DatabaseException;
import uz.inha.donatikovai.model.AppConfig;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatSession;
import uz.inha.donatikovai.service.ChatService;
import uz.inha.donatikovai.ui.ChatView;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Главный класс JavaFX-приложения DonatikovAI (Composition Root / точка сборки всех слоёв).
 *
 * <p>Наследует {@link Application} и в методе {@link #start(Stage)} связывает воедино
 * модули всех 4 участников команды:</p>
 * <ul>
 *   <li><b>Роль 1 ({@code model}, {@code api}, {@code exception}):</b>
 *       {@link AppConfig}, {@link ProviderFactory}, {@link LlmProvider}.</li>
 *   <li><b>Роль 2 ({@code service}, {@code ui}):</b>
 *       {@link ChatService}, {@link ChatView}.</li>
 *   <li><b>Роль 3 ({@code db}):</b>
 *       Singleton {@link DatabaseManager}, интерфейс {@link ChatRepository} и реализация {@link MySqlChatRepository}.</li>
 *   <li><b>Роль 4 ({@code resources/css}):</b>
 *       опциональная таблица стилей {@code /css/styles.css}, подключаемая к {@link Scene}, если файл присутствует.</li>
 * </ul>
 *
 * <p>Если локальный сервер MySQL не запущен (например, при быстрой демонстрации на ноутбуке без БД),
 * приложение НЕ падает: {@link DatabaseManager#testConnection()} возвращает {@code false},
 * после чего автоматически подключается резервный {@link InMemoryFallbackRepository},
 * а пользователь видит предупреждение в интерфейсе {@link ChatView}.</p>
 */
public class MainApp extends Application {

    /** Заголовок главного окна приложения. */
    private static final String WINDOW_TITLE = "DonatikovAI — Multi-LLM Desktop Client";

    /** Начальная ширина окна в пикселях. */
    private static final double DEFAULT_WIDTH = 1180.0;

    /** Начальная высота окна в пикселях. */
    private static final double DEFAULT_HEIGHT = 760.0;

    /** Минимальная допустимая ширина окна, чтобы элементы UI не накладывались друг на друга. */
    private static final double MIN_WIDTH = 880.0;

    /** Минимальная допустимая высота окна. */
    private static final double MIN_HEIGHT = 580.0;

    /** Путь к таблице стилей Роли 4 внутри classpath ({@code src/main/resources/css/styles.css}). */
    private static final String STYLESHEET_PATH = "/css/styles.css";

    /** Опциональный локальный файл конфигурации в рабочей директории (игнорируется Git). */
    private static final Path LOCAL_CONFIG_PATH = Path.of("config.properties");

    /**
     * Главный метод жизненного цикла JavaFX, вызываемый платформой на потоке
     * JavaFX Application Thread (FXAT) после запуска из {@link Launcher#main(String[])}.
     *
     * @param primaryStage главное окно приложения, созданное средой JavaFX
     */
    @Override
    public void start(Stage primaryStage) {
        // Шаг 1. Загружаем конфигурацию приложения (модель AppConfig из пакета Роли 1).
        // По умолчанию используются безопасные значения; если есть config.properties или переменная
        // окружения OPENROUTER_API_KEY, подхватываем их без жёсткого хранения секретов в коде.
        AppConfig config = loadInitialConfig();

        // Шаг 2. Получаем единственный экземпляр Singleton DatabaseManager (пакет db, Роль 3).
        // При первом обращении DatabaseManager сам пытается прочитать db.url/db.user/db.password
        // из локального config.properties, если он существует.
        DatabaseManager dbManager = DatabaseManager.getInstance();

        // Синхронизируем параметры БД: если в config.properties были заданы значения,
        // передаём AppConfig в DatabaseManager.configure(...), чтобы оба объекта были согласованы.
        if (Files.isRegularFile(LOCAL_CONFIG_PATH)) {
            dbManager.configure(config);
        } else {
            // Если локального файла нет, сохраняем актуальные URL и user из DatabaseManager в AppConfig.
            config.setDbUrl(dbManager.getUrl());
            config.setDbUser(dbManager.getUser());
        }

        // Шаг 3. Проверяем доступность MySQL и выбираем реализацию интерфейса ChatRepository (полиморфизм!).
        // Благодаря программированию через интерфейс ChatRepository, слои ChatService и ChatView
        // вообще не знают, работают они с MySQL или с резервным хранилищем в оперативной памяти.
        boolean mysqlAvailable = dbManager.testConnection();
        ChatRepository repository;
        String dbStatusText;
        if (mysqlAvailable) {
            // Штатный режим (Роль 3): все чаты и сообщения сохраняются в MySQL через JDBC PreparedStatement.
            repository = new MySqlChatRepository(dbManager);
            dbStatusText = "DB: MySQL connected";
        } else {
            // Резервный демо-режим: MySQL недоступен, используем потокобезопасное хранилище в RAM.
            // Пользователь увидит предупреждающий баннер и статус в нижней панели ChatView.
            repository = new InMemoryFallbackRepository();
            dbStatusText = "DB: In-Memory fallback (MySQL offline)";
        }

        // Шаг 4. Выбираем начальный режим LLM-провайдера (Роль 1, паттерны Factory + Strategy).
        // Если BYOK API-ключ не задан, безопасно стартуем в офлайн-режиме MockProvider,
        // чтобы приложение работало сразу "из коробки" даже без интернета и без ключа.
        boolean startOffline = config.getApiKey() == null || config.getApiKey().isBlank();
        LlmProvider provider = ProviderFactory.create(config, startOffline);

        // Шаг 5. Создаём сервисный слой ChatService (пакет service, Роль 2).
        // ChatService объединяет ChatRepository (БД), LlmProvider (API), AppConfig и многопоточность
        // (фоновые потоки + доставка результатов в JavaFX через Platform.runLater).
        ChatService chatService = new ChatService(repository, provider, config, startOffline);

        // Шаг 6. Создаём главный экран ChatView (пакет ui, Роль 2, наследник BorderPane).
        // Передаём chatService, строку статуса БД и флаг fallback-режима для отображения баннера.
        ChatView rootView = new ChatView(chatService, dbStatusText, !mysqlAvailable);

        // Шаг 7. Оборачиваем корневой контейнер ChatView в JavaFX Scene с заданными размерами.
        Scene scene = new Scene(rootView, DEFAULT_WIDTH, DEFAULT_HEIGHT);

        // Шаг 8. Подключаем CSS-стили Роли 4 (/css/styles.css), если файл уже добавлен в resources.
        // Проверка на null гарантирует, что приложение не упадёт на этапе разработки до мержа ветки Роли 4.
        URL cssUrl = getClass().getResource(STYLESHEET_PATH);
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }

        // Шаг 9. Настраиваем главное окно (Stage) и отображаем его пользователю.
        primaryStage.setTitle(WINDOW_TITLE);
        primaryStage.setMinWidth(MIN_WIDTH);
        primaryStage.setMinHeight(MIN_HEIGHT);
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    /**
     * Загружает стартовую конфигурацию {@link AppConfig} из опционального файла
     * {@code config.properties} и/или переменной окружения {@code OPENROUTER_API_KEY}.
     *
     * <p>В дальнейшем Роль 4 предоставит полноценный {@code ConfigService} и диалог {@code SettingsDialog};
     * данный метод обеспечивает корректную работу приложения уже на текущем этапе.</p>
     *
     * @return заполненный объект {@link AppConfig} с безопасными значениями по умолчанию
     */
    private AppConfig loadInitialConfig() {
        // Создаём конфиг со значениями по умолчанию (модель openrouter/free, temperature 0.7 и т.д.).
        AppConfig config = new AppConfig();

        // Если в корне проекта лежит локальный config.properties, аккуратно считываем его ключи.
        if (Files.isRegularFile(LOCAL_CONFIG_PATH)) {
            Properties props = new Properties();
            // try-with-resources гарантирует автоматическое закрытие файлового потока.
            try (InputStream in = Files.newInputStream(LOCAL_CONFIG_PATH)) {
                props.load(in);

                String apiKey = props.getProperty("api.key");
                if (apiKey != null && !apiKey.isBlank()) {
                    config.setApiKey(apiKey);
                }
                String defaultModel = props.getProperty("default.model");
                if (defaultModel != null && !defaultModel.isBlank()) {
                    config.setDefaultModel(defaultModel);
                }
                String systemPrompt = props.getProperty("system.prompt");
                if (systemPrompt != null) {
                    config.setSystemPrompt(systemPrompt);
                }
                String tempValue = props.getProperty("temperature");
                if (tempValue != null && !tempValue.isBlank()) {
                    try {
                        config.setTemperature(Double.parseDouble(tempValue.trim()));
                    } catch (NumberFormatException ignored) {
                        // При некорректном числе оставляем безопасное значение по умолчанию (0.7).
                    }
                }
                String dbUrl = props.getProperty("db.url");
                if (dbUrl != null && !dbUrl.isBlank()) {
                    config.setDbUrl(dbUrl);
                }
                String dbUser = props.getProperty("db.user");
                if (dbUser != null && !dbUser.isBlank()) {
                    config.setDbUser(dbUser);
                }
                String dbPassword = props.getProperty("db.password");
                if (dbPassword != null) {
                    config.setDbPassword(dbPassword);
                }
            } catch (IOException ignored) {
                // Если файл недоступен для чтения, продолжаем работу с настройками по умолчанию.
            }
        }

        // Если API-ключ не задан в файле, пробуем прочитать переменную окружения OPENROUTER_API_KEY.
        if (config.getApiKey().isBlank()) {
            String envApiKey = System.getenv("OPENROUTER_API_KEY");
            if (envApiKey != null && !envApiKey.isBlank()) {
                config.setApiKey(envApiKey);
            }
        }

        return config;
    }

    /**
     * Запасной метод {@code main}, позволяющий запустить {@link MainApp} напрямую из IDE,
     * если в конфигурации запуска указаны модули JavaFX.
     *
     * <p>Основной и рекомендуемой точкой входа остаётся {@link Launcher#main(String[])}.</p>
     *
     * @param args аргументы командной строки
     */
    public static void main(String[] args) {
        launch(args);
    }

    /**
     * Резервная потокобезопасная реализация {@link ChatRepository} в оперативной памяти (RAM).
     *
     * <p>Используется ИСКЛЮЧИТЕЛЬНО тогда, когда {@link DatabaseManager#testConnection()} вернул {@code false}
     * (например, MySQL-сервер выключен во время презентации). Повторяет поведение
     * {@link MySqlChatRepository} (генерация ID, валидация, каскадное удаление сообщений,
     * сортировка сессий от новых к старым и сообщений по хронологии), но данные живут только
     * до закрытия окна приложения.</p>
     */
    private static final class InMemoryFallbackRepository implements ChatRepository {

        /** Генератор уникальных идентификаторов для сессий (аналог AUTO_INCREMENT в MySQL). */
        private final AtomicInteger sessionIdSequence = new AtomicInteger(1);

        /** Генератор уникальных идентификаторов для сообщений (аналог AUTO_INCREMENT в MySQL). */
        private final AtomicInteger messageIdSequence = new AtomicInteger(1);

        /** Хранилище сессий: ключ — sessionId, значение — объект ChatSession. */
        private final Map<Integer, ChatSession> sessions = new LinkedHashMap<>();

        /** Хранилище сообщений: ключ — sessionId, значение — хронологический список сообщений. */
        private final Map<Integer, List<ChatMessage>> messagesBySession = new HashMap<>();

        /**
         * Создаёт новую сессию в оперативной памяти с автогенерируемым ID.
         *
         * @param title название чата
         * @param model идентификатор модели LLM
         * @return созданная сессия {@link ChatSession}
         * @throws DatabaseException если название пустое
         */
        @Override
        public synchronized ChatSession createSession(String title, String model) throws DatabaseException {
            // Повторяем базовую валидацию MySqlChatRepository: пустое название недопустимо.
            if (title == null || title.isBlank()) {
                throw new DatabaseException("Session title must not be null or blank.");
            }
            // Если модель не указана, подставляем значение по умолчанию из AppConfig.
            String effectiveModel = (model == null || model.isBlank())
                    ? AppConfig.DEFAULT_MODEL
                    : model.trim();

            // Получаем следующий уникальный ID и создаём объект доменной модели ChatSession.
            int id = sessionIdSequence.getAndIncrement();
            ChatSession session = new ChatSession(id, title.trim(), effectiveModel, LocalDateTime.now());

            // Сохраняем сессию и инициализируем для неё пустой список сообщений.
            sessions.put(id, session);
            messagesBySession.put(id, new ArrayList<>());
            return session;
        }

        /**
         * Возвращает все сохранённые в памяти сессии, отсортированные от новых к старым
         * (как {@code ORDER BY created_at DESC, id DESC} в {@link MySqlChatRepository}).
         *
         * @return список сессий
         */
        @Override
        public synchronized List<ChatSession> findAllSessions() {
            List<ChatSession> result = new ArrayList<>(sessions.values());
            result.sort(Comparator.comparing(ChatSession::getCreatedAt)
                    .thenComparingInt(ChatSession::getId)
                    .reversed());
            return result;
        }

        /**
         * Переименовывает существующую сессию по её ID.
         *
         * @param sessionId идентификатор сессии
         * @param newTitle  новое название
         * @throws DatabaseException если ID некорректен, название пустое или сессия не найдена
         */
        @Override
        public synchronized void renameSession(int sessionId, String newTitle) throws DatabaseException {
            if (sessionId <= 0) {
                throw new DatabaseException("sessionId must be a positive integer, got: " + sessionId);
            }
            if (newTitle == null || newTitle.isBlank()) {
                throw new DatabaseException("New session title must not be null or blank.");
            }
            ChatSession existing = sessions.get(sessionId);
            if (existing == null) {
                throw new DatabaseException("Chat session not found with id: " + sessionId);
            }
            existing.setTitle(newTitle.trim());
        }

        /**
         * Удаляет сессию и все её сообщения (эмулирует {@code ON DELETE CASCADE} из схемы MySQL).
         *
         * @param sessionId идентификатор удаляемой сессии
         * @throws DatabaseException если сессия не найдена
         */
        @Override
        public synchronized void deleteSession(int sessionId) throws DatabaseException {
            if (sessionId <= 0) {
                throw new DatabaseException("sessionId must be a positive integer, got: " + sessionId);
            }
            ChatSession removed = sessions.remove(sessionId);
            if (removed == null) {
                throw new DatabaseException("Chat session not found with id: " + sessionId);
            }
            // Каскадно удаляем все сообщения, привязанные к удалённой сессии.
            messagesBySession.remove(sessionId);
        }

        /**
         * Сохраняет сообщение в памяти и присваивает ему сгенерированный ID.
         *
         * @param message сохраняемое сообщение
         * @return новый экземпляр {@link ChatMessage} с присвоенным ID
         * @throws DatabaseException если данные сообщения некорректны или родительская сессия не найдена
         */
        @Override
        public synchronized ChatMessage saveMessage(ChatMessage message) throws DatabaseException {
            if (message == null) {
                throw new DatabaseException("Message must not be null.");
            }
            if (message.getSessionId() <= 0 || !sessions.containsKey(message.getSessionId())) {
                throw new DatabaseException("Parent chat session not found with id: " + message.getSessionId());
            }
            if (message.getRole() == null || message.getRole().isBlank()) {
                throw new DatabaseException("Message role must not be null or blank.");
            }
            if (message.getContent() == null || message.getContent().isBlank()) {
                throw new DatabaseException("Message content must not be null or blank.");
            }

            // Формируем сохранённую копию сообщения с новым ID и корректной меткой времени.
            int generatedId = messageIdSequence.getAndIncrement();
            LocalDateTime createdAt = message.getCreatedAt() != null
                    ? message.getCreatedAt()
                    : LocalDateTime.now();

            ChatMessage persisted = new ChatMessage(
                    generatedId,
                    message.getSessionId(),
                    message.getRole().trim(),
                    message.getContent(),
                    Math.max(0, message.getTokens()),
                    createdAt
            );

            // Добавляем сообщение в конец списка сессии (сохраняется хронологический порядок).
            messagesBySession
                    .computeIfAbsent(message.getSessionId(), ignored -> new ArrayList<>())
                    .add(persisted);
            return persisted;
        }

        /**
         * Возвращает копию списка сообщений указанной сессии в хронологическом порядке.
         *
         * @param sessionId идентификатор сессии
         * @return список сообщений (копия, чтобы внешние изменения не ломали внутреннее состояние)
         * @throws DatabaseException если ID некорректен
         */
        @Override
        public synchronized List<ChatMessage> findMessagesBySession(int sessionId) throws DatabaseException {
            if (sessionId <= 0) {
                throw new DatabaseException("sessionId must be a positive integer, got: " + sessionId);
            }
            List<ChatMessage> stored = messagesBySession.get(sessionId);
            return stored != null ? new ArrayList<>(stored) : new ArrayList<>();
        }
    }
}
