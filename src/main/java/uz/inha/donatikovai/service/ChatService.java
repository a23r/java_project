package uz.inha.donatikovai.service;

// Импорт Platform из JavaFX: используется для безопасного возврата результатов из фоновых потоков в поток UI (FX Application Thread).
import javafx.application.Platform;
// Импорт интерфейса провайдера LLM из слоя API (Роль 1): скрывает конкретную реализацию (OpenRouterProvider или MockProvider).
import uz.inha.donatikovai.api.LlmProvider;
// Импорт фабрики провайдеров из слоя API (Роль 1): создаёт нужного провайдера в зависимости от флага offlineMode и AppConfig.
import uz.inha.donatikovai.api.ProviderFactory;
// Импорт интерфейса репозитория из слоя БД (Роль 3): абстрагирует SQL-операции MySQL от бизнес-логики сервиса.
import uz.inha.donatikovai.db.ChatRepository;
// Импорт базового проверяемого исключения проекта: объединяет ошибки API (401/402/429/408/5xx) и БД (DatabaseException).
import uz.inha.donatikovai.exception.DonatikovException;
// Импорт модели конфигурации приложения (API-ключ, модель по умолчанию, системный промпт, температура, настройки MySQL).
import uz.inha.donatikovai.model.AppConfig;
// Импорт доменной модели одного сообщения (роль user/assistant/system, текст, токены, время создания).
import uz.inha.donatikovai.model.ChatMessage;
// Импорт неизменяемой модели запроса к LLM, собираемой через паттерн Builder (ChatRequest.builder()).
import uz.inha.donatikovai.model.ChatRequest;
// Импорт доменной модели чат-сессии (id, заголовок, модель, системный промпт, температура, дата создания).
import uz.inha.donatikovai.model.ChatSession;
// Импорт модели метаданных LLM (id, имя, описание, размер контекста, цены, признак бесплатности).
import uz.inha.donatikovai.model.ModelInfo;

