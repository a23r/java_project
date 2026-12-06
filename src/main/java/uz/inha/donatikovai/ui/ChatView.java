package uz.inha.donatikovai.ui;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.util.Duration;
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
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Main desktop chat workspace for DonatikovAI built on JavaFX {@link BorderPane}.
 *
 * <p>Layout architecture (ChatGPT Desktop + Kimi Code):
 * <ul>
 *   <li><b>Collapsible Left Sidebar (256px):</b> brand mark, New Chat action with keycap hint,
 *       live session search, compact session list with hover/context Rename & Delete actions,
 *       and utility navigation footer (Analytics, Export, Theme toggle, Settings).</li>
 *   <li><b>Minimal Header (48px):</b> sidebar toggle, model selector, {@code :free} filter chip,
 *       session token counter, and {@code Live / Mock} status dot chip.</li>
 *   <li><b>Centered Conversation Stream (max 760px):</b> right-aligned neutral user messages paired
 *       with borderless Markdown assistant prose and Kimi-style code blocks with Copy actions.</li>
 *   <li><b>Grounded Composer (max 760px):</b> unified input container with nested monochrome Send
 *       button and quiet monospace status bar.</li>
 * </ul>
 */
public class ChatView extends BorderPane {

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");
    private static final int AUTO_TITLE_MAX_LENGTH = 36;
    private static final double SIDEBAR_WIDTH = 256.0;

    private static final Pattern INLINE_MARKDOWN_PATTERN = Pattern.compile(
            "`([^`]+)`|\\*\\*\\*(.+?)\\*\\*\\*|\\*\\*(.+?)\\*\\*|__(.+?)__|\\*(?!\\s)(.+?)(?<!\\s)\\*|\\[([^\\]]+)]\\(([^)]+)\\)"
    );
    private static final Pattern ORDERED_LIST_PATTERN = Pattern.compile("^\\s*(\\d+\\.)\\s+(.*)$");

    private final ChatService chatService;
    private final String dbStatusText;
    private final boolean showDbFallbackBanner;

    private final ObservableList<ChatSession> sessionItems = FXCollections.observableArrayList();
    private final FilteredList<ChatSession> filteredSessions = new FilteredList<>(sessionItems, s -> true);
    private final List<ModelInfo> allLoadedModels = new ArrayList<>();
    private final List<ChatMessage> currentMessages = new ArrayList<>();
    private final Map<Integer, String> messageModelById = new HashMap<>();

    // --- Sidebar controls ---
    private VBox sidebarPane;
    private Button newChatButton;
    private TextField sidebarSearchField;
    private ListView<ChatSession> sessionListView;
    private Button themeToggleButton;
    private boolean sidebarVisible = true;

    // --- Header controls ---
    private Button expandSidebarButton;
    private Label headerTitleLabel;
    private ComboBox<ModelInfo> modelComboBox;
    private ToggleButton freeOnlyToggle;
    private ToggleButton webSearchToggle;
    private Label tokenCounterLabel;
    private ToggleButton modeToggleButton;
    private Region modeStatusDot;

    // --- Chat stream & empty state controls ---
    private ScrollPane chatScrollPane;
    private VBox messagesContainer;
    private StackPane emptyStateWrapper;
    private StackPane emptyComposerSlot;
    private Label emptyGreetingLabel;

    // --- Composer controls ---
    private StackPane bottomComposerDock;
    private VBox composerColumn;
    private TextArea messageInput;
    private Button sendButton;
    private Label statusLabel;
    private Label shortcutHintLabel;

    // --- Role 4 integration hooks ---
    private Runnable onExportHandler;
    private Runnable onStatsHandler;
    private Runnable onSettingsHandler;
    private Consumer<Boolean> onWebSearchToggledHandler;

    // --- Runtime state ---
    private ChatSession currentSession;
    private boolean streaming;
    private boolean suppressSelectionListener;
    private VBox activeStreamingRow;
    private VBox activeStreamingContentBox;
    private StringBuilder activeStreamingBuffer;
    private Label activeStreamingMetaLabel;
    private boolean activeStreamingHasTokens;

    public ChatView(ChatService chatService) {
        this(chatService, "MySQL connected", false);
    }

    public ChatView(ChatService chatService, String dbStatusText) {
        this(chatService, dbStatusText, false);
    }

