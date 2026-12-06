package uz.inha.donatikovai;

import javafx.application.Application;
import javafx.beans.binding.Bindings;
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
 * Main JavaFX application class for DonatikovAI (Composition Root wiring all layers together).
 *
 * <p>Extends {@link Application} and assembles the modules from all 4 team roles inside {@link #start(Stage)}:</p>
 * <ul>
 *   <li><b>Role 1 ({@code model}, {@code api}, {@code exception}):</b>
 *       {@link AppConfig}, {@link ProviderFactory}, {@link LlmProvider}.</li>
 *   <li><b>Role 2 ({@code service}, {@code ui}):</b>
 *       {@link ChatService}, {@link ChatView}.</li>
 *   <li><b>Role 3 ({@code db}):</b>
 *       Singleton {@link DatabaseManager}, {@link ChatRepository} interface, and {@link MySqlChatRepository} implementation.</li>
 *   <li><b>Role 4 ({@code service}, {@code ui}, {@code resources/css}):</b>
 *       {@link ConfigService} for persisting settings, {@link SettingsDialog} for BYOK key and generation parameters,
 *       {@link MarkdownExporter} for exporting chats, {@link ChatAnalyticsService} for Stream-based analytics and search,
 *       and the {@code /css/styles.css} stylesheet.</li>
 * </ul>
 *
 * <p>If the local MySQL server is not running (e.g., during a quick laptop demo without a DB),
 * the application does NOT crash: {@link DatabaseManager#testConnection()} returns {@code false},
 * {@link InMemoryFallbackRepository} is automatically attached as a fallback,
 * and the user sees a warning banner in {@link ChatView}.</p>
 */
public class MainApp extends Application {

    /** Main application window title. */
    private static final String WINDOW_TITLE = "DonatikovAI — Multi-LLM Desktop Client";

    /** Initial window width in pixels. */
    private static final double DEFAULT_WIDTH = 1180.0;

    /** Initial window height in pixels. */
    private static final double DEFAULT_HEIGHT = 760.0;

    /** Minimum allowed window width to keep UI controls from overlapping. */
    private static final double MIN_WIDTH = 880.0;

    /** Minimum allowed window height. */
    private static final double MIN_HEIGHT = 580.0;

    /** Classpath location of the Role 4 stylesheet ({@code src/main/resources/css/styles.css}). */
    private static final String STYLESHEET_PATH = "/css/styles.css";

    /** Date/time formatters used to display message timestamps in the Analytics & Search (Stats) dialog. */
    private static final DateTimeFormatter STATS_TIME_ONLY = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter STATS_MONTH_DAY_TIME = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter STATS_FULL_DATE_TIME = DateTimeFormatter.ofPattern("MMM d, yyyy, HH:mm", Locale.ENGLISH);

    /**
     * Primary JavaFX lifecycle entry point invoked on the JavaFX Application Thread (FXAT)
     * after startup from {@link Launcher#main(String[])}.
     *
     * @param primaryStage primary application window created by the JavaFX runtime
     */
    @Override
    public void start(Stage primaryStage) {
        Icons.ensureFontsLoaded();
        // Step 1. Instantiate Role 4 services (service package):
        // - ConfigService handles reading and writing the local config.properties file;
        // - MarkdownExporter handles exporting the active conversation to .md / .txt via FileChooser;
        // - ChatAnalyticsService handles metric aggregation, free-model filtering, and message search (Java Streams).
        ConfigService configService = new ConfigService();
        MarkdownExporter markdownExporter = new MarkdownExporter();
        ChatAnalyticsService analyticsService = new ChatAnalyticsService();

        // Load initial configuration (AppConfig from model package, Role 1) via ConfigService (Role 4).
        // If the BYOK key in config.properties is blank, fall back to the OPENROUTER_API_KEY environment variable.
        AppConfig config = loadInitialConfig(configService);

        // Step 2. Acquire the Singleton DatabaseManager instance (db package, Role 3).
        // On first access, DatabaseManager reads db.url/db.user/db.password from local config.properties if present.
        DatabaseManager dbManager = DatabaseManager.getInstance();

        // Synchronize DB settings across ConfigService (Role 4), AppConfig (Role 1), and DatabaseManager (Role 3):
        // if config.properties exists, pass the loaded AppConfig into DatabaseManager.configure(...).
        if (Files.isRegularFile(configService.getConfigPath())) {
            dbManager.configure(config);
        } else {
            // If no local config file exists yet, copy the active URL and user from DatabaseManager into AppConfig.
            config.setDbUrl(dbManager.getUrl());
            config.setDbUser(dbManager.getUser());
        }

        // Step 3. Check MySQL availability and pick the ChatRepository implementation (polymorphism).
        // Because ChatService and ChatView depend only on the ChatRepository interface, they remain
        // completely agnostic to whether persistence uses MySQL or the in-memory fallback store.
        boolean mysqlAvailable = dbManager.testConnection();
        ChatRepository repository;
        String dbStatusText;
        if (mysqlAvailable) {
            // Standard mode (Role 3): all chats and messages are stored in MySQL via JDBC PreparedStatement.
            repository = new MySqlChatRepository(dbManager);
            dbStatusText = "DB: MySQL connected";
        } else {
            // Fallback demo mode: MySQL is unavailable, so use a thread-safe in-memory RAM repository.
            // The user sees a warning banner and status indicator in the ChatView footer.
            repository = new InMemoryFallbackRepository();
            dbStatusText = "DB: In-Memory fallback (MySQL offline)";
        }

        // Step 4. Choose the initial LLM provider mode (Role 1, Factory + Strategy patterns).
        // If no BYOK API key is configured, safely start in offline MockProvider mode
        // so the app works out of the box even without internet access or an API key.
        boolean startOffline = config.getApiKey() == null || config.getApiKey().isBlank();
        LlmProvider provider = ProviderFactory.create(config, startOffline);

        // Step 5. Create the ChatService layer (service package, Role 2).
        // ChatService coordinates ChatRepository (DB), LlmProvider (API), AppConfig, and concurrency
        // (background worker threads + JavaFX UI updates via Platform.runLater).
        ChatService chatService = new ChatService(repository, provider, config, startOffline);

        // Step 6. Create the main ChatView screen (ui package, Role 2, extends BorderPane).
        // Pass chatService, the DB status text, and the fallback flag to display the offline banner when needed.
        ChatView rootView = new ChatView(chatService, dbStatusText, !mysqlAvailable);

        // Step 7. Wire Role 4 modules (SettingsDialog, MarkdownExporter, ChatAnalyticsService)
        // into ChatView hooks (setOnSettings, setOnExport, setOnStats) cleanly at the Composition Root.
        wireRole4Integrations(primaryStage, rootView, chatService, dbManager, configService, markdownExporter, analyticsService);

        // Step 8. Wrap the root ChatView container in a JavaFX Scene with the default dimensions.
        Scene scene = new Scene(rootView, DEFAULT_WIDTH, DEFAULT_HEIGHT);

        // Step 9. Attach the Role 4 CSS stylesheet (/css/styles.css) to the main application scene.
        applyStylesheet(scene);

        // Step 10. Configure the primary Stage and show the window to the user.
        primaryStage.setTitle(WINDOW_TITLE);
        primaryStage.setMinWidth(MIN_WIDTH);
        primaryStage.setMinHeight(MIN_HEIGHT);
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    /**
     * Loads the initial {@link AppConfig} (Role 1) via {@link ConfigService} (Role 4),
     * falling back to the {@code OPENROUTER_API_KEY} environment variable if the key in the file is blank.
     *
     * @param configService service for loading/saving {@code config.properties} (Role 4)
     * @return populated {@link AppConfig} instance with safe defaults
     */
    private AppConfig loadInitialConfig(ConfigService configService) {
        // Delegate reading config.properties to ConfigService (Role 4), which safely applies defaults
        // when the file or individual keys are missing.
        AppConfig config = configService.load();

        // If no BYOK API key is set in config.properties, check the OPENROUTER_API_KEY environment variable
        // (convenient for CI, terminal launches, and demos without manual key entry).
        if (config.getApiKey() == null || config.getApiKey().isBlank()) {
            String envApiKey = System.getenv("OPENROUTER_API_KEY");
            if (envApiKey != null && !envApiKey.isBlank()) {
                config.setApiKey(envApiKey);
            }
        }

        return config;
    }

    /**
     * Connects {@link ChatView} (Role 2) action hooks to the concrete Role 4 components:
     * {@link SettingsDialog}, {@link MarkdownExporter}, and {@link ChatAnalyticsService}.
     *
     * @param primaryStage     owner window for modal dialogs and {@code FileChooser}
     * @param chatView         main chat UI screen (Role 2)
     * @param chatService      chat service layer (Role 2)
     * @param dbManager        Singleton MySQL connection manager (Role 3)
     * @param configService    configuration persistence service (Role 4)
     * @param markdownExporter Markdown/text conversation exporter (Role 4)
     * @param analyticsService Java Streams analytics and search service (Role 4)
     */
    private void wireRole4Integrations(
            Stage primaryStage,
            ChatView chatView,
            ChatService chatService,
            DatabaseManager dbManager,
            ConfigService configService,
            MarkdownExporter markdownExporter,
            ChatAnalyticsService analyticsService) {

        // --- Integration 1: Settings button -> SettingsDialog (ui, Role 4) + ConfigService (service, Role 4) ---
        chatView.setOnSettings(() -> handleOpenSettings(primaryStage, chatView, chatService, dbManager, configService));

        // --- Integration 2: Export button -> MarkdownExporter (service, Role 4) + JavaFX FileChooser ---
        chatView.setOnExport(() -> handleExportChat(primaryStage, chatView, markdownExporter));

        // --- Integration 3: Stats button -> Analytics dialog backed by ChatAnalyticsService (service, Role 4) ---
        chatView.setOnStats(() -> {
            try {
                showStatsDialog(primaryStage, chatView, analyticsService);
            } catch (Exception ex) {
                chatView.showError("Analytics & Search Error", ex);
            }
        });

        // --- Integration 4: Composer Web Search toggle -> persist openrouter.web.search via ConfigService ---
        chatView.setOnWebSearchToggled(enabled -> {
            try {
                AppConfig latest = configService.load();
                latest.setWebSearchEnabled(enabled);
                configService.save(latest);
            } catch (IOException ex) {
                chatView.showError("Failed to Save Web Search Setting", ex);
            }
        });

        // --- Integration 5: Markdown link clicks -> open external URL via JavaFX HostServices ---
        chatView.setOnOpenLink(url -> getHostServices().showDocument(url));
    }

    /**
     * Opens the modal {@link SettingsDialog} (Role 4), saves settings via {@link ConfigService},
     * updates {@link ChatService} (Role 2), synchronizes {@link DatabaseManager} (Role 3)
     * if database settings changed, and refreshes the model list and status bar in {@link ChatView}.
     */
    private void handleOpenSettings(
            Stage primaryStage,
            ChatView chatView,
            ChatService chatService,
            DatabaseManager dbManager,
            ConfigService configService) {
        // Open the modal SettingsDialog (Role 4), passing primaryStage as owner (to inherit dark-theme),
        // configService (handleSave() persists changes to disk), and the active LlmProvider (for async Verify Key checks).
        Optional<AppConfig> updatedOpt = SettingsDialog.show(primaryStage, configService, chatService.getProvider());
        if (updatedOpt.isEmpty()) {
            // User closed the dialog or clicked Cancel — leave state unchanged.
            return;
        }

        // Retrieve the saved AppConfig (Role 1 model) already written to config.properties.
        AppConfig updatedConfig = updatedOpt.get();

        // Push the updated config to ChatService (Role 2): it atomically recreates LlmProvider
        // via ProviderFactory (Role 1) so the new API key, model, temperature, and systemPrompt take effect immediately.
        chatService.updateConfig(updatedConfig);

        // Check whether MySQL connection settings (URL or user) changed and sync the Singleton DatabaseManager (Role 3)
        // so subsequent JDBC queries use the updated credentials.
        boolean dbSettingsChanged = !Objects.equals(updatedConfig.getDbUrl(), dbManager.getUrl())
                || !Objects.equals(updatedConfig.getDbUser(), dbManager.getUser());
        if (dbSettingsChanged) {
            dbManager.configure(updatedConfig);
        }

        // Update the composer Web Search toggle, status bar, and reload the model catalog from the updated provider.
        chatView.syncWebSearchToggle();
        chatView.updateStatusBar("Settings saved");
        chatView.refreshModels();
    }

    /**
     * Exports the active chat session and its messages to Markdown ({@code .md}) or plain text ({@code .txt})
     * using {@link MarkdownExporter#exportWithDialog} (Role 4) and JavaFX {@code FileChooser}.
     */
    private void handleExportChat(Stage primaryStage, ChatView chatView, MarkdownExporter markdownExporter) {
        // Read the active session (model.ChatSession) and message snapshot (model.ChatMessage) from ChatView (Role 2).
        ChatSession session = chatView.getCurrentSession();
        List<ChatMessage> messages = chatView.getCurrentMessages();

        // Gracefully handle cases where no session is selected or the conversation has no messages yet.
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
            // Open the system save dialog (FileChooser) via MarkdownExporter (Role 4).
            Optional<Path> exportedPath = markdownExporter.exportWithDialog(primaryStage, session, messages);
            if (exportedPath.isPresent()) {
                Path target = exportedPath.get();
                // Update the ChatView status bar and show a confirmation dialog with the exported file path.
                chatView.updateStatusBar("Exported to " + target.getFileName());

                Alert success = new Alert(Alert.AlertType.INFORMATION);
                success.initOwner(primaryStage);
                success.setTitle("Export Complete");
                success.setHeaderText("Conversation exported successfully");
                success.setContentText("Saved to:\n" + target.toAbsolutePath());
                success.showAndWait();
            }
        } catch (IOException ex) {
            // Route disk write errors through ChatView's centralized error handler.
            chatView.showError("Export Failed", ex);
        }
    }

    /**
     * Opens the modal Analytics & Search (Stats) dialog powered by {@link ChatAnalyticsService} (Role 4)
     * using the Java Streams API and styled with {@code /css/styles.css} (Role 4).
     *
     * <p>Displays total message count, total tokens, message breakdown by role,
     * free model count ({@code :free}), and live keyword search across messages in the active chat.</p>
     */
    private void showStatsDialog(Stage owner, ChatView chatView, ChatAnalyticsService analyticsService) {
        // Capture snapshots of the active session, messages, and loaded models from ChatView (Role 2).
        ChatSession session = chatView.getCurrentSession();
        List<ChatMessage> messages = chatView.getCurrentMessages();
        List<ModelInfo> loadedModels = chatView.getLoadedModels();

        // Compute aggregate conversation metrics in one call via ChatAnalyticsService.computeMetrics(...) (Role 4),
        // powered by Java Streams: count(), mapToInt(ChatMessage::getTokens).sum(), Collectors.groupingBy(...).
        ChatAnalyticsService.ConversationMetrics metrics = analyticsService.computeMetrics(messages);
        // Filter free OpenRouter models (:free and openrouter/free) via ChatAnalyticsService.filterFreeModels(...).
        List<ModelInfo> freeModels = analyticsService.filterFreeModels(loadedModels);

        // Create a modal Stage owned by the main application window.
        Stage statsStage = new Stage();
        statsStage.initModality(Modality.APPLICATION_MODAL);
        if (owner != null) {
            statsStage.initOwner(owner);
        }
        statsStage.setTitle("Chat Analytics & Search — DonatikovAI");
        statsStage.setMinWidth(540);
        statsStage.setMinHeight(500);
        statsStage.setResizable(true);
        statsStage.setOnShown(event -> {
            statsStage.toFront();
            statsStage.requestFocus();
        });

        // Root container styled with .settings-root from styles.css (Role 4).
        VBox root = new VBox(14);
        root.getStyleClass().add("settings-root");
        // Inherit the active theme from ChatView so the Stats dialog matches the main workspace and SettingsDialog.
        if (chatView.isDarkTheme()) {
            root.getStyleClass().add("dark-theme");
        }

        // --- Dialog header ---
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

        // --- Card 1: Summary metrics from ChatAnalyticsService (Role 4) ---
        GridPane metricsGrid = new GridPane();
        metricsGrid.getStyleClass().add("settings-grid");
        ColumnConstraints keyCol = new ColumnConstraints();
        keyCol.setMinWidth(165);
        ColumnConstraints valCol = new ColumnConstraints();
        valCol.setHgrow(Priority.ALWAYS);
        metricsGrid.getColumnConstraints().addAll(keyCol, valCol);

        // Format the per-role message breakdown (e.g., "user: 3 · assistant: 3").
        String roleBreakdown = metrics.messagesByRole().isEmpty()
                ? "No messages yet"
                : metrics.messagesByRole().entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue())
                .collect(Collectors.joining("  ·  "));

        // Summary string for free models (:free).
        String freeModelsSummary = freeModels.size() + " free / " + loadedModels.size() + " loaded";

        addMetricRow(metricsGrid, 0, "Total Messages", String.valueOf(metrics.totalMessages()));
        addMetricRow(metricsGrid, 1, "Total Tokens", String.valueOf(metrics.totalTokens()));
        addMetricRow(metricsGrid, 2, "Messages by Role", roleBreakdown);
        addMetricRow(metricsGrid, 3, "Free Models (:free)", freeModelsSummary);

        VBox metricsCard = new VBox(metricsGrid);
        metricsCard.getStyleClass().add("settings-card");

        // --- Card 2: Interactive message search via ChatAnalyticsService.searchMessages(...) ---
        Label searchHeader = new Label("Search Current Chat Messages");
        searchHeader.getStyleClass().add("field-label");

        TextField searchField = new TextField();
        searchField.setPromptText("Type a keyword to filter messages (case-insensitive)...");

        Label matchCountLabel = new Label();
        matchCountLabel.getStyleClass().add("field-hint");

        // ListView<ChatMessage> displaying matched messages with a custom cell layout.
        ListView<ChatMessage> resultsListView = new ListView<>();
        resultsListView.getStyleClass().addAll("sidebar-list", "analytics-results-list");
        resultsListView.setPrefHeight(210);
        VBox.setVgrow(resultsListView, Priority.ALWAYS);

        Label emptySearchPlaceholder = new Label(messages.isEmpty()
                ? "No messages in this conversation yet."
                : "No messages match your search query.");
        emptySearchPlaceholder.getStyleClass().add("field-hint");
        resultsListView.setPlaceholder(emptySearchPlaceholder);

        // Cell factory: split header (role on the left, timestamp and tokens on the right) + message body below.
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
                content.maxWidthProperty().bind(Bindings.max(120.0, listView.widthProperty().subtract(42)));

                box.setPadding(new Insets(5, 4, 5, 4));
                box.prefWidthProperty().bind(Bindings.max(140.0, listView.widthProperty().subtract(32)));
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

        // Helper lambda refreshes search results on every text change in searchField
        // via the Stream-based ChatAnalyticsService.searchMessages(messages, query) method (Role 4).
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

        // --- Footer with close button ---
        Button closeButton = new Button("Close");
        closeButton.getStyleClass().add("primary-button");
        closeButton.setDefaultButton(true);
        closeButton.setCancelButton(true);
        closeButton.setOnAction(event -> statsStage.close());

        HBox footer = new HBox(closeButton);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.getStyleClass().add("settings-footer");

        root.getChildren().addAll(headerBox, metricsCard, searchCard, footer);

        // Assemble the analytics scene, attach the shared /css/styles.css stylesheet, and show modally.
        Scene statsScene = new Scene(root, 600, 560);
        applyStylesheet(statsScene);
        statsStage.setScene(statsScene);
        statsStage.showAndWait();
    }

    /**
     * Formats a message role into a human-readable label for the analytics search list.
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
     * Formats a message timestamp into a compact human-readable label without raw ISO output.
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
     * Adds a single label-value row to the analytics dialog's metrics {@link GridPane}.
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
     * Attaches the Role 4 stylesheet ({@code /css/styles.css}) to the given {@link Scene},
     * safely checking that the resource exists on the classpath.
     *
     * @param scene JavaFX scene (main window or modal dialog)
     */
    private void applyStylesheet(Scene scene) {
        URL cssUrl = getClass().getResource(STYLESHEET_PATH);
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
    }

    /**
     * Fallback {@code main} method allowing {@link MainApp} to be launched directly from an IDE
     * when JavaFX modules are configured in the run configuration.
     *
     * <p>The primary recommended entry point remains {@link Launcher#main(String[])}.</p>
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        launch(args);
    }

    /**
     * Thread-safe in-memory fallback implementation of {@link ChatRepository}.
     *
     * <p>Used EXCLUSIVELY when {@link DatabaseManager#testConnection()} returns {@code false}
     * (for instance, when the MySQL server is offline during a presentation). Mirrors the behavior of
     * {@link MySqlChatRepository} (ID generation, validation, cascading message deletion,
     * newest-first session ordering, and chronological message ordering), but data only persists
     * until the application window closes.</p>
     */
    private static final class InMemoryFallbackRepository implements ChatRepository {

        /** Unique ID generator for sessions (mirrors MySQL AUTO_INCREMENT). */
        private final AtomicInteger sessionIdSequence = new AtomicInteger(1);

        /** Unique ID generator for messages (mirrors MySQL AUTO_INCREMENT). */
        private final AtomicInteger messageIdSequence = new AtomicInteger(1);

        /** Session store keyed by sessionId. */
        private final Map<Integer, ChatSession> sessions = new LinkedHashMap<>();

        /** Message store keyed by sessionId, holding chronological message lists. */
        private final Map<Integer, List<ChatMessage>> messagesBySession = new HashMap<>();

        /**
         * Creates a new in-memory session with an auto-generated ID.
         *
         * @param title chat title
         * @param model LLM model identifier
         * @return created {@link ChatSession}
         * @throws DatabaseException if the title is blank
         */
        @Override
        public synchronized ChatSession createSession(String title, String model) throws DatabaseException {
            // Mirror MySqlChatRepository's validation: blank titles are rejected.
            if (title == null || title.isBlank()) {
                throw new DatabaseException("Session title must not be null or blank.");
            }
            // Fall back to AppConfig.DEFAULT_MODEL when no model is specified.
            String effectiveModel = (model == null || model.isBlank())
                    ? AppConfig.DEFAULT_MODEL
                    : model.trim();

            // Allocate the next unique ID and instantiate the ChatSession domain object.
            int id = sessionIdSequence.getAndIncrement();
            ChatSession session = new ChatSession(id, title.trim(), effectiveModel, LocalDateTime.now());

            // Store the session and initialize an empty message list for it.
            sessions.put(id, session);
            messagesBySession.put(id, new ArrayList<>());
            return session;
        }

        /**
         * Returns all in-memory sessions sorted from newest to oldest
         * (matching {@code ORDER BY created_at DESC, id DESC} in {@link MySqlChatRepository}).
         *
         * @return list of sessions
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
         * Renames an existing session by its ID.
         *
         * @param sessionId session identifier
         * @param newTitle  new session title
         * @throws DatabaseException if the ID is invalid, the title is blank, or the session is not found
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
         * Deletes a session and all of its messages (emulating {@code ON DELETE CASCADE} from the MySQL schema).
         *
         * @param sessionId identifier of the session to delete
         * @throws DatabaseException if the session is not found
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
            // Cascade-delete all messages belonging to the removed session.
            messagesBySession.remove(sessionId);
        }

        /**
         * Persists a message in memory and assigns it a generated ID.
         *
         * @param message message to save
         * @return new {@link ChatMessage} instance with the assigned ID
         * @throws DatabaseException if message fields are invalid or the parent session does not exist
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

            // Build a persisted copy of the message with a generated ID and valid timestamp.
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

            // Append the message to the end of the session's list (preserving chronological order).
            messagesBySession
                    .computeIfAbsent(message.getSessionId(), ignored -> new ArrayList<>())
                    .add(persisted);
            return persisted;
        }

        /**
         * Returns a copy of the message list for the given session in chronological order.
         *
         * @param sessionId session identifier
         * @return list of messages (defensive copy so external mutations do not corrupt internal state)
         * @throws DatabaseException if the ID is invalid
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
