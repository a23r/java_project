# План разработки командного проекта **DonatikovAI** (4 человека, 1 неделя до Week 14 Demos)

> **Курс:** Application Programming in Java (INHA University in Tashkent)  
> **Стек:** Java 21+ · Maven · JavaFX + CSS · MySQL 8.0 (JDBC) · `java.net.http.HttpClient` · Google Gson · OpenRouter API (BYOK)  
> **Репозиторий:** https://github.com/a23r/java_project

---

## 1. Команда и распределение ролей (Вариант A)

| Student ID | Имя | Роль (заполнить на созвоне Day 1) | Ветка в Git |
| :--- | :--- | :--- | :--- |
| `U2510049` | Muxamedjanov Artyom | `Роль ___` | `feat/...` |
| `U2510042` | Sirazetdinov Asxar | `Роль ___` | `feat/...` |
| `U2510017` | Vershkov Yan | `Роль ___` | `feat/...` |
| `U2510025` | Bazarov Akbar | `Роль ___` | `feat/...` |

**Почему Вариант A идеальный под «2 сильных + 2 менее опытных»:**
- Сильные участники закрывают самые сложные стыки (HTTP/SSE-стриминг + многопоточный JavaFX UI).
- Менее опытные участники получают **изолированные модули, которые на 90% совпадают с вашими конспектами** (Week 7 Singleton, Week 11 JavaFX-формы, Week 12 JDBC `PreparedStatement`, Week 13 Streams), без конфликтов в Git и с лёгкой защитой на viva.

---

## 2. Матрица покрытия критериев оценки (100 / 100)

| № | Критерий | Баллы | Как закрываем в DonatikovAI | Конспект курса |
| :-: | :--- | :-: | :--- | :--- |
| 1 | **Problem definition & requirements** | 10 | Чёткая проблема (единый локальный BYOK-клиент для 200+ моделей без привязки к одному вендору), реалистичный MVP + roadmap | — |
| 2 | **Object-oriented design** | 15 | Инкапсуляция моделей, `AbstractLlmProvider` (abstract class), интерфейсы `LlmProvider`, `ChatRepository`, `StreamListener`, `ChatExporter`, полиморфизм (`OpenRouterProvider` vs `MockProvider`), актуальная UML-диаграмма | Weeks 3–5 |
| 3 | **Java packages & APIs** | 10 | `javafx.*` (GUI), `java.sql` (MySQL JDBC), `java.net.http` (OpenRouter REST + SSE), `java.util` + `java.util.stream` (коллекции, фильтрация моделей, поиск и статистика), `java.nio.file` (экспорт `.md` и конфиг), `Thread`/`Runnable` | Weeks 10–13 |
| 4 | **Functionality & correctness** | 15 | Рабочие сценарии: пустой ввод, неверный ключ (401), нет интернета, длинные сообщения, удаление активного чата, переключение моделей | Weeks 1–13 |
| 5 | **Code quality & patterns** | 10 | Логичные пакеты `uz.inha.donatikovai.*`, Javadoc, паттерны **Singleton** (`DatabaseManager`), **Factory** (`ProviderFactory`), **Builder** (`ChatRequest`), **Observer** (`StreamListener`) | Weeks 7, 9 |
| 6 | **Error handling & robustness** | 5 | Иерархия кастомных исключений (`DonatikovException` → `ApiAuthException`, `InsufficientCreditsException`, `RateLimitException`, `DatabaseException`), `try-with-resources`, понятные `Alert` в UI | Week 6 |
| 7 | **UI & usability** | 10 | Современный JavaFX `BorderPane` (сайдбар чатов, пузыри сообщений, выбор модели, тёмная тема на CSS, индикатор загрузки / стриминг) | Week 11 |
| 8 | **Teamwork & contribution** | 10 | 4 отдельные feature-ветки, понятные коммиты каждого участника, PR-ревью, шпаргалка к viva по своему модулю | Git |
| 9 | **Documentation & report** | 5 | `README.md` (инструкция запуска MySQL + Maven, UML, схема БД, ссылки на библиотеки), `PLAN.md`, краткий User Guide | — |
| 10 | **Demo, presentation & Q&A** | 10 | Отрепетированное 5-минутное демо + кнопка переключения на `MockProvider`, если в аудитории отвалится Wi-Fi | — |

