package uz.inha.donatikovai.service;

// JavaFX Platform import: used to safely deliver results from background threads back to the UI thread (FX Application Thread).
import javafx.application.Platform;
// LLM provider interface from the API layer (Role 1): hides the concrete implementation (OpenRouterProvider or MockProvider).
import uz.inha.donatikovai.api.LlmProvider;
// Provider factory from the API layer (Role 1): creates the appropriate provider based on the offlineMode flag and AppConfig.
import uz.inha.donatikovai.api.ProviderFactory;
// Repository interface from the DB layer (Role 3): abstracts MySQL SQL operations from service business logic.
import uz.inha.donatikovai.db.ChatRepository;
// Base checked project exception: unifies API errors (401/402/429/408/5xx) and DB errors (DatabaseException).
import uz.inha.donatikovai.exception.DonatikovException;
// Application configuration model (API key, default model, system prompt, temperature, MySQL settings).
import uz.inha.donatikovai.model.AppConfig;
// Domain model for a single message (user/assistant/system role, text, token count, creation timestamp).
import uz.inha.donatikovai.model.ChatMessage;
// Immutable LLM request model built via the Builder pattern (ChatRequest.builder()).
import uz.inha.donatikovai.model.ChatRequest;
// Domain model for a chat session (id, title, model, system prompt, temperature, creation date).
import uz.inha.donatikovai.model.ChatSession;
// LLM metadata model (id, name, description, context length, pricing, free flag).
import uz.inha.donatikovai.model.ModelInfo;

