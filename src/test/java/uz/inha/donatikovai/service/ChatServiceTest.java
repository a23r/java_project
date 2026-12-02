package uz.inha.donatikovai.service;

// Импорты JUnit 5 для аннотаций тестов и утверждений (assertions).
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
// Импорты слоя API (Роль 1): интерфейс провайдера, его реализации и слушатель потоковых токенов.
import uz.inha.donatikovai.api.LlmProvider;
import uz.inha.donatikovai.api.MockProvider;
import uz.inha.donatikovai.api.OpenRouterProvider;
import uz.inha.donatikovai.api.StreamListener;
// Импорт интерфейса репозитория БД (Роль 3), который мы подменяем in-memory заглушкой для изолированных unit-тестов.
import uz.inha.donatikovai.db.ChatRepository;
// Импорты иерархии исключений проекта для проверки проброса ошибок БД и API в UI-колбэк onError.
import uz.inha.donatikovai.exception.ApiAuthException;
import uz.inha.donatikovai.exception.DatabaseException;
import uz.inha.donatikovai.exception.DonatikovException;
// Импорты доменных моделей проекта.
import uz.inha.donatikovai.model.AppConfig;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatRequest;
import uz.inha.donatikovai.model.ChatSession;
import uz.inha.donatikovai.model.ModelInfo;

// Стандартные классы JDK для синхронизации асинхронных колбэков в тестах и хранения данных в памяти.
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
 * Модульные тесты (JUnit 5) для сервисного слоя {@link ChatService}.
 *
 * <p>Особенности тестовой архитектуры:
 * <ul>
 *     <li>Вместо реального MySQL ({@code MySqlChatRepository}) используется лёгкая in-memory заглушка {@link InMemoryChatRepository}.</li>
 *     <li>Вместо реальных HTTP-запросов к OpenRouter используется {@link MockProvider} с нулевой задержкой ({@code new MockProvider(0)}).</li>
 *     <li>Вместо {@code Platform::runLater} в конструктор {@link ChatService} передаётся {@code Runnable::run},
 *     что позволяет запускать тесты в headless-среде (CI/Maven) без инициализации JavaFX Toolkit.</li>
 *     <li>Для ожидания завершения фоновых daemon-потоков используется {@link CountDownLatch}.</li>
 * </ul>
 */
class ChatServiceTest {

    // Максимальное время ожидания завершения асинхронной операции в тесте (защита от бесконечного зависания).
    private static final long AWAIT_SECONDS = 5L;

    // In-memory реализация ChatRepository для каждого отдельного теста.
    private InMemoryChatRepository repository;

    // Тестовая конфигурация приложения.
    private AppConfig config;

    // Тестируемый экземпляр ChatService.
    private ChatService chatService;

    /**
     * Подготавливает чистое изолированное окружение перед каждым тестовым методом.
     */
    @BeforeEach
    void setUp() {
        // Создаём пустой in-memory репозиторий.
        repository = new InMemoryChatRepository();
        // Создаём конфигурацию с тестовым ключом и моделью по умолчанию.
        config = new AppConfig();
        config.setApiKey("sk-or-v1-test-key");
        config.setDefaultModel("openrouter/free");
        config.setSystemPrompt("Be concise.");
        config.setTemperature(0.5);

        // Создаём ChatService в офлайн-режиме с MockProvider(0) (без задержек) и Runnable::run вместо Platform::runLater.
        chatService = new ChatService(repository, new MockProvider(0), config, true, Runnable::run);
    }