---

## 3. Общие контракты (утвердить в первые 2 часа Дня 1!)

Чтобы все 4 человека могли кодить **параллельно** и не ждать друг друга, Роль 1 пушит в `main` минимальный скелет проекта: `pom.xml`, `schema.sql`, модели и **4 интерфейса**.

### 3.1. Зависимости в `pom.xml` (Maven, JDK 21)
- `org.openjfx:javafx-controls:21.0.6` (GUI)
- `org.openjfx:javafx-maven-plugin:0.0.8` (запуск через `mvn clean javafx:run`)
- `com.google.code.gson:gson:2.15.0` (JSON-парсинг)
- `com.mysql:mysql-connector-j:9.1.0` *(или `8.4.x` — совместим с MySQL 8.0)*
- `org.junit.jupiter:junit-jupiter:5.11.0` (опционально для автотестов)

> **Важно (из Week 11):** Обязательно делаем отдельный `Launcher.java` (НЕ наследует `Application`), который вызывает `MainApp.main(args)` — это спасает от ошибки `Error: JavaFX runtime components are missing` в IDE и Fat JAR.

### 3.2. Четыре ключевых интерфейса на стыках
1. `LlmProvider` (`api`):
   - `ChatMessage sendMessage(ChatRequest request) throws DonatikovException;`
   - `void streamMessage(ChatRequest request, StreamListener listener) throws DonatikovException;` *(roadmap / стриминг)*
   - `List<ModelInfo> fetchModels() throws DonatikovException;`
   - `boolean validateKey(String apiKey) throws DonatikovException;`
2. `@FunctionalInterface StreamListener` (`api`):
   - `void onToken(String token);`
3. `ChatRepository` (`db`):
   - `ChatSession createSession(String title, String model) throws DatabaseException;`
   - `List<ChatSession> findAllSessions() throws DatabaseException;`
   - `void renameSession(int sessionId, String newTitle) throws DatabaseException;`
   - `void deleteSession(int sessionId) throws DatabaseException;`
   - `ChatMessage saveMessage(ChatMessage message) throws DatabaseException;`
   - `List<ChatMessage> findMessagesBySession(int sessionId) throws DatabaseException;`
4. `ChatExporter` (`service`):
   - `void export(ChatSession session, List<ChatMessage> messages, Path targetPath) throws IOException;`

### 3.3. Схема MySQL (`src/main/resources/db/schema.sql`)
```sql
CREATE DATABASE IF NOT EXISTS donatikovai_db
    CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE donatikovai_db;

CREATE TABLE IF NOT EXISTS chat_sessions (
    id INT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    model VARCHAR(120) NOT NULL DEFAULT 'openrouter/free',
    system_prompt TEXT,
    temperature DOUBLE NOT NULL DEFAULT 0.7,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS messages (
    id INT AUTO_INCREMENT PRIMARY KEY,
    session_id INT NOT NULL,
    role VARCHAR(20) NOT NULL,
    content MEDIUMTEXT NOT NULL,
    tokens INT DEFAULT 0,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_messages_session
        FOREIGN KEY (session_id) REFERENCES chat_sessions(id)
        ON DELETE CASCADE
);
```

---

## 4. Детальные задачи для каждой из 4 ролей

