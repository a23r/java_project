# План разработки командного проекта **DonatikovAI** (4 человека)

> **Курс:** Application Programming in Java (INHA University in Tashkent)  
> **Стек:** Java 21+ · Maven · JavaFX 21 + CSS · MySQL 8.0 (JDBC) · `java.net.http.HttpClient` · Google Gson · CommonMark (+ GFM Tables) · OpenRouter API (BYOK)  
> **Репозиторий:** https://github.com/a23r/java_project  
> **Итоговый объём кода:** 25 `.java` файлов (`3,750 LOC`), `styles.css` (`1,147 LOC`), `schema.sql` (`30 LOC`), `pom.xml` (`80 LOC`).

---

## 1. Команда и распределение ролей (Вариант A)

| Student ID | Имя | Роль | Ветка в Git |
| :--- | :--- | :--- | :--- |
| `U2510049` | Muxamedjanov Artyom | Роль 2 — JavaFX Chat UI, Markdown & Multithreading | `feat/ui-chat` |
| `U2510042` | Sirazetdinov Asxar | Роль 1 / 3 / 4 *(распределено на kickoff)* | `feat/...` |
| `U2510017` | Vershkov Yan | Роль 1 / 3 / 4 *(распределено на kickoff)* | `feat/...` |
| `U2510025` | Bazarov Akbar | Роль 1 / 3 / 4 *(распределено на kickoff)* | `feat/...` |

**Почему Вариант A работает лучше всего:**
- Параллельная разработка 4 модулей через чёткие интерфейсы (`LlmProvider`, `StreamListener`, `ChatRepository`, `ChatExporter`) минимизирует конфликты в Git.
- Каждый участник владеет изолированным слоем, который напрямую соответствует темам курса (Weeks 3–13) и легко защищается на viva.

---

## 2. Матрица покрытия критериев оценки (100 / 100)