    /**
     * Тест 1: проверяет полный жизненный цикл CRUD для чат-сессий:
     * создание ({@code createSession}), чтение ({@code loadSessions}),
     * переименование ({@code renameSession}) и удаление ({@code deleteSession}).
     */
    @Test
    void testSessionCrudLifecycle() throws Exception {
        // --- 1. CREATE: создаём новую сессию ---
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

        // Ждём завершения фонового потока создания сессии.
        assertTrue(createLatch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "createSession timed out");
        assertNull(errorRef.get(), "createSession must not produce an error");
        ChatSession created = createdRef.get();
        assertNotNull(created, "Created session must not be null");
        assertTrue(created.getId() > 0, "Created session must receive a positive ID");
        assertEquals("Java OOP Prep", created.getTitle());
        assertEquals("openrouter/free", created.getModel());

        // --- 2. READ: загружаем список всех сессий ---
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

        // --- 3. UPDATE: переименовываем созданную сессию ---
        CountDownLatch renameLatch = new CountDownLatch(1);
        chatService.renameSession(created.getId(), "Renamed OOP Session", renameLatch::countDown, err -> {
            errorRef.set(err);
            renameLatch.countDown();
        });

        assertTrue(renameLatch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "renameSession timed out");
        assertNull(errorRef.get(), "renameSession must not produce an error");

        // Проверяем через репозиторий, что новое название действительно сохранилось.
        List<ChatSession> afterRename = repository.findAllSessions();
        assertEquals("Renamed OOP Session", afterRename.get(0).getTitle());

        // --- 4. DELETE: удаляем сессию ---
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
     * Тест 2: проверяет, что {@code loadModels} асинхронно возвращает список моделей из {@link MockProvider}.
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
        // Проверяем наличие бесплатного роутера openrouter/free среди моделей.
        assertTrue(
                modelsRef.get().stream().anyMatch(m -> "openrouter/free".equals(m.getId()) && m.isFree()),
                "Mock models must include free openrouter/free model");
    }

