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
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import uz.inha.donatikovai.api.LlmProvider;
import uz.inha.donatikovai.api.OpenRouterProvider;
import uz.inha.donatikovai.db.ChatRepository;
import uz.inha.donatikovai.db.DatabaseManager;
import uz.inha.donatikovai.db.MySqlChatRepository;
import uz.inha.donatikovai.model.AppConfig;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatSession;
import uz.inha.donatikovai.model.ModelInfo;
import uz.inha.donatikovai.service.ChatAnalyticsService;
import uz.inha.donatikovai.service.ChatExporter;
import uz.inha.donatikovai.service.ChatService;
import uz.inha.donatikovai.service.ConfigService;
import uz.inha.donatikovai.service.MarkdownExporter;
import uz.inha.donatikovai.ui.ChatView;
import uz.inha.donatikovai.ui.SettingsDialog;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Main JavaFX application class for DonatikovAI (Composition Root wiring all 4 modules together).
 */
public class MainApp extends Application {

    private static final String WINDOW_TITLE = "DonatikovAI — Multi-LLM Desktop Client";
    private static final double DEFAULT_WIDTH = 1180.0;
    private static final double DEFAULT_HEIGHT = 760.0;
    private static final double MIN_WIDTH = 880.0;
    private static final double MIN_HEIGHT = 580.0;
    private static final String STYLESHEET_PATH = "/css/styles.css";
    private static final DateTimeFormatter STATS_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    @Override
    public void start(Stage primaryStage) {
        ConfigService configService = new ConfigService();
        ChatExporter chatExporter = new MarkdownExporter();
        ChatAnalyticsService analyticsService = new ChatAnalyticsService();

        AppConfig config = configService.load();

        DatabaseManager dbManager = DatabaseManager.getInstance();
        dbManager.configure(config);
        if (!dbManager.testConnection()) {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Database Connection Error");
            alert.setHeaderText("Cannot connect to MySQL");
            alert.setContentText(
                    "Start your local MySQL server and verify db.url / db.user / db.password in config.properties."
            );
            alert.showAndWait();
            return;
        }

        ChatRepository repository = new MySqlChatRepository(dbManager);
        LlmProvider provider = new OpenRouterProvider(config.getApiKey());
        ChatService chatService = new ChatService(repository, provider, config);
        ChatView rootView = new ChatView(chatService);

        wireIntegrations(primaryStage, rootView, chatService, configService, chatExporter, analyticsService);

        Scene scene = new Scene(rootView, DEFAULT_WIDTH, DEFAULT_HEIGHT);
        applyStylesheet(scene);

        primaryStage.setTitle(WINDOW_TITLE);
        primaryStage.setMinWidth(MIN_WIDTH);
        primaryStage.setMinHeight(MIN_HEIGHT);
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    private void wireIntegrations(
            Stage primaryStage,
            ChatView chatView,
            ChatService chatService,
            ConfigService configService,
            ChatExporter chatExporter,
            ChatAnalyticsService analyticsService) {

        chatView.setOnSettings(() -> handleOpenSettings(primaryStage, chatView, chatService, configService));
        chatView.setOnExport(() -> handleExportChat(primaryStage, chatView, chatExporter));
        chatView.setOnStats(() -> showStatsDialog(primaryStage, chatView, analyticsService));
        chatView.setOnOpenLink(url -> getHostServices().showDocument(url));
    }

    private void handleOpenSettings(
            Stage primaryStage,
            ChatView chatView,
            ChatService chatService,
            ConfigService configService) {
        Optional<AppConfig> updatedOpt = SettingsDialog.show(primaryStage, configService);
        if (updatedOpt.isEmpty()) {
            return;
        }
        chatService.updateConfig(updatedOpt.get());
        chatView.updateStatusBar("Settings saved");
        chatView.refreshModels();
    }

    private void handleExportChat(Stage primaryStage, ChatView chatView, ChatExporter chatExporter) {
        ChatSession session = chatView.getCurrentSession();
        List<ChatMessage> messages = chatView.getCurrentMessages();

        if (session == null || messages.isEmpty()) {
            Alert info = new Alert(Alert.AlertType.INFORMATION);
            info.initOwner(primaryStage);
            info.setTitle("Export Chat");
            info.setHeaderText(session == null ? "No Active Conversation" : "Conversation Is Empty");
            info.setContentText(session == null
                    ? "Create or select a chat session before exporting to Markdown."
                    : "Send at least one message before exporting.");
            info.showAndWait();
            return;
        }

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Chat Conversation");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Markdown Files (*.md)", "*.md"));
        chooser.setInitialFileName(MarkdownExporter.buildDefaultFileName(session));

        File selectedFile = chooser.showSaveDialog(primaryStage);
        if (selectedFile == null) {
            return;
        }

