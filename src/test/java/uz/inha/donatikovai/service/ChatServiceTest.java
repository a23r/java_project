package uz.inha.donatikovai.service;

// JUnit 5 imports for test annotations and assertions.
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
// API layer imports (Role 1): provider interface, implementations, and streaming token listener.
import uz.inha.donatikovai.api.LlmProvider;
import uz.inha.donatikovai.api.MockProvider;
import uz.inha.donatikovai.api.OpenRouterProvider;
import uz.inha.donatikovai.api.StreamListener;
// Database repository interface (Role 3), replaced with an in-memory stub for isolated unit tests.
import uz.inha.donatikovai.db.ChatRepository;
// Project exception hierarchy imports for verifying DB and API error propagation to the UI onError callback.
import uz.inha.donatikovai.exception.ApiAuthException;
import uz.inha.donatikovai.exception.DatabaseException;
import uz.inha.donatikovai.exception.DonatikovException;
// Domain model imports.
import uz.inha.donatikovai.model.AppConfig;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatRequest;
import uz.inha.donatikovai.model.ChatSession;
import uz.inha.donatikovai.model.ModelInfo;

// Standard JDK classes for synchronizing async test callbacks and storing in-memory test data.
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests (JUnit 5) for the {@link ChatService} service layer.
 *
 * <p>Test architecture highlights:
 * <ul>
 *     <li>Uses a lightweight in-memory stub {@link InMemoryChatRepository} instead of a real MySQL database ({@code MySqlChatRepository}).</li>
 *     <li>Uses {@link MockProvider} with zero delay ({@code new MockProvider(0)}) instead of live HTTP calls to OpenRouter.</li>
 *     <li>Injects {@code Runnable::run} instead of {@code Platform::runLater} into {@link ChatService},
 *     allowing tests to run in headless environments (CI/Maven) without initializing the JavaFX Toolkit.</li>
 *     <li>Uses {@link CountDownLatch} to await completion of background daemon worker threads.</li>
 * </ul>
 */
class ChatServiceTest {

    // Maximum time to wait for an async operation in a test (guards against indefinite hangs).
    private static final long AWAIT_SECONDS = 5L;

    // In-memory ChatRepository implementation isolated per test.
    private InMemoryChatRepository repository;

    // Application configuration used for testing.
    private AppConfig config;

    // ChatService instance under test.
    private ChatService chatService;

    /**
     * Prepares a clean, isolated environment before each test method.
     */
    @BeforeEach
    void setUp() {
        // Create an empty in-memory repository.
        repository = new InMemoryChatRepository();
        // Create a test configuration with a dummy key and default model.
        config = new AppConfig();
        config.setApiKey("sk-or-v1-test-key");
        config.setDefaultModel("openrouter/free");
        config.setSystemPrompt("Be concise.");
        config.setTemperature(0.5);

        // Initialize ChatService in offline mode with zero-delay MockProvider(0) and Runnable::run instead of Platform::runLater.
        chatService = new ChatService(repository, new MockProvider(0), config, true, Runnable::run);
    }