### Роль 1 (Сильный №1) — Core Domain, OpenRouter API & Exceptions
**Ветка:** `feat/api-core`  
**Пакеты:** `model`, `api`, `exception`, `pom.xml`
- [ ] Создать `pom.xml` и базовую структуру пакетов, запушить контракты в `main`.
- [ ] Реализовать инкапсулированные модели (`ChatSession`, `ChatMessage`, `ModelInfo`, `AppConfig`) и `ChatRequest` с паттерном **Builder**.
- [ ] Создать иерархию исключений: `DonatikovException` → `ApiAuthException` (401), `InsufficientCreditsException` (402), `RateLimitException` (429), `ApiTimeoutException` (408), `UpstreamProviderException` (502/503), `DatabaseException`.
- [ ] Реализовать `AbstractLlmProvider` (общая валидация промпта, температуры `0.0..2.0`, непустого списка сообщений).
- [ ] Реализовать `OpenRouterProvider` на `java.net.http.HttpClient` + **Gson**:
  - `POST https://openrouter.ai/api/v1/chat/completions` (заголовки `Authorization: Bearer <key>`, `Content-Type: application/json`, `HTTP-Referer`, `X-OpenRouter-Title: DonatikovAI`).
  - `GET https://openrouter.ai/api/v1/models` — загрузка списка моделей.
  - `GET https://openrouter.ai/api/v1/key` — проверка BYOK-ключа (200 = валиден, 401 = неверный ключ).
  - *(Продвинутая фича в плане)* SSE-стриминг (`"stream": true` + `BodyHandlers.ofLines()` в `try-with-resources`): пропускать строки, начинающиеся с `:` (`: OPENROUTER PROCESSING`), парсить `data: {...}` (`choices[0].delta.content`), останавливаться на `data: [DONE]`.
- [ ] Реализовать `MockProvider` (возвращает фейковый ответ с небольшой задержкой `Thread.sleep` — для тестов и страховки на демо без Wi-Fi) и `ProviderFactory`.

### Роль 2 (Сильный №2) — JavaFX Main Chat UI & Multithreading
**Ветка:** `feat/ui-chat`  
**Пакеты:** `Launcher`, `MainApp`, `ui.ChatView`, `service.ChatService`
- [ ] Реализовать `Launcher.java` и `MainApp.java` (`extends Application`, подключение `styles.css`).
- [ ] Построить главный экран `ChatView` на `BorderPane`:
  - **Left (Sidebar):** кнопка `+ New Chat`, `ListView<ChatSession>`, кнопки Rename / Delete.
  - **Top (Toolbar):** `ComboBox<ModelInfo>` (выбор модели + фильтр `:free`), переключатель `Mock / Live`, кнопки `Export`, `Stats`, `Settings`.
  - **Center (Chat Area):** `ScrollPane` + `VBox` с визуальными пузырями сообщений (user справа, assistant слева) и автопрокруткой вниз.
  - **Bottom (Input Bar):** `TextArea` + кнопка `Send` (отправка по Enter / Ctrl+Enter, блокировка кнопки во время ответа).
- [ ] Реализовать `ChatService` и многопоточную отправку: вызов `LlmProvider` в отдельном `Thread` / `Runnable`, обновление UI строго через `Platform.runLater(...)` (чтобы окно не зависало!).
- [ ] Корректный показ ошибок через JavaFX `Alert(Alert.AlertType.ERROR)` с понятным текстом из кастомных исключений.
- [ ] Сборка и сквозная интеграция всех 4 модулей.

### Роль 3 (Менее опытный №1) — MySQL Database & JDBC Repository
**Ветка:** `feat/db-mysql`  
**Пакеты:** `db`, `resources/db/schema.sql`  
**Опора на конспекты:** Week 7 (`Singleton`) + Week 12 (`JDBC & MySQL`)
- [ ] Подготовить `src/main/resources/db/schema.sql` (2 таблицы: `chat_sessions` и `messages`, внешний ключ с `ON DELETE CASCADE`) и проверить его в MySQL CLI.
- [ ] Реализовать `DatabaseManager` по паттерну **Singleton** (приватный конструктор, `getInstance()`, чтение `db.url`, `db.user`, `db.password` из `AppConfig`, метод `getConnection()`).
- [ ] Реализовать `MySqlChatRepository implements ChatRepository`:
  - Все запросы строго через `PreparedStatement` и `try-with-resources` (защита от SQL Injection!).
  - Использование `Statement.RETURN_GENERATED_KEYS` при `INSERT`, чтобы возвращать созданный `id`.
  - Оборачивание `SQLException` в кастомный `DatabaseException`.
