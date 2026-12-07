package uz.inha.donatikovai.service;

import javafx.application.Platform;
import uz.inha.donatikovai.api.LlmProvider;
import uz.inha.donatikovai.api.OpenRouterProvider;
import uz.inha.donatikovai.db.ChatRepository;
import uz.inha.donatikovai.model.AppConfig;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatRequest;
import uz.inha.donatikovai.model.ChatSession;
import uz.inha.donatikovai.model.ModelInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Coordinates background worker threads (DB + OpenRouter API calls) and dispatches
 * results back to the JavaFX Application Thread via {@link Platform#runLater}.
 */
public class ChatService {

    private static final AtomicInteger WORKER_COUNTER = new AtomicInteger(0);
    private static final String DEFAULT_SESSION_TITLE = "New Chat";

    private final ChatRepository repository;
    private volatile LlmProvider provider;
    private volatile AppConfig config;

    public ChatService(ChatRepository repository, LlmProvider provider, AppConfig config) {
        this.repository = Objects.requireNonNull(repository, "ChatRepository must not be null");
        this.config = config != null ? config : new AppConfig();
        this.provider = provider != null ? provider : new OpenRouterProvider(this.config.getApiKey());
    }

    public AppConfig getConfig() {
        return config;
    }

    public synchronized void updateConfig(AppConfig newConfig) {
        this.config = newConfig != null ? newConfig : new AppConfig();
        this.provider = new OpenRouterProvider(this.config.getApiKey());
    }

    public void loadSessions(Consumer<List<ChatSession>> onSuccess, Consumer<Throwable> onError) {
        runAsync(() -> {
            List<ChatSession> sessions = repository.findAllSessions();
            if (onSuccess != null) {
                runOnUi(() -> onSuccess.accept(sessions));
            }
        }, onError);
    }

    public void createSession(
            String title,
            String model,
            Consumer<ChatSession> onSuccess,
            Consumer<Throwable> onError) {
        runAsync(() -> {
            String effectiveTitle = (title != null && !title.isBlank()) ? title.trim() : DEFAULT_SESSION_TITLE;
            String effectiveModel = (model != null && !model.isBlank()) ? model.trim() : config.getDefaultModel();
            ChatSession created = repository.createSession(effectiveTitle, effectiveModel);
            if (onSuccess != null) {
                runOnUi(() -> onSuccess.accept(created));
            }
        }, onError);
    }

    public void renameSession(int sessionId, String newTitle, Runnable onSuccess, Consumer<Throwable> onError) {
        runAsync(() -> {
            repository.renameSession(sessionId, newTitle);
            if (onSuccess != null) {
                runOnUi(onSuccess);
            }
        }, onError);
    }

    public void deleteSession(int sessionId, Runnable onSuccess, Consumer<Throwable> onError) {
        runAsync(() -> {
            repository.deleteSession(sessionId);
            if (onSuccess != null) {
                runOnUi(onSuccess);
            }
        }, onError);
    }

    public void loadMessages(int sessionId, Consumer<List<ChatMessage>> onSuccess, Consumer<Throwable> onError) {
        runAsync(() -> {
            List<ChatMessage> messages = repository.findMessagesBySession(sessionId);
            if (onSuccess != null) {
                runOnUi(() -> onSuccess.accept(messages));
            }
        }, onError);
    }

    public void loadModels(Consumer<List<ModelInfo>> onSuccess, Consumer<Throwable> onError) {
        runAsync(() -> {
            List<ModelInfo> models = this.provider.fetchModels();
            if (onSuccess != null) {
                runOnUi(() -> onSuccess.accept(models));
            }
        }, onError);
    }

    public void sendMessageStreaming(
            ChatSession session,
            String modelId,
            String userText,
            Consumer<ChatMessage> onUserSaved,
            Consumer<String> onToken,
            Consumer<ChatMessage> onAssistantSaved,
            Consumer<Throwable> onError) {
        runAsync(() -> {
            if (session == null) {
                throw new IllegalArgumentException("No active chat session selected.");
            }
            if (userText == null || userText.isBlank()) {
                throw new IllegalArgumentException("Message text must not be empty.");
            }

            String trimmedText = userText.trim();
            List<ChatMessage> history = new ArrayList<>(repository.findMessagesBySession(session.getId()));

            ChatMessage savedUser = repository.saveMessage(
                    new ChatMessage(session.getId(), "user", trimmedText, estimateTokens(trimmedText)));
            history.add(savedUser);
            if (onUserSaved != null) {
                runOnUi(() -> onUserSaved.accept(savedUser));
            }

            AppConfig currentConfig = this.config;
            LlmProvider currentProvider = this.provider;

            ChatRequest request = ChatRequest.builder()
                    .model(resolveEffectiveModel(modelId, session, currentConfig))
                    .messages(history)
                    .systemPrompt(currentConfig.getSystemPrompt())
                    .temperature(currentConfig.getTemperature())
                    .build();

            StringBuilder fullReply = new StringBuilder();
            currentProvider.streamMessage(request, token -> {
                fullReply.append(token);
                if (onToken != null) {
                    runOnUi(() -> onToken.accept(token));
                }
            });

            String assistantContent = fullReply.toString();
            ChatMessage savedAssistant = repository.saveMessage(
                    new ChatMessage(session.getId(), "assistant", assistantContent, estimateTokens(assistantContent)));
            if (onAssistantSaved != null) {
                runOnUi(() -> onAssistantSaved.accept(savedAssistant));
            }
        }, onError);
    }

    private void runAsync(ThrowingRunnable action, Consumer<Throwable> onError) {
        String threadName = "donatikovai-worker-" + WORKER_COUNTER.incrementAndGet();
        Thread worker = new Thread(() -> {
            try {
                action.run();
            } catch (Exception e) {
                if (onError != null) {
                    runOnUi(() -> onError.accept(e));
                }
            }
        }, threadName);
        worker.setDaemon(true);
        worker.start();
    }

    private void runOnUi(Runnable task) {
        Platform.runLater(task);
    }

    private static String resolveEffectiveModel(String requestedModel, ChatSession session, AppConfig currentConfig) {
        if (requestedModel != null && !requestedModel.isBlank()) {
            return requestedModel.trim();
        }
        if (session.getModel() != null && !session.getModel().isBlank()) {
            return session.getModel().trim();
        }
        return currentConfig.getDefaultModel();
    }

    private static int estimateTokens(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        return Math.max(1, (int) Math.ceil(text.trim().length() / 4.0));
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