        try {
            Path target = selectedFile.toPath();
            chatExporter.export(session, messages, target);
            chatView.updateStatusBar("Exported to " + target.getFileName());

            Alert success = new Alert(Alert.AlertType.INFORMATION);
            success.initOwner(primaryStage);
            success.setTitle("Export Complete");
            success.setHeaderText("Conversation exported successfully");
            success.setContentText("Saved to:\n" + target.toAbsolutePath());
            success.showAndWait();
        } catch (IOException ex) {
            chatView.showError("Export Failed", ex);
        }
    }

    private void showStatsDialog(Stage owner, ChatView chatView, ChatAnalyticsService analyticsService) {
        ChatSession session = chatView.getCurrentSession();
        List<ChatMessage> messages = chatView.getCurrentMessages();
        List<ModelInfo> loadedModels = chatView.getLoadedModels();

        ChatAnalyticsService.ConversationMetrics metrics = analyticsService.computeMetrics(messages);
        List<ModelInfo> freeModels = analyticsService.filterFreeModels(loadedModels);

        Stage statsStage = new Stage();
        statsStage.initModality(Modality.APPLICATION_MODAL);
        if (owner != null) {
            statsStage.initOwner(owner);
        }
        statsStage.setTitle("Chat Analytics & Search — DonatikovAI");
        statsStage.setMinWidth(540);
        statsStage.setMinHeight(480);

        VBox root = new VBox(14);
        root.getStyleClass().add("settings-root");
        if (chatView.isDarkTheme()) {
            root.getStyleClass().add("dark-theme");
        }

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

        GridPane metricsGrid = new GridPane();
        metricsGrid.getStyleClass().add("settings-grid");
        ColumnConstraints keyCol = new ColumnConstraints();
        keyCol.setMinWidth(165);
        ColumnConstraints valCol = new ColumnConstraints();
        valCol.setHgrow(Priority.ALWAYS);
        metricsGrid.getColumnConstraints().addAll(keyCol, valCol);

        String roleBreakdown = metrics.messagesByRole().isEmpty()
                ? "No messages yet"
                : metrics.messagesByRole().entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue())
                .collect(Collectors.joining("  ·  "));

        addMetricRow(metricsGrid, 0, "Total Messages", String.valueOf(metrics.totalMessages()));
        addMetricRow(metricsGrid, 1, "Total Tokens", String.valueOf(metrics.totalTokens()));
        addMetricRow(metricsGrid, 2, "Messages by Role", roleBreakdown);
        addMetricRow(metricsGrid, 3, "Free Models (:free)", freeModels.size() + " free / " + loadedModels.size() + " loaded");

        VBox metricsCard = new VBox(metricsGrid);
        metricsCard.getStyleClass().add("settings-card");

        Label searchHeader = new Label("Search Current Chat Messages");
        searchHeader.getStyleClass().add("field-label");

        TextField searchField = new TextField();
        searchField.setPromptText("Type a keyword to filter messages (case-insensitive)...");

        Label matchCountLabel = new Label();
        matchCountLabel.getStyleClass().add("field-hint");

        ListView<ChatMessage> resultsListView = new ListView<>();
        resultsListView.getStyleClass().addAll("sidebar-list", "analytics-results-list");
        resultsListView.setPrefHeight(210);
        VBox.setVgrow(resultsListView, Priority.ALWAYS);

        Label placeholder = new Label(messages.isEmpty()
                ? "No messages in this conversation yet."
                : "No messages match your search query.");
        placeholder.getStyleClass().add("field-hint");
        resultsListView.setPlaceholder(placeholder);

        resultsListView.setCellFactory(listView -> new ListCell<>() {
            private final Label metaLabel = new Label();
            private final Label contentLabel = new Label();
            private final VBox box = new VBox(3, metaLabel, contentLabel);

            {
                metaLabel.getStyleClass().add("analytics-result-time");
                contentLabel.getStyleClass().add("analytics-result-content");
                contentLabel.setWrapText(true);
                box.setPadding(new Insets(4, 2, 4, 2));
            }

            @Override
            protected void updateItem(ChatMessage item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    String role = "user".equalsIgnoreCase(item.getRole()) ? "You" : "Assistant";
                    String time = item.getCreatedAt() != null ? STATS_DATE_FORMATTER.format(item.getCreatedAt()) : "";
                    metaLabel.setText(role + " · " + time + " · " + item.getTokens() + " tok");
                    contentLabel.setText(item.getContent() != null ? item.getContent() : "");
                    contentLabel.setMaxWidth(Math.max(180.0, listView.getWidth() - 48.0));
                    setText(null);
                    setGraphic(box);
                }
            }
        });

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

        Button closeButton = new Button("Close");
        closeButton.getStyleClass().add("primary-button");
        closeButton.setDefaultButton(true);
        closeButton.setCancelButton(true);
        closeButton.setOnAction(event -> statsStage.close());

        HBox footer = new HBox(closeButton);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.getStyleClass().add("settings-footer");

        root.getChildren().addAll(headerBox, metricsCard, searchCard, footer);

        Scene statsScene = new Scene(root, 600, 540);
        applyStylesheet(statsScene);
        statsStage.setScene(statsScene);
        statsStage.showAndWait();
    }

    private static void addMetricRow(GridPane grid, int rowIndex, String labelText, String valueText) {
        Label keyLabel = new Label(labelText);
        keyLabel.getStyleClass().add("field-label");
        Label valueLabel = new Label(valueText);
        valueLabel.getStyleClass().add("field-hint");
        valueLabel.setWrapText(true);
        grid.add(keyLabel, 0, rowIndex);
        grid.add(valueLabel, 1, rowIndex);
    }

    private void applyStylesheet(Scene scene) {
        URL cssUrl = getClass().getResource(STYLESHEET_PATH);
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
    }
}