- [ ] Написать небольшой `DbSmokeTest` (`main`-метод или JUnit-тест): создать чат → добавить 2 сообщения → прочитать → переименовать → удалить.

### Роль 4 (Менее опытный №2) — Settings UI, Export, Streams Analytics & CSS/Docs
**Ветка:** `feat/settings-export`  
**Пакеты:** `ui.SettingsDialog`, `service.ConfigService`, `service.MarkdownExporter`, `service.ChatAnalyticsService`, `resources/css/styles.css`  
**Опора на конспекты:** Week 11 (`Lab 10` формы JavaFX) + Week 13 (`Collections & Streams`)
- [ ] Реализовать `ConfigService` (`java.nio.file` + `java.util.Properties`) для сохранения/загрузки `config.properties` (API-ключ, дефолтная модель, temperature, system prompt).
- [ ] Реализовать `SettingsDialog` (модальный `Stage` на `GridPane` — как в Lab 10):
  - `PasswordField` для OpenRouter API-ключа + кнопка **Verify Key** (вызывает `provider.validateKey(...)` и показывает статус `Valid / Invalid`).
  - `TextArea` для System Prompt, `Slider` или `TextField` для Temperature (`0.0–2.0`, с `try-catch NumberFormatException`).
  - Кнопки `Save` и `Cancel`.
- [ ] Реализовать `MarkdownExporter implements ChatExporter` через `java.nio.file.Files.writeString(...)` + `FileChooser` для выбора пути сохранения `.md`/`.txt`.
- [ ] Реализовать `ChatAnalyticsService` на **Java Streams API** (`java.util.stream`):
  - Поиск сообщений по ключевому слову (`filter` + `collect`).
  - Фильтрация бесплатных моделей `:free` и сортировка по имени (`filter` + `sorted`).
  - Подсчёт статистики: всего сообщений, всего токенов (`mapToInt(...).sum()`), распределение по ролям (`Collectors.groupingBy`).
- [ ] Оформить `styles.css` (современная тёмная/светлая тема для пузырей сообщений и сайдбара), проверить соответствие UML-диаграммы итоговому коду и собрать слайды презентации.

---

## 5. Календарный план на 7 дней (до Week 14 Demos)

| День | Фокус | Результат к вечеру |
| :---: | :--- | :--- |
| **День 1** | **Кикофф и контракты** | Распределены роли 1–4; у всех локально поднят MySQL + `schema.sql` + `mvn compile`; Роль 1 залила `pom.xml`, модели и 4 интерфейса в `main`. |
| **День 2** | **Параллельный кодинг (часть 1)** | Роль 1: `MockProvider` + sync `OpenRouterProvider`. Роль 2: каркас `ChatView`. Роль 3: `DatabaseManager` + `INSERT`/`SELECT`. Роль 4: `ConfigService` + `SettingsDialog`. |
| **День 3** | **Параллельный кодинг (часть 2)** | Роль 1: `/models`, `/key`, кастомные исключения. Роль 2: список чатов + многопоточная отправка. Роль 3: полный CRUD + `DbSmokeTest`. Роль 4: `MarkdownExporter` + `ChatAnalyticsService` + `styles.css`. |
| **День 4** | **Интеграция №1 (Офлайн MVP)** | Первое слияние всех 4 PR в `main`. Приложение запускается через `mvn javafx:run`, сохраняет чаты в MySQL и отвечает через `MockProvider`. |
| **День 5** | **Интеграция №2 (Live OpenRouter + SSE)** | Подключён реальный OpenRouter API (проверено на `:free` модели), добавлен SSE-стриминг (если успеваем), работает экспорт `.md` и поиск/статистика. |
| **День 6** | **Полировка, Edge Cases & Docs** | Тестирование невалидных вводов (пустой промпт, плохой ключ 401, выключенный MySQL, нет Wi-Fi). Сверка UML с реальным кодом, добавление скриншотов в `README.md`. |
| **День 7** | **Репетиция Demo и Viva Q&A** | 5-минутный прогон демонстрации, проверка на ноутбуке презентации, разбор вопросов для каждого участника. |