// Standard JDK collections and utilities for lists, null checks, thread-safe counters, and functional callbacks.
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Service layer for the DonatikovAI application.
 *
 * <p>This class acts as the central coordinator across three architectural layers:
 * <ul>
 *     <li><b>UI Layer (Role 2)</b> — {@code uz.inha.donatikovai.ui.ChatView} and {@code MainApp} invoke methods on this service
 *     and supply callbacks ({@link Consumer}, {@link Runnable}) to update the interface.</li>
 *     <li><b>DB Layer (Role 3)</b> — {@link ChatRepository} ({@code MySqlChatRepository} in production) handles
 *     persisting and reading sessions and messages in MySQL.</li>
 *     <li><b>API Layer (Role 1)</b> — {@link LlmProvider} ({@code OpenRouterProvider} and {@code MockProvider} implementations),
 *     {@link ProviderFactory}, and {@code StreamListener} handle LLM requests and token streaming.</li>
 * </ul>
 *
 * <p>The primary responsibility of this service is offloading all blocking work (HTTP calls to OpenRouter and JDBC queries to MySQL)
 * to background daemon threads so the JavaFX Application Thread never freezes, while guaranteeing that all UI updates
 * are dispatched back via {@code uiExecutor} (by default {@link Platform#runLater(Runnable)}).
 */
public class ChatService {

    // Thread-safe counter for generating readable background worker thread names (e.g., "donatikovai-worker-1").
    private static final AtomicInteger WORKER_COUNTER = new AtomicInteger(0);

    // Default title for a new chat session when the user or UI provides a blank string.
    private static final String DEFAULT_SESSION_TITLE = "New Chat";

    // Dependency on the data storage layer (Role 3); final because the repository does not change during the service lifetime.
    private final ChatRepository repository;

    // UI callback dispatcher: Platform::runLater in the live app, or Runnable::run in unit tests (synchronous execution without JavaFX).
    private final Consumer<Runnable> uiExecutor;

    // Active LLM provider (Role 1); volatile guarantees cross-thread visibility between the UI thread and background workers.
    private volatile LlmProvider provider;

    // Active application configuration (API key, default model, temperature, system prompt); volatile for thread-safe reads.
    private volatile AppConfig config;

    // Offline mode flag: true -> uses MockProvider without network access, false -> uses live OpenRouterProvider.
    private volatile boolean offlineMode;

    /**
     * Primary constructor for the live JavaFX application.
     *
     * <p>Delegates initialization to the 5-argument constructor, supplying {@link Platform#runLater(Runnable)}
     * as the {@code uiExecutor} so all callbacks run strictly on the JavaFX Application Thread.
     *
     * @param repository  database repository ({@link ChatRepository})
     * @param provider    initial {@link LlmProvider} implementation (live or mock)
     * @param config      current application configuration ({@link AppConfig})
     * @param offlineMode {@code true} if the application starts in offline/demo mode
     */
    public ChatService(
            ChatRepository repository,
            LlmProvider provider,
            AppConfig config,
            boolean offlineMode) {
        // Delegate to the full constructor, passing Platform::runLater for safe JavaFX UI updates.
        this(repository, provider, config, offlineMode, Platform::runLater);
    }

    /**
     * Extended constructor with {@code uiExecutor} dependency injection.
     *
     * <p>Enables unit tests (such as {@code ChatServiceTest}) to run without initializing the JavaFX Toolkit
     * by passing {@code Runnable::run} instead of {@link Platform#runLater(Runnable)}.
     *
     * @param repository  repository for storing sessions and messages (must not be {@code null})
     * @param provider    LLM provider; if {@code null}, created via {@link ProviderFactory#create(AppConfig, boolean)}
     * @param config      application configuration; if {@code null}, a default {@link AppConfig} is created
     * @param offlineMode {@code true} for offline mode ({@code MockProvider}), {@code false} for online mode ({@code OpenRouterProvider})
     * @param uiExecutor  UI callback dispatcher (must not be {@code null})
     */
    public ChatService(
            ChatRepository repository,
            LlmProvider provider,
            AppConfig config,
            boolean offlineMode,
            Consumer<Runnable> uiExecutor) {
        // Validate repository upfront so we fail fast with a clear NullPointerException.
        this.repository = Objects.requireNonNull(repository, "ChatRepository must not be null");
        // Validate UI callback dispatcher upfront since results cannot be delivered to the UI without it.
        this.uiExecutor = Objects.requireNonNull(uiExecutor, "uiExecutor must not be null");
        // Fall back to a safe default configuration when config is null.
        this.config = config != null ? config : new AppConfig();
        // Store the initial operating mode (offline or online).
        this.offlineMode = offlineMode;
        // Use the explicitly provided provider if non-null; otherwise delegate creation to ProviderFactory (Role 1).
        this.provider = provider != null ? provider : ProviderFactory.create(this.config, offlineMode);
    }

    /**
     * Returns the current application configuration ({@link AppConfig}).
     *
     * @return current {@link AppConfig} instance
     */
    public AppConfig getConfig() {
        // Read the volatile config field to guarantee up-to-date visibility across threads.
        return config;
    }

    /**
     * Returns whether the service is currently operating in offline mode.
     *
     * @return {@code true} if {@code MockProvider} is active; {@code false} if {@code OpenRouterProvider} is active
     */
    public boolean isOfflineMode() {
        // Read the volatile offlineMode field.
        return offlineMode;
    }

    /**
     * Switches between offline mode ({@code MockProvider}) and online mode ({@code OpenRouterProvider}).
     *
     * <p>Synchronized so the {@code offlineMode} flag and {@code provider} instance update atomically
     * without race conditions from concurrent UI calls.
     *
     * @param offlineMode new offline mode flag
     */
    public synchronized void setOfflineMode(boolean offlineMode) {
        // Update the operating mode flag.
        this.offlineMode = offlineMode;
        // Recreate the provider via ProviderFactory (Role 1) using the current config and new offlineMode flag.
        this.provider = ProviderFactory.create(this.config, offlineMode);
    }

    /**
     * Applies a new application configuration (for example, after saving in SettingsDialog)
     * and recreates the {@link LlmProvider} with the updated API key.
     *
     * @param newConfig new configuration object (falls back to a default {@link AppConfig} if {@code null})
     */
    public synchronized void updateConfig(AppConfig newConfig) {
        // Guard against null by substituting a default configuration when needed.
        this.config = newConfig != null ? newConfig : new AppConfig();
        // Recreate the provider via ProviderFactory (Role 1) so the updated API key takes effect immediately.
        this.provider = ProviderFactory.create(this.config, this.offlineMode);
    }

    /**
     * Returns whether OpenRouter Web Search is currently enabled in the active configuration.
     *
     * @return {@code true} if web search is enabled; {@code false} otherwise
     */
    public boolean isWebSearchEnabled() {
        return this.config.isWebSearchEnabled();
    }

    /**
     * Enables or disables OpenRouter Web Search in the active configuration.
     *
     * <p>Synchronized with {@link #updateConfig(AppConfig)} so concurrent config updates remain consistent.
     *
     * @param enabled {@code true} to enable web search, {@code false} to disable it
     */
    public synchronized void setWebSearchEnabled(boolean enabled) {
        this.config.setWebSearchEnabled(enabled);
    }

    /**
     * Returns the active {@link LlmProvider} implementation.
     *
     * @return current {@link LlmProvider}
     */
    public LlmProvider getProvider() {
        // Return the reference to the active provider (MockProvider or OpenRouterProvider).
        return provider;
    }

    /**
     * Returns the backing database repository ({@link ChatRepository}).
     *
     * @return {@link ChatRepository} instance
     */
    public ChatRepository getRepository() {
        // Return the repository supplied when this service was constructed.
        return repository;
    }

    /**
     * Asynchronously loads all persisted chat sessions from the database.
     *
     * <p>Called by the UI layer ({@code ChatView}) on startup and after session list changes.
     *
     * @param onSuccess callback receiving the list of {@link ChatSession} on the UI thread
     * @param onError   error callback (e.g., {@code DatabaseException}) invoked on the UI thread
     */
    public void loadSessions(Consumer<List<ChatSession>> onSuccess, Consumer<Throwable> onError) {
        // Run the JDBC query on a background daemon thread so the JavaFX Application Thread stays responsive.
        runAsync(() -> {
            // Fetch all sessions from the repository (Role 3).
            List<ChatSession> sessions = repository.findAllSessions();
            // Forward the loaded sessions to the UI thread via uiExecutor if a success handler was provided.
            if (onSuccess != null) {
                runOnUi(() -> onSuccess.accept(sessions));
            }
        }, onError);
    }

    /**
     * Asynchronously creates a new chat session in the database.
     *
     * @param title     title for the new session (defaults to {@code "New Chat"} if blank)
     * @param model     LLM model ID (defaults to {@link AppConfig#getDefaultModel()} if blank)
     * @param onSuccess callback receiving the created {@link ChatSession} with its DB-assigned ID on the UI thread
     * @param onError   error callback invoked on the UI thread
     */
    public void createSession(
            String title,
            String model,
            Consumer<ChatSession> onSuccess,
            Consumer<Throwable> onError) {
        // Persist the new session on a background thread.
        runAsync(() -> {
            // Normalize the title: trim whitespace or fall back to the default session title.
            String effectiveTitle = (title != null && !title.isBlank()) ? title.trim() : DEFAULT_SESSION_TITLE;
            // Normalize the model: if omitted, use the default model from the current AppConfig.
            String effectiveModel = (model != null && !model.isBlank()) ? model.trim() : config.getDefaultModel();
            // Insert the record via ChatRepository (Role 3) and receive the entity with its generated primary key.
            ChatSession created = repository.createSession(effectiveTitle, effectiveModel);
            // Deliver the created session back to the UI thread so it can be added to the sidebar.
            if (onSuccess != null) {
                runOnUi(() -> onSuccess.accept(created));
            }
        }, onError);
    }

    /**
     * Asynchronously renames an existing chat session in the database.
     *
     * @param sessionId identifier of the session to rename
     * @param newTitle  new session title
     * @param onSuccess completion callback invoked on the UI thread
     * @param onError   error callback (e.g., if the session is missing or the title is blank) invoked on the UI thread
     */
    public void renameSession(
            int sessionId,
            String newTitle,
            Runnable onSuccess,
            Consumer<Throwable> onError) {
        // Execute the UPDATE query on a background thread.
        runAsync(() -> {
            // Delegate renaming to the database repository (Role 3).
            repository.renameSession(sessionId, newTitle);
            // Notify the UI thread once the rename succeeds.
            if (onSuccess != null) {
                runOnUi(onSuccess);
            }
        }, onError);
    }

    /**
     * Asynchronously deletes a chat session and all of its associated messages from the database.
     *
     * @param sessionId identifier of the session to delete
     * @param onSuccess completion callback invoked on the UI thread
     * @param onError   error callback invoked on the UI thread
     */
    public void deleteSession(int sessionId, Runnable onSuccess, Consumer<Throwable> onError) {
        // Execute the DELETE query on a background thread (cascading message deletion is configured in schema.sql).
        runAsync(() -> {
            // Delete the session through the database repository (Role 3).
            repository.deleteSession(sessionId);
            // Notify the UI thread once deletion succeeds.
            if (onSuccess != null) {
                runOnUi(onSuccess);
            }
        }, onError);
    }

    /**
     * Asynchronously loads the message history for the selected chat session in chronological order.
     *
     * @param sessionId session identifier
     * @param onSuccess callback receiving the list of {@link ChatMessage} on the UI thread
     * @param onError   error callback invoked on the UI thread
     */
    public void loadMessages(int sessionId, Consumer<List<ChatMessage>> onSuccess, Consumer<Throwable> onError) {
        // Run the SELECT query for message history on a background thread.
        runAsync(() -> {
            // Read all messages for the given session from the database repository (Role 3).
            List<ChatMessage> messages = repository.findMessagesBySession(sessionId);
            // Forward the message history to the UI thread for rendering chat bubbles.
            if (onSuccess != null) {
                runOnUi(() -> onSuccess.accept(messages));
            }
        }, onError);
    }

    /**
     * Asynchronously loads the list of available LLM models from the active {@link LlmProvider}.
     *
     * <p>In online mode this queries the OpenRouter API ({@code GET /api/v1/models});
     * in offline mode it returns the built-in model list from {@code MockProvider}.
     *
     * @param onSuccess callback receiving the list of {@link ModelInfo} on the UI thread
     * @param onError   error callback invoked on the UI thread
     */
    public void loadModels(Consumer<List<ModelInfo>> onSuccess, Consumer<Throwable> onError) {
        // Perform the network request for models on a background thread.
        runAsync(() -> {
            // Capture the active provider reference in a local variable for consistency within this worker call.
            LlmProvider activeProvider = this.provider;
            // Fetch available models from the API layer (Role 1).
            List<ModelInfo> models = activeProvider.fetchModels();
            // Return the model list to the UI thread (e.g., to populate the model selector ComboBox).
            if (onSuccess != null) {
                runOnUi(() -> onSuccess.accept(models));
            }
        }, onError);
    }

    /**
     * End-to-end flow for sending a user message and streaming the LLM response.
     *
     * <p>Steps executed on a background daemon thread:
     * <ol>
     *     <li>Validate inputs ({@code session != null}, {@code userText} is not blank).</li>
     *     <li>Load existing session message history from {@link ChatRepository} (Role 3) to preserve conversation context.</li>
     *     <li>Persist the new user message in the database and immediately notify the UI via {@code onUserSaved}.</li>
     *     <li>Build an immutable {@link ChatRequest} using the Builder pattern ({@link ChatRequest#builder()}) with {@code stream(true)}.</li>
     *     <li>Call {@link LlmProvider#streamMessage(ChatRequest, uz.inha.donatikovai.api.StreamListener)} (Role 1):
     *     each incoming token is appended to a {@link StringBuilder} and forwarded immediately to the UI via {@code onToken}.</li>
     *     <li>Once streaming completes, persist the full assistant reply to the database and deliver the final {@link ChatMessage} via {@code onAssistantSaved}.</li>
     *     <li>Any {@link DonatikovException} (401/402/429/408/5xx/DB) or unexpected {@link Exception} is caught
     *     and routed to {@code onError} on the UI thread (where {@code ChatView} displays an {@code Alert}).</li>
     * </ol>
     *
     * @param session          active chat session receiving the message
     * @param modelId          UI-selected model ID (falls back to the session model or {@link AppConfig} default if blank)
     * @param userText         text entered by the user
     * @param onUserSaved      UI-thread callback invoked after the user message is saved to the DB
     * @param onToken          UI-thread callback invoked for each streamed text chunk (token) from the LLM
     * @param onAssistantSaved UI-thread callback invoked after the complete assistant reply is saved to the DB
     * @param onError          UI-thread callback invoked on validation, DB, or API errors
     */
    public void sendMessageStreaming(
            ChatSession session,
            String modelId,
            String userText,
            Consumer<ChatMessage> onUserSaved,
            Consumer<String> onToken,
            Consumer<ChatMessage> onAssistantSaved,
            Consumer<Throwable> onError) {
        // Run the entire lifecycle (DB -> HTTP SSE stream -> DB) on a background daemon thread.
        runAsync(() -> {
            // Step 1: ensure an active session is selected; otherwise throw a domain DonatikovException.
            if (session == null) {
                throw new DonatikovException("No active chat session selected.");
            }
            // Ensure the user message text is neither null nor blank.
            if (userText == null || userText.isBlank()) {
                throw new DonatikovException("Message text must not be empty.");
            }

            // Trim leading and trailing whitespace before persisting and sending.
            String trimmedText = userText.trim();

            // Step 2: load prior messages for this session from the DB (Role 3) so the LLM retains context.
            List<ChatMessage> existingHistory = repository.findMessagesBySession(session.getId());
            // Create a mutable copy of the history list so we can append the new user message safely.
            List<ChatMessage> historyWithUser = new ArrayList<>(existingHistory);

            // Step 3: construct the user message with a local token count estimate.
            ChatMessage userMessage = new ChatMessage(
                    session.getId(),
                    "user",
                    trimmedText,
                    estimateTokens(trimmedText));
            // Persist the user message via ChatRepository (Role 3) and obtain the saved entity with its assigned ID.
            ChatMessage savedUser = repository.saveMessage(userMessage);
            // Append the persisted user message to the context sent to the LLM.
            historyWithUser.add(savedUser);
            // Immediately notify the UI so the user bubble appears on screen before the model responds.
            if (onUserSaved != null) {
                runOnUi(() -> onUserSaved.accept(savedUser));
            }

            // Snapshot the current config and provider in local variables so live setting changes do not disrupt this request.
            AppConfig currentConfig = this.config;
            LlmProvider currentProvider = this.provider;

            // Resolve the effective model: UI modelId -> session model -> AppConfig defaultModel.
            String effectiveModel = resolveEffectiveModel(modelId, session, currentConfig);
            // Resolve the effective system prompt: session prompt -> global AppConfig systemPrompt.
            String effectiveSystemPrompt = resolveEffectiveSystemPrompt(session, currentConfig);
            // Read sampling temperature from the current application configuration (configured in SettingsDialog).
            double effectiveTemp = currentConfig.getTemperature();

            // Step 4: build an immutable ChatRequest via the Builder pattern (Role 1).
            ChatRequest request = ChatRequest.builder()
                    // Set the target model identifier (e.g., "openrouter/free").
                    .model(effectiveModel)
                    // Pass the full conversation history including the newly sent user message.
                    .messages(historyWithUser)
                    // Pass the system prompt guiding assistant behavior.
                    .systemPrompt(effectiveSystemPrompt)
                    // Pass the sampling temperature (0.0 to 2.0).
                    .temperature(effectiveTemp)
                    // Enable SSE streaming so tokens arrive incrementally as they are generated.
                    .stream(true)
                    // Propagate the optional OpenRouter Web Search toggle from the active configuration.
                    .webSearch(currentConfig.isWebSearchEnabled())
                    // Finalize the immutable request (defensively copies messages via List.copyOf).
                    .build();

            // Buffer for accumulating all streamed tokens into the final assistant response text.
            StringBuilder fullReply = new StringBuilder();

            // Step 5: start streaming via LlmProvider (Role 1), passing a lambda as StreamListener.
            currentProvider.streamMessage(request, token -> {
                // Append each incoming text chunk to the full reply buffer.
                fullReply.append(token);
                // If the UI is subscribed to tokens, dispatch the chunk to the JavaFX thread for live rendering.
                if (onToken != null) {
                    runOnUi(() -> onToken.accept(token));
                }
            });

            // Step 6: assemble the completed assistant reply string once the stream ends.
            String assistantContent = fullReply.toString();
            // Create the assistant message entity with role "assistant" and an estimated token count.
            ChatMessage assistantMessage = new ChatMessage(
                    session.getId(),
                    "assistant",
                    assistantContent,
                    estimateTokens(assistantContent));
            // Persist the final assistant response to the DB via ChatRepository (Role 3).
            ChatMessage savedAssistant = repository.saveMessage(assistantMessage);
            // Notify the UI that the reply is complete and saved (unlock composer and refresh metadata).
            if (onAssistantSaved != null) {
                runOnUi(() -> onAssistantSaved.accept(savedAssistant));
            }
        }, onError);
    }

    /**
     * Runs an arbitrary blocking operation on a dedicated background daemon thread
     * and routes any thrown exception to {@code onError} via {@code uiExecutor}.
     *
     * @param action  task that may throw {@link DonatikovException} or another {@link Exception}
     * @param onError error callback invoked on the UI thread
     */
    private void runAsync(ThrowingRunnable action, Consumer<Throwable> onError) {
        // Generate a unique, readable thread name to simplify debugging in logs and profilers.
        String threadName = "donatikovai-worker-" + WORKER_COUNTER.incrementAndGet();
        // Create the background thread wrapping task execution in try/catch.
        Thread worker = new Thread(() -> {
            try {
                // Execute the core business logic (DB and/or HTTP API calls).
                action.run();
            } catch (DonatikovException e) {
                // Catch checked domain exceptions (ApiAuthException, RateLimitException, DatabaseException, etc.)
                // and forward them to the UI layer to display a clear Alert dialog.
                dispatchError(onError, e);
            } catch (Exception e) {
                // Catch any unexpected RuntimeException or other error so the background thread never fails silently.
                dispatchError(onError, e);
            }
        }, threadName);
        // Mark as a daemon thread so it does not prevent JVM shutdown when the JavaFX window closes.
        worker.setDaemon(true);
        // Start the background worker thread.
        worker.start();
    }

    /**
     * Safely forwards an error to the UI {@code onError} callback via {@code uiExecutor}.
     *
     * @param onError UI error handler (may be {@code null})
     * @param error   caught exception
     */
    private void dispatchError(Consumer<Throwable> onError, Throwable error) {
        // Deliver the exception onto the UI thread if the caller supplied an error handler.
        if (onError != null) {
            runOnUi(() -> onError.accept(error));
        }
    }

    /**
     * Schedules a task to run on the UI thread through the injected {@code uiExecutor}.
     *
     * <p>JavaFX forbids mutating scene graph nodes (Label, ListView, TextArea, etc.) from background threads —
     * doing so throws {@code IllegalStateException: Not on FX application thread}. Using
     * {@link Platform#runLater(Runnable)} guarantees thread-safe UI updates.
     *
     * @param task task to execute on the UI thread
     */
    private void runOnUi(Runnable task) {
        // Dispatch the task via uiExecutor (Platform::runLater in production or Runnable::run in tests).
        uiExecutor.accept(task);
    }

    /**
     * Resolves the effective LLM model ID using a priority chain:
     * explicitly selected UI model -> current session model -> default model from {@link AppConfig}.
     *
     * @param requestedModel model passed from the UI (may be {@code null} or blank)
     * @param session        active chat session
     * @param currentConfig  current application configuration
     * @return non-blank model identifier
     */
    private static String resolveEffectiveModel(String requestedModel, ChatSession session, AppConfig currentConfig) {
        // Priority 1: model explicitly selected by the user in the UI selector.
        if (requestedModel != null && !requestedModel.isBlank()) {
            return requestedModel.trim();
        }
        // Priority 2: model saved on the chat session itself in the database.
        if (session.getModel() != null && !session.getModel().isBlank()) {
            return session.getModel().trim();
        }
        // Priority 3: default model from AppConfig (e.g., "openrouter/free").
        return currentConfig.getDefaultModel();
    }

    /**
     * Resolves the effective system prompt: uses the session-specific prompt if present,
     * otherwise falls back to the global {@link AppConfig#getSystemPrompt()}.
     *
     * @param session       active chat session
     * @param currentConfig current application configuration
     * @return system prompt string (may be empty, never {@code null})
     */
    private static String resolveEffectiveSystemPrompt(ChatSession session, AppConfig currentConfig) {
        // Use the session's custom system prompt when non-blank.
        if (session.getSystemPrompt() != null && !session.getSystemPrompt().isBlank()) {
            return session.getSystemPrompt();
        }
        // Otherwise fall back to the global system prompt from application settings.
        return currentConfig.getSystemPrompt();
    }

    /**
     * Estimates the token count of text locally using a ~4 characters per token heuristic.
     *
     * <p>Used to populate the {@code tokens} field on {@link ChatMessage} for streamed replies
     * and user messages when the server does not include exact token counts in SSE chunks.
     *
     * @param text message text
     * @return estimated non-negative token count
     */
    private static int estimateTokens(String text) {
        // Treat null or blank text as 0 tokens.
        if (text == null || text.isBlank()) {
            return 0;
        }
        // Divide trimmed length by 4.0 rounding up, ensuring at least 1 token for non-empty text.
        return Math.max(1, (int) Math.ceil(text.trim().length() / 4.0));
    }

    /**
     * Internal functional interface for a background task that may throw a checked {@link Exception}.
     */
    @FunctionalInterface
    private interface ThrowingRunnable {

        /**
         * Executes the background operation body.
         *
         * @throws Exception on database, network, or validation error
         */
        void run() throws Exception;
    }
}