    /**
     * Test 1: verifies the full CRUD lifecycle for chat sessions:
     * create ({@code createSession}), read ({@code loadSessions}),
     * rename ({@code renameSession}), and delete ({@code deleteSession}).
     */
    @Test
    void testSessionCrudLifecycle() throws Exception {
        // --- 1. CREATE: create a new session ---
        CountDownLatch createLatch = new CountDownLatch(1);
        AtomicReference<ChatSession> createdRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        chatService.createSession("Java OOP Prep", "openrouter/free", session -> {
            createdRef.set(session);
            createLatch.countDown();
        }, err -> {
            errorRef.set(err);
            createLatch.countDown();
        });

        // Wait for the background thread to finish creating the session.
        assertTrue(createLatch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "createSession timed out");
        assertNull(errorRef.get(), "createSession must not produce an error");
        ChatSession created = createdRef.get();
        assertNotNull(created, "Created session must not be null");
        assertTrue(created.getId() > 0, "Created session must receive a positive ID");
        assertEquals("Java OOP Prep", created.getTitle());
        assertEquals("openrouter/free", created.getModel());

        // --- 2. READ: load the list of all sessions ---
        CountDownLatch loadLatch = new CountDownLatch(1);
        AtomicReference<List<ChatSession>> sessionsRef = new AtomicReference<>();

        chatService.loadSessions(sessions -> {
            sessionsRef.set(sessions);
            loadLatch.countDown();
        }, err -> {
            errorRef.set(err);
            loadLatch.countDown();
        });

        assertTrue(loadLatch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "loadSessions timed out");
        assertNull(errorRef.get(), "loadSessions must not produce an error");
        assertEquals(1, sessionsRef.get().size(), "Exactly one session should be loaded");
        assertEquals(created.getId(), sessionsRef.get().get(0).getId());

        // --- 3. UPDATE: rename the created session ---
        CountDownLatch renameLatch = new CountDownLatch(1);
        chatService.renameSession(created.getId(), "Renamed OOP Session", renameLatch::countDown, err -> {
            errorRef.set(err);
            renameLatch.countDown();
        });

        assertTrue(renameLatch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "renameSession timed out");
        assertNull(errorRef.get(), "renameSession must not produce an error");

        // Verify via the repository that the new title was persisted.
        List<ChatSession> afterRename = repository.findAllSessions();
        assertEquals("Renamed OOP Session", afterRename.get(0).getTitle());

        // --- 4. DELETE: delete the session ---
        CountDownLatch deleteLatch = new CountDownLatch(1);
        chatService.deleteSession(created.getId(), deleteLatch::countDown, err -> {
            errorRef.set(err);
            deleteLatch.countDown();
        });

        assertTrue(deleteLatch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "deleteSession timed out");
        assertNull(errorRef.get(), "deleteSession must not produce an error");
        assertTrue(repository.findAllSessions().isEmpty(), "Session list must be empty after delete");
    }

    /**
     * Test 2: verifies that {@code loadModels} asynchronously returns the model list from {@link MockProvider}.
     */
    @Test
    void testLoadModelsReturnsMockModels() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<List<ModelInfo>> modelsRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        chatService.loadModels(models -> {
            modelsRef.set(models);
            latch.countDown();
        }, err -> {
            errorRef.set(err);
            latch.countDown();
        });

