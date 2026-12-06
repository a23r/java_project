package uz.inha.donatikovai.ui;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.util.StringConverter;
import uz.inha.donatikovai.exception.ApiAuthException;
import uz.inha.donatikovai.exception.ApiTimeoutException;
import uz.inha.donatikovai.exception.DatabaseException;
import uz.inha.donatikovai.exception.DonatikovException;
import uz.inha.donatikovai.exception.InsufficientCreditsException;
import uz.inha.donatikovai.exception.RateLimitException;
import uz.inha.donatikovai.exception.UpstreamProviderException;
import uz.inha.donatikovai.model.AppConfig;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatSession;
import uz.inha.donatikovai.model.ModelInfo;
import uz.inha.donatikovai.service.ChatService;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Главный экран чата DonatikovAI, построенный на контейнере JavaFX {@link BorderPane}.
 *
 * <p>Архитектура компоновки (4 зоны {@link BorderPane}):</p>
 * <ul>
 *   <li><b>Top (Верхняя панель инструментов):</b> выбор модели ({@link ComboBox}), фильтр
 *       бесплатных моделей {@code Free only (:free)} через {@link ModelInfo#isFree()},
 *       переключатель режима {@code Mock / Live}, а также кнопки расширения для Роли 4
 *       ({@code Export}, {@code Stats}, {@code Settings}).</li>
 *   <li><b>Left (Боковая панель чатов):</b> кнопка {@code + New Chat}, список сессий
 *       {@link ListView} с кастомной фабрикой ячеек (заголовок + модель), кнопки
 *       {@code Rename} ({@link TextInputDialog}) и {@code Delete} ({@link Alert.AlertType#CONFIRMATION}).</li>
 *   <li><b>Center (Область переписки):</b> опциональный баннер о резервном режиме БД и
 *       {@link ScrollPane} с {@link VBox} из визуальных пузырей сообщений (user справа,
 *       assistant слева) с автопрокруткой вниз.</li>
 *   <li><b>Bottom (Панель ввода и статуса):</b> многострочное поле {@link TextArea}
 *       (Enter отправляет, Shift+Enter переносит строку), кнопка {@code Send} (блокируется на время
 *       стриминга) и строка статуса (режим, состояние стриминга, статус БД).</li>
 * </ul>
 *
 * <p><b>Взаимодействие с многопоточностью:</b> {@code ChatView} никогда не вызывает JDBC или HTTP
 * напрямую на потоке JavaFX Application Thread (FXAT). Все операции делегируются в {@link ChatService},
 * который выполняет блокирующую работу в фоновом потоке и возвращает колбэки ({@code onSuccess},
 * {@code onToken}, {@code onError}) строго обратно на FXAT через {@link Platform#runLater(Runnable)}.</p>
 */
public class ChatView extends BorderPane {

    /** Формат времени для отображения рядом с ролью в пузырях сообщений (часы:минуты). */
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");

    /** Максимальная длина автоматически генерируемого заголовка чата из первого сообщения. */
    private static final int AUTO_TITLE_MAX_LENGTH = 36;

    /** Сервисный слой (Роль 2), связывающий UI с БД (Роль 3) и LLM-провайдерами (Роль 1). */
    private final ChatService chatService;

    /** Текст текущего статуса подключения к базе данных (MySQL или In-Memory fallback). */
    private final String dbStatusText;

    /** Флаг показа предупреждающего баннера, если приложение запущено без MySQL. */
    private final boolean showDbFallbackBanner;

    /** Наблюдаемый список сессий, напрямую привязанный к {@link ListView}. */
    private final ObservableList<ChatSession> sessionItems = FXCollections.observableArrayList();

    /** Полный список моделей, загруженных с текущего провайдера (до применения фильтра :free). */
    private final List<ModelInfo> allLoadedModels = new ArrayList<>();

    /** Текущие сообщения открытого чата (удобно передавать в модули Export/Stats Роли 4). */
    private final List<ChatMessage> currentMessages = new ArrayList<>();

    // --- Элементы левой панели (Sidebar) ---
    private Button newChatButton;
    private ListView<ChatSession> sessionListView;
    private Button renameButton;
    private Button deleteButton;

    // --- Элементы верхней панели (Top Toolbar) ---
    private ComboBox<ModelInfo> modelComboBox;
    private CheckBox freeOnlyCheckBox;
    private ToggleButton modeToggleButton;
    private Button exportButton;
    private Button statsButton;
    private Button settingsButton;

    // --- Элементы центральной области (Chat Area) ---
    private ScrollPane chatScrollPane;
    private VBox messagesContainer;

    // --- Элементы нижней панели (Input + Status) ---
    private TextArea messageInput;
    private Button sendButton;
    private Label statusLabel;

    // --- Обработчики-расширения для Роли 4 (Export, Stats, Settings) ---
    private Runnable onExportHandler;
    private Runnable onStatsHandler;
    private Runnable onSettingsHandler;

    // --- Внутреннее состояние экрана ---
    private ChatSession currentSession;
    private boolean streaming;
    private boolean suppressSelectionListener;
    private HBox activeStreamingRow;
    private VBox activeStreamingContentBox;
    private StringBuilder activeStreamingBuffer;
    private Label activeStreamingMetaLabel;
    private boolean activeStreamingHasTokens;

    /**
     * Создаёт {@link ChatView} со стандартным статусом БД.
     *
     * @param chatService сервисный слой для работы с сессиями, БД и LLM
     */
    public ChatView(ChatService chatService) {
        this(chatService, "DB: Connected", false);
    }

    /**
     * Создаёт {@link ChatView} с указанной строкой статуса БД (без предупреждающего баннера).
     *
     * @param chatService  сервисный слой
     * @param dbStatusText строка статуса БД для нижней панели
     */
    public ChatView(ChatService chatService, String dbStatusText) {
        this(chatService, dbStatusText, false);
    }

    /**
     * Полный конструктор {@link ChatView}, вызываемый из {@link uz.inha.donatikovai.MainApp#start(javafx.stage.Stage)}.
     *
     * @param chatService          сервисный слой {@link ChatService}
     * @param dbStatusText         текст статуса базы данных (например, {@code "DB: MySQL connected"})
     * @param showDbFallbackBanner {@code true}, если MySQL недоступен и нужно показать предупреждающий баннер
     */
    public ChatView(ChatService chatService, String dbStatusText, boolean showDbFallbackBanner) {
        // Проверяем, что обязательная зависимость ChatService передана (принцип fail-fast).
        this.chatService = Objects.requireNonNull(chatService, "ChatService must not be null");
        this.dbStatusText = (dbStatusText != null && !dbStatusText.isBlank()) ? dbStatusText : "DB: Ready";
        this.showDbFallbackBanner = showDbFallbackBanner;

        // Назначаем CSS-классы из таблицы стилей Роли 4 (resources/css/styles.css):
        // "app-root" задаёт фон через токен -app-bg, "dark-theme" включает палитру Apple Dark Mode
        // (а также автоматически наследуется модальным окном SettingsDialog через isOwnerDarkTheme),
        // а "chat-root" оставляем как семантический маркер главного экрана Роли 2.
        getStyleClass().addAll("app-root", "chat-root", "dark-theme");

        // Настраиваем обработчики по умолчанию для кнопок Роли 4 (Export, Stats, Settings).
        // Когда Роль 4 подключит свои классы, она заменит их через setOnExport/setOnStats/setOnSettings.
        this.onExportHandler = () -> showIntegrationInfo(
                "Export Chat (Role 4)",
                "Markdown export hook is ready.",
                "Attach Role 4's MarkdownExporter via ChatView.setOnExport(Runnable) to export the active chat to .md."
        );
        this.onStatsHandler = () -> showIntegrationInfo(
                "Chat Analytics & Stats (Role 4)",
                "Analytics hook is ready.",
                "Attach Role 4's ChatAnalyticsService via ChatView.setOnStats(Runnable) to inspect token stats and search."
        );
        this.onSettingsHandler = () -> showIntegrationInfo(
                "Settings & BYOK Key (Role 4)",
                "Settings dialog hook is ready.",
                "Attach Role 4's SettingsDialog via ChatView.setOnSettings(Runnable) to edit API key, prompt, and temperature."
        );

        // Собираем все 4 зоны BorderPane в отдельные вспомогательные методы для чистоты кода.
        setTop(buildTopBar());
        setLeft(buildLeftSidebar());
        setCenter(buildCenterChatArea());
        setBottom(buildBottomInputArea());

        // Обновляем начальное состояние кнопок (Rename/Delete отключены, пока не выбрана сессия) и статус.
        updateActionButtonsState();
        updateStatusBar("Ready");

        // Запускаем асинхронную загрузку списка моделей и сохранённых сессий через ChatService.
        // Вызовы не блокируют старт окна: данные придут в UI позже через Platform.runLater(...).
        refreshModels();
        refreshSessions();
    }

    // =========================================================================
    // ПОСТРОЕНИЕ 4 ЗОН BORDERPANE (Top, Left, Center, Bottom)
    // =========================================================================

    /**
     * Строит верхнюю панель инструментов (Top):
     * бренд, селектор модели, фильтр {@code Free only (:free)}, переключатель {@code Mock / Live},
     * и кнопки расширения для Роли 4 ({@code Export}, {@code Stats}, {@code Settings}).
     *
     * @return настроенный контейнер {@link HBox} для верхней зоны {@link BorderPane}
     */
    private HBox buildTopBar() {
        HBox topBar = new HBox(10);
        topBar.setAlignment(Pos.CENTER_LEFT);
        // Подключаем класс "top-toolbar" из styles.css (Роль 4), который задаёт фон -app-surface,
        // нижнюю границу -app-border и отступы без конфликтующих inline-стилей.
        topBar.getStyleClass().addAll("top-toolbar", "top-bar");

        // Название приложения в левой части верхней панели; наследует цвет текста -app-text-primary из CSS.
        Label brandLabel = new Label("DonatikovAI");
        brandLabel.getStyleClass().addAll("brand-title", "field-label");
        brandLabel.setStyle("-fx-font-size: 16px;");

        // Подпись перед выпадающим списком моделей; класс "field-hint" из styles.css задаёт вторичный цвет текста.
        Label modelLabel = new Label("Model:");
        modelLabel.getStyleClass().add("field-hint");

        // Выпадающий список моделей (ComboBox<ModelInfo>), заполняемый из LlmProvider.fetchModels() (Роль 1).
        // Внешний вид (.combo-box, .combo-box-popup) полностью управляется styles.css (Роль 4).
        modelComboBox = new ComboBox<>();
        modelComboBox.setPrefWidth(260);
        modelComboBox.setPromptText("Loading models...");
        modelComboBox.getStyleClass().add("model-selector");
        // StringConverter отвечает за текстовое представление ModelInfo в ComboBox.
        modelComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(ModelInfo model) {
                return model != null ? model.toString() : "";
            }

            @Override
            public ModelInfo fromString(String string) {
                return null;
            }
        });
        // Кастомная фабрика ячеек выпадающего списка: показывает имя модели + её технический id.
        modelComboBox.setCellFactory(listView -> new ListCell<>() {
            @Override
            protected void updateItem(ModelInfo item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.toString() + " (" + item.getId() + ")");
                }
            }
        });

        // Чекбокс фильтрации бесплатных моделей: при переключении применяет предикат ModelInfo::isFree.
        // Стилизация (.check-box) берётся из styles.css (Роль 4) без inline-переопределения.
        freeOnlyCheckBox = new CheckBox("Free only (:free)");
        freeOnlyCheckBox.getStyleClass().add("free-filter-checkbox");
        // Лямбда-обработчик мгновенно перефильтровывает уже загруженный список моделей без лишнего HTTP-запроса.
        freeOnlyCheckBox.setOnAction(event -> applyModelFilter());

        // Переключатель режима Mock (офлайн-страховка) / Live (OpenRouter API).
        // selected == true означает offlineMode (MockProvider), selected == false означает Live (OpenRouterProvider).
        modeToggleButton = new ToggleButton();
        modeToggleButton.getStyleClass().add("mode-toggle");
        modeToggleButton.setSelected(chatService.isOfflineMode());
        updateModeToggleAppearance();
        // При нажатии вызываем chatService.setOfflineMode(...), который через ProviderFactory пересоздаёт LlmProvider,
        // а затем перезагружаем список моделей для нового провайдера.
        modeToggleButton.setOnAction(event -> handleModeToggle());

        // Гибкая распорка (Region), прижимающая кнопки Роли 4 к правому краю верхней панели.
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Кнопки-хуки для интеграции модулей Роли 4 (Export, Stats, Settings).
        exportButton = createToolbarButton("Export");
        exportButton.setOnAction(event -> {
            if (onExportHandler != null) {
                onExportHandler.run();
            }
        });

        statsButton = createToolbarButton("Stats");
        statsButton.setOnAction(event -> {
            if (onStatsHandler != null) {
                onStatsHandler.run();
            }
        });

        settingsButton = createToolbarButton("Settings");
        settingsButton.setOnAction(event -> {
            if (onSettingsHandler != null) {
                onSettingsHandler.run();
            }
        });

        topBar.getChildren().addAll(
                brandLabel,
                modelLabel,
                modelComboBox,
                freeOnlyCheckBox,
                modeToggleButton,
                spacer,
                exportButton,
                statsButton,
                settingsButton
        );
        return topBar;
    }

    /**
     * Строит левую боковую панель (Left Sidebar):
     * кнопка {@code + New Chat}, список сессий {@link ListView} с кастомными ячейками,
     * а также кнопки {@code Rename} и {@code Delete}.
     *
     * @return настроенный контейнер {@link VBox} для левой зоны {@link BorderPane}
     */
    private VBox buildLeftSidebar() {
        VBox sidebar = new VBox(10);
        sidebar.setPrefWidth(265);
        // Класс "sidebar" из styles.css (Роль 4) задаёт фон -app-sidebar-bg, правую границу и внутренние отступы.
        sidebar.getStyleClass().add("sidebar");

        // Заголовок боковой панели; класс "sidebar-title" из styles.css оформляет заголовок секции сайдбара.
        Label chatsHeader = new Label("Conversations");
        chatsHeader.getStyleClass().add("sidebar-title");

        // Кнопка создания нового чата на всю ширину сайдбара; класс "new-chat-button" из styles.css
        // применяет акцентный синий стиль Apple (-app-accent) с состояниями :hover, :pressed и :focused.
        newChatButton = new Button("+ New Chat");
        newChatButton.setMaxWidth(Double.MAX_VALUE);
        newChatButton.getStyleClass().add("new-chat-button");
        newChatButton.setOnAction(event -> handleNewChat());

        // Список сессий ListView<ChatSession>, связанный с ObservableList sessionItems.
        // Класс "sidebar-list" из styles.css задаёт прозрачный фон и закруглённое выделение ячеек.
        sessionListView = new ListView<>(sessionItems);
        sessionListView.getStyleClass().addAll("sidebar-list", "session-list");
        sessionListView.setPlaceholder(createMutedLabel("No chats yet.\nClick '+ New Chat' to start."));
        // Растягиваем список сессий по всей доступной высоте сайдбара.
        VBox.setVgrow(sessionListView, Priority.ALWAYS);

        // Кастомная фабрика ячеек (CellFactory): в каждой строке отображаем заголовок чата
        // жирным шрифтом и название модели чуть мельче под ним, опираясь на CSS-классы styles.css.
        sessionListView.setCellFactory(listView -> new ListCell<>() {
            private final Label titleLabel = new Label();
            private final Label modelSubLabel = new Label();
            private final VBox cellBox = new VBox(2, titleLabel, modelSubLabel);

            {
                cellBox.setPadding(new Insets(4, 6, 4, 6));
                titleLabel.getStyleClass().add("field-label");
                modelSubLabel.getStyleClass().add("field-hint");
            }

            @Override
            protected void updateItem(ChatSession session, boolean empty) {
                super.updateItem(session, empty);
                if (empty || session == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    titleLabel.setText(session.getTitle());
                    modelSubLabel.setText(session.getModel());
                    setText(null);
                    setGraphic(cellBox);
                }
            }
        });

        // Слушатель выбора сессии: при клике на другой чат загружаем его историю из БД через ChatService.
        sessionListView.getSelectionModel().selectedItemProperty().addListener((obs, oldSession, newSession) -> {
            if (suppressSelectionListener) {
                return;
            }
            if (streaming) {
                // Во время активного стриминга не позволяем переключить сессию, чтобы не перепутать потоки токенов.
                suppressSelectionListener = true;
                sessionListView.getSelectionModel().select(oldSession);
                suppressSelectionListener = false;
                return;
            }
            onSessionSelected(newSession);
        });

        // Нижняя строка сайдбара с кнопками Rename и Delete для выбранной сессии.
        renameButton = createSecondaryButton("Rename");
        renameButton.setMaxWidth(Double.MAX_VALUE);
        renameButton.setOnAction(event -> handleRenameSession());

        deleteButton = createDangerButton("Delete");
        deleteButton.setMaxWidth(Double.MAX_VALUE);
        deleteButton.setOnAction(event -> handleDeleteSession());

        HBox sessionActions = new HBox(8, renameButton, deleteButton);
        HBox.setHgrow(renameButton, Priority.ALWAYS);
        HBox.setHgrow(deleteButton, Priority.ALWAYS);

        sidebar.getChildren().addAll(chatsHeader, newChatButton, sessionListView, sessionActions);
        return sidebar;
    }

    /**
     * Строит центральную область чата (Center):
     * опциональный предупреждающий баннер о резервном режиме БД + {@link ScrollPane} с {@link VBox}
     * пузырей сообщений и автопрокруткой вниз.
     *
     * @return контейнер {@link VBox} для центральной зоны {@link BorderPane}
     */
    private VBox buildCenterChatArea() {
        VBox centerWrapper = new VBox();
        // Класс "chat-area" из styles.css (Роль 4) связывает фон центральной области с токеном -app-bg.
        centerWrapper.getStyleClass().addAll("chat-area", "chat-center");

        // Если MySQL при старте был недоступен (MainApp выбрал InMemoryFallbackRepository),
        // показываем ненавязчивый предупреждающий баннер в верхней части области чата.
        if (showDbFallbackBanner) {
            HBox warningBanner = new HBox(10);
            warningBanner.setAlignment(Pos.CENTER_LEFT);
            warningBanner.setPadding(new Insets(8, 14, 8, 14));
            warningBanner.getStyleClass().add("db-fallback-banner");
            warningBanner.setStyle(
                    "-fx-background-color: #422006; "
                            + "-fx-border-color: #a16207; "
                            + "-fx-border-width: 0 0 1 0;"
            );
            Label warningText = new Label(
                    "MySQL is not reachable — running in temporary In-Memory demo mode. "
                            + "Chats will not be saved after restart."
            );
            warningText.setWrapText(true);
            warningText.setStyle("-fx-text-fill: #fde68a; -fx-font-size: 12px;");
            warningBanner.getChildren().add(warningText);
            centerWrapper.getChildren().add(warningBanner);
        }

        // Контейнер для вертикального списка пузырей сообщений; отступы и шаг задаёт .messages-container в styles.css.
        messagesContainer = new VBox(12);
        messagesContainer.getStyleClass().add("messages-container");

        // ScrollPane обеспечивает вертикальную прокрутку истории чата; setFitToWidth(true)
        // заставляет messagesContainer занимать всю ширину окна, чтобы текст корректно переносился.
        // Класс "chat-scroll" из styles.css убирает стандартную рамку и включает тонкий скроллбар в стиле macOS.
        chatScrollPane = new ScrollPane(messagesContainer);
        chatScrollPane.setFitToWidth(true);
        chatScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        chatScrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        chatScrollPane.getStyleClass().addAll("chat-scroll", "chat-scroll-pane");
        VBox.setVgrow(chatScrollPane, Priority.ALWAYS);

        // Показываем приветственное состояние, пока не выбран чат или в нём нет сообщений.
        showEmptyMessagesPlaceholder();

        centerWrapper.getChildren().add(chatScrollPane);
        return centerWrapper;
    }

    /**
     * Строит нижнюю панель ввода (Bottom):
     * {@link TextArea} (Enter — отправка, Shift+Enter — перенос строки), кнопку {@code Send}
     * и строку статуса с режимом работы, состоянием стриминга и статусом БД.
     *
     * @return контейнер {@link VBox} для нижней зоны {@link BorderPane}
     */
    private VBox buildBottomInputArea() {
        VBox bottomContainer = new VBox(8);
        // Класс "input-bar" из styles.css (Роль 4) задаёт фон -app-surface, верхнюю границу и отступы панели ввода.
        bottomContainer.getStyleClass().addAll("input-bar", "input-area");

        // Поле ввода сообщения пользователя; стиль (.text-area, :focused) полностью управляется styles.css.
        messageInput = new TextArea();
        messageInput.setPromptText("Type your message... (Enter to send, Shift+Enter for new line)");
        messageInput.setWrapText(true);
        messageInput.setPrefRowCount(3);
        messageInput.setMaxHeight(110);
        messageInput.getStyleClass().add("message-input");
        HBox.setHgrow(messageInput, Priority.ALWAYS);

        // Обработчик клавиатуры: Enter без Shift отправляет сообщение и поглощает событие (consume),
        // чтобы в поле не добавлялась лишняя пустая строка; Shift+Enter оставляет стандартный перенос строки.
        messageInput.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER && !event.isShiftDown()) {
                event.consume();
                handleSendMessage();
            }
        });

        // Кнопка отправки сообщения (отключается на время активного стриминга).
        // Класс "send-button" из styles.css применяет акцентный стиль с hover/pressed/focused эффектами.
        sendButton = new Button("Send");
        sendButton.setPrefWidth(96);
        sendButton.setPrefHeight(54);
        sendButton.getStyleClass().add("send-button");
        sendButton.setOnAction(event -> handleSendMessage());

        HBox inputRow = new HBox(10, messageInput, sendButton);
        inputRow.setAlignment(Pos.BOTTOM_CENTER);

        // Строка статуса под полем ввода: показывает текущий режим (Mock/Live), статус стриминга и БД.
        statusLabel = new Label();
        statusLabel.getStyleClass().addAll("status-label", "field-hint");

        HBox statusBar = new HBox(statusLabel);
        statusBar.setAlignment(Pos.CENTER_LEFT);
        statusBar.getStyleClass().add("status-bar");

        bottomContainer.getChildren().addAll(inputRow, statusBar);
        return bottomContainer;
    }

    // =========================================================================
    // ЛОГИКА РАБОТЫ С МОДЕЛЯМИ, СЕССИЯМИ И СТРИМИНГОМ ЧЕРЕЗ ChatService
    // =========================================================================

    /**
     * Асинхронно загружает список доступных моделей из {@link ChatService#loadModels}.
     *
     * <p>После успешного ответа сохраняет полный список в {@link #allLoadedModels} и применяет
     * текущий фильтр {@code Free only (:free)}.</p>
     */
    public void refreshModels() {
        updateStatusBar("Loading models...");
        chatService.loadModels(
                models -> {
                    // Этот колбэк приходит уже на потоке JavaFX (FXAT) благодаря Platform.runLater внутри ChatService.
                    allLoadedModels.clear();
                    if (models != null) {
                        allLoadedModels.addAll(models);
                    }
                    applyModelFilter();
                    updateStatusBar("Ready");
                },
                error -> {
                    updateStatusBar("Failed to load models");
                    showError("Failed to Load Models", error);
                }
        );
    }

    /**
     * Фильтрует {@link #allLoadedModels} с помощью Java Streams API и предиката {@link ModelInfo#isFree()},
     * затем обновляет элементы {@link #modelComboBox}, стараясь сохранить ранее выбранную модель.
     */
    private void applyModelFilter() {
        ModelInfo previouslySelected = modelComboBox.getValue();
        boolean onlyFree = freeOnlyCheckBox.isSelected();

        // Использование Stream API: при включённом чекбоксе оставляем только бесплатные модели (ModelInfo::isFree).
        List<ModelInfo> filtered = onlyFree
                ? allLoadedModels.stream().filter(ModelInfo::isFree).toList()
                : new ArrayList<>(allLoadedModels);

        modelComboBox.setItems(FXCollections.observableArrayList(filtered));

        if (filtered.isEmpty()) {
            modelComboBox.setValue(null);
            modelComboBox.setPromptText(onlyFree ? "No free models found" : "No models available");
            return;
        }

        // Если ранее выбранная модель всё ещё есть в отфильтрованном списке — оставляем её.
        if (previouslySelected != null && filtered.contains(previouslySelected)) {
            modelComboBox.setValue(previouslySelected);
            return;
        }

        // Иначе пытаемся выбрать модель по умолчанию из AppConfig, либо первую модель в списке.
        String defaultModelId = chatService.getConfig().getDefaultModel();
        ModelInfo match = filtered.stream()
                .filter(m -> m.getId().equals(defaultModelId))
                .findFirst()
                .orElse(filtered.get(0));
        modelComboBox.setValue(match);
    }

    /**
     * Обрабатывает переключение тумблера {@code Mock / Live}.
     *
     * <p>Передаёт новый флаг в {@link ChatService#setOfflineMode(boolean)}, что через
     * {@link uz.inha.donatikovai.api.ProviderFactory} полиморфно подменяет {@code LlmProvider}
     * между {@code MockProvider} и {@code OpenRouterProvider}, затем перезагружает список моделей.</p>
     */
    private void handleModeToggle() {
        boolean offlineMode = modeToggleButton.isSelected();
        chatService.setOfflineMode(offlineMode);
        updateModeToggleAppearance();
        refreshModels();
    }

    /**
     * Асинхронно загружает все сохранённые сессии из БД через {@link ChatService#loadSessions}.
     */
    public void refreshSessions() {
        chatService.loadSessions(
                sessions -> {
                    int previousSelectedId = currentSession != null ? currentSession.getId() : -1;
                    suppressSelectionListener = true;
                    sessionItems.setAll(sessions);
                    suppressSelectionListener = false;

                    if (sessions.isEmpty()) {
                        currentSession = null;
                        currentMessages.clear();
                        showEmptyMessagesPlaceholder();
                        updateActionButtonsState();
                        return;
                    }

                    // Восстанавливаем ранее выбранный чат, если он остался в списке, иначе выбираем самый свежий.
                    ChatSession toSelect = sessions.stream()
                            .filter(s -> s.getId() == previousSelectedId)
                            .findFirst()
                            .orElse(sessions.get(0));
                    sessionListView.getSelectionModel().select(toSelect);
                    onSessionSelected(toSelect);
                },
                error -> showError("Database Error", error)
        );
    }

    /**
     * Вызывается при выборе сессии в левом списке: обновляет {@link #currentSession}
     * и загружает её сообщения через {@link ChatService#loadMessages}.
     *
     * @param session выбранная сессия (может быть {@code null})
     */
    private void onSessionSelected(ChatSession session) {
        this.currentSession = session;
        updateActionButtonsState();

        if (session == null) {
            currentMessages.clear();
            showEmptyMessagesPlaceholder();
            return;
        }

        // Если модель выбранной сессии есть в ComboBox, синхронизируем выбор в верхней панели.
        selectModelByIdIfPresent(session.getModel());

        updateStatusBar("Loading messages...");
        chatService.loadMessages(
                session.getId(),
                messages -> {
                    // Защита от гонки: отображаем сообщения, только если пользователь не успел кликнуть другой чат.
                    if (currentSession == null || currentSession.getId() != session.getId()) {
                        return;
                    }
                    renderMessages(messages);
                    updateStatusBar("Ready");
                },
                error -> {
                    updateStatusBar("Failed to load messages");
                    showError("Failed to Load Chat History", error);
                }
        );
    }

    /**
     * Создаёт новый чат через {@link ChatService#createSession}, добавляет его в начало списка
     * и сразу делает активным.
     */
    private void handleNewChat() {
        if (streaming) {
            return;
        }
        String selectedModelId = resolveSelectedModelId();
        String defaultTitle = "New Chat #" + (sessionItems.size() + 1);

        updateStatusBar("Creating chat...");
        chatService.createSession(
                defaultTitle,
                selectedModelId,
                createdSession -> {
                    sessionItems.add(0, createdSession);
                    sessionListView.getSelectionModel().select(createdSession);
                    onSessionSelected(createdSession);
                    messageInput.requestFocus();
                    updateStatusBar("Ready");
                },
                error -> {
                    updateStatusBar("Ready");
                    showError("Failed to Create Chat", error);
                }
        );
    }

    /**
     * Открывает диалог {@link TextInputDialog} для переименования активной сессии
     * и сохраняет новое название через {@link ChatService#renameSession}.
     */
    private void handleRenameSession() {
        ChatSession target = sessionListView.getSelectionModel().getSelectedItem();
        if (target == null || streaming) {
            return;
        }

        TextInputDialog dialog = new TextInputDialog(target.getTitle());
        dialog.setTitle("Rename Chat");
        dialog.setHeaderText("Enter a new title for this conversation:");
        dialog.setContentText("Title:");

        Optional<String> result = dialog.showAndWait();
        if (result.isEmpty()) {
            return;
        }
        String newTitle = result.get().trim();
        if (newTitle.isBlank()) {
            showError("Validation Error", new IllegalArgumentException("Chat title must not be blank."));
            return;
        }

        chatService.renameSession(
                target.getId(),
                newTitle,
                () -> {
                    // Обновляем заголовок в объекте модели и просим ListView перерисовать ячейки.
                    target.setTitle(newTitle);
                    sessionListView.refresh();
                    updateStatusBar("Chat renamed");
                },
                error -> showError("Failed to Rename Chat", error)
        );
    }

    /**
     * Запрашивает подтверждение через {@link Alert.AlertType#CONFIRMATION} и удаляет выбранную сессию
     * через {@link ChatService#deleteSession} (в MySQL сообщения удаляются каскадно по внешнему ключу).
     */
    private void handleDeleteSession() {
        ChatSession target = sessionListView.getSelectionModel().getSelectedItem();
        if (target == null || streaming) {
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Delete Chat");
        confirm.setHeaderText("Delete \"" + target.getTitle() + "\"?");
        confirm.setContentText("All messages in this conversation will be permanently removed.");

        Optional<ButtonType> choice = confirm.showAndWait();
        if (choice.isEmpty() || choice.get() != ButtonType.OK) {
            return;
        }

        chatService.deleteSession(
                target.getId(),
                () -> {
                    sessionItems.remove(target);
                    if (sessionItems.isEmpty()) {
                        currentSession = null;
                        currentMessages.clear();
                        showEmptyMessagesPlaceholder();
                        updateActionButtonsState();
                    } else {
                        sessionListView.getSelectionModel().select(0);
                    }
                    updateStatusBar("Chat deleted");
                },
                error -> showError("Failed to Delete Chat", error)
        );
    }

    /**
     * Отправляет текст пользователя в активный чат с потоковым получением ответа (streaming).
     *
     * <p>Если активного чата ещё нет, сначала автоматически создаёт новую сессию на основе
     * первых символов запроса пользователя, а затем отправляет сообщение.</p>
     */
    private void handleSendMessage() {
        if (streaming) {
            return;
        }
        String userText = messageInput.getText();
        if (userText == null || userText.isBlank()) {
            return;
        }
        String trimmedText = userText.trim();
        String modelId = resolveSelectedModelId();

        // Очищаем поле ввода сразу, чтобы пользователь видел мгновенную реакцию UI.
        messageInput.clear();

        if (currentSession == null) {
            // Удобный UX: если пользователь начал писать без предварительного нажатия "+ New Chat",
            // создаём сессию автоматически и передаём сообщение в неё.
            String autoTitle = buildAutoTitle(trimmedText);
            setStreamingState(true, "Creating session...");
            chatService.createSession(
                    autoTitle,
                    modelId,
                    createdSession -> {
                        suppressSelectionListener = true;
                        sessionItems.add(0, createdSession);
                        sessionListView.getSelectionModel().select(createdSession);
                        suppressSelectionListener = false;

                        currentSession = createdSession;
                        currentMessages.clear();
                        messagesContainer.getChildren().clear();
                        updateActionButtonsState();

                        startStreamingRequest(createdSession, modelId, trimmedText);
                    },
                    error -> {
                        setStreamingState(false, "Ready");
                        messageInput.setText(trimmedText);
                        showError("Failed to Create Chat", error);
                    }
            );
            return;
        }

        startStreamingRequest(currentSession, modelId, trimmedText);
    }

    /**
     * Запускает потоковую отправку сообщения через {@link ChatService#sendMessageStreaming}.
     *
     * <p>Все 4 колбэка ({@code onUserSaved}, {@code onToken}, {@code onAssistantSaved}, {@code onError})
     * вызываются сервисом через {@link Platform#runLater(Runnable)}, поэтому здесь безопасно
     * напрямую изменять JavaFX-узлы {@link #messagesContainer} и {@link #statusLabel}.</p>
     *
     * @param session  активная сессия чата
     * @param modelId  идентификатор выбранной модели LLM
     * @param userText очищенный текст сообщения пользователя
     */
    private void startStreamingRequest(ChatSession session, String modelId, String userText) {
        setStreamingState(true, "Streaming response...");

        chatService.sendMessageStreaming(
                session,
                modelId,
                userText,
                // Колбэк 1: сообщение пользователя успешно сохранено в БД -> рисуем пузырь user и заготовку assistant.
                savedUserMessage -> {
                    if (currentMessages.isEmpty()) {
                        messagesContainer.getChildren().clear();
                    }
                    currentMessages.add(savedUserMessage);
                    messagesContainer.getChildren().add(createMessageBubbleRow(savedUserMessage));

                    // Создаём пустой пузырь ассистента с индикатором "...", куда будут дописываться токены.
                    createActiveStreamingBubble();
                    scrollToBottom();
                },
                // Колбэк 2: пришёл очередной токен (кусочек текста) из SSE-потока или MockProvider.
                token -> {
                    if (activeStreamingContentBox == null) {
                        createActiveStreamingBubble();
                    }
                    if (!activeStreamingHasTokens) {
                        activeStreamingBuffer.setLength(0);
                        activeStreamingHasTokens = true;
                    }
                    activeStreamingBuffer.append(token);
                    // Перерисовываем Markdown-контейнер ответа по мере поступления токенов.
                    renderMarkdownInto(activeStreamingContentBox, activeStreamingBuffer.toString());
                    scrollToBottom();
                },
                // Колбэк 3: стриминг завершён и полный ответ ассистента сохранён в БД.
                savedAssistantMessage -> {
                    currentMessages.add(savedAssistantMessage);
                    if (activeStreamingContentBox != null) {
                        renderMarkdownInto(activeStreamingContentBox, savedAssistantMessage.getContent());
                    }
                    if (activeStreamingMetaLabel != null) {
                        activeStreamingMetaLabel.setText(formatMessageMeta(savedAssistantMessage));
                    }
                    clearActiveStreamingReferences();
                    setStreamingState(false, "Ready");
                    scrollToBottom();
                },
                // Колбэк 4: произошла ошибка сети, авторизации, лимитов или БД -> показываем понятный Alert.
                error -> {
                    // Если ответ так и не начал приходить, убираем пустой пузырь-заглушку "...".
                    if (activeStreamingRow != null && !activeStreamingHasTokens) {
                        messagesContainer.getChildren().remove(activeStreamingRow);
                    }
                    clearActiveStreamingReferences();
                    setStreamingState(false, "Error occurred");
                    showError("Message Delivery Error", error);
                }
        );
    }

    // =========================================================================
    // ОТРИСОВКА ПУЗЫРЕЙ СООБЩЕНИЙ И АВТОПРОКРУТКА
    // =========================================================================

    /**
     * Полностью перерисовывает ленту сообщений для выбранного чата.
     *
     * @param messages хронологический список сообщений из БД
     */
    private void renderMessages(List<ChatMessage> messages) {
        currentMessages.clear();
        messagesContainer.getChildren().clear();

        if (messages == null || messages.isEmpty()) {
            showEmptyMessagesPlaceholder();
            return;
        }

        currentMessages.addAll(messages);
        for (ChatMessage message : messages) {
            messagesContainer.getChildren().add(createMessageBubbleRow(message));
        }
        scrollToBottom();
    }

    /**
     * Создаёт строку {@link HBox} с визуальным пузырём одного сообщения.
     *
     * <p>Пузыри пользователя выравниваются по правому краю (синий цвет, CSS-класс {@code user-bubble}),
     * пузыри ассистента — по левому краю (тёмно-серый цвет, CSS-класс {@code assistant-bubble}).
     * Использование одновременно CSS-классов и inline-стилей гарантирует аккуратный внешний вид
     * как с файлом {@code styles.css} Роли 4, так и без него.</p>
     *
     * @param message доменный объект {@link ChatMessage}
     * @return готовый узел {@link HBox} для добавления в {@link #messagesContainer}
     */
    private HBox createMessageBubbleRow(ChatMessage message) {
        boolean isUser = "user".equalsIgnoreCase(message.getRole());

        // Создаём подпись метаданных (автор, время, токены); стиль .message-meta задаётся в styles.css (Роль 4).
        Label metaLabel = new Label(formatMessageMeta(message));
        metaLabel.getStyleClass().add("message-meta");

        // Визуальный пузырь iMessage-стиля: для пользователя показываем обычный Label,
        // а для ответов ассистента — VBox с отрендеренным Markdown (заголовки, списки, код, жирный/курсив).
        VBox bubble;
        if (isUser) {
            Label bodyLabel = new Label(message.getContent() != null ? message.getContent() : "");
            bodyLabel.setWrapText(true);
            bodyLabel.getStyleClass().addAll("message-content", "message-text");
            bubble = new VBox(5, metaLabel, bodyLabel);
        } else {
            VBox markdownBox = new VBox(6);
            markdownBox.getStyleClass().add("markdown-body");
            renderMarkdownInto(markdownBox, message.getContent() != null ? message.getContent() : "");
            bubble = new VBox(6, metaLabel, markdownBox);
        }
        bubble.setMaxWidth(640);
        bubble.getStyleClass().addAll("message-bubble", isUser ? "user-bubble" : "assistant-bubble");

        HBox row = new HBox(bubble);
        row.setAlignment(isUser ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        row.getStyleClass().add("message-row");
        return row;
    }

    /**
     * Создаёт временный пузырь ассистента с текстом {@code "..."}, в который по мере поступления
     * токенов дописывается и форматируется в Markdown потоковый ответ LLM.
     */
    private void createActiveStreamingBubble() {
        // Заголовок потокового пузыря; оформляется классом .message-meta из styles.css (Роль 4).
        activeStreamingMetaLabel = new Label("DonatikovAI · streaming...");
        activeStreamingMetaLabel.getStyleClass().add("message-meta");

        // Контейнер Markdown-блоков ответа, куда колбэк onToken дописывает и рендерит токены.
        activeStreamingContentBox = new VBox(6);
        activeStreamingContentBox.getStyleClass().add("markdown-body");
        activeStreamingBuffer = new StringBuilder();

        Label placeholder = new Label("...");
        placeholder.getStyleClass().addAll("message-content", "message-text");
        activeStreamingContentBox.getChildren().add(placeholder);

        // Контейнер пузыря ассистента: стилизация делегируется .message-bubble и .assistant-bubble из styles.css.
        VBox bubble = new VBox(6, activeStreamingMetaLabel, activeStreamingContentBox);
        bubble.setMaxWidth(640);
        bubble.getStyleClass().addAll("message-bubble", "assistant-bubble");

        activeStreamingRow = new HBox(bubble);
        activeStreamingRow.setAlignment(Pos.CENTER_LEFT);
        activeStreamingRow.getStyleClass().add("message-row");
        activeStreamingHasTokens = false;

        messagesContainer.getChildren().add(activeStreamingRow);
    }

    /**
     * Сбрасывает ссылки на активный потоковый пузырь после завершения ответа или ошибки.
     */
    private void clearActiveStreamingReferences() {
        activeStreamingRow = null;
        activeStreamingContentBox = null;
        activeStreamingBuffer = null;
        activeStreamingMetaLabel = null;
        activeStreamingHasTokens = false;
    }

    // =========================================================================
    // ВСТРОЕННЫЙ MARKDOWN-РЕНДЕРЕР ДЛЯ ОТВЕТОВ АССИСТЕНТА (PURE JAVAFX)
    // =========================================================================

    /** Регулярное выражение для встроенного (inline) Markdown: `code`, ***bold+italic***, **bold**, *italic*, [text](url). */
    private static final Pattern INLINE_MARKDOWN_PATTERN = Pattern.compile(
            "`([^`]+)`|\\*\\*\\*(.+?)\\*\\*\\*|\\*\\*(.+?)\\*\\*|__(.+?)__|\\*(?!\\s)(.+?)(?<!\\s)\\*|\\[([^\\]]+)]\\(([^)]+)\\)"
    );

    /** Регулярное выражение для нумерованных пунктов списка (например, {@code 1. Пункт}). */
    private static final Pattern ORDERED_LIST_PATTERN = Pattern.compile("^\\s*(\\d+\\.)\\s+(.*)$");

    /**
     * Разбирает Markdown-текст ответа LLM и наполняет контейнер {@link VBox} нативными узлами JavaFX:
     * блоками кода ({@code ```...```}), заголовками ({@code #..####}), цитатами ({@code >}),
     * маркированными/нумерованными списками и абзацами {@link TextFlow} с поддержкой
     * жирного, курсива, inline-кода и ссылок.
     *
     * @param target   целевой контейнер внутри пузыря ассистента
     * @param markdown исходный Markdown-текст ответа
     */
    private void renderMarkdownInto(VBox target, String markdown) {
        target.getChildren().clear();
        if (markdown == null || markdown.isEmpty()) {
            return;
        }

        // Нормализуем переносы строк, чтобы одинаково обрабатывать ответы с \r\n и \n.
        String[] lines = markdown.replace("\r\n", "\n").split("\n", -1);
        StringBuilder paragraphBuffer = new StringBuilder();
        boolean inCodeBlock = false;
        String codeLanguage = "";
        StringBuilder codeBuffer = new StringBuilder();

        for (String line : lines) {
            String trimmed = line.trim();

            // Открытие или закрытие fenced code block (```lang ... ```).
            if (trimmed.startsWith("```")) {
                if (inCodeBlock) {
                    target.getChildren().add(createMarkdownCodeBlock(codeLanguage, codeBuffer.toString()));
                    codeBuffer.setLength(0);
                    codeLanguage = "";
                    inCodeBlock = false;
                } else {
                    flushMarkdownParagraph(target, paragraphBuffer);
                    inCodeBlock = true;
                    codeLanguage = trimmed.substring(3).trim();
                }
                continue;
            }

            if (inCodeBlock) {
                if (codeBuffer.length() > 0) {
                    codeBuffer.append('\n');
                }
                codeBuffer.append(line);
                continue;
            }

            // Пустая строка завершает текущий абзац.
            if (trimmed.isEmpty()) {
                flushMarkdownParagraph(target, paragraphBuffer);
                continue;
            }

            // Горизонтальный разделитель (---, ***, ___).
            if (trimmed.equals("---") || trimmed.equals("***") || trimmed.equals("___")) {
                flushMarkdownParagraph(target, paragraphBuffer);
                Region divider = new Region();
                divider.setPrefHeight(1);
                divider.setMaxWidth(Double.MAX_VALUE);
                divider.setStyle("-fx-background-color: " + (isDarkTheme() ? "#38383a" : "#d1d1d6") + ";");
                target.getChildren().add(divider);
                continue;
            }

            // Заголовки Markdown (# .. ####).
            if (trimmed.startsWith("#")) {
                int hashes = 0;
                while (hashes < trimmed.length() && trimmed.charAt(hashes) == '#' && hashes < 4) {
                    hashes++;
                }
                if (hashes > 0 && hashes < trimmed.length() && trimmed.charAt(hashes) == ' ') {
                    flushMarkdownParagraph(target, paragraphBuffer);
                    String headingText = trimmed.substring(hashes + 1).trim();
                    double headingSize = switch (hashes) {
                        case 1 -> 18.0;
                        case 2 -> 16.0;
                        case 3 -> 14.5;
                        default -> 13.5;
                    };
                    TextFlow headingFlow = buildInlineMarkdownFlow(headingText, headingSize, true);
                    VBox.setMargin(headingFlow, new Insets(4, 0, 1, 0));
                    target.getChildren().add(headingFlow);
                    continue;
                }
            }

            // Цитата (> текст).
            if (trimmed.startsWith(">")) {
                flushMarkdownParagraph(target, paragraphBuffer);
                String quoteText = trimmed.substring(1).trim();
                TextFlow quoteFlow = buildInlineMarkdownFlow(quoteText, 13.5, false);
                VBox quoteBox = new VBox(quoteFlow);
                quoteBox.setStyle(
                        "-fx-border-color: #3b82f6; "
                                + "-fx-border-width: 0 0 0 3; "
                                + "-fx-padding: 2 0 2 10;"
                );
                target.getChildren().add(quoteBox);
                continue;
            }

            // Маркированный список (- , * , • ).
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ")) {
                flushMarkdownParagraph(target, paragraphBuffer);
                target.getChildren().add(createMarkdownListItem("•", trimmed.substring(2).trim()));
                continue;
            }

            // Нумерованный список (1. , 2. , ...).
            Matcher orderedMatcher = ORDERED_LIST_PATTERN.matcher(line);
            if (orderedMatcher.matches()) {
                flushMarkdownParagraph(target, paragraphBuffer);
                target.getChildren().add(createMarkdownListItem(orderedMatcher.group(1), orderedMatcher.group(2).trim()));
                continue;
            }

            // Обычная строка текста: накапливаем в буфер абзаца.
            if (paragraphBuffer.length() > 0) {
                paragraphBuffer.append('\n');
            }
            paragraphBuffer.append(line);
        }

        // Если во время стриминга блок кода ещё не закрылся ``` — всё равно красиво его отображаем.
        if (inCodeBlock) {
            target.getChildren().add(createMarkdownCodeBlock(codeLanguage, codeBuffer.toString()));
        } else {
            flushMarkdownParagraph(target, paragraphBuffer);
        }
    }

    /**
     * Сбрасывает накопленный буфер обычного абзаца в {@link TextFlow} и очищает буфер.
     */
    private void flushMarkdownParagraph(VBox target, StringBuilder paragraphBuffer) {
        if (paragraphBuffer.length() == 0) {
            return;
        }
        target.getChildren().add(buildInlineMarkdownFlow(paragraphBuffer.toString(), 14.0, false));
        paragraphBuffer.setLength(0);
    }

    /**
     * Создаёт элемент маркированного или нумерованного списка (маркер слева + переносимый {@link TextFlow}).
     */
    private HBox createMarkdownListItem(String marker, String content) {
        Label markerLabel = new Label(marker);
        markerLabel.setStyle(
                "-fx-font-weight: bold; "
                        + "-fx-font-size: 13.5px; "
                        + "-fx-text-fill: " + (isDarkTheme() ? "#93c5fd" : "#007aff") + ";"
        );
        markerLabel.setMinWidth(Region.USE_PREF_SIZE);

        TextFlow contentFlow = buildInlineMarkdownFlow(content, 14.0, false);
        HBox.setHgrow(contentFlow, Priority.ALWAYS);

        HBox row = new HBox(8, markerLabel, contentFlow);
        row.setAlignment(Pos.TOP_LEFT);
        row.setPadding(new Insets(0, 0, 0, 6));
        return row;
    }

    /**
     * Создаёт стилизованный блок кода для fenced-секции {@code ```lang ... ```}.
     */
    private VBox createMarkdownCodeBlock(String language, String code) {
        VBox codeBox = new VBox(4);
        boolean dark = isDarkTheme();
        codeBox.setStyle(
                "-fx-background-color: " + (dark ? "#11161f" : "#f1f5f9") + "; "
                        + "-fx-border-color: " + (dark ? "#334155" : "#cbd5e1") + "; "
                        + "-fx-border-radius: 8; "
                        + "-fx-background-radius: 8; "
                        + "-fx-padding: 8 10 8 10;"
        );

        if (language != null && !language.isBlank()) {
            Label langLabel = new Label(language.toLowerCase());
            langLabel.setStyle(
                    "-fx-font-size: 11px; "
                            + "-fx-font-weight: bold; "
                            + "-fx-text-fill: " + (dark ? "#94a3b8" : "#64748b") + ";"
            );
            codeBox.getChildren().add(langLabel);
        }

        Label codeLabel = new Label(code != null ? code : "");
        codeLabel.setWrapText(true);
        codeLabel.setStyle(
                "-fx-font-family: 'JetBrains Mono', 'Fira Code', 'Monospaced', monospace; "
                        + "-fx-font-size: 12.5px; "
                        + "-fx-text-fill: " + (dark ? "#e2e8f0" : "#0f172a") + ";"
        );
        codeBox.getChildren().add(codeLabel);
        return codeBox;
    }

    /**
     * Строит JavaFX {@link TextFlow} с разбором встроенного Markdown:
     * {@code `inline code`}, {@code ***bold italic***}, {@code **bold**}, {@code *italic*} и {@code [label](url)}.
     */
    private TextFlow buildInlineMarkdownFlow(String text, double fontSize, boolean boldAll) {
        TextFlow flow = new TextFlow();
        flow.setLineSpacing(2.5);

        boolean dark = isDarkTheme();
        String baseColor = dark ? "#f5f5f7" : "#1c1c1e";
        String codeColor = dark ? "#93c5fd" : "#1d4ed8";
        String linkColor = dark ? "#60a5fa" : "#2563eb";

        Matcher matcher = INLINE_MARKDOWN_PATTERN.matcher(text);
        int lastEnd = 0;

        while (matcher.find()) {
            if (matcher.start() > lastEnd) {
                flow.getChildren().add(createStyledText(
                        text.substring(lastEnd, matcher.start()),
                        fontSize,
                        baseColor,
                        boldAll,
                        false,
                        false,
                        false
                ));
            }

            if (matcher.group(1) != null) {
                // `inline code`
                flow.getChildren().add(createStyledText(
                        matcher.group(1),
                        Math.max(12.5, fontSize - 1.0),
                        codeColor,
                        boldAll,
                        false,
                        true,
                        false
                ));
            } else if (matcher.group(2) != null) {
                // ***bold italic***
                flow.getChildren().add(createStyledText(
                        matcher.group(2), fontSize, baseColor, true, true, false, false
                ));
            } else if (matcher.group(3) != null || matcher.group(4) != null) {
                // **bold** или __bold__
                String boldText = matcher.group(3) != null ? matcher.group(3) : matcher.group(4);
                flow.getChildren().add(createStyledText(
                        boldText, fontSize, baseColor, true, false, false, false
                ));
            } else if (matcher.group(5) != null) {
                // *italic*
                flow.getChildren().add(createStyledText(
                        matcher.group(5), fontSize, baseColor, boldAll, true, false, false
                ));
            } else if (matcher.group(6) != null) {
                // [label](url)
                flow.getChildren().add(createStyledText(
                        matcher.group(6), fontSize, linkColor, boldAll, false, false, true
                ));
            }

            lastEnd = matcher.end();
        }

        if (lastEnd < text.length()) {
            flow.getChildren().add(createStyledText(
                    text.substring(lastEnd), fontSize, baseColor, boldAll, false, false, false
            ));
        }

        return flow;
    }

    /**
     * Создаёт отдельный узел {@link Text} с нужным стилем шрифта для {@link TextFlow}.
     */
    private static Text createStyledText(
            String content,
            double fontSize,
            String fillHex,
            boolean bold,
            boolean italic,
            boolean monospace,
            boolean underline) {
        Text t = new Text(content);
        StringBuilder style = new StringBuilder();
        style.append("-fx-fill: ").append(fillHex).append("; ");
        style.append("-fx-font-size: ").append(fontSize).append("px; ");
        if (bold) {
            style.append("-fx-font-weight: bold; ");
        }
        if (italic) {
            style.append("-fx-font-style: italic; ");
        }
        if (monospace) {
            style.append("-fx-font-family: 'JetBrains Mono', 'Fira Code', 'Monospaced', monospace; ");
        }
        if (underline) {
            style.append("-fx-underline: true; ");
        }
        t.setStyle(style.toString());
        return t;
    }

    /**
     * Показывает аккуратную заглушку в центре экрана, если чат пуст или ещё не выбран.
     */
    private void showEmptyMessagesPlaceholder() {
        messagesContainer.getChildren().clear();
        // Заголовок заглушки использует класс .settings-title из styles.css (цвет -app-text-primary).
        Label welcome = new Label("Start a conversation with DonatikovAI");
        welcome.getStyleClass().add("settings-title");

        // Подсказка использует класс .settings-subtitle из styles.css (цвет -app-text-secondary).
        Label hint = new Label("Choose a model above, type your prompt below, and press Enter to send.");
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-subtitle");

        VBox placeholder = new VBox(8, welcome, hint);
        placeholder.setAlignment(Pos.CENTER);
        placeholder.setPadding(new Insets(80, 20, 20, 20));
        messagesContainer.getChildren().add(placeholder);
    }

    /**
     * Прокручивает {@link #chatScrollPane} в самый низ после добавления нового пузыря или токена.
     *
     * <p>Используем {@link Platform#runLater(Runnable)}, чтобы прокрутка выполнилась уже после
     * пересчёта высоты нового текста движком компоновки JavaFX.</p>
     */
    private void scrollToBottom() {
        Platform.runLater(() -> {
            chatScrollPane.layout();
            chatScrollPane.setVvalue(1.0);
        });
    }

    // =========================================================================
    // ЦЕНТРАЛИЗОВАННАЯ ОБРАБОТКА ОШИБОК (DonatikovException -> JavaFX Alert)
    // =========================================================================

    /**
     * Отображает понятное диалоговое окно {@link Alert} с типом {@link Alert.AlertType#ERROR},
     * разбирая конкретный подкласс иерархии {@link DonatikovException} (пакет {@code exception}, Роль 1).
     *
     * <p>Если метод случайно вызван не из JavaFX-потока, он безопасно перенаправляет показ
     * окна в {@link Platform#runLater(Runnable)}.</p>
     *
     * @param title заголовок окна ошибки
     * @param error перехваченное исключение
     */
    public void showError(String title, Throwable error) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> showError(title, error));
            return;
        }

        String header;
        String details;

        // Разбираем каждый подкласс иерархии DonatikovException, чтобы пользователь получил
        // конкретную диагностику и подсказку, что делать дальше (критерий "Error handling & robustness").
        if (error instanceof ApiAuthException authEx) {
            header = "Authentication Failed (HTTP " + authEx.getStatusCode() + ")";
            details = "Your OpenRouter API key is missing, invalid, or rejected.\n\n"
                    + "Details: " + safeMessage(authEx) + "\n"
                    + "Tip: Open Settings to enter a valid BYOK key or switch to Mock mode.";
        } else if (error instanceof InsufficientCreditsException creditsEx) {
            header = "Insufficient Credits (HTTP " + creditsEx.getStatusCode() + ")";
            details = "Your OpenRouter account does not have enough credits for the selected paid model.\n\n"
                    + "Details: " + safeMessage(creditsEx) + "\n"
                    + "Tip: Enable 'Free only (:free)' in the top bar or top up your OpenRouter balance.";
        } else if (error instanceof RateLimitException rateEx) {
            header = "Rate Limit Exceeded (HTTP " + rateEx.getStatusCode() + ")";
            String retryHint = rateEx.getRetryAfterSeconds() > 0
                    ? "Please wait ~" + rateEx.getRetryAfterSeconds() + " seconds before retrying."
                    : "Please wait a moment before sending another request.";
            details = "Too many requests were sent to the provider.\n\n"
                    + "Details: " + safeMessage(rateEx) + "\n"
                    + "Tip: " + retryHint;
        } else if (error instanceof ApiTimeoutException timeoutEx) {
            header = "Request Timed Out (HTTP " + timeoutEx.getStatusCode() + ")";
            details = "The LLM provider did not respond in time.\n\n"
                    + "Details: " + safeMessage(timeoutEx) + "\n"
                    + "Tip: Check your internet connection, retry, or switch to a faster model / Mock mode.";
        } else if (error instanceof UpstreamProviderException upstreamEx) {
            header = "Upstream Provider Unavailable (HTTP " + upstreamEx.getStatusCode() + ")";
            details = "The remote AI model gateway returned a temporary server error.\n\n"
                    + "Details: " + safeMessage(upstreamEx) + "\n"
                    + "Tip: Choose another model from the dropdown or switch to Mock mode.";
        } else if (error instanceof DatabaseException dbEx) {
            header = "Database Persistence Error";
            details = "A MySQL / repository operation failed.\n\n"
                    + "Details: " + safeMessage(dbEx) + "\n"
                    + "Tip: Verify that MySQL is running and credentials in config.properties are valid.";
        } else if (error instanceof DonatikovException domainEx) {
            header = domainEx.getStatusCode() > 0
                    ? "Application Error (Code " + domainEx.getStatusCode() + ")"
                    : "Application Error";
            details = safeMessage(domainEx);
        } else {
            header = "Unexpected Error";
            details = safeMessage(error);
        }

        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title != null && !title.isBlank() ? title : "Error");
        alert.setHeaderText(header);
        alert.setContentText(details);
        alert.showAndWait();
    }

    // =========================================================================
    // ПУБЛИЧНЫЕ ХУКИ РАСШИРЕНИЯ ДЛЯ РОЛИ 4 (Export, Stats, Settings)
    // =========================================================================

    /**
     * Позволяет Роли 4 подключить обработчик кнопки {@code Export} (например, {@code MarkdownExporter} + {@code FileChooser}).
     *
     * @param handler действие при нажатии на кнопку Export
     */
    public void setOnExport(Runnable handler) {
        this.onExportHandler = handler;
    }

    /**
     * Позволяет Роли 4 подключить обработчик кнопки {@code Stats} (например, окно аналитики {@code ChatAnalyticsService}).
     *
     * @param handler действие при нажатии на кнопку Stats
     */
    public void setOnStats(Runnable handler) {
        this.onStatsHandler = handler;
    }

    /**
     * Позволяет Роли 4 подключить обработчик кнопки {@code Settings} (например, модальный {@code SettingsDialog}).
     *
     * @param handler действие при нажатии на кнопку Settings
     */
    public void setOnSettings(Runnable handler) {
        this.onSettingsHandler = handler;
    }

    /**
     * Возвращает используемый экземпляр {@link ChatService} (удобно для модулей Роли 4).
     *
     * @return сервисный слой чата
     */
    public ChatService getChatService() {
        return chatService;
    }

    /**
     * Возвращает текущую открытую сессию чата (может быть {@code null}, если чатов нет).
     *
     * @return активная сессия {@link ChatSession}
     */
    public ChatSession getCurrentSession() {
        return currentSession;
    }

    /**
     * Возвращает неизменяемый снимок сообщений активного чата (удобно для Export и Stats Роли 4).
     *
     * @return список сообщений текущего чата
     */
    public List<ChatMessage> getCurrentMessages() {
        return Collections.unmodifiableList(new ArrayList<>(currentMessages));
    }

    /**
     * Возвращает неизменяемый снимок всех моделей, загруженных от активного {@link uz.inha.donatikovai.api.LlmProvider}.
     *
     * <p>Используется в {@link uz.inha.donatikovai.MainApp} при открытии окна аналитики (Stats),
     * чтобы передать модели в {@link uz.inha.donatikovai.service.ChatAnalyticsService#filterFreeModels(List)}
     * (Роль 4) и отобразить количество доступных бесплатных моделей.</p>
     *
     * @return неизменяемый список загруженных моделей {@link ModelInfo}
     */
    public List<ModelInfo> getLoadedModels() {
        return Collections.unmodifiableList(new ArrayList<>(allLoadedModels));
    }

    /**
     * Сообщает, активен ли тёмный режим ({@code dark-theme}) на корневом узле {@link ChatView}.
     *
     * <p>Используется в {@link uz.inha.donatikovai.MainApp}, чтобы дочерние окна (например, окно Stats)
     * наследовали ту же цветовую схему из {@code /css/styles.css}, что и главное окно и {@link SettingsDialog}.</p>
     *
     * @return {@code true}, если на корневом контейнере включён CSS-класс {@code dark-theme}
     */
    public boolean isDarkTheme() {
        return getStyleClass().contains("dark-theme");
    }

    // =========================================================================
    // ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ UI И СОСТОЯНИЯ
    // =========================================================================

    /**
     * Переключает состояние стриминга: блокирует/разблокирует кнопки управления и обновляет статус-бар.
     *
     * @param isStreaming {@code true}, пока идёт получение ответа от LLM
     * @param statusText  краткий текст текущего состояния для нижней строки
     */
    private void setStreamingState(boolean isStreaming, String statusText) {
        this.streaming = isStreaming;
        sendButton.setDisable(isStreaming);
        newChatButton.setDisable(isStreaming);
        modeToggleButton.setDisable(isStreaming);
        updateActionButtonsState();
        updateStatusBar(statusText);
    }

    /**
     * Включает или отключает кнопки {@code Rename} и {@code Delete} в зависимости от того,
     * выбрана ли сессия и не идёт ли сейчас стриминг.
     */
    private void updateActionButtonsState() {
        boolean disableSessionButtons = streaming || currentSession == null;
        renameButton.setDisable(disableSessionButtons);
        deleteButton.setDisable(disableSessionButtons);
    }

    /**
     * Обновляет текст кнопки переключения режима {@code Mock / Live}.
     * Визуальное оформление состояний {@code .toggle-button} и {@code .toggle-button:selected}
     * делегируется таблице стилей {@code /css/styles.css} (Роль 4) без конфликтующих inline-стилей.
     */
    private void updateModeToggleAppearance() {
        if (modeToggleButton.isSelected()) {
            modeToggleButton.setText("Mode: Mock (Offline)");
        } else {
            modeToggleButton.setText("Mode: Live (OpenRouter)");
        }
    }

    /**
     * Формирует и выводит актуальную строку статуса в нижней панели
     * (режим провайдера | текущая операция | статус БД).
     *
     * <p>Сделан {@code public}, чтобы {@link uz.inha.donatikovai.MainApp} мог обновлять статус-бар
     * после действий модулей Роли 4 (сохранение настроек, экспорт в Markdown, просмотр аналитики).</p>
     *
     * @param activityText описание текущего действия (например, {@code "Ready"}, {@code "Settings saved"})
     */
    public void updateStatusBar(String activityText) {
        String modeLabel = chatService.isOfflineMode() ? "Mock (Offline)" : "Live (OpenRouter)";
        statusLabel.setText("Mode: " + modeLabel + "  |  " + activityText + "  |  " + dbStatusText);
    }

    /**
     * Возвращает ID выбранной модели из {@link #modelComboBox}, либо модель по умолчанию из {@link AppConfig}.
     *
     * @return строковый идентификатор модели
     */
    private String resolveSelectedModelId() {
        ModelInfo selected = modelComboBox.getValue();
        if (selected != null && !selected.getId().isBlank()) {
            return selected.getId();
        }
        return chatService.getConfig().getDefaultModel();
    }

    /**
     * Если модель с указанным {@code modelId} присутствует в выпадающем списке, выбирает её.
     *
     * @param modelId идентификатор модели сессии
     */
    private void selectModelByIdIfPresent(String modelId) {
        if (modelId == null || modelId.isBlank()) {
            return;
        }
        modelComboBox.getItems().stream()
                .filter(m -> m.getId().equals(modelId))
                .findFirst()
                .ifPresent(modelComboBox::setValue);
    }

    /**
     * Формирует строку метаданных для заголовка пузыря сообщения: роль, время и число токенов (если > 0).
     *
     * @param message сообщение
     * @return отформатированная подпись, например {@code "You · 14:32"} или {@code "DonatikovAI · 14:32 · 42 tok"}
     */
    private String formatMessageMeta(ChatMessage message) {
        String author = "user".equalsIgnoreCase(message.getRole()) ? "You" : "DonatikovAI";
        LocalDateTime createdAt = message.getCreatedAt() != null ? message.getCreatedAt() : LocalDateTime.now();
        String timeStr = TIME_FORMATTER.format(createdAt);
        if (message.getTokens() > 0) {
            return author + " · " + timeStr + " · " + message.getTokens() + " tok";
        }
        return author + " · " + timeStr;
    }

    /**
     * Создаёт короткий заголовок чата из первого сообщения пользователя (для автосоздания сессии).
     *
     * @param text текст первого сообщения
     * @return обрезанный до {@value #AUTO_TITLE_MAX_LENGTH} символов заголовок
     */
    private static String buildAutoTitle(String text) {
        String singleLine = text.replaceAll("\\s+", " ").trim();
        if (singleLine.length() <= AUTO_TITLE_MAX_LENGTH) {
            return singleLine;
        }
        return singleLine.substring(0, AUTO_TITLE_MAX_LENGTH - 3) + "...";
    }

    /**
     * Показывает информационное окно {@link Alert.AlertType#INFORMATION} для кнопок Роли 4,
     * пока соответствующие обработчики не заменены из ветки {@code feat/settings-export}.
     */
    private void showIntegrationInfo(String title, String header, String content) {
        Alert info = new Alert(Alert.AlertType.INFORMATION);
        info.setTitle(title);
        info.setHeaderText(header);
        info.setContentText(content);
        info.showAndWait();
    }

    /**
     * Безопасно извлекает текстовое описание из {@link Throwable}, избегая {@code null}.
     */
    private static String safeMessage(Throwable error) {
        if (error == null) {
            return "Unknown error.";
        }
        String msg = error.getMessage();
        return (msg != null && !msg.isBlank()) ? msg : error.getClass().getSimpleName();
    }

    /**
     * Создаёт стилизованную кнопку для верхней панели инструментов (Export, Stats, Settings).
     * Использует класс {@code secondary-button} из {@code /css/styles.css} (Роль 4) без inline-переопределений.
     */
    private static Button createToolbarButton(String text) {
        Button button = new Button(text);
        button.getStyleClass().addAll("secondary-button", "toolbar-button");
        return button;
    }

    /**
     * Создаёт второстепенную кнопку (Rename) в сайдбаре.
     * Стилизуется правилами {@code .secondary-button} из {@code /css/styles.css} (Роль 4).
     */
    private static Button createSecondaryButton(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("secondary-button");
        return button;
    }

    /**
     * Создаёт кнопку опасного действия (Delete) в сайдбаре.
     * Стилизуется правилами {@code .danger-button} из {@code /css/styles.css} (Роль 4).
     */
    private static Button createDangerButton(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("danger-button");
        return button;
    }

    /**
     * Создаёт приглушённую подпись-заглушку для пустого списка сессий.
     * Использует класс {@code field-hint} из {@code /css/styles.css} для адаптации к светлой и тёмной темам.
     */
    private static Label createMutedLabel(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add("field-hint");
        label.setStyle("-fx-text-alignment: center;");
        return label;
    }
}