// Стандартные коллекции и утилиты JDK для работы со списками, валидации null, многопоточных счётчиков и функциональных колбэков.
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Сервисный слой (Service Layer) приложения DonatikovAI.
 *
 * <p>Этот класс является центральным координатором между тремя слоями архитектуры:
 * <ul>
 *     <li><b>Слой UI (Роль 2)</b> — {@code uz.inha.donatikovai.ui.ChatView} и {@code MainApp} вызывают методы этого сервиса
 *     и передают колбэки ({@link Consumer}, {@link Runnable}) для обновления интерфейса.</li>
 *     <li><b>Слой БД (Роль 3)</b> — {@link ChatRepository} (в продакшене {@code MySqlChatRepository}) отвечает за
 *     сохранение и чтение сессий и сообщений в MySQL.</li>
 *     <li><b>Слой API (Роль 1)</b> — {@link LlmProvider} (реализации {@code OpenRouterProvider} и {@code MockProvider}),
 *     {@link ProviderFactory} и {@code StreamListener} отвечают за запросы к нейросети и потоковую передачу токенов.</li>
 * </ul>
 *
 * <p>Главная задача сервиса — вынести всю блокирующую работу (сетевые HTTP-запросы к OpenRouter и JDBC-запросы к MySQL)
 * в фоновые daemon-потоки, чтобы поток JavaFX Application Thread никогда не «зависал», а все обновления UI
 * гарантированно возвращались через {@code uiExecutor} (по умолчанию {@link Platform#runLater(Runnable)}).
 */
public class ChatService {

    // Потокобезопасный счётчик для генерации понятных имён фоновых рабочих потоков (например, "donatikovai-worker-1").
    private static final AtomicInteger WORKER_COUNTER = new AtomicInteger(0);

    // Заголовок новой чат-сессии по умолчанию, если пользователь или UI передали пустую строку.
    private static final String DEFAULT_SESSION_TITLE = "New Chat";

    // Зависимость на слой хранения данных (Роль 3); final, так как репозиторий не меняется в процессе работы сервиса.
    private final ChatRepository repository;

    // Исполнитель UI-колбэков: в реальном приложении это Platform::runLater, а в unit-тестах — Runnable::run (синхронный запуск без JavaFX).
    private final Consumer<Runnable> uiExecutor;

    // Текущий провайдер LLM (Роль 1); volatile гарантирует видимость изменений между UI-потоком и фоновыми потоками.
    private volatile LlmProvider provider;

    // Текущая конфигурация приложения (API-ключ, модель по умолчанию, температура, системный промпт); volatile для потокобезопасного чтения.
    private volatile AppConfig config;

    // Флаг офлайн-режима: true -> используется MockProvider без интернета, false -> используется реальный OpenRouterProvider.
    private volatile boolean offlineMode;

    /**
     * Основной конструктор для рабочего приложения JavaFX.
     *
     * <p>Делегирует инициализацию в 5-аргументный конструктор, автоматически подставляя {@link Platform#runLater(Runnable)}
     * в качестве {@code uiExecutor}, чтобы все колбэки выполнялись строго в JavaFX Application Thread.
     *
     * @param repository  репозиторий для работы с БД ({@link ChatRepository})
     * @param provider    начальная реализация {@link LlmProvider} (живая или mock)
     * @param config      текущая конфигурация приложения ({@link AppConfig})
     * @param offlineMode {@code true}, если приложение запущено в офлайн/демо-режиме
     */
    public ChatService(
            ChatRepository repository,
            LlmProvider provider,
            AppConfig config,
            boolean offlineMode) {
        // Вызываем расширенный конструктор и передаём ссылку на метод Platform::runLater для безопасного обновления JavaFX UI.
        this(repository, provider, config, offlineMode, Platform::runLater);
    }

    /**
     * Расширенный конструктор с внедрением зависимости {@code uiExecutor} (Dependency Injection).
     *
     * <p>Позволяет запускать unit-тесты (например, {@code ChatServiceTest}) без инициализации JavaFX Toolkit,
     * передавая {@code Runnable::run} вместо {@link Platform#runLater(Runnable)}.
     *
     * @param repository  репозиторий для хранения сессий и сообщений (не может быть {@code null})
     * @param provider    провайдер LLM; если передан {@code null}, создаётся через {@link ProviderFactory#create(AppConfig, boolean)}
     * @param config      конфигурация приложения; если передана {@code null}, создаётся {@link AppConfig} со значениями по умолчанию
     * @param offlineMode {@code true} для офлайн-режима ({@code MockProvider}), {@code false} для онлайн-режима ({@code OpenRouterProvider})
     * @param uiExecutor  диспетчер UI-колбэков (не может быть {@code null})
     */
    public ChatService(
            ChatRepository repository,
            LlmProvider provider,
            AppConfig config,
            boolean offlineMode,
            Consumer<Runnable> uiExecutor) {
        // Проверяем, что репозиторий передан, иначе сразу падаем с понятным NullPointerException (fail-fast).
        this.repository = Objects.requireNonNull(repository, "ChatRepository must not be null");
        // Проверяем, что исполнитель UI-колбэков передан, так как без него невозможно доставлять результаты в интерфейс.
        this.uiExecutor = Objects.requireNonNull(uiExecutor, "uiExecutor must not be null");
        // Если конфиг не передан (null), создаём безопасную конфигурацию по умолчанию.
        this.config = config != null ? config : new AppConfig();
        // Сохраняем текущий режим работы (офлайн или онлайн).
        this.offlineMode = offlineMode;
        // Если провайдер передан явно — используем его; иначе делегируем создание фабрике ProviderFactory из слоя API (Роль 1).
        this.provider = provider != null ? provider : ProviderFactory.create(this.config, offlineMode);
    }

    /**
     * Возвращает текущую конфигурацию приложения ({@link AppConfig}).
     *
     * @return текущий объект {@link AppConfig}
     */
    public AppConfig getConfig() {
        // Читаем volatile-поле config, гарантируя актуальное значение в любом потоке.
        return config;
    }

    /**
     * Возвращает признак работы в офлайн-режиме.
     *
     * @return {@code true}, если активен {@code MockProvider}; {@code false}, если активен {@code OpenRouterProvider}
     */
    public boolean isOfflineMode() {
        // Читаем volatile-поле offlineMode.
        return offlineMode;
    }

    /**
     * Переключает режим работы между офлайн ({@code MockProvider}) и онлайн ({@code OpenRouterProvider}).
     *
     * <p>Метод синхронизирован ({@code synchronized}), чтобы флаг {@code offlineMode} и экземпляр {@code provider}
     * обновлялись атомарно и не возникало состояния гонки при одновременном вызове из UI.
     *
     * @param offlineMode новое значение флага офлайн-режима
     */
    public synchronized void setOfflineMode(boolean offlineMode) {
        // Обновляем флаг режима работы.
        this.offlineMode = offlineMode;
        // Пересоздаём провайдера через ProviderFactory (Роль 1) с учётом текущего config и нового флага offlineMode.
        this.provider = ProviderFactory.create(this.config, offlineMode);
    }

    /**
     * Применяет новую конфигурацию приложения (например, после сохранения окна SettingsDialog)
     * и пересоздаёт {@link LlmProvider} с обновлённым API-ключом.
     *
     * @param newConfig новый объект конфигурации (если {@code null}, подставляется {@link AppConfig} по умолчанию)
     */
    public synchronized void updateConfig(AppConfig newConfig) {
        // Защищаемся от null, подставляя стандартную конфигурацию при необходимости.
        this.config = newConfig != null ? newConfig : new AppConfig();
        // Пересоздаём провайдера через ProviderFactory (Роль 1), чтобы новый API-ключ немедленно начал использоваться.
        this.provider = ProviderFactory.create(this.config, this.offlineMode);
    }

    /**
     * Возвращает активную реализацию {@link LlmProvider}.
     *
     * @return текущий {@link LlmProvider}
     */
    public LlmProvider getProvider() {
        // Возвращаем ссылку на текущий провайдер (MockProvider или OpenRouterProvider).
        return provider;
    }

    /**
     * Возвращает используемый репозиторий БД ({@link ChatRepository}).
     *
     * @return экземпляр {@link ChatRepository}
     */
    public ChatRepository getRepository() {
        // Возвращаем репозиторий, переданный при создании сервиса.
        return repository;
    }

    /**
     * Асинхронно загружает список всех сохранённых чат-сессий из БД.
     *
     * <p>Вызывается слоем UI ({@code ChatView}) при запуске приложения и после изменений списка чатов.
     *
     * @param onSuccess колбэк, получающий список {@link ChatSession} на UI-потоке
     * @param onError   колбэк обработки ошибок (например, {@code DatabaseException}), вызываемый на UI-потоке
     */
    public void loadSessions(Consumer<List<ChatSession>> onSuccess, Consumer<Throwable> onError) {
        // Запускаем JDBC-запрос в отдельном фоновом daemon-потоке, чтобы не блокировать JavaFX Application Thread.
        runAsync(() -> {
            // Запрашиваем все сессии у репозитория (Роль 3).
            List<ChatSession> sessions = repository.findAllSessions();
            // Если UI передал обработчик успеха — пересылаем список сессий в UI-поток через uiExecutor.
            if (onSuccess != null) {
                runOnUi(() -> onSuccess.accept(sessions));
            }
        }, onError);
    }

    /**
     * Асинхронно создаёт новую чат-сессию в БД.
     *
     * @param title     название новой сессии (если пустое — подставляется {@code "New Chat"})
     * @param model     идентификатор модели LLM (если пустой — берётся {@link AppConfig#getDefaultModel()})
     * @param onSuccess колбэк, получающий созданную {@link ChatSession} с присвоенным БД ID на UI-потоке
     * @param onError   колбэк обработки ошибок на UI-потоке
     */
    public void createSession(
            String title,
            String model,
            Consumer<ChatSession> onSuccess,
            Consumer<Throwable> onError) {
        // Выполняем запись новой сессии в фоновом потоке.
        runAsync(() -> {
            // Нормализуем заголовок: убираем лишние пробелы или подставляем заголовок по умолчанию.
            String effectiveTitle = (title != null && !title.isBlank()) ? title.trim() : DEFAULT_SESSION_TITLE;
            // Нормализуем модель: если модель не указана, берём модель по умолчанию из текущей конфигурации AppConfig.
            String effectiveModel = (model != null && !model.isBlank()) ? model.trim() : config.getDefaultModel();
            // Создаём запись в БД через ChatRepository (Роль 3) и получаем объект с сгенерированным первичным ключом id.
            ChatSession created = repository.createSession(effectiveTitle, effectiveModel);
            // Передаём созданную сессию обратно в UI-поток для добавления в боковую панель (Sidebar).
            if (onSuccess != null) {
                runOnUi(() -> onSuccess.accept(created));
            }
        }, onError);
    }

    /**
     * Асинхронно переименовывает существующую чат-сессию в БД.
     *
     * @param sessionId идентификатор переименовываемой сессии
     * @param newTitle  новое название сессии
     * @param onSuccess колбэк успешного завершения, вызываемый на UI-потоке
     * @param onError   колбэк обработки ошибок (например, если сессия не найдена или имя пустое) на UI-потоке
     */
    public void renameSession(
            int sessionId,
            String newTitle,
            Runnable onSuccess,
            Consumer<Throwable> onError) {
        // Выполняем UPDATE-запрос в фоновом потоке.
        runAsync(() -> {
            // Делегируем переименование репозиторию БД (Роль 3).
            repository.renameSession(sessionId, newTitle);
            // Уведомляем UI об успешном обновлении на потоке интерфейса.
            if (onSuccess != null) {
                runOnUi(onSuccess);
            }
        }, onError);
    }

    /**
     * Асинхронно удаляет чат-сессию и все связанные с ней сообщения из БД.
     *
     * @param sessionId идентификатор удаляемой сессии
     * @param onSuccess колбэк успешного завершения на UI-потоке
     * @param onError   колбэк обработки ошибок на UI-потоке
     */
    public void deleteSession(int sessionId, Runnable onSuccess, Consumer<Throwable> onError) {
        // Выполняем DELETE-запрос в фоновом потоке (каскадное удаление сообщений настроено в schema.sql).
        runAsync(() -> {
            // Удаляем сессию через репозиторий БД (Роль 3).
            repository.deleteSession(sessionId);
            // Уведомляем UI об успешном удалении на потоке интерфейса.
            if (onSuccess != null) {
                runOnUi(onSuccess);
            }
        }, onError);
    }

    /**
     * Асинхронно загружает историю сообщений для выбранной чат-сессии в хронологическом порядке.
     *
     * @param sessionId идентификатор сессии
     * @param onSuccess колбэк, получающий список {@link ChatMessage} на UI-потоке
     * @param onError   колбэк обработки ошибок на UI-потоке
     */
    public void loadMessages(int sessionId, Consumer<List<ChatMessage>> onSuccess, Consumer<Throwable> onError) {
        // Выполняем SELECT-запрос истории сообщений в фоновом потоке.
        runAsync(() -> {
            // Читаем все сообщения указанной сессии из репозитория БД (Роль 3).
            List<ChatMessage> messages = repository.findMessagesBySession(sessionId);
            // Передаём историю сообщений в UI-поток для отрисовки пузырей чата (MessageBubble).
            if (onSuccess != null) {
                runOnUi(() -> onSuccess.accept(messages));
            }
        }, onError);
    }

    /**
     * Асинхронно загружает список доступных LLM-моделей от активного {@link LlmProvider}.
     *
     * <p>В онлайн-режиме обращается к OpenRouter API ({@code GET /api/v1/models}),
     * в офлайн-режиме возвращает встроенный список моделей из {@code MockProvider}.
     *
     * @param onSuccess колбэк, получающий список {@link ModelInfo} на UI-потоке
     * @param onError   колбэк обработки ошибок на UI-потоке
     */
    public void loadModels(Consumer<List<ModelInfo>> onSuccess, Consumer<Throwable> onError) {
        // Выполняем сетевой запрос списка моделей в фоновом потоке.
        runAsync(() -> {
            // Считываем ссылку на активного провайдера в локальную переменную для консистентности внутри потока.
            LlmProvider activeProvider = this.provider;
            // Запрашиваем список моделей у слоя API (Роль 1).
            List<ModelInfo> models = activeProvider.fetchModels();
            // Возвращаем список моделей в UI-поток (например, для заполнения ComboBox выбора модели).
            if (onSuccess != null) {
                runOnUi(() -> onSuccess.accept(models));
            }
        }, onError);
    }

    /**
     * Полный сквозной сценарий отправки сообщения пользователя с потоковым (streaming) получением ответа LLM.
     *
     * <p>Последовательность шагов в фоновом daemon-потоке:
     * <ol>
     *     <li>Валидация входных данных ({@code session != null}, {@code userText} не пуст).</li>
     *     <li>Загрузка существующей истории сообщений сессии из {@link ChatRepository} (Роль 3) для сохранения контекста диалога.</li>
     *     <li>Сохранение нового сообщения пользователя в БД и немедленное уведомление UI через {@code onUserSaved}.</li>
     *     <li>Сборка неизменяемого {@link ChatRequest} через паттерн Builder ({@link ChatRequest#builder()}) с флагом {@code stream(true)}.</li>
     *     <li>Вызов {@link LlmProvider#streamMessage(ChatRequest, uz.inha.donatikovai.api.StreamListener)} (Роль 1):
     *     каждый приходящий токен накапливается в {@link StringBuilder} и сразу передаётся в UI через {@code onToken}.</li>
     *     <li>После окончания стрима полный ответ ассистента сохраняется в БД, и UI получает финальный {@link ChatMessage} через {@code onAssistantSaved}.</li>
     *     <li>Любое {@link DonatikovException} (401/402/429/408/5xx/DB) или непредвиденное {@link Exception} перехватывается
     *     и отправляется в {@code onError} на UI-потоке (где {@code ChatView} показывает понятный {@code Alert}).</li>
     * </ol>
     *
     * @param session          активная чат-сессия, в которую отправляется сообщение
     * @param modelId          выбранная в UI модель (если пустая — используется модель сессии или модель из {@link AppConfig})
     * @param userText         текст, введённый пользователем
     * @param onUserSaved      колбэк на UI-потоке после сохранения сообщения пользователя в БД
     * @param onToken          колбэк на UI-потоке для каждого нового фрагмента (токена) ответа нейросети
     * @param onAssistantSaved колбэк на UI-потоке после сохранения полного ответа ассистента в БД
     * @param onError          колбэк на UI-потоке при возникновении ошибки валидации, БД или API
     */
    public void sendMessageStreaming(
            ChatSession session,
            String modelId,
            String userText,
            Consumer<ChatMessage> onUserSaved,
            Consumer<String> onToken,
            Consumer<ChatMessage> onAssistantSaved,
            Consumer<Throwable> onError) {
        // Запускаем весь цикл (БД -> HTTP SSE-стрим -> БД) в отдельном фоновом daemon-потоке.
        runAsync(() -> {
            // Шаг 1: проверяем, что активная сессия выбрана, иначе кидаем доменное исключение DonatikovException.
            if (session == null) {
                throw new DonatikovException("No active chat session selected.");
            }
            // Проверяем, что текст сообщения пользователя не null и не состоит только из пробелов.
            if (userText == null || userText.isBlank()) {
                throw new DonatikovException("Message text must not be empty.");
            }

            // Убираем ведущие и замыкающие пробелы из текста пользователя перед сохранением и отправкой.
            String trimmedText = userText.trim();

            // Шаг 2: загружаем всю предыдущую историю сообщений этой сессии из БД (Роль 3), чтобы LLM «помнила» контекст.
            List<ChatMessage> existingHistory = repository.findMessagesBySession(session.getId());
            // Создаём изменяемую копию списка истории, чтобы безопасно добавить в неё новое сообщение пользователя.
            List<ChatMessage> historyWithUser = new ArrayList<>(existingHistory);

            // Шаг 3: формируем объект сообщения пользователя с приблизительной оценкой числа токенов.
            ChatMessage userMessage = new ChatMessage(
                    session.getId(),
                    "user",
                    trimmedText,
                    estimateTokens(trimmedText));
            // Сохраняем сообщение пользователя в БД через ChatRepository (Роль 3) и получаем запись с присвоенным ID.
            ChatMessage savedUser = repository.saveMessage(userMessage);
            // Добавляем сохранённое сообщение пользователя в конец контекста, который пойдёт в LLM.
            historyWithUser.add(savedUser);
            // Немедленно уведомляем UI, чтобы пузырь сообщения пользователя появился на экране ещё до ответа модели.
            if (onUserSaved != null) {
                runOnUi(() -> onUserSaved.accept(savedUser));
            }

            // Фиксируем снимки текущих config и provider в локальных переменных, чтобы смена настроек на лету не нарушила текущий запрос.
            AppConfig currentConfig = this.config;
            LlmProvider currentProvider = this.provider;

            // Определяем итоговую модель: приоритет у modelId из UI -> затем модель сессии -> затем defaultModel из AppConfig.
            String effectiveModel = resolveEffectiveModel(modelId, session, currentConfig);
            // Определяем итоговый системный промпт: приоритет у промпта сессии -> затем общий systemPrompt из AppConfig.
            String effectiveSystemPrompt = resolveEffectiveSystemPrompt(session, currentConfig);
            // Берём температуру генерации из текущей конфигурации приложения (устанавливается пользователем в SettingsDialog).
            double effectiveTemp = currentConfig.getTemperature();

            // Шаг 4: собираем неизменяемый объект ChatRequest через паттерн Builder (Роль 1).
            ChatRequest request = ChatRequest.builder()
                    // Указываем идентификатор модели (например, "openrouter/free").
                    .model(effectiveModel)
                    // Передаём полную историю сообщений вместе с только что отправленным сообщением пользователя.
                    .messages(historyWithUser)
                    // Передаём системную инструкцию (system prompt), задающую поведение ассистента.
                    .systemPrompt(effectiveSystemPrompt)
                    // Передаём температуру сэмплирования (от 0.0 до 2.0).
                    .temperature(effectiveTemp)
                    // Включаем потоковый режим (SSE / streaming), чтобы получать токены по мере генерации.
                    .stream(true)
                    // Финализируем неизменяемый запрос (внутри делается List.copyOf(messages)).
                    .build();

            // Буфер для склейки всех приходящих токенов в единый финальный текст ответа ассистента.
            StringBuilder fullReply = new StringBuilder();

            // Шаг 5: запускаем потоковый запрос через LlmProvider (Роль 1), передавая лямбду как реализацию StreamListener.
            currentProvider.streamMessage(request, token -> {
                // Каждый пришедший фрагмент текста дописываем в общий буфер ответа.
                fullReply.append(token);
                // Если UI подписан на токены — отправляем очередной фрагмент в JavaFX-поток для плавного «печатания» в реальном времени.
                if (onToken != null) {
                    runOnUi(() -> onToken.accept(token));
                }
            });

            // Шаг 6: после завершения стрима собираем итоговую строку ответа ассистента.
            String assistantContent = fullReply.toString();
            // Создаём объект сообщения ассистента с ролью "assistant" и оценкой количества токенов.
            ChatMessage assistantMessage = new ChatMessage(
                    session.getId(),
                    "assistant",
                    assistantContent,
                    estimateTokens(assistantContent));
            // Сохраняем финальный ответ ассистента в БД через ChatRepository (Роль 3).
            ChatMessage savedAssistant = repository.saveMessage(assistantMessage);
            // Сообщаем UI, что ответ полностью получен и сохранён (можно разблокировать кнопку отправки и обновить метаданные).
            if (onAssistantSaved != null) {
                runOnUi(() -> onAssistantSaved.accept(savedAssistant));
            }
        }, onError);
    }

    /**
     * Запускает произвольную блокирующую операцию в отдельном фоновом daemon-потоке
     * и маршрутизирует любые исключения в {@code onError} через {@code uiExecutor}.
     *
     * @param action  действие, которое может выбросить {@link DonatikovException} или иное {@link Exception}
     * @param onError колбэк обработки ошибки на UI-потоке
     */
    private void runAsync(ThrowingRunnable action, Consumer<Throwable> onError) {
        // Формируем уникальное читаемое имя потока для удобной отладки в логах и профайлере.
        String threadName = "donatikovai-worker-" + WORKER_COUNTER.incrementAndGet();
        // Создаём фоновый поток, оборачивающий выполнение задачи в try/catch.
        Thread worker = new Thread(() -> {
            try {
                // Выполняем основную бизнес-логику (обращение к БД и/или HTTP API).
                action.run();
            } catch (DonatikovException e) {
                // Перехватываем проверяемые доменные исключения (ApiAuthException, RateLimitException, DatabaseException и др.)
                // и передаём их в UI-слой для отображения понятного диалога Alert.
                dispatchError(onError, e);
            } catch (Exception e) {
                // Перехватываем любые неожиданные RuntimeException / прочие ошибки, чтобы фоновый поток не упал молча.
                dispatchError(onError, e);
            }
        }, threadName);
        // Помечаем поток как daemon, чтобы он не мешал корректному завершению JVM при закрытии окна JavaFX.
        worker.setDaemon(true);
        // Запускаем фоновый поток.
        worker.start();
    }

    /**
     * Безопасно передаёт ошибку в UI-колбэк {@code onError} через {@code uiExecutor}.
     *
     * @param onError обработчик ошибок из UI (может быть {@code null})
     * @param error   перехваченное исключение
     */
    private void dispatchError(Consumer<Throwable> onError, Throwable error) {
        // Если вызывающая сторона передала обработчик ошибок — доставляем исключение на UI-поток.
        if (onError != null) {
            runOnUi(() -> onError.accept(error));
        }
    }

    /**
     * Планирует выполнение задачи на UI-потоке через внедрённый {@code uiExecutor}.
     *
     * <p>В JavaFX запрещено изменять узлы графа сцены (Label, ListView, TextArea и т.д.) из фонового потока —
     * это вызывает {@code IllegalStateException: Not on FX application thread}. Использование
     * {@link Platform#runLater(Runnable)} гарантирует потокобезопасное обновление интерфейса.
     *
     * @param task задача для выполнения в потоке интерфейса
     */
    private void runOnUi(Runnable task) {
        // Передаём задачу в uiExecutor (Platform::runLater в приложении или Runnable::run в тестах).
        uiExecutor.accept(task);
    }

    /**
     * Выбирает итоговый идентификатор модели для запроса к LLM по цепочке приоритетов:
     * явно выбранная модель в UI -> модель текущей сессии -> модель по умолчанию из {@link AppConfig}.
     *
     * @param requestedModel модель, переданная из UI (может быть {@code null} или пустой)
     * @param session        текущая чат-сессия
     * @param currentConfig  текущая конфигурация приложения
     * @return непустой идентификатор модели
     */
    private static String resolveEffectiveModel(String requestedModel, ChatSession session, AppConfig currentConfig) {
        // 1-й приоритет: модель, явно выбранная пользователем в выпадающем списке UI.
        if (requestedModel != null && !requestedModel.isBlank()) {
            return requestedModel.trim();
        }
        // 2-й приоритет: модель, закреплённая за самой чат-сессией в БД.
        if (session.getModel() != null && !session.getModel().isBlank()) {
            return session.getModel().trim();
        }
        // 3-й приоритет: модель по умолчанию из AppConfig (например, "openrouter/free").
        return currentConfig.getDefaultModel();
    }

    /**
     * Выбирает системный промпт: если у сессии задан собственный промпт — используется он,
     * иначе берётся глобальный {@link AppConfig#getSystemPrompt()}.
     *
     * @param session       текущая чат-сессия
     * @param currentConfig текущая конфигурация приложения
     * @return строка системного промпта (может быть пустой, но не {@code null})
     */
    private static String resolveEffectiveSystemPrompt(ChatSession session, AppConfig currentConfig) {
        // Если у конкретной сессии задан непустой системный промпт — используем его.
        if (session.getSystemPrompt() != null && !session.getSystemPrompt().isBlank()) {
            return session.getSystemPrompt();
        }
        // Иначе возвращаем общий системный промпт из настроек приложения.
        return currentConfig.getSystemPrompt();
    }

    /**
     * Приблизительно оценивает количество токенов в тексте локально (эвристика: ~4 символа на 1 токен).
     *
     * <p>Используется для заполнения поля {@code tokens} в {@link ChatMessage} при потоковом ответе
     * и для сообщений пользователя, когда сервер не возвращает точный подсчёт в SSE-чанке.
     *
     * @param text текст сообщения
     * @return оценочное неотрицательное число токенов
     */
    private static int estimateTokens(String text) {
        // Для null или пустой строки считаем 0 токенов.
        if (text == null || text.isBlank()) {
            return 0;
        }
        // Делим длину обрезанной строки на 4.0 с округлением вверх и гарантируем минимум 1 токен.
        return Math.max(1, (int) Math.ceil(text.trim().length() / 4.0));
    }

    /**
     * Внутренний функциональный интерфейс для фоновой задачи, способной выбрасывать проверяемое {@link Exception}.
     */
    @FunctionalInterface
    private interface ThrowingRunnable {

        /**
         * Выполняет тело фоновой операции.
         *
         * @throws Exception при ошибке БД, сети или валидации
         */
        void run() throws Exception;
    }
}