        assertTrue(latch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "loadModels timed out");
        assertNull(errorRef.get(), "loadModels must not fail with MockProvider");
        assertNotNull(modelsRef.get());
        assertFalse(modelsRef.get().isEmpty(), "MockProvider must return non-empty model list");
        // Verify that the free openrouter/free router is present in the returned models.
        assertTrue(
                modelsRef.get().stream().anyMatch(m -> "openrouter/free".equals(m.getId()) && m.isFree()),
                "Mock models must include free openrouter/free model");
    }

    /**
     * Test 3: verifies end-to-end streaming messaging via {@code sendMessageStreaming}:
     * persisting the user message, receiving streamed tokens, persisting the assistant reply,
     * and reloading conversation history via {@code loadMessages}.
     */
    @Test
    void testSendMessageStreamingPersistsMessagesAndStreamsTokens() throws Exception {
        // Pre-create a session directly in the repository stub.
        ChatSession session = repository.createSession("Streaming Test", "openrouter/free");

        CountDownLatch userSavedLatch = new CountDownLatch(1);
        CountDownLatch assistantSavedLatch = new CountDownLatch(1);
        AtomicReference<ChatMessage> savedUserRef = new AtomicReference<>();
        AtomicReference<ChatMessage> savedAssistantRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();
        // Thread-safe list recording every token emitted to the onToken callback.
        List<String> receivedTokens = Collections.synchronizedList(new ArrayList<>());

        chatService.sendMessageStreaming(
                session,
                "openrouter/free",
                "  Explain Java polymorphism  ",
                userMsg -> {
                    savedUserRef.set(userMsg);
                    userSavedLatch.countDown();
                },
                receivedTokens::add,
                assistantMsg -> {
                    savedAssistantRef.set(assistantMsg);
                    assistantSavedLatch.countDown();
                },
                err -> {
                    errorRef.set(err);
                    userSavedLatch.countDown();
                    assistantSavedLatch.countDown();
                });

        // Wait for both messages to be saved (user first, then assistant after streaming completes).
        assertTrue(userSavedLatch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "onUserSaved timed out");
        assertTrue(assistantSavedLatch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "onAssistantSaved timed out");
        assertNull(errorRef.get(), "sendMessageStreaming must not produce an error");

        // Verify the saved user message (role, trimmed whitespace, positive ID and token count).
        ChatMessage savedUser = savedUserRef.get();
        assertNotNull(savedUser);
        assertEquals("user", savedUser.getRole());
        assertEquals("Explain Java polymorphism", savedUser.getContent());
        assertTrue(savedUser.getId() > 0);
        assertTrue(savedUser.getTokens() > 0);

        // Verify that tokens arrived incrementally and concatenate to the full assistant reply.
        assertFalse(receivedTokens.isEmpty(), "Streaming must emit tokens via onToken callback");
        String streamedConcat = String.join("", receivedTokens);

        ChatMessage savedAssistant = savedAssistantRef.get();
        assertNotNull(savedAssistant);
        assertEquals("assistant", savedAssistant.getRole());
        assertEquals(streamedConcat, savedAssistant.getContent(), "Persisted assistant reply must match streamed tokens");
        assertTrue(savedAssistant.getContent().contains("Explain Java polymorphism"));
        assertTrue(savedAssistant.getTokens() > 0);

        // Verify loading message history via the public loadMessages method.
        CountDownLatch historyLatch = new CountDownLatch(1);
        AtomicReference<List<ChatMessage>> historyRef = new AtomicReference<>();
        chatService.loadMessages(session.getId(), msgs -> {
            historyRef.set(msgs);
            historyLatch.countDown();
        }, err -> {
            errorRef.set(err);
            historyLatch.countDown();
        });

        assertTrue(historyLatch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "loadMessages timed out");
        assertNull(errorRef.get());
        assertEquals(2, historyRef.get().size(), "Repository must contain both user and assistant messages");
        assertEquals("user", historyRef.get().get(0).getRole());
        assertEquals("assistant", historyRef.get().get(1).getRole());
    }

    /**
     * Test 4: verifies {@code setOfflineMode} toggling and {@code updateConfig},
     * ensuring {@link uz.inha.donatikovai.api.ProviderFactory} swaps the {@link LlmProvider} implementation.
     */
    @Test
    void testSetOfflineModeAndUpdateConfigSwitchProviderViaFactory() {
        // Service starts in offline mode -> MockProvider is active.
        assertTrue(chatService.isOfflineMode());
        assertInstanceOf(MockProvider.class, chatService.getProvider());

        // Switch to online mode -> ProviderFactory must create OpenRouterProvider.
        chatService.setOfflineMode(false);
        assertFalse(chatService.isOfflineMode());
        assertInstanceOf(OpenRouterProvider.class, chatService.getProvider());

        // Update configuration (e.g., new API key and temperature) -> config updates, provider stays OpenRouterProvider.
        AppConfig updatedConfig = new AppConfig();
        updatedConfig.setApiKey("sk-or-v1-updated-key");
        updatedConfig.setTemperature(0.9);
        chatService.updateConfig(updatedConfig);
        assertEquals(updatedConfig, chatService.getConfig());
        assertInstanceOf(OpenRouterProvider.class, chatService.getProvider());

        // Switch back to offline mode -> ProviderFactory returns MockProvider again.
        chatService.setOfflineMode(true);
        assertTrue(chatService.isOfflineMode());
        assertInstanceOf(MockProvider.class, chatService.getProvider());
    }

    /**
     * Test 5a: verifies propagation of {@link DatabaseException} from {@link ChatRepository} to the {@code onError} callback.
     */
    @Test
    void testRepositoryDatabaseExceptionPropagatesToOnError() throws InterruptedException {
        // Inject a simulated database failure into our test stub.
        repository.failNextWith(new DatabaseException("Simulated MySQL connection drop"));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        chatService.loadSessions(
                sessions -> latch.countDown(),
                err -> {
                    errorRef.set(err);
                    latch.countDown();
                });

        assertTrue(latch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "Error callback timed out");
        assertNotNull(errorRef.get(), "DatabaseException must be delivered to onError");
        assertInstanceOf(DatabaseException.class, errorRef.get());
        assertTrue(errorRef.get().getMessage().contains("Simulated MySQL connection drop"));
    }

    /**
     * Test 5b: verifies propagation of {@link DonatikovException} (specifically {@link ApiAuthException})
     * from {@link LlmProvider} to the {@code onError} callback during streaming message send.
     */
    @Test
    void testProviderDonatikovExceptionPropagatesToOnError() throws Exception {
        // Create a stub provider that always throws ApiAuthException (HTTP 401).
        LlmProvider failingProvider = new LlmProvider() {
            @Override
            public ChatMessage sendMessage(ChatRequest request) throws DonatikovException {
                throw new ApiAuthException("Invalid OpenRouter API key");
            }

            @Override
            public void streamMessage(ChatRequest request, StreamListener listener) throws DonatikovException {
                throw new ApiAuthException("Invalid OpenRouter API key");
            }

            @Override
            public List<ModelInfo> fetchModels() throws DonatikovException {
                throw new ApiAuthException("Invalid OpenRouter API key");
            }

            @Override
            public boolean validateKey(String apiKey) {
                return false;
            }
        };

        // Initialize ChatService with the failing provider and synchronous uiExecutor.
        ChatService failingService = new ChatService(repository, failingProvider, config, false, Runnable::run);
        ChatSession session = repository.createSession("Auth Error Test", "openrouter/free");

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        failingService.sendMessageStreaming(
                session,
                "openrouter/free",
                "Hello!",
                userMsg -> {
                    // The user message is saved before calling the API — this is expected.
                },
                token -> {
                    // No tokens should arrive since the provider throws immediately.
                },
                assistantMsg -> latch.countDown(),
                err -> {
                    errorRef.set(err);
                    latch.countDown();
                });

        assertTrue(latch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "Provider error callback timed out");
        assertNotNull(errorRef.get(), "ApiAuthException must be delivered to onError");
        assertInstanceOf(ApiAuthException.class, errorRef.get());
        assertEquals(401, ((DonatikovException) errorRef.get()).getStatusCode());
    }

    /**
     * Test 5c: verifies that invalid inputs ({@code session == null} or blank text)
     * are caught by service validation and delivered as a {@link DonatikovException} to {@code onError}.
     */
    @Test
    void testSendMessageValidationPropagatesDonatikovException() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        chatService.sendMessageStreaming(
                null,
                "openrouter/free",
                "Hello",
                null,
                null,
                null,
                err -> {
                    errorRef.set(err);
                    latch.countDown();
                });

        assertTrue(latch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "Validation error callback timed out");
        assertInstanceOf(DonatikovException.class, errorRef.get());
    }

    /**
     * Test 6: verifies {@code isWebSearchEnabled}/{@code setWebSearchEnabled} and that
     * {@code sendMessageStreaming} propagates the web search flag into {@link ChatRequest}.
     */
    @Test
    void testSendMessageStreamingPropagatesWebSearchFlag() throws Exception {
        AtomicReference<ChatRequest> capturedRequest = new AtomicReference<>();
        LlmProvider capturingProvider = new LlmProvider() {
            @Override
            public ChatMessage sendMessage(ChatRequest request) {
                capturedRequest.set(request);
                return new ChatMessage("assistant", "ok");
            }

            @Override
            public void streamMessage(ChatRequest request, StreamListener listener) {
                capturedRequest.set(request);
                listener.onToken("ok");
            }

            @Override
            public List<ModelInfo> fetchModels() {
                return List.of();
            }

            @Override
            public boolean validateKey(String apiKey) {
                return true;
            }
        };

        ChatService service = new ChatService(repository, capturingProvider, config, false, Runnable::run);
        ChatSession session = repository.createSession("Web Search Test", "openrouter/free");

        assertFalse(service.isWebSearchEnabled(), "Web search must default to false");

        CountDownLatch firstLatch = new CountDownLatch(1);
        service.sendMessageStreaming(
                session,
                "openrouter/free",
                "First question",
                null,
                null,
                assistantMsg -> firstLatch.countDown(),
                err -> firstLatch.countDown());
        assertTrue(firstLatch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "First streaming call timed out");
        assertNotNull(capturedRequest.get());
        assertFalse(capturedRequest.get().isWebSearch(), "ChatRequest.isWebSearch must be false when disabled");

        service.setWebSearchEnabled(true);
        assertTrue(service.isWebSearchEnabled(), "Web search must be true after setWebSearchEnabled(true)");
        assertTrue(service.getConfig().isWebSearchEnabled(), "Underlying AppConfig must reflect web search state");

        CountDownLatch secondLatch = new CountDownLatch(1);
        service.sendMessageStreaming(
                session,
                "openrouter/free",
                "Second question",
                null,
                null,
                assistantMsg -> secondLatch.countDown(),
                err -> secondLatch.countDown());
        assertTrue(secondLatch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "Second streaming call timed out");
        assertNotNull(capturedRequest.get());
        assertTrue(capturedRequest.get().isWebSearch(), "ChatRequest.isWebSearch must be true when enabled");
    }

    /**
     * Lightweight thread-safe in-memory stub of {@link ChatRepository} for unit tests
     * without connecting to a real MySQL server.
     */
    private static final class InMemoryChatRepository implements ChatRepository {

        // Auto-incrementing ID generators for sessions and messages (mirrors MySQL AUTO_INCREMENT).
        private final AtomicInteger sessionIdSeq = new AtomicInteger(0);
        private final AtomicInteger messageIdSeq = new AtomicInteger(0);

        // Session store keyed by ID, preserving insertion order.
        private final Map<Integer, ChatSession> sessions = new LinkedHashMap<>();

        // Message lists grouped by sessionId.
        private final Map<Integer, List<ChatMessage>> messagesBySession = new LinkedHashMap<>();

        // One-shot exception used to simulate DB errors in negative tests.
        private DatabaseException pendingFailure;

        /**
         * Configures the stub so the next call to any method throws the given {@link DatabaseException}.
         *
         * @param exception exception to throw
         */
        synchronized void failNextWith(DatabaseException exception) {
            this.pendingFailure = exception;
        }

        /**
         * Checks for and throws any scheduled test database exception.
         */
        private synchronized void checkFailure() throws DatabaseException {
            if (pendingFailure != null) {
                DatabaseException toThrow = pendingFailure;
                pendingFailure = null;
                throw toThrow;
            }
        }

        @Override
        public synchronized ChatSession createSession(String title, String model) throws DatabaseException {
            checkFailure();
            int id = sessionIdSeq.incrementAndGet();
            ChatSession session = new ChatSession(id, title, model, LocalDateTime.now());
            sessions.put(id, session);
            messagesBySession.put(id, new ArrayList<>());
            return session;
        }

        @Override
        public synchronized List<ChatSession> findAllSessions() throws DatabaseException {
            checkFailure();
            return new ArrayList<>(sessions.values());
        }

        @Override
        public synchronized void renameSession(int sessionId, String newTitle) throws DatabaseException {
            checkFailure();
            ChatSession session = sessions.get(sessionId);
            if (session == null) {
                throw new DatabaseException("Session not found: " + sessionId);
            }
            session.setTitle(newTitle);
        }

        @Override
        public synchronized void deleteSession(int sessionId) throws DatabaseException {
            checkFailure();
            if (sessions.remove(sessionId) == null) {
                throw new DatabaseException("Session not found: " + sessionId);
            }
            messagesBySession.remove(sessionId);
        }

        @Override
        public synchronized ChatMessage saveMessage(ChatMessage message) throws DatabaseException {
            checkFailure();
            List<ChatMessage> list = messagesBySession.get(message.getSessionId());
            if (list == null) {
                throw new DatabaseException("Session not found for message: " + message.getSessionId());
            }
            int id = messageIdSeq.incrementAndGet();
            ChatMessage saved = new ChatMessage(
                    id,
                    message.getSessionId(),
                    message.getRole(),
                    message.getContent(),
                    message.getTokens(),
                    message.getCreatedAt());
            list.add(saved);
            return saved;
        }

        @Override
        public synchronized List<ChatMessage> findMessagesBySession(int sessionId) throws DatabaseException {
            checkFailure();
            List<ChatMessage> list = messagesBySession.get(sessionId);
            if (list == null) {
                return List.of();
            }
            return new ArrayList<>(list);
        }
    }
}
