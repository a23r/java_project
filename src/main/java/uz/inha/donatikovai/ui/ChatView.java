package uz.inha.donatikovai.ui;

import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.util.Duration;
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
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import uz.inha.donatikovai.exception.DonatikovException;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatSession;
import uz.inha.donatikovai.model.ModelInfo;
import uz.inha.donatikovai.service.ChatService;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Main desktop chat workspace for DonatikovAI built on JavaFX {@link BorderPane}.
 */
public class ChatView extends BorderPane {

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");
    private static final int AUTO_TITLE_MAX_LENGTH = 36;
    private static final double SIDEBAR_WIDTH = 256.0;

    private final ChatService chatService;
    private final ObservableList<ChatSession> sessionItems = FXCollections.observableArrayList();
    private final List<ModelInfo> allLoadedModels = new ArrayList<>();
    private final List<ChatMessage> currentMessages = new ArrayList<>();

    private Button newChatButton;
    private ListView<ChatSession> sessionListView;

    private Label headerTitleLabel;
    private Label tokenCounterLabel;
    private ComboBox<ModelInfo> modelComboBox;
    private ToggleButton freeOnlyToggle;

    private ScrollPane chatScrollPane;
    private VBox messagesContainer;
    private VBox emptyStateBox;
    private Label emptyGreetingLabel;

    private TextArea messageInput;
    private Button sendButton;
    private Label statusLabel;

    private Runnable onExportHandler;
    private Runnable onStatsHandler;
    private Runnable onSettingsHandler;
    private Consumer<String> onOpenLinkHandler;

    private final MarkdownRenderer markdownRenderer = new MarkdownRenderer(url -> {
        if (onOpenLinkHandler != null) {
            onOpenLinkHandler.accept(url);
        }
    });
    private final PauseTransition streamRenderTimer = new PauseTransition(Duration.millis(50));

    private ChatSession currentSession;
    private boolean streaming;
    private boolean suppressSelectionListener;
    private VBox activeStreamingRow;
    private VBox activeStreamingContentBox;
    private StringBuilder activeStreamingBuffer;
    private Label activeStreamingMetaLabel;
    private boolean activeStreamingHasTokens;

    public ChatView(ChatService chatService) {
        this.chatService = Objects.requireNonNull(chatService, "ChatService must not be null");
        getStyleClass().addAll("app-root", "dark-theme");

        BorderPane workspaceMain = new BorderPane();
        workspaceMain.getStyleClass().add("workspace-main");
        workspaceMain.setTop(buildChatHeader());
        workspaceMain.setCenter(buildCenterChatArea());
        workspaceMain.setBottom(buildComposerArea());

        setLeft(buildSidebar());
        setCenter(workspaceMain);

        streamRenderTimer.setOnFinished(event -> renderActiveStreamingBuffer());
        updateSessionTokenCounter();
        updateStatusBar("Ready");

        refreshModels();
        refreshSessions();
    }

    // =========================================================================
    // SIDEBAR
    // =========================================================================