    /**
     * Тест 3: проверяет сквозной потоковый обмен сообщениями {@code sendMessageStreaming}:
     * сохранение сообщения пользователя, получение потоковых токенов, сохранение ответа ассистента
     * и последующую загрузку истории через {@code loadMessages}.
     */
    @Test
    void testSendMessageStreamingPersistsMessagesAndStreamsTokens() throws Exception {
        // Предварительно создаём сессию напрямую в заглушке репозитория.
        ChatSession session = repository.createSession("Streaming Test", "openrouter/free");

        CountDownLatch userSavedLatch = new CountDownLatch(1);
        CountDownLatch assistantSavedLatch = new CountDownLatch(1);
        AtomicReference<ChatMessage> savedUserRef = new AtomicReference<>();
        AtomicReference<ChatMessage> savedAssistantRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();
        // Потокобезопасный список для фиксации всех токенов, пришедших в колбэк onToken.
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

        // Дожидаемся сохранения обоих сообщений (сначала user, затем assistant после окончания стрима).
        assertTrue(userSavedLatch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "onUserSaved timed out");
        assertTrue(assistantSavedLatch.await(AWAIT_SECONDS, TimeUnit.SECONDS), "onAssistantSaved timed out");
        assertNull(errorRef.get(), "sendMessageStreaming must not produce an error");

        // Проверяем сохранённое сообщение пользователя (роль, обрезанные пробелы, положительные ID и токены).
        ChatMessage savedUser = savedUserRef.get();
        assertNotNull(savedUser);
        assertEquals("user", savedUser.getRole());
        assertEquals("Explain Java polymorphism", savedUser.getContent());
        assertTrue(savedUser.getId() > 0);
        assertTrue(savedUser.getTokens() > 0);

        // Проверяем, что токены действительно приходили по частям и складываются в полный ответ ассистента.
        assertFalse(receivedTokens.isEmpty(), "Streaming must emit tokens via onToken callback");
        String streamedConcat = String.join("", receivedTokens);

        ChatMessage savedAssistant = savedAssistantRef.get();
        assertNotNull(savedAssistant);
        assertEquals("assistant", savedAssistant.getRole());
        assertEquals(streamedConcat, savedAssistant.getContent(), "Persisted assistant reply must match streamed tokens");
        assertTrue(savedAssistant.getContent().contains("Explain Java polymorphism"));
        assertTrue(savedAssistant.getTokens() > 0);

        // Проверяем загрузку истории сообщений через публичный метод loadMessages.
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
     * Тест 4: проверяет переключение режима {@code setOfflineMode} и обновление конфигурации {@code updateConfig},
     * убеждаясь, что {@link uz.inha.donatikovai.api.ProviderFactory} подменяет реализацию {@link LlmProvider}.
     */
    @Test
    void testSetOfflineModeAndUpdateConfigSwitchProviderViaFactory() {
        // Изначально сервис запущен в офлайн-режиме -> активен MockProvider.
        assertTrue(chatService.isOfflineMode());
        assertInstanceOf(MockProvider.class, chatService.getProvider());

        // Переключаем в онлайн-режим -> ProviderFactory должен создать OpenRouterProvider.
        chatService.setOfflineMode(false);
        assertFalse(chatService.isOfflineMode());
        assertInstanceOf(OpenRouterProvider.class, chatService.getProvider());

        // Обновляем конфигурацию (например, новый API-ключ и температура) -> конфиг обновляется, провайдер остаётся OpenRouterProvider.
        AppConfig updatedConfig = new AppConfig();
        updatedConfig.setApiKey("sk-or-v1-updated-key");
        updatedConfig.setTemperature(0.9);
        chatService.updateConfig(updatedConfig);
        assertEquals(updatedConfig, chatService.getConfig());
        assertInstanceOf(OpenRouterProvider.class, chatService.getProvider());

        // Переключаем обратно в офлайн-режим -> ProviderFactory снова возвращает MockProvider.
        chatService.setOfflineMode(true);
        assertTrue(chatService.isOfflineMode());
        assertInstanceOf(MockProvider.class, chatService.getProvider());
    }

    /**
     * Тест 5а: проверяет проброс {@link DatabaseException} из {@link ChatRepository} в колбэк {@code onError}.
     */
    @Test
    void testRepositoryDatabaseExceptionPropagatesToOnError() throws InterruptedException {
        // Включаем искусственный сбой БД в нашей тестовой заглушке.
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
     * Тест 5б: проверяет проброс {@link DonatikovException} (в частности {@link ApiAuthException})
     * из {@link LlmProvider} в колбэк {@code onError} при потоковой отправке сообщения.
     */
    @Test
    void testProviderDonatikovExceptionPropagatesToOnError() throws Exception {
        // Создаём провайдера-заглушку, который всегда выбрасывает ApiAuthException (HTTP 401).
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

        // Инициализируем ChatService с падающим провайдером и синхронным uiExecutor.
        ChatService failingService = new ChatService(repository, failingProvider, config, false, Runnable::run);
        ChatSession session = repository.createSession("Auth Error Test", "openrouter/free");

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        failingService.sendMessageStreaming(
                session,
                "openrouter/free",
                "Hello!",
                userMsg -> {
                    // Сообщение пользователя сохраняется до вызова API — это ожидаемо.
                },
                token -> {
                    // Токены не должны прийти, так как провайдер сразу бросает исключение.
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
     * Тест 5в: проверяет, что некорректные входные данные ({@code session == null} или пустой текст)
     * перехватываются валидацией сервиса и передаются как {@link DonatikovException} в {@code onError}.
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
     * Лёгкая потокобезопасная in-memory заглушка интерфейса {@link ChatRepository} для unit-тестов
     * без подключения к реальному серверу MySQL.
     */
    private static final class InMemoryChatRepository implements ChatRepository {

        // Генераторы автоинкрементных ID для сессий и сообщений (аналог AUTO_INCREMENT в MySQL).
        private final AtomicInteger sessionIdSeq = new AtomicInteger(0);
        private final AtomicInteger messageIdSeq = new AtomicInteger(0);

        // Хранилище сессий по ID с сохранением порядка вставки.
        private final Map<Integer, ChatSession> sessions = new LinkedHashMap<>();

        // Хранилище списков сообщений, сгруппированных по sessionId.
        private final Map<Integer, List<ChatMessage>> messagesBySession = new LinkedHashMap<>();

        // Одноразовое исключение для имитации ошибок БД в негативных тестах.
        private DatabaseException pendingFailure;

        /**
         * Настраивает заглушку так, чтобы следующий вызов любого метода выбросил указанное {@link DatabaseException}.
         *
         * @param exception исключение, которое нужно выбросить
         */
        synchronized void failNextWith(DatabaseException exception) {
            this.pendingFailure = exception;
        }

        /**
         * Проверяет и при необходимости выбрасывает запланированное тестовое исключение БД.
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
