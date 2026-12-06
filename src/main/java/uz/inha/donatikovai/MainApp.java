package uz.inha.donatikovai;

import javafx.application.Application;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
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
import uz.inha.donatikovai.model.ModelInfo;
import uz.inha.donatikovai.service.ChatAnalyticsService;
import uz.inha.donatikovai.service.ChatService;
import uz.inha.donatikovai.service.ConfigService;
import uz.inha.donatikovai.service.MarkdownExporter;
import uz.inha.donatikovai.ui.ChatView;
import uz.inha.donatikovai.ui.Icons;
import uz.inha.donatikovai.ui.SettingsDialog;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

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
 *   <li><b>Роль 4 ({@code service}, {@code ui}, {@code resources/css}):</b>
 *       {@link ConfigService} для хранения настроек, {@link SettingsDialog} для BYOK-ключа и параметров генерации,
 *       {@link MarkdownExporter} для экспорта чатов, {@link ChatAnalyticsService} для Stream-аналитики и поиска,
 *       а также таблица стилей {@code /css/styles.css}.</li>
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

    /** Форматы времени для отображения сообщений в окне аналитики и поиска (Stats). */
    private static final DateTimeFormatter STATS_TIME_ONLY = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter STATS_MONTH_DAY_TIME = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter STATS_FULL_DATE_TIME = DateTimeFormatter.ofPattern("MMM d, yyyy, HH:mm", Locale.ENGLISH);

    /**
     * Главный метод жизненного цикла JavaFX, вызываемый платформой на потоке
     * JavaFX Application Thread (FXAT) после запуска из {@link Launcher#main(String[])}.
     *
     * @param primaryStage главное окно приложения, созданное средой JavaFX
     */
    @Override
    public void start(Stage primaryStage) {
        Icons.ensureFontsLoaded();
        // Шаг 1. Создаём сервисы Роли 4 (пакет service):
        // - ConfigService отвечает за чтение и запись локального config.properties;
        // - MarkdownExporter отвечает за экспорт активной переписки в .md / .txt через FileChooser;
        // - ChatAnalyticsService отвечает за подсчёт метрик, фильтр бесплатных моделей и поиск по сообщениям (Java Streams).
        ConfigService configService = new ConfigService();
        MarkdownExporter markdownExporter = new MarkdownExporter();
        ChatAnalyticsService analyticsService = new ChatAnalyticsService();

        // Загружаем стартовую конфигурацию (модель AppConfig из пакета model, Роль 1) через ConfigService (Роль 4).
        // Если BYOK-ключ в config.properties пуст, дополнительно проверяем переменную окружения OPENROUTER_API_KEY.
        AppConfig config = loadInitialConfig(configService);

        // Шаг 2. Получаем единственный экземпляр Singleton DatabaseManager (пакет db, Роль 3).
        // При первом обращении DatabaseManager сам пытается прочитать db.url/db.user/db.password
        // из локального config.properties, если он существует.
        DatabaseManager dbManager = DatabaseManager.getInstance();

        // Синхронизируем параметры БД между ConfigService (Роль 4), AppConfig (Роль 1) и DatabaseManager (Роль 3):
        // если файл config.properties существует, передаём загруженный AppConfig в DatabaseManager.configure(...).
        if (Files.isRegularFile(configService.getConfigPath())) {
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

        // Шаг 7. Подключаем модули Роли 4 (SettingsDialog, MarkdownExporter, ChatAnalyticsService)
        // к хукам ChatView (setOnSettings, setOnExport, setOnStats) — чистая интеграция в Composition Root.
        wireRole4Integrations(primaryStage, rootView, chatService, dbManager, configService, markdownExporter, analyticsService);

        // Шаг 8. Оборачиваем корневой контейнер ChatView в JavaFX Scene с заданными размерами.
        Scene scene = new Scene(rootView, DEFAULT_WIDTH, DEFAULT_HEIGHT);

        // Шаг 9. Подключаем CSS-стили Роли 4 (/css/styles.css) к главной сцене приложения.
        applyStylesheet(scene);

        // Шаг 10. Настраиваем главное окно (Stage) и отображаем его пользователю.
        primaryStage.setTitle(WINDOW_TITLE);
        primaryStage.setMinWidth(MIN_WIDTH);
        primaryStage.setMinHeight(MIN_HEIGHT);
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    /**
     * Загружает стартовую конфигурацию {@link AppConfig} (Роль 1) через {@link ConfigService} (Роль 4)
     * с резервным чтением переменной окружения {@code OPENROUTER_API_KEY}, если ключ в файле пуст.
     *
     * @param configService сервис загрузки/сохранения {@code config.properties} (Роль 4)
     * @return заполненный объект {@link AppConfig} с безопасными значениями по умолчанию
     */
    private AppConfig loadInitialConfig(ConfigService configService) {
        // Делегируем чтение config.properties сервису ConfigService (Роль 4):
        // он безопасно подставляет значения по умолчанию при отсутствии файла или отдельных ключей.
        AppConfig config = configService.load();

        // Если BYOK API-ключ не задан в config.properties, пробуем прочитать переменную окружения OPENROUTER_API_KEY
        // (удобно для CI, терминала и демонстрации без ручного ввода ключа).
        if (config.getApiKey() == null || config.getApiKey().isBlank()) {
            String envApiKey = System.getenv("OPENROUTER_API_KEY");
            if (envApiKey != null && !envApiKey.isBlank()) {
                config.setApiKey(envApiKey);
            }
        }

        return config;
    }

    /**
     * Связывает кнопки верхней панели {@link ChatView} (Роль 2) с реальными компонентами Роли 4:
     * {@link SettingsDialog}, {@link MarkdownExporter} и {@link ChatAnalyticsService}.
     *
     * @param primaryStage     главное окно-владелец для модальных диалогов и {@code FileChooser}
     * @param chatView         главный UI-экран чата (Роль 2)
     * @param chatService      сервисный слой чата (Роль 2)
     * @param dbManager        Singleton-менеджер подключений MySQL (Роль 3)
     * @param configService    сервис сохранения конфигурации (Роль 4)
     * @param markdownExporter экспортёр чатов в Markdown/текст (Роль 4)
     * @param analyticsService сервис аналитики и поиска на Java Streams (Роль 4)
     */
    private void wireRole4Integrations(
            Stage primaryStage,
            ChatView chatView,
            ChatService chatService,
            DatabaseManager dbManager,
            ConfigService configService,
            MarkdownExporter markdownExporter,
            ChatAnalyticsService analyticsService) {

        // --- Интеграция 1: Кнопка Settings -> SettingsDialog (ui, Роль 4) + ConfigService (service, Роль 4) ---
        chatView.setOnSettings(() -> handleOpenSettings(primaryStage, chatView, chatService, dbManager, configService));

        // --- Интеграция 2: Кнопка Export -> MarkdownExporter (service, Роль 4) + JavaFX FileChooser ---
        chatView.setOnExport(() -> handleExportChat(primaryStage, chatView, markdownExporter));

        // --- Интеграция 3: Кнопка Stats -> Окно аналитики на базе ChatAnalyticsService (service, Роль 4) ---
        chatView.setOnStats(() -> showStatsDialog(primaryStage, chatView, analyticsService));
    }

    /**
     * Открывает модальный {@link SettingsDialog} (Роль 4), сохраняет настройки через {@link ConfigService},
     * обновляет {@link ChatService} (Роль 2), синхронизирует {@link DatabaseManager} (Роль 3)
     * при изменении параметров БД и обновляет список моделей со статус-баром в {@link ChatView}.
     */
    private void handleOpenSettings(
            Stage primaryStage,
            ChatView chatView,
            ChatService chatService,
            DatabaseManager dbManager,
            ConfigService configService) {
        // Открываем модальный SettingsDialog (Роль 4), передавая primaryStage как владельца (для наследования dark-theme),
        // configService (внутри handleSave() диалог сам вызывает configService.save(...) на диск)
        // и текущий LlmProvider из chatService (для асинхронной проверки ключа кнопкой Verify Key).
        Optional<AppConfig> updatedOpt = SettingsDialog.show(primaryStage, configService, chatService.getProvider());
        if (updatedOpt.isEmpty()) {
            // Пользователь закрыл окно или нажал Cancel — ничего не меняем.
            return;
        }

        // Получаем сохранённый объект AppConfig (модель Роли 1), уже записанный в config.properties.
        AppConfig updatedConfig = updatedOpt.get();

        // Передаём обновлённый конфиг в ChatService (Роль 2): он атомарно пересоздаст LlmProvider
        // через ProviderFactory (Роль 1), чтобы новый API-ключ, модель, температура и systemPrompt заработали сразу.
        chatService.updateConfig(updatedConfig);

        // Проверяем, изменились ли параметры подключения к MySQL (URL или пользователь), и при необходимости
        // синхронизируем Singleton DatabaseManager (Роль 3), чтобы следующие JDBC-запросы использовали актуальные данные.
        boolean dbSettingsChanged = !Objects.equals(updatedConfig.getDbUrl(), dbManager.getUrl())
                || !Objects.equals(updatedConfig.getDbUser(), dbManager.getUser());
        if (dbSettingsChanged) {
            dbManager.configure(updatedConfig);
        }

        // Обновляем статус-бар и перезагружаем список моделей от обновлённого провайдера.
        chatView.updateStatusBar("Settings saved");
        chatView.refreshModels();
    }

    /**
     * Экспортирует текущую сессию и её сообщения в Markdown ({@code .md}) или текст ({@code .txt})
     * с помощью {@link MarkdownExporter#exportWithDialog} (Роль 4) и JavaFX {@code FileChooser}.
     */
    private void handleExportChat(Stage primaryStage, ChatView chatView, MarkdownExporter markdownExporter) {
        // Считываем активную сессию (model.ChatSession) и снимок сообщений (model.ChatMessage) из ChatView (Роль 2).
        ChatSession session = chatView.getCurrentSession();
        List<ChatMessage> messages = chatView.getCurrentMessages();

        // Корректно обрабатываем случай, когда чат ещё не выбран или в нём пока нет ни одного сообщения.
        if (session == null || messages.isEmpty()) {
            Alert info = new Alert(Alert.AlertType.INFORMATION);
            info.initOwner(primaryStage);
            info.setTitle("Export Chat");
            info.setHeaderText(session == null ? "No Active Conversation" : "Conversation Is Empty");
            info.setContentText(session == null
                    ? "Create or select a chat session before exporting to Markdown."
                    : "Send at least one message in \"" + session.getTitle() + "\" before exporting.");
            info.showAndWait();
            return;
        }

        try {
            // Открываем системный диалог сохранения файла (FileChooser) через MarkdownExporter (Роль 4).
            Optional<Path> exportedPath = markdownExporter.exportWithDialog(primaryStage, session, messages);
            if (exportedPath.isPresent()) {
                Path target = exportedPath.get();
                // Обновляем нижнюю строку статуса в ChatView и показываем пользователю подтверждение с путём файла.
                chatView.updateStatusBar("Exported to " + target.getFileName());

                Alert success = new Alert(Alert.AlertType.INFORMATION);
                success.initOwner(primaryStage);
                success.setTitle("Export Complete");
                success.setHeaderText("Conversation exported successfully");
                success.setContentText("Saved to:\n" + target.toAbsolutePath());
                success.showAndWait();
            }
        } catch (IOException ex) {
            // При ошибке записи на диск используем централизованный обработчик ошибок ChatView.
            chatView.showError("Export Failed", ex);
        }
    }

    /**
     * Открывает модальное окно аналитики и поиска (Stats), использующее {@link ChatAnalyticsService} (Роль 4)
     * на базе Java Streams API и оформленное с помощью {@code /css/styles.css} (Роль 4).
     *
     * <p>Показывает: общее число сообщений, сумму токенов, распределение сообщений по ролям,
     * количество бесплатных моделей ({@code :free}) и интерактивный живой поиск по ключевому слову
     * среди сообщений текущего чата.</p>
     */
    private void showStatsDialog(Stage owner, ChatView chatView, ChatAnalyticsService analyticsService) {
        // Получаем снимки текущей сессии, сообщений и загруженных моделей из ChatView (Роль 2).
        ChatSession session = chatView.getCurrentSession();
        List<ChatMessage> messages = chatView.getCurrentMessages();
        List<ModelInfo> loadedModels = chatView.getLoadedModels();

        // Вычисляем сводные метрики переписки одним вызовом ChatAnalyticsService.computeMetrics(...) (Роль 4):
        // внутри работают Java Streams: count(), mapToInt(ChatMessage::getTokens).sum(), Collectors.groupingBy(...).
        ChatAnalyticsService.ConversationMetrics metrics = analyticsService.computeMetrics(messages);
        // Фильтруем бесплатные модели OpenRouter (:free и openrouter/free) через ChatAnalyticsService.filterFreeModels(...).
        List<ModelInfo> freeModels = analyticsService.filterFreeModels(loadedModels);

        // Создаём модальное окно Stage, привязанное к главному окну owner.
        Stage statsStage = new Stage();
        statsStage.initModality(Modality.APPLICATION_MODAL);
        statsStage.initOwner(owner);
        statsStage.setTitle("Chat Analytics & Search — DonatikovAI");
        statsStage.setMinWidth(540);
        statsStage.setMinHeight(500);

        // Корневой контейнер с CSS-классом .settings-root из styles.css (Роль 4).
        VBox root = new VBox(14);
        root.getStyleClass().add("settings-root");
        // Наследуем тёмную тему от ChatView, чтобы окно Stats визуально совпадало с главным экраном и SettingsDialog.
        if (chatView.isDarkTheme()) {
            root.getStyleClass().add("dark-theme");
        }

        // --- Заголовок окна ---
        Label titleLabel = new Label("Chat Analytics & Search");
        titleLabel.getStyleClass().add("settings-title");
        String subtitleText = session != null
                ? "Active session: \"" + session.getTitle() + "\" (" + session.getModel() + ")"
                : "No active session selected — showing global model stats.";
        Label subtitleLabel = new Label(subtitleText);
        subtitleLabel.getStyleClass().add("settings-subtitle");
        subtitleLabel.setWrapText(true);
        VBox headerBox = new VBox(4, titleLabel, subtitleLabel);
        headerBox.getStyleClass().add("settings-header");

        // --- Карточка 1: Сводные метрики из ChatAnalyticsService (Роль 4) ---
        GridPane metricsGrid = new GridPane();
        metricsGrid.getStyleClass().add("settings-grid");
        ColumnConstraints keyCol = new ColumnConstraints();
        keyCol.setMinWidth(165);
        ColumnConstraints valCol = new ColumnConstraints();
        valCol.setHgrow(Priority.ALWAYS);
        metricsGrid.getColumnConstraints().addAll(keyCol, valCol);

        // Форматируем распределение сообщений по ролям (например, "user: 3 · assistant: 3").
        String roleBreakdown = metrics.messagesByRole().isEmpty()
                ? "No messages yet"
                : metrics.messagesByRole().entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue())
                .collect(Collectors.joining("  ·  "));

        // Строка статистики по бесплатным моделям (:free).
        String freeModelsSummary = freeModels.size() + " free / " + loadedModels.size() + " loaded";

        addMetricRow(metricsGrid, 0, "Total Messages", String.valueOf(metrics.totalMessages()));
        addMetricRow(metricsGrid, 1, "Total Tokens", String.valueOf(metrics.totalTokens()));
        addMetricRow(metricsGrid, 2, "Messages by Role", roleBreakdown);
        addMetricRow(metricsGrid, 3, "Free Models (:free)", freeModelsSummary);

        VBox metricsCard = new VBox(metricsGrid);
        metricsCard.getStyleClass().add("settings-card");

        // --- Карточка 2: Интерактивный поиск по сообщениям через ChatAnalyticsService.searchMessages(...) ---
        Label searchHeader = new Label("Search Current Chat Messages");
        searchHeader.getStyleClass().add("field-label");

        TextField searchField = new TextField();
        searchField.setPromptText("Type a keyword to filter messages (case-insensitive)...");

        Label matchCountLabel = new Label();
        matchCountLabel.getStyleClass().add("field-hint");

        // Список найденных сообщений ListView<ChatMessage> с аккуратной кастомной ячейкой.
        ListView<ChatMessage> resultsListView = new ListView<>();
        resultsListView.getStyleClass().addAll("sidebar-list", "analytics-results-list");
        resultsListView.setPrefHeight(210);
        VBox.setVgrow(resultsListView, Priority.ALWAYS);

        Label emptySearchPlaceholder = new Label(messages.isEmpty()
                ? "No messages in this conversation yet."
                : "No messages match your search query.");
        emptySearchPlaceholder.getStyleClass().add("field-hint");
        resultsListView.setPlaceholder(emptySearchPlaceholder);

        // Фабрика ячеек: разнесённый заголовок (кто слева, дата и токены справа) + текст сообщения ниже.
        resultsListView.setCellFactory(listView -> new ListCell<>() {
            private final Label roleLabel = new Label();
            private final Region headerSpacer = new Region();
            private final Label timeLabel = new Label();
            private final Label tokensLabel = new Label();
            private final HBox headerRow = new HBox(12, roleLabel, headerSpacer, timeLabel, tokensLabel);
            private final Label content = new Label();
            private final VBox box = new VBox(4, headerRow, content);

            {
                roleLabel.getStyleClass().add("analytics-result-role");
                timeLabel.getStyleClass().add("analytics-result-time");
                tokensLabel.getStyleClass().add("analytics-result-tokens");
                HBox.setHgrow(headerSpacer, Priority.ALWAYS);
                headerRow.setAlignment(Pos.BASELINE_LEFT);

                content.getStyleClass().add("analytics-result-content");
                content.setWrapText(true);
                content.maxWidthProperty().bind(listView.widthProperty().subtract(42));

                box.setPadding(new Insets(5, 4, 5, 4));
                box.prefWidthProperty().bind(listView.widthProperty().subtract(32));
            }

            @Override
            protected void updateItem(ChatMessage item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    String rawRole = item.getRole() != null ? item.getRole().trim().toLowerCase(Locale.ROOT) : "";
                    roleLabel.setText(formatStatsRole(rawRole));
                    roleLabel.getStyleClass().remove("analytics-result-role-user");
                    if ("user".equals(rawRole)) {
                        roleLabel.getStyleClass().add("analytics-result-role-user");
                    }

                    String formattedTime = formatStatsTimestamp(item.getCreatedAt());
                    timeLabel.setText(formattedTime);
                    timeLabel.setVisible(!formattedTime.isEmpty());
                    timeLabel.setManaged(!formattedTime.isEmpty());

                    tokensLabel.setText(item.getTokens() + " tok");
                    content.setText(item.getContent() != null ? item.getContent() : "");

                    setText(null);
                    setGraphic(box);
                }
            }
        });

        // Вспомогательная лямбда обновляет список результатов при каждом изменении текста в searchField,
        // вызывая Stream-метод ChatAnalyticsService.searchMessages(messages, query) (Роль 4).
        Runnable applySearch = () -> {
            List<ChatMessage> matched = analyticsService.searchMessages(messages, searchField.getText());
            resultsListView.setItems(FXCollections.observableArrayList(matched));
            matchCountLabel.setText("Showing " + matched.size() + " of " + messages.size() + " messages");
        };
        searchField.textProperty().addListener((obs, oldVal, newVal) -> applySearch.run());
        applySearch.run();

        VBox searchCard = new VBox(8, searchHeader, searchField, matchCountLabel, resultsListView);
        searchCard.getStyleClass().add("settings-card");
        VBox.setVgrow(searchCard, Priority.ALWAYS);

        // --- Нижняя панель с кнопкой закрытия ---
        Button closeButton = new Button("Close");
        closeButton.getStyleClass().add("primary-button");
        closeButton.setDefaultButton(true);
        closeButton.setCancelButton(true);
        closeButton.setOnAction(event -> statsStage.close());

        HBox footer = new HBox(closeButton);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.getStyleClass().add("settings-footer");

        root.getChildren().addAll(headerBox, metricsCard, searchCard, footer);

        // Собираем сцену окна аналитики, подключаем общий /css/styles.css и показываем модально.
        Scene statsScene = new Scene(root, 600, 560);
        applyStylesheet(statsScene);
        statsStage.setScene(statsScene);
        statsStage.showAndWait();
    }

    /**
     * Форматирует роль сообщения в человекочитаемую подпись для списка поиска в аналитике.
     */
    private static String formatStatsRole(String normalizedRole) {
        return switch (normalizedRole) {
            case "user" -> "You";
            case "assistant" -> "Assistant";
            case "system" -> "System";
            default -> normalizedRole.isEmpty()
                    ? "Unknown"
                    : Character.toUpperCase(normalizedRole.charAt(0)) + normalizedRole.substring(1);
        };
    }

    /**
     * Форматирует дату и время сообщения в компактный человекочитаемый вид без сырого ISO.
     */
    private static String formatStatsTimestamp(LocalDateTime createdAt) {
        if (createdAt == null) {
            return "";
        }
        LocalDate messageDate = createdAt.toLocalDate();
        LocalDate today = LocalDate.now();
        if (messageDate.equals(today)) {
            return "Today, " + STATS_TIME_ONLY.format(createdAt);
        }
        if (messageDate.equals(today.minusDays(1))) {
            return "Yesterday, " + STATS_TIME_ONLY.format(createdAt);
        }
        if (messageDate.getYear() == today.getYear()) {
            return STATS_MONTH_DAY_TIME.format(createdAt);
        }
        return STATS_FULL_DATE_TIME.format(createdAt);
    }

    /**
     * Добавляет одну пару «подпись — значение» в таблицу метрик {@link GridPane} окна аналитики.
     */
    private static void addMetricRow(GridPane grid, int rowIndex, String labelText, String valueText) {
        Label keyLabel = new Label(labelText);
        keyLabel.getStyleClass().add("field-label");

        Label valueLabel = new Label(valueText);
        valueLabel.getStyleClass().add("field-hint");
        valueLabel.setWrapText(true);

        grid.add(keyLabel, 0, rowIndex);
        grid.add(valueLabel, 1, rowIndex);
    }

    /**
     * Подключает таблицу стилей Роли 4 ({@code /css/styles.css}) к указанной {@link Scene},
     * безопасно проверяя наличие ресурса в classpath.
     *
     * @param scene сцена JavaFX (главного окна или модального диалога)
     */
    private void applyStylesheet(Scene scene) {
        URL cssUrl = getClass().getResource(STYLESHEET_PATH);
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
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