    public ChatView(ChatService chatService, String dbStatusText, boolean showDbFallbackBanner) {
        Icons.ensureFontsLoaded();
        this.chatService = Objects.requireNonNull(chatService, "ChatService must not be null");
        this.dbStatusText = normalizeDbStatus(dbStatusText);
        this.showDbFallbackBanner = showDbFallbackBanner;

        getStyleClass().addAll("app-root", "chat-root", "dark-theme");

        this.onExportHandler = () -> showIntegrationInfo(
                "Export Chat",
                "Markdown export hook is ready.",
                "Attach MarkdownExporter via ChatView.setOnExport(Runnable)."
        );
        this.onStatsHandler = () -> showIntegrationInfo(
                "Analytics & Search",
                "Analytics hook is ready.",
                "Attach ChatAnalyticsService via ChatView.setOnStats(Runnable)."
        );
        this.onSettingsHandler = () -> showIntegrationInfo(
                "Settings",
                "Settings dialog hook is ready.",
                "Attach SettingsDialog via ChatView.setOnSettings(Runnable)."
        );

        sidebarPane = buildSidebar();
        bottomComposerDock = buildComposerArea();

        BorderPane workspaceMain = new BorderPane();
        workspaceMain.getStyleClass().add("workspace-main");
        workspaceMain.setTop(buildChatHeader());
        workspaceMain.setCenter(buildCenterChatArea());
        workspaceMain.setBottom(bottomComposerDock);

        setLeft(sidebarPane);
        setCenter(workspaceMain);

        // Keyboard shortcuts: Ctrl+N for new chat, Ctrl+B to toggle sidebar.
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.isControlDown() && event.getCode() == KeyCode.N) {
                event.consume();
                handleNewChat();
            } else if (event.isControlDown() && event.getCode() == KeyCode.B) {
                event.consume();
                toggleSidebar();
            }
        });

        updateThemeButtonAppearance();
        updateWebSearchToggleState();
        updateSessionTokenCounter();
        updateStatusBar("Ready");

        refreshModels();
        refreshSessions();
    }

    // =========================================================================
    // SIDEBAR (256px, collapsible)
    // =========================================================================

    private VBox buildSidebar() {
        VBox sidebar = new VBox(8);
        sidebar.setPrefWidth(SIDEBAR_WIDTH);
        sidebar.setMinWidth(SIDEBAR_WIDTH);
        sidebar.setMaxWidth(SIDEBAR_WIDTH);
        sidebar.getStyleClass().add("sidebar");

        // Brand row + collapse button
        Label brandLabel = new Label("DonatikovAI");
        brandLabel.getStyleClass().add("brand-title");

        Region brandSpacer = new Region();
        HBox.setHgrow(brandSpacer, Priority.ALWAYS);

        Button collapseButton = new Button();
        collapseButton.setGraphic(Icons.panelLeft(15));
        collapseButton.getStyleClass().add("icon-button");
        collapseButton.setTooltip(new Tooltip("Hide sidebar (Ctrl+B)"));
        collapseButton.setOnAction(event -> toggleSidebar());

        HBox brandRow = new HBox(8, Icons.brandMark(16), brandLabel, brandSpacer, collapseButton);
        brandRow.setAlignment(Pos.CENTER_LEFT);
        brandRow.getStyleClass().add("sidebar-brand-row");

        // New chat button with Ctrl+N keycap
        Label newChatText = new Label("New chat");
        newChatText.getStyleClass().add("field-label");
        Region newChatSpacer = new Region();
        HBox.setHgrow(newChatSpacer, Priority.ALWAYS);
        Label keycap = new Label("Ctrl+N");
        keycap.getStyleClass().add("keycap");

        HBox newChatGraphic = new HBox(8, Icons.plus(15), newChatText, newChatSpacer, keycap);
        newChatGraphic.setAlignment(Pos.CENTER_LEFT);
        newChatGraphic.setMaxWidth(Double.MAX_VALUE);

        newChatButton = new Button();
        newChatButton.setGraphic(newChatGraphic);
        newChatButton.setMaxWidth(Double.MAX_VALUE);
        newChatButton.getStyleClass().add("new-chat-button");
        newChatButton.setOnAction(event -> handleNewChat());

        // Compact search input for sessions
        sidebarSearchField = new TextField();
        sidebarSearchField.setPromptText("Search chats");
        sidebarSearchField.getStyleClass().add("sidebar-search-field");
        HBox.setHgrow(sidebarSearchField, Priority.ALWAYS);

        HBox searchBox = new HBox(6, Icons.search(14), sidebarSearchField);
        searchBox.setAlignment(Pos.CENTER_LEFT);
        searchBox.getStyleClass().add("sidebar-search-box");

        sidebarSearchField.focusedProperty().addListener((obs, oldVal, focused) -> {
            if (focused) {
                if (!searchBox.getStyleClass().contains("composer-focused")) {
                    searchBox.getStyleClass().add("composer-focused");
                }
            } else {
                searchBox.getStyleClass().remove("composer-focused");
            }
        });

        sidebarSearchField.textProperty().addListener((obs, oldVal, query) -> {
            String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
            filteredSessions.setPredicate(session -> {
                if (needle.isEmpty()) {
                    return true;
                }
                String title = session.getTitle() != null ? session.getTitle().toLowerCase(Locale.ROOT) : "";
                String model = session.getModel() != null ? session.getModel().toLowerCase(Locale.ROOT) : "";
                return title.contains(needle) || model.contains(needle);
            });
        });

        Label sectionLabel = new Label("Recent");
        sectionLabel.getStyleClass().add("sidebar-section-label");

        sessionListView = new ListView<>(filteredSessions);
        sessionListView.getStyleClass().addAll("sidebar-list", "session-list");
        sessionListView.setPlaceholder(createMutedLabel("No conversations yet"));
        VBox.setVgrow(sessionListView, Priority.ALWAYS);

        sessionListView.setCellFactory(listView -> createSessionListCell());

        sessionListView.getSelectionModel().selectedItemProperty().addListener((obs, oldSession, newSession) -> {
            if (suppressSelectionListener) {
                return;
            }
            if (streaming) {
                suppressSelectionListener = true;
                sessionListView.getSelectionModel().select(oldSession);
                suppressSelectionListener = false;
                return;
            }
            onSessionSelected(newSession);
        });

        // Bottom utilities footer
        Region divider = new Region();
        divider.getStyleClass().add("sidebar-divider");

        Button statsNavButton = createSidebarNavButton("Analytics & search", Icons.barChart(15));
        statsNavButton.setOnAction(event -> {
            if (onStatsHandler != null) {
                onStatsHandler.run();
            }
        });

        Button exportNavButton = createSidebarNavButton("Export Markdown", Icons.download(15));
        exportNavButton.setOnAction(event -> {
            if (onExportHandler != null) {
                onExportHandler.run();
            }
        });

        themeToggleButton = createSidebarNavButton("Light mode", Icons.sun(15));
        themeToggleButton.setOnAction(event -> setDarkTheme(!isDarkTheme()));

        Button settingsNavButton = createSidebarNavButton("Settings", Icons.settings(15));
        settingsNavButton.setOnAction(event -> {
            if (onSettingsHandler != null) {
                onSettingsHandler.run();
            }
        });

        VBox footer = new VBox(2, statsNavButton, exportNavButton, themeToggleButton, settingsNavButton);
        footer.getStyleClass().add("sidebar-footer");

        sidebar.getChildren().addAll(
                brandRow,
                newChatButton,
                searchBox,
                sectionLabel,
                sessionListView,
                divider,
                footer
        );
        return sidebar;
    }

    private ListCell<ChatSession> createSessionListCell() {
        return new ListCell<>() {
            private final Label titleLabel = new Label();
            private final Label modelSubLabel = new Label();
            private final VBox textCol = new VBox(2, titleLabel, modelSubLabel);
            private final Button renameIconBtn = new Button();
            private final Button deleteIconBtn = new Button();
            private final HBox actionsBox = new HBox(2, renameIconBtn, deleteIconBtn);
            private final HBox rowBox = new HBox(6, textCol, actionsBox);

            {
                titleLabel.getStyleClass().add("session-cell-title");
                titleLabel.setMaxWidth(Double.MAX_VALUE);
                modelSubLabel.getStyleClass().add("session-cell-model");
                modelSubLabel.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(textCol, Priority.ALWAYS);

                renameIconBtn.setGraphic(Icons.pencil(13));
                renameIconBtn.getStyleClass().addAll("session-row-action", "icon-button");
                renameIconBtn.setTooltip(new Tooltip("Rename"));
                renameIconBtn.setOnAction(event -> {
                    event.consume();
                    ChatSession item = getItem();
                    if (item != null) {
                        handleRenameSession(item);
                    }
                });

                deleteIconBtn.setGraphic(Icons.trash(13));
                deleteIconBtn.getStyleClass().addAll("session-row-action", "icon-button", "danger-icon-button");
                deleteIconBtn.setTooltip(new Tooltip("Delete"));
                deleteIconBtn.setOnAction(event -> {
                    event.consume();
                    ChatSession item = getItem();
                    if (item != null) {
                        handleDeleteSession(item);
                    }
                });

                actionsBox.setAlignment(Pos.CENTER_RIGHT);
                actionsBox.setVisible(false);
                actionsBox.setManaged(false);

                rowBox.setAlignment(Pos.CENTER_LEFT);
                rowBox.setPadding(new Insets(3, 2, 3, 2));

                hoverProperty().addListener((obs, oldVal, hovered) -> updateRowActionsVisibility());
                selectedProperty().addListener((obs, oldVal, selected) -> updateRowActionsVisibility());

                MenuItem renameMenu = new MenuItem("Rename");
                renameMenu.setOnAction(e -> {
                    if (getItem() != null) {
                        handleRenameSession(getItem());
                    }
                });
                MenuItem deleteMenu = new MenuItem("Delete");
                deleteMenu.setOnAction(e -> {
                    if (getItem() != null) {
                        handleDeleteSession(getItem());
                    }
                });
                setContextMenu(new ContextMenu(renameMenu, deleteMenu));
            }

            private void updateRowActionsVisibility() {
                boolean show = !isEmpty() && getItem() != null && (isHover() || isSelected()) && !streaming;
                actionsBox.setVisible(show);
                actionsBox.setManaged(show);
            }

            @Override
            protected void updateItem(ChatSession session, boolean empty) {
                super.updateItem(session, empty);
                if (empty || session == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    titleLabel.setText(session.getTitle());
                    modelSubLabel.setText(shortenModelName(session.getModel()));
                    setText(null);
                    setGraphic(rowBox);
                    updateRowActionsVisibility();
                }
            }
        };
    }

    private void toggleSidebar() {
        sidebarVisible = !sidebarVisible;
        setLeft(sidebarVisible ? sidebarPane : null);
        if (expandSidebarButton != null) {
            expandSidebarButton.setVisible(!sidebarVisible);
            expandSidebarButton.setManaged(!sidebarVisible);
        }
    }

    // =========================================================================
    // MINIMAL HEADER (48px)
    // =========================================================================

    private HBox buildChatHeader() {
        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("chat-header");

        expandSidebarButton = new Button();
        expandSidebarButton.setGraphic(Icons.panelLeft(15));
        expandSidebarButton.getStyleClass().add("icon-button");
        expandSidebarButton.setTooltip(new Tooltip("Show sidebar (Ctrl+B)"));
        expandSidebarButton.setVisible(false);
        expandSidebarButton.setManaged(false);
        expandSidebarButton.setOnAction(event -> toggleSidebar());

        headerTitleLabel = new Label("New conversation");
        headerTitleLabel.getStyleClass().add("chat-header-title");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        tokenCounterLabel = new Label("0 tok");
        tokenCounterLabel.getStyleClass().add("token-counter");

        modeStatusDot = new Region();
        modeStatusDot.getStyleClass().add("status-dot");

        modeToggleButton = new ToggleButton();
        modeToggleButton.setGraphic(modeStatusDot);
        modeToggleButton.getStyleClass().add("mode-chip");
        modeToggleButton.setSelected(chatService.isOfflineMode());
        modeToggleButton.setTooltip(new Tooltip("Switch between Live OpenRouter API and Offline Mock provider"));
        updateModeToggleAppearance();
        modeToggleButton.setOnAction(event -> handleModeToggle());

        header.getChildren().addAll(
                expandSidebarButton,
                headerTitleLabel,
                spacer,
                tokenCounterLabel,
                modeToggleButton
        );
        return header;
    }

    // =========================================================================
    // CENTER CONVERSATION STREAM (760px centered reading column)
    // =========================================================================

    private VBox buildCenterChatArea() {
        VBox centerWrapper = new VBox();
        centerWrapper.getStyleClass().addAll("chat-area", "chat-center");

        if (showDbFallbackBanner) {
            HBox warningBanner = new HBox(8);
            warningBanner.setAlignment(Pos.CENTER_LEFT);
            warningBanner.getStyleClass().add("db-fallback-banner");

            Label warningText = new Label(
                    "MySQL is offline — running in temporary in-memory mode. Chats will not persist after restart."
            );
            warningText.setWrapText(true);
            warningText.getStyleClass().add("db-fallback-text");

            warningBanner.getChildren().addAll(Icons.alertTriangle(14), warningText);
            centerWrapper.getChildren().add(warningBanner);
        }

        messagesContainer = new VBox(24);
        messagesContainer.getStyleClass().add("messages-container");
        messagesContainer.setFillWidth(true);

        StackPane messagesWrapper = new StackPane(messagesContainer);
        StackPane.setAlignment(messagesContainer, Pos.TOP_CENTER);
        messagesWrapper.getStyleClass().add("messages-wrapper");

        chatScrollPane = new ScrollPane(messagesWrapper);
        chatScrollPane.setFitToWidth(true);
        chatScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        chatScrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        chatScrollPane.getStyleClass().addAll("chat-scroll", "chat-scroll-pane");

        emptyStateWrapper = buildEmptyStateArea();

        StackPane centerStack = new StackPane(chatScrollPane, emptyStateWrapper);
        centerStack.getStyleClass().add("chat-center-stack");
        VBox.setVgrow(centerStack, Priority.ALWAYS);

        showEmptyMessagesPlaceholder();

        centerWrapper.getChildren().add(centerStack);
        return centerWrapper;
    }

    private StackPane buildEmptyStateArea() {
        javafx.scene.Node brandGlyph = Icons.brandMark(24);
        StackPane brandHolder = new StackPane(brandGlyph);
        brandHolder.getStyleClass().add("empty-brand-mark");

        emptyGreetingLabel = new Label(resolveGreeting());
        emptyGreetingLabel.getStyleClass().add("empty-state-title");

        Label subtitle = new Label("What are we working on?");
        subtitle.setWrapText(true);
        subtitle.getStyleClass().add("empty-state-subtitle");

        VBox heroBox = new VBox(6, brandHolder, emptyGreetingLabel, subtitle);
        heroBox.setAlignment(Pos.CENTER);
        VBox.setMargin(brandHolder, new Insets(0, 0, 4, 0));

        emptyComposerSlot = new StackPane();
        emptyComposerSlot.setAlignment(Pos.CENTER);
        emptyComposerSlot.setMaxWidth(760);
        emptyComposerSlot.getStyleClass().add("empty-composer-slot");

        // Left column: quiet single-line developer starter prompts
        Label promptsHeading = new Label("Start with");
        promptsHeading.getStyleClass().add("empty-section-label");

        VBox promptsColumn = new VBox(
                2,
                promptsHeading,
                createStarterPromptRow(
                        "Review code for bugs and edge cases",
                        "Review this code for bugs, edge cases, and readability:\n\n"
                ),
                createStarterPromptRow(
                        "Explain a system design trade-off",
                        "Compare the architecture trade-offs between "
                ),
                createStarterPromptRow(
                        "Write an optimized SQL query",
                        "Write a clean, indexed SQL query to "
                ),
                createStarterPromptRow(
                        "Diagnose a stack trace step by step",
                        "Help me diagnose this error and stack trace:\n\n"
                )
        );
        promptsColumn.setFillWidth(true);
        HBox.setHgrow(promptsColumn, Priority.ALWAYS);

        // Right column: quiet desktop keyboard shortcuts
        Label shortcutsHeading = new Label("Shortcuts");
        shortcutsHeading.getStyleClass().add("empty-section-label");

        VBox shortcutsColumn = new VBox(
                2,
                shortcutsHeading,
                createShortcutRow("New chat", "Ctrl+N"),
                createShortcutRow("Toggle sidebar", "Ctrl+B"),
                createShortcutRow("Send message", "Enter"),
                createShortcutRow("New line", "Shift+Enter")
        );
        shortcutsColumn.setFillWidth(true);
        shortcutsColumn.setMinWidth(210);
        shortcutsColumn.setPrefWidth(220);
        shortcutsColumn.setMaxWidth(240);
        shortcutsColumn.getStyleClass().add("empty-shortcuts-col");

        HBox quickStartRow = new HBox(32, promptsColumn, shortcutsColumn);
        quickStartRow.setAlignment(Pos.TOP_LEFT);
        quickStartRow.setMaxWidth(760);
        quickStartRow.getStyleClass().add("empty-quickstart");

        VBox emptyContent = new VBox(22, heroBox, emptyComposerSlot, quickStartRow);
        emptyContent.setAlignment(Pos.CENTER);
        emptyContent.setFillWidth(true);
        emptyContent.setMaxWidth(760);
        emptyContent.getStyleClass().add("empty-state");

        StackPane wrapper = new StackPane(emptyContent);
        StackPane.setAlignment(emptyContent, Pos.CENTER);
        wrapper.getStyleClass().add("empty-state-wrapper");
        return wrapper;
    }

    private Button createStarterPromptRow(String labelText, String promptTemplate) {
        Label textLabel = new Label(labelText);
        textLabel.getStyleClass().add("empty-prompt-text");
        textLabel.setMaxWidth(Double.MAX_VALUE);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        javafx.scene.Node arrow = Icons.arrowUpRight(13);

        HBox rowContent = new HBox(8, textLabel, spacer, arrow);
        rowContent.setAlignment(Pos.CENTER_LEFT);
        rowContent.setMaxWidth(Double.MAX_VALUE);

        Button rowButton = new Button();
        rowButton.setGraphic(rowContent);
        rowButton.setMaxWidth(Double.MAX_VALUE);
        rowButton.getStyleClass().add("empty-prompt-row");
        rowButton.setOnAction(event -> applyStarterPrompt(promptTemplate));
        return rowButton;
    }

    private HBox createShortcutRow(String actionText, String keysText) {
        Label actionLabel = new Label(actionText);
        actionLabel.getStyleClass().add("empty-shortcut-label");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label kbdLabel = new Label(keysText);
        kbdLabel.getStyleClass().add("empty-kbd");

        HBox row = new HBox(10, actionLabel, spacer, kbdLabel);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("empty-shortcut-row");
        return row;
    }

    private void applyStarterPrompt(String promptTemplate) {
        if (streaming || messageInput == null) {
            return;
        }
        messageInput.setText(promptTemplate);
        messageInput.requestFocus();
        messageInput.positionCaret(promptTemplate.length());
    }

    private static String resolveGreeting() {
        int hour = LocalTime.now().getHour();
        if (hour >= 5 && hour < 12) {
            return "Good morning";
        }
        if (hour >= 12 && hour < 18) {
            return "Good afternoon";
        }
        return "Good evening";
    }

    // =========================================================================
    // GROUNDED COMPOSER (760px centered column)
    // =========================================================================

    private StackPane buildComposerArea() {
        final double singleLineHeight = 34.0;
        final double maxInputHeight = 180.0;
        final double verticalInsets = 16.0;

        messageInput = new TextArea();
        messageInput.setPromptText("Message DonatikovAI");
        messageInput.setWrapText(true);
        messageInput.setPrefRowCount(1);
        messageInput.setMinHeight(singleLineHeight);
        messageInput.setPrefHeight(singleLineHeight);
        messageInput.setMaxHeight(maxInputHeight);
        messageInput.getStyleClass().add("message-input");
        HBox.setHgrow(messageInput, Priority.ALWAYS);

        Text measureHelper = new Text();
        Runnable updateComposerHeight = () -> {
            String raw = messageInput.getText();
            double targetHeight;
            if (raw == null || raw.isEmpty()) {
                targetHeight = singleLineHeight;
            } else {
                double wrapWidth = messageInput.getWidth() > 40 ? messageInput.getWidth() - 18.0 : 640.0;
                measureHelper.setFont(messageInput.getFont());
                measureHelper.setWrappingWidth(wrapWidth);
                measureHelper.setText(raw.endsWith("\n") ? raw + " " : raw);
                double measured = Math.ceil(measureHelper.getLayoutBounds().getHeight()) + verticalInsets;
                targetHeight = Math.max(singleLineHeight, Math.min(maxInputHeight, measured));
            }
            if (Math.abs(messageInput.getPrefHeight() - targetHeight) > 0.5) {
                messageInput.setMinHeight(targetHeight);
                messageInput.setPrefHeight(targetHeight);
            }
        };

        messageInput.textProperty().addListener((obs, oldVal, newVal) -> updateComposerHeight.run());
        messageInput.widthProperty().addListener((obs, oldVal, newVal) -> updateComposerHeight.run());
        messageInput.fontProperty().addListener((obs, oldVal, newVal) -> updateComposerHeight.run());

        messageInput.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER && !event.isShiftDown()) {
                event.consume();
                handleSendMessage();
            }
        });

        sendButton = new Button();
        sendButton.setGraphic(Icons.arrowUp(15));
        sendButton.getStyleClass().add("send-button");
        sendButton.setTooltip(new Tooltip("Send (Enter)"));
        sendButton.setOnAction(event -> handleSendMessage());

        modelComboBox = new ComboBox<>();
        modelComboBox.setPrefWidth(240);
        modelComboBox.setMaxWidth(280);
        modelComboBox.setPromptText("Loading models...");
        modelComboBox.getStyleClass().add("model-selector");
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
        modelComboBox.setCellFactory(listView -> new ListCell<>() {
            @Override
            protected void updateItem(ModelInfo item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.toString() + "  ·  " + item.getId());
                }
            }
        });

        freeOnlyToggle = new ToggleButton(":free");
        freeOnlyToggle.getStyleClass().add("free-chip");
        freeOnlyToggle.setTooltip(new Tooltip("Show only free OpenRouter models"));
        freeOnlyToggle.setOnAction(event -> applyModelFilter());

        webSearchToggle = new ToggleButton("Web");
        webSearchToggle.setGraphic(Icons.globe(13));
        webSearchToggle.getStyleClass().add("web-search-chip");
        webSearchToggle.setSelected(chatService.isWebSearchEnabled());
        webSearchToggle.setTooltip(new Tooltip(
                "Web Search (OpenRouter :web plugin) — fetches live web results and may incur search credits"
        ));
        webSearchToggle.setOnAction(event -> handleWebSearchToggle());

        Region toolbarSpacer = new Region();
        HBox.setHgrow(toolbarSpacer, Priority.ALWAYS);

        HBox composerToolbar = new HBox(6, modelComboBox, freeOnlyToggle, webSearchToggle, toolbarSpacer, sendButton);
        composerToolbar.setAlignment(Pos.CENTER_LEFT);
        composerToolbar.getStyleClass().add("composer-toolbar");

        VBox composerBox = new VBox(4, messageInput, composerToolbar);
        composerBox.setFillWidth(true);
        composerBox.getStyleClass().add("composer-box");

        messageInput.focusedProperty().addListener((obs, oldVal, focused) -> {
            if (focused) {
                if (!composerBox.getStyleClass().contains("composer-focused")) {
                    composerBox.getStyleClass().add("composer-focused");
                }
            } else {
                composerBox.getStyleClass().remove("composer-focused");
            }
        });

        statusLabel = new Label();
        statusLabel.getStyleClass().add("status-label");

        Region statusSpacer = new Region();
        HBox.setHgrow(statusSpacer, Priority.ALWAYS);

        shortcutHintLabel = new Label("Enter to send · Shift+Enter for newline");
        shortcutHintLabel.getStyleClass().add("status-label");

        HBox statusBar = new HBox(12, statusLabel, statusSpacer, shortcutHintLabel);
        statusBar.setAlignment(Pos.CENTER_LEFT);
        statusBar.getStyleClass().add("status-bar");

        composerColumn = new VBox(8, composerBox, statusBar);
        composerColumn.getStyleClass().add("composer-column");
        composerColumn.setFillWidth(true);

        StackPane composerRegion = new StackPane(composerColumn);
        StackPane.setAlignment(composerColumn, Pos.CENTER);
        composerRegion.getStyleClass().add("composer-region");
        return composerRegion;
    }

    // =========================================================================
    // MODELS, SESSIONS & STREAMING LOGIC
    // =========================================================================

    public void refreshModels() {
        updateStatusBar("Loading models...");
        chatService.loadModels(
                models -> {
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

    private void applyModelFilter() {
        ModelInfo previouslySelected = modelComboBox.getValue();
        boolean onlyFree = freeOnlyToggle.isSelected();

        List<ModelInfo> filtered = onlyFree
                ? allLoadedModels.stream().filter(ModelInfo::isFree).toList()
                : new ArrayList<>(allLoadedModels);

        modelComboBox.setItems(FXCollections.observableArrayList(filtered));

        if (filtered.isEmpty()) {
            modelComboBox.setValue(null);
            modelComboBox.setPromptText(onlyFree ? "No free models" : "No models available");
            return;
        }

        if (previouslySelected != null && filtered.contains(previouslySelected)) {
            modelComboBox.setValue(previouslySelected);
            return;
        }

        String defaultModelId = chatService.getConfig().getDefaultModel();
        ModelInfo match = filtered.stream()
                .filter(m -> m.getId().equals(defaultModelId))
                .findFirst()
                .orElse(filtered.get(0));
        modelComboBox.setValue(match);
    }

    private void handleModeToggle() {
        boolean offlineMode = modeToggleButton.isSelected();
        chatService.setOfflineMode(offlineMode);
        updateModeToggleAppearance();
        updateWebSearchToggleState();
        refreshModels();
    }

    private void handleWebSearchToggle() {
        boolean enabled = webSearchToggle.isSelected();
        chatService.setWebSearchEnabled(enabled);
        if (onWebSearchToggledHandler != null) {
            onWebSearchToggledHandler.accept(enabled);
        }
        updateStatusBar(enabled ? "Web search enabled" : "Web search disabled");
    }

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
                        updateSessionTokenCounter();
                        return;
                    }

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

    private void onSessionSelected(ChatSession session) {
        this.currentSession = session;
        updateHeaderTitle();

        if (session == null) {
            currentMessages.clear();
            showEmptyMessagesPlaceholder();
            updateSessionTokenCounter();
            return;
        }

        selectModelByIdIfPresent(session.getModel());

        updateStatusBar("Loading messages...");
        chatService.loadMessages(
                session.getId(),
                messages -> {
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

    private void handleRenameSession(ChatSession target) {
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
                    target.setTitle(newTitle);
                    sessionListView.refresh();
                    updateHeaderTitle();
                    updateStatusBar("Chat renamed");
                },
                error -> showError("Failed to Rename Chat", error)
        );
    }

    private void handleDeleteSession(ChatSession target) {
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
                    boolean wasCurrent = currentSession != null && currentSession.getId() == target.getId();
                    sessionItems.remove(target);
                    if (sessionItems.isEmpty()) {
                        currentSession = null;
                        currentMessages.clear();
                        showEmptyMessagesPlaceholder();
                        updateSessionTokenCounter();
                        updateHeaderTitle();
                    } else if (wasCurrent) {
                        sessionListView.getSelectionModel().select(0);
                    }
                    updateStatusBar("Chat deleted");
                },
                error -> showError("Failed to Delete Chat", error)
        );
    }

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

        messageInput.clear();
        setEmptyStateActive(false);

        if (currentSession == null) {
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
                        updateSessionTokenCounter();
                        updateHeaderTitle();

                        startStreamingRequest(createdSession, modelId, trimmedText);
                    },
                    error -> {
                        setStreamingState(false, "Ready");
                        if (currentMessages.isEmpty()) {
                            showEmptyMessagesPlaceholder();
                        }
                        messageInput.setText(trimmedText);
                        showError("Failed to Create Chat", error);
                    }
            );
            return;
        }

        startStreamingRequest(currentSession, modelId, trimmedText);
    }

    private void startStreamingRequest(ChatSession session, String modelId, String userText) {
        setStreamingState(true, "Streaming response...");

        chatService.sendMessageStreaming(
                session,
                modelId,
                userText,
                savedUserMessage -> {
                    setEmptyStateActive(false);
                    if (currentMessages.isEmpty()) {
                        messagesContainer.getChildren().clear();
                    }
                    currentMessages.add(savedUserMessage);
                    messagesContainer.getChildren().add(createMessageRow(savedUserMessage));
                    updateSessionTokenCounter();

                    createActiveStreamingMessage(modelId);
                    scrollToBottom();
                },
                token -> {
                    if (activeStreamingContentBox == null) {
                        createActiveStreamingMessage(modelId);
                    }
                    if (!activeStreamingHasTokens) {
                        activeStreamingBuffer.setLength(0);
                        activeStreamingHasTokens = true;
                    }
                    activeStreamingBuffer.append(token);
                    renderMarkdownInto(activeStreamingContentBox, activeStreamingBuffer.toString());
                    scrollToBottom();
                },
                savedAssistantMessage -> {
                    if (savedAssistantMessage.getId() > 0 && modelId != null && !modelId.isBlank()) {
                        messageModelById.put(savedAssistantMessage.getId(), modelId);
                    }
                    currentMessages.add(savedAssistantMessage);
                    if (activeStreamingContentBox != null) {
                        renderMarkdownInto(activeStreamingContentBox, savedAssistantMessage.getContent());
                    }
                    if (activeStreamingMetaLabel != null) {
                        activeStreamingMetaLabel.setText(formatMessageMeta(savedAssistantMessage, modelId));
                    }
                    clearActiveStreamingReferences();
                    updateSessionTokenCounter();
                    setStreamingState(false, "Ready");
                    scrollToBottom();
                },
                error -> {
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
    // MESSAGE RENDERING (User bubble right, borderless Assistant prose left)
    // =========================================================================

    private void renderMessages(List<ChatMessage> messages) {
        currentMessages.clear();
        messagesContainer.getChildren().clear();

        if (messages == null || messages.isEmpty()) {
            showEmptyMessagesPlaceholder();
            updateSessionTokenCounter();
            return;
        }

        setEmptyStateActive(false);
        currentMessages.addAll(messages);
        for (ChatMessage message : messages) {
            messagesContainer.getChildren().add(createMessageRow(message));
        }
        updateSessionTokenCounter();
        scrollToBottom();
    }

    private Region createMessageRow(ChatMessage message) {
        boolean isUser = "user".equalsIgnoreCase(message.getRole());

        if (isUser) {
            Label bodyLabel = new Label(message.getContent() != null ? message.getContent() : "");
            bodyLabel.setWrapText(true);
            bodyLabel.getStyleClass().add("message-content");

            VBox bubble = new VBox(bodyLabel);
            bubble.setMaxWidth(540);
            bubble.getStyleClass().add("user-bubble");

            Label metaLabel = new Label(formatMessageMeta(message));
            metaLabel.getStyleClass().add("message-meta");

            VBox userColumn = new VBox(5, bubble, metaLabel);
            userColumn.setAlignment(Pos.CENTER_RIGHT);

            HBox row = new HBox(userColumn);
            row.setAlignment(Pos.CENTER_RIGHT);
            row.getStyleClass().add("message-row");
            return row;
        }

        VBox markdownBox = new VBox(10);
        markdownBox.getStyleClass().add("markdown-body");
        renderMarkdownInto(markdownBox, message.getContent() != null ? message.getContent() : "");

        Label metaLabel = new Label(formatMessageMeta(message));
        metaLabel.getStyleClass().add("message-meta");

        VBox assistantBlock = new VBox(8, markdownBox, metaLabel);
        assistantBlock.getStyleClass().addAll("assistant-message", "message-row");
        assistantBlock.setMaxWidth(Double.MAX_VALUE);
        return assistantBlock;
    }

    private void createActiveStreamingMessage(String modelId) {
        activeStreamingContentBox = new VBox(10);
        activeStreamingContentBox.getStyleClass().add("markdown-body");
        activeStreamingBuffer = new StringBuilder();

        Label placeholder = new Label("Thinking...");
        placeholder.getStyleClass().add("field-hint");
        activeStreamingContentBox.getChildren().add(placeholder);

        String modelLabel = resolveAssistantAuthorLabel(modelId);
        activeStreamingMetaLabel = new Label(modelLabel + " · streaming");
        activeStreamingMetaLabel.getStyleClass().add("message-meta");

        activeStreamingRow = new VBox(8, activeStreamingContentBox, activeStreamingMetaLabel);
        activeStreamingRow.getStyleClass().addAll("assistant-message", "message-row");
        activeStreamingRow.setMaxWidth(Double.MAX_VALUE);
        activeStreamingHasTokens = false;

        messagesContainer.getChildren().add(activeStreamingRow);
    }

    private void clearActiveStreamingReferences() {
        activeStreamingRow = null;
        activeStreamingContentBox = null;
        activeStreamingBuffer = null;
        activeStreamingMetaLabel = null;
        activeStreamingHasTokens = false;
    }

    // =========================================================================
    // MARKDOWN RENDERER (Pure JavaFX + Tokenized CSS + Code Block Copy)
    // =========================================================================

    private void renderMarkdownInto(VBox target, String markdown) {
        target.getChildren().clear();
        if (markdown == null || markdown.isEmpty()) {
            return;
        }

        String[] lines = markdown.replace("\r\n", "\n").split("\n", -1);
        StringBuilder paragraphBuffer = new StringBuilder();
        boolean inCodeBlock = false;
        String codeLanguage = "";
        StringBuilder codeBuffer = new StringBuilder();

        for (String line : lines) {
            String trimmed = line.trim();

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

            if (trimmed.isEmpty()) {
                flushMarkdownParagraph(target, paragraphBuffer);
                continue;
            }

            if (trimmed.equals("---") || trimmed.equals("***") || trimmed.equals("___")) {
                flushMarkdownParagraph(target, paragraphBuffer);
                Region divider = new Region();
                divider.getStyleClass().add("md-divider");
                divider.setMaxWidth(Double.MAX_VALUE);
                target.getChildren().add(divider);
                continue;
            }

            if (trimmed.startsWith("#")) {
                int hashes = 0;
                while (hashes < trimmed.length() && trimmed.charAt(hashes) == '#' && hashes < 4) {
                    hashes++;
                }
                if (hashes > 0 && hashes < trimmed.length() && trimmed.charAt(hashes) == ' ') {
                    flushMarkdownParagraph(target, paragraphBuffer);
                    String headingText = trimmed.substring(hashes + 1).trim();
                    String headingClass = switch (hashes) {
                        case 1 -> "md-h1";
                        case 2 -> "md-h2";
                        case 3 -> "md-h3";
                        default -> "md-h4";
                    };
                    TextFlow headingFlow = buildInlineMarkdownFlow(headingText, headingClass);
                    VBox.setMargin(headingFlow, new Insets(6, 0, 2, 0));
                    target.getChildren().add(headingFlow);
                    continue;
                }
            }

            if (trimmed.startsWith(">")) {
                flushMarkdownParagraph(target, paragraphBuffer);
                String quoteText = trimmed.substring(1).trim();
                TextFlow quoteFlow = buildInlineMarkdownFlow(quoteText, null);
                VBox quoteBox = new VBox(quoteFlow);
                quoteBox.getStyleClass().add("md-quote");
                target.getChildren().add(quoteBox);
                continue;
            }

            if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ")) {
                flushMarkdownParagraph(target, paragraphBuffer);
                target.getChildren().add(createMarkdownListItem("•", trimmed.substring(2).trim()));
                continue;
            }

            Matcher orderedMatcher = ORDERED_LIST_PATTERN.matcher(line);
            if (orderedMatcher.matches()) {
                flushMarkdownParagraph(target, paragraphBuffer);
                target.getChildren().add(createMarkdownListItem(orderedMatcher.group(1), orderedMatcher.group(2).trim()));
                continue;
            }

            if (paragraphBuffer.length() > 0) {
                paragraphBuffer.append('\n');
            }
            paragraphBuffer.append(line);
        }

        if (inCodeBlock) {
            target.getChildren().add(createMarkdownCodeBlock(codeLanguage, codeBuffer.toString()));
        } else {
            flushMarkdownParagraph(target, paragraphBuffer);
        }
    }

    private void flushMarkdownParagraph(VBox target, StringBuilder paragraphBuffer) {
        if (paragraphBuffer.length() == 0) {
            return;
        }
        target.getChildren().add(buildInlineMarkdownFlow(paragraphBuffer.toString(), null));
        paragraphBuffer.setLength(0);
    }

    private HBox createMarkdownListItem(String marker, String content) {
        Label markerLabel = new Label(marker);
        markerLabel.getStyleClass().add("md-list-marker");
        markerLabel.setMinWidth(Region.USE_PREF_SIZE);

        TextFlow contentFlow = buildInlineMarkdownFlow(content, null);
        HBox.setHgrow(contentFlow, Priority.ALWAYS);

        HBox row = new HBox(10, markerLabel, contentFlow);
        row.setAlignment(Pos.TOP_LEFT);
        row.setPadding(new Insets(0, 0, 0, 4));
        return row;
    }

    private VBox createMarkdownCodeBlock(String language, String code) {
        String safeCode = code != null ? code : "";
        String displayLang = (language != null && !language.isBlank())
                ? language.toLowerCase(Locale.ROOT)
                : "text";

        Label langLabel = new Label(displayLang);
        langLabel.getStyleClass().add("code-lang");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button copyButton = new Button("Copy");
        copyButton.setGraphic(Icons.copy(13));
        copyButton.getStyleClass().add("code-copy-button");
        copyButton.setOnAction(event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(safeCode);
            Clipboard.getSystemClipboard().setContent(content);

            copyButton.setText("Copied");
            copyButton.setGraphic(Icons.check(13));
            if (!copyButton.getStyleClass().contains("copied")) {
                copyButton.getStyleClass().add("copied");
            }
            PauseTransition reset = new PauseTransition(Duration.seconds(1.5));
            reset.setOnFinished(e -> {
                copyButton.setText("Copy");
                copyButton.setGraphic(Icons.copy(13));
                copyButton.getStyleClass().remove("copied");
            });
            reset.play();
        });

        HBox header = new HBox(8, langLabel, spacer, copyButton);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("md-code-header");

        Label codeLabel = new Label(safeCode);
        codeLabel.setWrapText(true);
        codeLabel.setMaxWidth(Double.MAX_VALUE);
        codeLabel.getStyleClass().add("code-text");

        VBox codeBox = new VBox(header, codeLabel);
        codeBox.getStyleClass().add("md-code-block");
        codeBox.setMaxWidth(Double.MAX_VALUE);
        return codeBox;
    }

    private TextFlow buildInlineMarkdownFlow(String text, String headingStyleClass) {
        TextFlow flow = new TextFlow();
        flow.getStyleClass().add("md-paragraph");

        Matcher matcher = INLINE_MARKDOWN_PATTERN.matcher(text);
        int lastEnd = 0;

        while (matcher.find()) {
            if (matcher.start() > lastEnd) {
                flow.getChildren().add(createMarkdownText(
                        text.substring(lastEnd, matcher.start()), headingStyleClass, false, false, false, false));
            }

            if (matcher.group(1) != null) {
                flow.getChildren().add(createMarkdownText(
                        matcher.group(1), headingStyleClass, false, false, true, false));
            } else if (matcher.group(2) != null) {
                flow.getChildren().add(createMarkdownText(
                        matcher.group(2), headingStyleClass, true, true, false, false));
            } else if (matcher.group(3) != null || matcher.group(4) != null) {
                String boldText = matcher.group(3) != null ? matcher.group(3) : matcher.group(4);
                flow.getChildren().add(createMarkdownText(
                        boldText, headingStyleClass, true, false, false, false));
            } else if (matcher.group(5) != null) {
                flow.getChildren().add(createMarkdownText(
                        matcher.group(5), headingStyleClass, false, true, false, false));
            } else if (matcher.group(6) != null) {
                flow.getChildren().add(createMarkdownText(
                        matcher.group(6), headingStyleClass, false, false, false, true));
            }

            lastEnd = matcher.end();
        }

        if (lastEnd < text.length()) {
            flow.getChildren().add(createMarkdownText(
                    text.substring(lastEnd), headingStyleClass, false, false, false, false));
        }

        return flow;
    }

    private static Text createMarkdownText(
            String content,
            String headingStyleClass,
            boolean bold,
            boolean italic,
            boolean inlineCode,
            boolean link) {
        Text t = new Text(content);
        t.getStyleClass().add("md-text");
        if (headingStyleClass != null) {
            t.getStyleClass().add(headingStyleClass);
        }
        if (bold) {
            t.getStyleClass().add("md-text-bold");
        }
        if (italic) {
            t.getStyleClass().add("md-text-italic");
        }
        if (inlineCode) {
            t.getStyleClass().add("md-inline-code");
        }
        if (link) {
            t.getStyleClass().add("md-link");
        }
        return t;
    }

    private void showEmptyMessagesPlaceholder() {
        messagesContainer.getChildren().clear();
        setEmptyStateActive(true);
    }

    private void setEmptyStateActive(boolean active) {
        if (emptyStateWrapper == null || chatScrollPane == null || composerColumn == null) {
            return;
        }

        if (active && emptyGreetingLabel != null) {
            emptyGreetingLabel.setText(resolveGreeting());
        }

        emptyStateWrapper.setVisible(active);
        emptyStateWrapper.setManaged(active);

        chatScrollPane.setVisible(!active);
        chatScrollPane.setManaged(!active);

        if (shortcutHintLabel != null) {
            shortcutHintLabel.setVisible(!active);
            shortcutHintLabel.setManaged(!active);
        }

        if (active) {
            bottomComposerDock.getChildren().remove(composerColumn);
            if (!emptyComposerSlot.getChildren().contains(composerColumn)) {
                emptyComposerSlot.getChildren().setAll(composerColumn);
            }
            bottomComposerDock.setVisible(false);
            bottomComposerDock.setManaged(false);
        } else {
            emptyComposerSlot.getChildren().remove(composerColumn);
            if (!bottomComposerDock.getChildren().contains(composerColumn)) {
                bottomComposerDock.getChildren().setAll(composerColumn);
                StackPane.setAlignment(composerColumn, Pos.CENTER);
            }
            bottomComposerDock.setVisible(true);
            bottomComposerDock.setManaged(true);
        }
    }

    private void scrollToBottom() {
        Platform.runLater(() -> {
            chatScrollPane.layout();
            chatScrollPane.setVvalue(1.0);
        });
    }

    // =========================================================================
    // ERROR HANDLING (DonatikovException -> Alert)
    // =========================================================================

    public void showError(String title, Throwable error) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> showError(title, error));
            return;
        }

        String header;
        String details;

        if (error instanceof ApiAuthException authEx) {
            header = "Authentication Failed (HTTP " + authEx.getStatusCode() + ")";
            details = "Your OpenRouter API key is missing, invalid, or rejected.\n\n"
                    + "Details: " + safeMessage(authEx) + "\n"
                    + "Tip: Open Settings to enter a valid BYOK key or switch to Mock mode.";
        } else if (error instanceof InsufficientCreditsException creditsEx) {
            header = "Insufficient Credits (HTTP " + creditsEx.getStatusCode() + ")";
            details = "Your OpenRouter account does not have enough credits for the selected paid model or web search.\n\n"
                    + "Details: " + safeMessage(creditsEx) + "\n"
                    + "Tip: Enable ':free', disable Web Search if active, or top up your OpenRouter balance.";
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
                    + "Tip: Check your internet connection, retry, or switch to Mock mode.";
        } else if (error instanceof UpstreamProviderException upstreamEx) {
            header = "Upstream Provider Unavailable (HTTP " + upstreamEx.getStatusCode() + ")";
            details = "The remote AI model gateway returned a temporary server error.\n\n"
                    + "Details: " + safeMessage(upstreamEx) + "\n"
                    + "Tip: Choose another model or switch to Mock mode.";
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
    // PUBLIC HOOKS & ACCESSORS
    // =========================================================================

    public void setOnExport(Runnable handler) {
        this.onExportHandler = handler;
    }

    public void setOnStats(Runnable handler) {
        this.onStatsHandler = handler;
    }

    public void setOnSettings(Runnable handler) {
        this.onSettingsHandler = handler;
    }

    public void setOnWebSearchToggled(Consumer<Boolean> handler) {
        this.onWebSearchToggledHandler = handler;
    }

    public void syncWebSearchToggle() {
        if (webSearchToggle == null) {
            return;
        }
        webSearchToggle.setSelected(chatService.isWebSearchEnabled());
        updateWebSearchToggleState();
    }

    public ChatService getChatService() {
        return chatService;
    }

    public ChatSession getCurrentSession() {
        return currentSession;
    }

    public List<ChatMessage> getCurrentMessages() {
        return Collections.unmodifiableList(new ArrayList<>(currentMessages));
    }

    public List<ModelInfo> getLoadedModels() {
        return Collections.unmodifiableList(new ArrayList<>(allLoadedModels));
    }

    public boolean isDarkTheme() {
        return getStyleClass().contains("dark-theme");
    }

    public void setDarkTheme(boolean darkTheme) {
        if (darkTheme) {
            if (!getStyleClass().contains("dark-theme")) {
                getStyleClass().add("dark-theme");
            }
        } else {
            getStyleClass().remove("dark-theme");
        }
        updateThemeButtonAppearance();
    }

    // =========================================================================
    // INTERNAL UI STATE HELPERS
    // =========================================================================

    private void setStreamingState(boolean isStreaming, String statusText) {
        this.streaming = isStreaming;
        sendButton.setDisable(isStreaming);
        newChatButton.setDisable(isStreaming);
        modeToggleButton.setDisable(isStreaming);
        updateWebSearchToggleState();
        sessionListView.refresh();
        updateStatusBar(statusText);
    }

    private void updateWebSearchToggleState() {
        if (webSearchToggle == null) {
            return;
        }
        boolean offline = chatService.isOfflineMode();
        webSearchToggle.setDisable(streaming || offline);
        webSearchToggle.setTooltip(new Tooltip(offline
                ? "Web Search is unavailable in Offline Mock mode"
                : "Web Search (OpenRouter :web plugin) — fetches live web results and may incur search credits"));
    }

    private void updateModeToggleAppearance() {
        modeStatusDot.getStyleClass().removeAll("status-dot-live", "status-dot-mock");
        if (modeToggleButton.isSelected()) {
            modeToggleButton.setText("Mock");
            modeStatusDot.getStyleClass().add("status-dot-mock");
        } else {
            modeToggleButton.setText("Live");
            modeStatusDot.getStyleClass().add("status-dot-live");
        }
    }

    private void updateThemeButtonAppearance() {
        if (themeToggleButton == null) {
            return;
        }
        if (isDarkTheme()) {
            themeToggleButton.setText("Light mode");
            themeToggleButton.setGraphic(Icons.sun(15));
        } else {
            themeToggleButton.setText("Dark mode");
            themeToggleButton.setGraphic(Icons.moon(15));
        }
    }

    private void updateHeaderTitle() {
        if (headerTitleLabel == null) {
            return;
        }
        if (currentSession != null && currentSession.getTitle() != null && !currentSession.getTitle().isBlank()) {
            headerTitleLabel.setText(currentSession.getTitle());
        } else {
            headerTitleLabel.setText("New conversation");
        }
    }

    private void updateSessionTokenCounter() {
        if (tokenCounterLabel == null) {
            return;
        }
        int totalTokens = currentMessages.stream().mapToInt(ChatMessage::getTokens).sum();
        tokenCounterLabel.setText(totalTokens + " tok");
    }

    public void updateStatusBar(String activityText) {
        String activity = (activityText != null && !activityText.isBlank()) ? activityText : "Ready";
        statusLabel.setText(activity + " · " + dbStatusText);
    }

    private String resolveSelectedModelId() {
        ModelInfo selected = modelComboBox.getValue();
        if (selected != null && !selected.getId().isBlank()) {
            return selected.getId();
        }
        return chatService.getConfig().getDefaultModel();
    }

    private void selectModelByIdIfPresent(String modelId) {
        if (modelId == null || modelId.isBlank()) {
            return;
        }
        modelComboBox.getItems().stream()
                .filter(m -> m.getId().equals(modelId))
                .findFirst()
                .ifPresent(modelComboBox::setValue);
    }

    private String formatMessageMeta(ChatMessage message) {
        String trackedModel = message.getId() > 0 ? messageModelById.get(message.getId()) : null;
        return formatMessageMeta(message, trackedModel);
    }

    private String formatMessageMeta(ChatMessage message, String explicitModelId) {
        String author = "user".equalsIgnoreCase(message.getRole())
                ? "You"
                : resolveAssistantAuthorLabel(explicitModelId);
        LocalDateTime createdAt = message.getCreatedAt() != null ? message.getCreatedAt() : LocalDateTime.now();
        String timeStr = TIME_FORMATTER.format(createdAt);
        if (message.getTokens() > 0) {
            return author + " · " + timeStr + " · " + message.getTokens() + " tok";
        }
        return author + " · " + timeStr;
    }

    private String resolveAssistantAuthorLabel(String explicitModelId) {
        String modelId = explicitModelId;
        if (modelId == null || modelId.isBlank()) {
            modelId = currentSession != null ? currentSession.getModel() : resolveSelectedModelId();
        }
        String shortName = shortenModelName(modelId);
        return !shortName.isBlank() ? shortName : "Assistant";
    }

    private static String shortenModelName(String modelId) {
        if (modelId == null || modelId.isBlank()) {
            return "";
        }
        int slash = modelId.indexOf('/');
        return slash >= 0 && slash < modelId.length() - 1 ? modelId.substring(slash + 1) : modelId;
    }

    private static String normalizeDbStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return "DB ready";
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("DB:")) {
            return trimmed.substring(3).trim();
        }
        return trimmed;
    }

    private static String buildAutoTitle(String text) {
        String singleLine = text.replaceAll("\\s+", " ").trim();
        if (singleLine.length() <= AUTO_TITLE_MAX_LENGTH) {
            return singleLine;
        }
        return singleLine.substring(0, AUTO_TITLE_MAX_LENGTH - 3) + "...";
    }

    private void showIntegrationInfo(String title, String header, String content) {
        Alert info = new Alert(Alert.AlertType.INFORMATION);
        info.setTitle(title);
        info.setHeaderText(header);
        info.setContentText(content);
        info.showAndWait();
    }

    private static String safeMessage(Throwable error) {
        if (error == null) {
            return "Unknown error.";
        }
        String msg = error.getMessage();
        return (msg != null && !msg.isBlank()) ? msg : error.getClass().getSimpleName();
    }

    private static Button createSidebarNavButton(String text, javafx.scene.Node icon) {
        Button button = new Button(text);
        button.setGraphic(icon);
        button.setMaxWidth(Double.MAX_VALUE);
        button.getStyleClass().add("sidebar-nav-button");
        return button;
    }

    private static Label createMutedLabel(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add("field-hint");
        label.setStyle("-fx-text-alignment: center;");
        return label;
    }
}