---

## 6. Git-workflow и правила «умного вайбкодинга»

1. **Никогда не пушим напрямую в `main`** после Дня 1 — только через ветки (`feat/api-core`, `feat/ui-chat`, `feat/db-mysql`, `feat/settings-export`) и Pull Request.
2. **Conventional Commits** на английском: `feat(db): add MySqlChatRepository CRUD`, `fix(api): handle 429 rate limit`. Так в `git log` сразу видно вклад каждого (критерий 8!).
3. **Безопасность BYOK:** `config.properties` и `.env` строго в `.gitignore`. Перед каждым `git push` проверять `git status`, чтобы ключ `sk-or-v1-...` не утек в публичный репозиторий.
4. **Правило вайбкодинга (защита от провала на Viva):**
   Использовать ИИ-агентов для написания кода можно, **но PR принимается только если автор сам может ответить на 4 вопроса по своему коду**:
   - *Зачем нужен этот класс/интерфейс и какой принцип ООП он реализует?*
   - *Где здесь обрабатываются исключения и что увидит пользователь при сбое?*
   - *Как этот класс взаимодействует с модулями остальных участников?*
   - *Покажи на конкретной строке, как используется пакет из курса (`PreparedStatement` / `HttpClient` / `Platform.runLater` / `Stream`)?*

---

## 7. Шпаргалка по OpenRouter API (из официальной документации)

- **Chat Completions:** `POST https://openrouter.ai/api/v1/chat/completions`
  - Заголовки: `Authorization: Bearer <KEY>`, `Content-Type: application/json`, `HTTP-Referer: https://github.com/a23r/java_project`, `X-OpenRouter-Title: DonatikovAI`.
  - В ответе автоматически приходит блок `usage` (`prompt_tokens`, `completion_tokens`, `total_tokens`, `cost`).
- **SSE Streaming (`"stream": true`):**
  - Игнорировать строки, начинающиеся с `:` (например, `: OPENROUTER PROCESSING`).
  - Парсить `data: {...}` → `choices[0].delta.content`.
  - Завершать чтение на `data: [DONE]`.
  - Обязательно оборачивать `Stream<String>` из `BodyHandlers.ofLines()` в `try-with-resources`.
- **Список моделей:** `GET https://openrouter.ai/api/v1/models` (бесплатные модели имеют суффикс `:free` или роутер `openrouter/free`).
- **Проверка BYOK-ключа:** `GET https://openrouter.ai/api/v1/key` (возвращает `200` и лимиты ключа, либо `401` если ключ невалиден).
- **Коды ошибок для кастомных исключений:** `400` (Bad Request), `401` (Invalid Key), `402` (No Credits), `403` (Forbidden/Moderation), `408` (Timeout), `429` (Rate Limit + `Retry-After`), `502`/`503` (Upstream Provider Error).

---

## 8. Сценарий Live Demo (5 минут на Week 14)

1. **Проблема и архитектура (45 сек):** Показать UML-диаграмму и объяснить, как разделены слои (`UI → Service → LlmProvider / ChatRepository`).
2. **BYOK и настройки (45 сек):** Открыть Settings → ввести неверный ключ → показать `401` Alert → ввести валидный ключ → `Key Valid`.
3. **Живой чат и смена модели (1.5 мин):** Создать новый чат, выбрать модель (например, `openrouter/free`), отправить запрос (показать, что UI не зависает и текст приходит в фоне), перезапустить приложение — история подгрузилась из **MySQL**.
4. **Streams & Export (1 мин):** Показать поиск по сообщениям, статистику токенов и экспорт чата в `.md` файл.
5. **Страховка и OOP-фишка (45 сек):** Переключить тумблер на `MockProvider` — показать полиморфизм в действии (и использовать его сразу, если в аудитории упадёт Wi-Fi!).