    private VBox buildSidebar() {
        VBox sidebar = new VBox(8);
        sidebar.setPrefWidth(SIDEBAR_WIDTH);
        sidebar.setMinWidth(SIDEBAR_WIDTH);
        sidebar.setMaxWidth(SIDEBAR_WIDTH);
        sidebar.getStyleClass().add("sidebar");

        Label brandLabel = new Label("DonatikovAI");
        brandLabel.getStyleClass().add("brand-title");
        HBox brandRow = new HBox(8, Icons.brandMark(16), brandLabel);
        brandRow.setAlignment(Pos.CENTER_LEFT);
        brandRow.getStyleClass().add("sidebar-brand-row");

        newChatButton = new Button("New chat");
        newChatButton.setGraphic(Icons.plus(15));
        newChatButton.setAlignment(Pos.CENTER_LEFT);
        newChatButton.setGraphicTextGap(8);
        newChatButton.setMaxWidth(Double.MAX_VALUE);
        newChatButton.getStyleClass().add("new-chat-button");
        newChatButton.setOnAction(event -> handleNewChat());

        Label sectionLabel = new Label("Recent");
        sectionLabel.getStyleClass().add("sidebar-section-label");

        sessionListView = new ListView<>(sessionItems);
        sessionListView.getStyleClass().add("sidebar-list");
        sessionListView.setPlaceholder(createMutedLabel("No conversations yet"));
        sessionListView.setCellFactory(listView -> createSessionListCell());
        VBox.setVgrow(sessionListView, Priority.ALWAYS);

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

        Button settingsNavButton = createSidebarNavButton("Settings", Icons.settings(15));
        settingsNavButton.setOnAction(event -> {
            if (onSettingsHandler != null) {
                onSettingsHandler.run();
            }
        });

        VBox footer = new VBox(2, statsNavButton, exportNavButton, settingsNavButton);
        footer.getStyleClass().add("sidebar-footer");

        sidebar.getChildren().addAll(
                brandRow,
                newChatButton,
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

            {
                titleLabel.getStyleClass().add("session-cell-title");
                titleLabel.setMaxWidth(Double.MAX_VALUE);
                modelSubLabel.getStyleClass().add("session-cell-model");
                modelSubLabel.setMaxWidth(Double.MAX_VALUE);
                textCol.setPadding(new Insets(3, 2, 3, 2));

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
                    setGraphic(textCol);
                }
            }
        };
    }

    // =========================================================================
    // HEADER & CENTER CHAT AREA
    // =========================================================================

    private HBox buildChatHeader() {
        headerTitleLabel = new Label("New conversation");
        headerTitleLabel.getStyleClass().add("chat-header-title");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        tokenCounterLabel = new Label("0 tok");
        tokenCounterLabel.getStyleClass().add("token-counter");

        HBox header = new HBox(10, headerTitleLabel, spacer, tokenCounterLabel);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("chat-header");
        return header;
    }

    private StackPane buildCenterChatArea() {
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
        chatScrollPane.getStyleClass().add("chat-scroll");

        StackPane brandHolder = new StackPane(Icons.brandMark(24));
        brandHolder.getStyleClass().add("empty-brand-mark");

        emptyGreetingLabel = new Label(resolveGreeting());
        emptyGreetingLabel.getStyleClass().add("empty-state-title");

        Label subtitle = new Label("What are we working on?");
        subtitle.getStyleClass().add("empty-state-subtitle");

        emptyStateBox = new VBox(6, brandHolder, emptyGreetingLabel, subtitle);
        emptyStateBox.setAlignment(Pos.CENTER);
        emptyStateBox.setMouseTransparent(true);
        VBox.setMargin(brandHolder, new Insets(0, 0, 4, 0));

        StackPane centerStack = new StackPane(chatScrollPane, emptyStateBox);
        centerStack.getStyleClass().add("chat-area");
        showEmptyMessagesPlaceholder();
        return centerStack;
    }

    // =========================================================================
    // COMPOSER
    // =========================================================================

    private StackPane buildComposerArea() {
        messageInput = new TextArea();
        messageInput.setPromptText("Message DonatikovAI");
        messageInput.setWrapText(true);
        messageInput.setPrefRowCount(2);
        messageInput.setPrefHeight(56);
        messageInput.setMaxHeight(100);
        messageInput.getStyleClass().add("message-input");
        HBox.setHgrow(messageInput, Priority.ALWAYS);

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
        modelComboBox.setCellFactory(listView -> new ListCell<>() {
            @Override
            protected void updateItem(ModelInfo item, boolean empty) {
                super.updateItem(item, empty);
                setText((empty || item == null) ? null : (item + "  ·  " + item.getId()));
            }
        });

        freeOnlyToggle = new ToggleButton(":free");
        freeOnlyToggle.getStyleClass().add("free-chip");
        freeOnlyToggle.setTooltip(new Tooltip("Show only free OpenRouter models"));
        freeOnlyToggle.setOnAction(event -> applyModelFilter());

        Region toolbarSpacer = new Region();
        HBox.setHgrow(toolbarSpacer, Priority.ALWAYS);

        HBox composerToolbar = new HBox(6, modelComboBox, freeOnlyToggle, toolbarSpacer, sendButton);
        composerToolbar.setAlignment(Pos.CENTER_LEFT);
        composerToolbar.getStyleClass().add("composer-toolbar");

        VBox composerBox = new VBox(4, messageInput, composerToolbar);
        composerBox.setFillWidth(true);
        composerBox.getStyleClass().add("composer-box");

        statusLabel = new Label();
        statusLabel.getStyleClass().add("status-label");

        Region statusSpacer = new Region();
        HBox.setHgrow(statusSpacer, Priority.ALWAYS);

        Label shortcutHintLabel = new Label("Enter to send · Shift+Enter for newline");
        shortcutHintLabel.getStyleClass().add("status-label");

        HBox statusBar = new HBox(12, statusLabel, statusSpacer, shortcutHintLabel);
        statusBar.setAlignment(Pos.CENTER_LEFT);
        statusBar.getStyleClass().add("status-bar");

        VBox composerColumn = new VBox(8, composerBox, statusBar);
        composerColumn.getStyleClass().add("composer-column");
        composerColumn.setFillWidth(true);

        StackPane composerRegion = new StackPane(composerColumn);
        StackPane.setAlignment(composerColumn, Pos.CENTER);
        composerRegion.getStyleClass().add("composer-region");
        return composerRegion;
    }

    // =========================================================================
    // MODELS, SESSIONS & STREAMING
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
        emptyStateBox.setVisible(false);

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
                    emptyStateBox.setVisible(false);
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
                        activeStreamingBuffer.append(token);
                        renderActiveStreamingBuffer();
                    } else {
                        activeStreamingBuffer.append(token);
                        if (streamRenderTimer.getStatus() != Animation.Status.RUNNING) {
                            streamRenderTimer.playFromStart();
                        }
                    }
                },
                savedAssistantMessage -> {
                    currentMessages.add(savedAssistantMessage);
                    if (activeStreamingContentBox != null) {
                        markdownRenderer.renderInto(activeStreamingContentBox, savedAssistantMessage.getContent());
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
                    if (activeStreamingHasTokens) {
                        renderActiveStreamingBuffer();
                    }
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
    // MESSAGE RENDERING
    // =========================================================================

    private void renderMessages(List<ChatMessage> messages) {
        currentMessages.clear();
        messagesContainer.getChildren().clear();

        if (messages == null || messages.isEmpty()) {
            showEmptyMessagesPlaceholder();
            updateSessionTokenCounter();
            return;
        }

        emptyStateBox.setVisible(false);
        currentMessages.addAll(messages);
        for (ChatMessage message : messages) {
            messagesContainer.getChildren().add(createMessageRow(message));
        }
        updateSessionTokenCounter();
        scrollToBottom();
    }

    private Region createMessageRow(ChatMessage message) {
        if ("user".equalsIgnoreCase(message.getRole())) {
            Label bodyLabel = new Label(message.getContent() != null ? message.getContent() : "");
            bodyLabel.setWrapText(true);
            bodyLabel.getStyleClass().add("message-content");

            VBox bubble = new VBox(bodyLabel);
            bubble.setMaxWidth(540);
            bubble.getStyleClass().add("user-bubble");

            Label metaLabel = new Label(formatMessageMeta(message, null));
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
        markdownRenderer.renderInto(markdownBox, message.getContent() != null ? message.getContent() : "");

        Label metaLabel = new Label(formatMessageMeta(message, null));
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

        activeStreamingMetaLabel = new Label(resolveAssistantAuthorLabel(modelId) + " · streaming");
        activeStreamingMetaLabel.getStyleClass().add("message-meta");

        activeStreamingRow = new VBox(8, activeStreamingContentBox, activeStreamingMetaLabel);
        activeStreamingRow.getStyleClass().addAll("assistant-message", "message-row");
        activeStreamingRow.setMaxWidth(Double.MAX_VALUE);
        activeStreamingHasTokens = false;

        messagesContainer.getChildren().add(activeStreamingRow);
    }

    private void clearActiveStreamingReferences() {
        streamRenderTimer.stop();
        activeStreamingRow = null;
        activeStreamingContentBox = null;
        activeStreamingBuffer = null;
        activeStreamingMetaLabel = null;
        activeStreamingHasTokens = false;
    }

    private void renderActiveStreamingBuffer() {
        if (activeStreamingContentBox != null && activeStreamingBuffer != null) {
            markdownRenderer.renderInto(activeStreamingContentBox, activeStreamingBuffer.toString());
            scrollToBottom();
        }
    }

    private void showEmptyMessagesPlaceholder() {
        messagesContainer.getChildren().clear();
        emptyGreetingLabel.setText(resolveGreeting());
        emptyStateBox.setVisible(true);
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

    private void scrollToBottom() {
        Platform.runLater(() -> {
            chatScrollPane.layout();
            chatScrollPane.setVvalue(1.0);
        });
    }

    // =========================================================================
    // ERROR HANDLING
    // =========================================================================

    public void showError(String title, Throwable error) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> showError(title, error));
            return;
        }
        String header = (error instanceof DonatikovException domainEx)
                ? domainEx.getUserTitle()
                : "Unexpected Error";
        String details = (error != null && error.getMessage() != null && !error.getMessage().isBlank())
                ? error.getMessage()
                : (error != null ? error.getClass().getSimpleName() : "Unknown error.");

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

    public void setOnOpenLink(Consumer<String> handler) {
        this.onOpenLinkHandler = handler;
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
    }

    public void updateStatusBar(String activityText) {
        String activity = (activityText != null && !activityText.isBlank()) ? activityText : "Ready";
        statusLabel.setText(activity + " · MySQL connected");
    }

    // =========================================================================
    // HELPERS
    // =========================================================================

    private void setStreamingState(boolean isStreaming, String statusText) {
        this.streaming = isStreaming;
        sendButton.setDisable(isStreaming);
        newChatButton.setDisable(isStreaming);
        updateStatusBar(statusText);
    }

    private void updateHeaderTitle() {
        if (currentSession != null && currentSession.getTitle() != null && !currentSession.getTitle().isBlank()) {
            headerTitleLabel.setText(currentSession.getTitle());
        } else {
            headerTitleLabel.setText("New conversation");
        }
    }

    private void updateSessionTokenCounter() {
        int totalTokens = currentMessages.stream().mapToInt(ChatMessage::getTokens).sum();
        tokenCounterLabel.setText(totalTokens + " tok");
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

    private String formatMessageMeta(ChatMessage message, String explicitModelId) {
        String author = "user".equalsIgnoreCase(message.getRole())
                ? "You"
                : resolveAssistantAuthorLabel(explicitModelId);
        LocalDateTime createdAt = message.getCreatedAt() != null ? message.getCreatedAt() : LocalDateTime.now();
        String timeStr = TIME_FORMATTER.format(createdAt);
        return message.getTokens() > 0
                ? author + " · " + timeStr + " · " + message.getTokens() + " tok"
                : author + " · " + timeStr;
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

    private static String buildAutoTitle(String text) {
        String singleLine = text.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= AUTO_TITLE_MAX_LENGTH
                ? singleLine
                : singleLine.substring(0, AUTO_TITLE_MAX_LENGTH - 3) + "...";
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