| № | Критерий | Баллы | Как закрыто в DonatikovAI | Конспект курса |
| :-: | :--- | :-: | :--- | :--- |
| 1 | **Problem definition & requirements** | 10 | Чёткая проблема (единый локальный BYOK-клиент для 200+ моделей без привязки к одному вендору), приватная локальная история в MySQL | — |
| 2 | **Object-oriented design** | 15 | Инкапсуляция моделей (`AppConfig`, `ChatSession`, `ChatMessage`, `ModelInfo`, `ChatRequest`), абстрактный класс `DonatikovException`, 4 интерфейса (`LlmProvider`, `StreamListener`, `ChatRepository`, `ChatExporter`), актуальная UML 2.5 диаграмма | Weeks 3–5 |
| 3 | **Java packages & APIs** | 10 | `javafx.*` (GUI + CSS), `java.sql` (MySQL JDBC), `java.net.http` (OpenRouter REST + SSE), `java.util` + `java.util.stream` (поиск, фильтрация `:free`, статистика), `java.nio.file` (экспорт `.md` и `config.properties`), `Thread`/`Runnable` + `Platform.runLater` | Weeks 10–13 |
| 4 | **Functionality & correctness** | 15 | Создание/переименование/удаление чатов, живой SSE-стриминг с Markdown-рендерингом, переключение моделей и фильтр `:free`, сохранение в MySQL, обработка ошибок (`401`/`402`/`408`/`429`/`502`/`503`, отсутствие MySQL, пустой ввод) | Weeks 1–13 |
| 5 | **Code quality & patterns** | 10 | Чистая слоистая архитектура `uz.inha.donatikovai.*`, паттерны **Singleton** (`DatabaseManager`), **Builder** (`ChatRequest.Builder`), **Observer** (`StreamListener` + JavaFX callbacks), **Strategy** (`LlmProvider`), **Repository** (`ChatRepository`) | Weeks 7, 9 |
| 6 | **Error handling & robustness** | 5 | Абстрактный checked-базовый `DonatikovException` → `ApiException` (HTTP/сеть) и `DatabaseException` (JDBC), `try-with-resources`, понятные `Alert` в UI | Week 6 |
| 7 | **UI & usability** | 10 | Современный JavaFX `BorderPane`: сайдбар чатов с контекстным меню Rename/Delete, экран приветствия, нативный Markdown-рендерер (таблицы, блоки кода с Copy, кликабельные ссылки), переключатель Light/Dark темы в Settings | Week 11 |
| 8 | **Teamwork & contribution** | 10 | 4 feature-ветки (`feat/api-core`, `feat/ui-chat`, `feat/db-mysql`, `feat/settings-export`), Conventional Commits, PR-ревью, актуальная шпаргалка к viva | Git |
| 9 | **Documentation & report** | 5 | `README.md` (инструкция MySQL + Maven, SVG UML 2.5 и Crow's Foot ERD, ссылки на библиотеки), `PLAN.md` | — |
| 10 | **Demo, presentation & Q&A** | 10 | Отрепетированное 5-минутное Live Demo на `:free` модели OpenRouter и живом MySQL | — |

---

## 3. Общие контракты и инфраструктура

### 3.1. Зависимости в `pom.xml` (Maven, JDK 21)
- `org.openjfx:javafx-controls:21.0.6` (GUI)
- `com.google.code.gson:gson:2.15.0` (JSON-парсинг)
- `com.mysql:mysql-connector-j:9.1.0` (совместим с MySQL 8.0)
- `org.commonmark:commonmark:0.33.0` + `org.commonmark:commonmark-ext-gfm-tables:0.33.0` (нативный Markdown AST + таблицы)
- Плагины: `maven-compiler-plugin:3.13.0` (release 21), `javafx-maven-plugin:0.0.8` (`mainClass = uz.inha.donatikovai.Launcher`)

> **Важно (из Week 11):** Отдельный `Launcher.java` (НЕ наследует `Application`) вызывает `Application.launch(MainApp.class, args)` — это избавляет от ошибки `Error: JavaFX runtime components are missing` при запуске с classpath.

### 3.2. Четыре ключевых интерфейса на стыках
1. `LlmProvider` (`api` — Strategy):
   - `void streamMessage(ChatRequest request, StreamListener listener) throws DonatikovException;`
   - `List<ModelInfo> fetchModels() throws DonatikovException;`
2. `@FunctionalInterface StreamListener` (`api` — Observer):
   - `void onToken(String token);`
3. `ChatRepository` (`db` — Repository):
   - `ChatSession createSession(String title, String model) throws DatabaseException;`
   - `List<ChatSession> findAllSessions() throws DatabaseException;`
   - `void renameSession(int sessionId, String newTitle) throws DatabaseException;`
   - `void deleteSession(int sessionId) throws DatabaseException;`
   - `ChatMessage saveMessage(ChatMessage message) throws DatabaseException;`
   - `List<ChatMessage> findMessagesBySession(int sessionId) throws DatabaseException;`
4. `ChatExporter` (`service` — Exporter):
   - `void export(ChatSession session, List<ChatMessage> messages, Path targetPath) throws IOException;`

### 3.3. Схема MySQL (`src/main/resources/db/schema.sql`)
```sql
CREATE DATABASE IF NOT EXISTS donatikovai_db
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE donatikovai_db;

CREATE TABLE IF NOT EXISTS chat_sessions (
    id INT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    model VARCHAR(120) NOT NULL DEFAULT 'openrouter/free',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS messages (
    id INT AUTO_INCREMENT PRIMARY KEY,
    session_id INT NOT NULL,
    role VARCHAR(20) NOT NULL,
    content MEDIUMTEXT NOT NULL,
    tokens INT DEFAULT 0,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_messages_session_created (session_id, created_at),
    CONSTRAINT fk_messages_session
        FOREIGN KEY (session_id) REFERENCES chat_sessions(id)
        ON DELETE CASCADE
);
```

---

## 4. Итоговый состав 4 модулей (выполнено)

### Роль 1 — Core Domain, OpenRouter API & Exceptions (`feat/api-core`)
**Пакеты:** `model`, `api`, `exception`, `pom.xml`
- [x] `pom.xml` и базовая структура пакетов.
- [x] Инкапсулированные модели (`AppConfig`, `ChatSession`, иммутабельный `ChatMessage`, `ModelInfo` с проверкой `:free`) и `ChatRequest` с паттерном **Builder**.
- [x] Иерархия checked-исключений: абстрактный `DonatikovException` → `ApiException` (HTTP `401`/`402`/`408`/`429`/`502`/`503` и сетевые ошибки, с `userTitle`) и `DatabaseException`.
- [x] `OpenRouterProvider implements LlmProvider` на `java.net.http.HttpClient` + **Gson**:
  - `POST https://openrouter.ai/api/v1/chat/completions` со стримингом SSE (`"stream": true`, `BodyHandlers.ofLines()` в `try-with-resources`, итерация по строкам `data: {...}` с выходом `break` на `[DONE]`).
  - `GET https://openrouter.ai/api/v1/models` — загрузка списка моделей.

### Роль 2 — JavaFX Main Chat UI & Multithreading (`feat/ui-chat`)
**Пакеты:** `Launcher`, `MainApp`, `ui.ChatView`, `ui.MarkdownRenderer`, `ui.Icons`, `service.ChatService`
- [x] `Launcher.java` и `MainApp.java` (Composition Root: сборка всех 4 модулей, проверка MySQL при старте, диалоги Settings / Export / Stats, открытие ссылок через `HostServices`).
- [x] Главный экран `ChatView` на `BorderPane`:
  - **Left (Sidebar):** бренд, `+ New chat`, `ListView<ChatSession>` с контекстным меню `Rename` / `Delete`, кнопки `Analytics & search`, `Export Markdown`, `Settings`.
  - **Center:** шапка с названием чата и счётчиком токенов, лента сообщений (`ScrollPane` + `VBox`) с приветствием по времени суток, закреплённый снизу composer (`TextArea`, `ComboBox<ModelInfo>`, фильтр `:free`, кнопка отправки).
- [x] `MarkdownRenderer` — парсинг CommonMark + GFM Tables в нативные JavaFX-ноды (`TextFlow`, `GridPane`, блоки кода с кнопкой `Copy`, `sanitizeUrl` для безопасных ссылок) + троттлинг стриминга на 50 мс (`PauseTransition`).
- [x] `Icons` — монохромные векторные `SVGPath`-иконки.
- [x] `ChatService` — фоновые daemon-потоки (`Thread`) и возврат результатов в UI строго через `Platform.runLater(...)`.

### Роль 3 — MySQL Database & JDBC Repository (`feat/db-mysql`)
**Пакеты:** `db`, `resources/db/schema.sql`  
**Опора на конспекты:** Week 7 (`Singleton`) + Week 12 (`JDBC & MySQL`)
- [x] `src/main/resources/db/schema.sql` (`chat_sessions`, `messages`, индекс `idx_messages_session_created`, `ON DELETE CASCADE`).
- [x] `DatabaseManager` — **Eager Singleton** (`private static final DatabaseManager INSTANCE`, `configure(AppConfig)`, `getConnection()`, `testConnection()`).
- [x] `MySqlChatRepository implements ChatRepository`: все 6 SQL-запросов через `PreparedStatement` и `try-with-resources`, `Statement.RETURN_GENERATED_KEYS`, обёртка `SQLException` → `DatabaseException`.

### Роль 4 — Settings UI, Export, Streams Analytics & CSS/Docs (`feat/settings-export`)
**Пакеты:** `ui.SettingsDialog`, `service.ConfigService`, `service.MarkdownExporter`, `service.ChatAnalyticsService`, `resources/css/styles.css`  
**Опора на конспекты:** Week 11 (JavaFX формы + CSS) + Week 13 (`Collections & Streams`)
- [x] `ConfigService` (`java.nio.file` + `java.util.Properties`, UTF-8) для чтения и сохранения `config.properties`.
- [x] `SettingsDialog` (модальный `Stage` с одной `GridPane`-карточкой): переключатель Light/Dark темы (живая синхронизация с главным окном), `PasswordField` для OpenRouter API-ключа с кнопкой показать/скрыть, поле Default Model, `Slider` для Temperature (`0.0–2.0`), `TextArea` для System Prompt, `Save` / `Cancel`.
- [x] `MarkdownExporter implements ChatExporter` (`Files.createDirectories` + `Files.writeString` в UTF-8; `FileChooser` вынесен в `MainApp`).
- [x] `ChatAnalyticsService` на **Java Streams API**: поиск сообщений (`filter`), фильтрация `:free` моделей (`filter` + `sorted`), подсчёт токенов (`mapToInt().sum()`), группировка по ролям (`Collectors.groupingBy(..., Collectors.counting())`), `record ConversationMetrics`.
- [x] `styles.css` — Light/Dark CSS-токены (`-app-*`), стили чата, Markdown и Settings на системных шрифтах (`System` / `Monospaced`), SVG-диаграммы UML 2.5 и ERD.

---

## 5. Git-workflow и безопасность BYOK

1. **Feature-ветки:** `feat/api-core`, `feat/ui-chat`, `feat/db-mysql`, `feat/settings-export` слиты в `main` через Pull Requests.
2. **Conventional Commits** на английском (`feat(db): ...`, `fix(api): ...`, `refactor: ...`).
3. **Безопасность BYOK:** `config.properties` находится в `.gitignore` — перед `git push` всегда проверять `git status`, чтобы API-ключ и пароль MySQL не попали в репозиторий.

---

## 6. Шпаргалка по OpenRouter API

- **Chat Completions (SSE):** `POST https://openrouter.ai/api/v1/chat/completions` (`"stream": true`)
  - Заголовки: `Authorization: Bearer <KEY>`, `Content-Type: application/json`, `HTTP-Referer: https://github.com/a23r/java_project`, `X-OpenRouter-Title: DonatikovAI`.
  - SSE-чтение через `BodyHandlers.ofLines()` в `try-with-resources`: игнорировать комментарии (`:` и всё, что не начинается с `data:`), парсить `choices[0].delta.content`, выходить (`break`) на `data: [DONE]`.
- **Список моделей:** `GET https://openrouter.ai/api/v1/models` (бесплатные модели: суффикс `:free` или `openrouter/free`).
- **Коды ошибок (`ApiException`):** `401` (Authentication Failed), `402` (Insufficient Credits), `408` (Request Timed Out), `429` (Rate Limit Exceeded), `502`/`503` (Upstream Provider Unavailable).

---

## 7. Сценарий Live Demo (5 минут на Week 14)

1. **Проблема и архитектура (45 сек):** Показать `docs/diagrams/uml-class-diagram.svg` и `docs/diagrams/db-schema.svg`, объяснить слои `ChatView → ChatService → LlmProvider / ChatRepository`.
2. **BYOK и Settings (45 сек):** Открыть Settings → показать переключение Light/Dark темы, скрытие/показ API-ключа, слайдер `temperature` → при необходимости показать обработку ошибки `401` на неверном ключе и затем сохранить валидный ключ.
3. **Живой чат, Markdown и MySQL (1.5 мин):** Выбрать `:free` модель → отправить запрос с просьбой вернуть **таблицу и блок кода** → показать плавный SSE-стриминг (UI отзывчив), копирование кода, переименование чата через ПКМ → перезапустить приложение и показать, что история загрузилась из **MySQL**.
4. **Streams & Export (1 мин):** Открыть **Analytics & search** (живой поиск по сообщениям + статистика ролей/токенов на Java Streams) → нажать **Export Markdown** и открыть сохранённый `.md` файл.
5. **OOP & Q&A переход (45 сек):** Кратко подытожить паттерны (Singleton, Builder, Observer, Strategy, Repository), абстрактный `DonatikovException` и перейти к вопросам комиссии.
