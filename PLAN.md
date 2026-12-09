# DonatikovAI Team Project Execution Plan (4 Members)

> **Course:** Application Programming in Java (INHA University in Tashkent)  
> **Stack:** Java 21+ · Maven · JavaFX 21 + CSS · MySQL 8.0 (JDBC) · `java.net.http.HttpClient` · Google Gson · CommonMark (+ GFM Tables) · OpenRouter API (BYOK)  
> **Repository:** https://github.com/a23r/java_project  
> **Final Codebase Size:** 25 `.java` files (`3,750 LOC`), `styles.css` (`1,147 LOC`), `schema.sql` (`30 LOC`), `pom.xml` (`80 LOC`).

---

## 1. Team & Role Allocation (Option A)

| Student ID | Name | Role | Git Branch |
| :--- | :--- | :--- | :--- |
| `U2510049` | Muxamedjanov Artyom | Role 2 — JavaFX Chat UI, Markdown & Multithreading | `feat/ui-chat` |
| `U2510042` | Sirazetdinov Asxar | Role 1 - Core Domain, OpenRouter API & Exceptions | `feat/api-core` |
| `U2510017` | Vershkov Yan | Role 3 - MySQL Database & JDBC Repository| `feat//db-mysql` |
| `U2510025` | Bazarov Akbar | Role 4 - Settings UI, Export, Streams Analytics & CSS/Docs | `feat/settings-export` |

---

## 2. Evaluation Rubric Coverage Matrix (100 / 100)

| # | Criterion | Points | How It Is Covered in DonatikovAI | Course Reference |
| :-: | :--- | :-: | :--- | :--- |
| 1 | **Problem definition & requirements** | 10 | Clear problem statement (a unified local BYOK desktop client for 200+ models without single-vendor lock-in), private local history in MySQL | — |
| 2 | **Object-oriented design** | 15 | Encapsulated domain models (`AppConfig`, `ChatSession`, `ChatMessage`, `ModelInfo`, `ChatRequest`), abstract class `DonatikovException`, 4 interfaces (`LlmProvider`, `StreamListener`, `ChatRepository`, `ChatExporter`), up-to-date UML 2.5 diagram | Weeks 3–5 |
| 3 | **Java packages & APIs** | 10 | `javafx.*` (GUI + CSS), `java.sql` (MySQL JDBC), `java.net.http` (OpenRouter REST + SSE), `java.util` + `java.util.stream` (search, `:free` filtering, analytics), `java.nio.file` (`.md` export and `config.properties`), `Thread`/`Runnable` + `Platform.runLater` | Weeks 10–13 |
| 4 | **Functionality & correctness** | 15 | Create/rename/delete chat sessions, live SSE streaming with Markdown rendering, model switching & `:free` filter, MySQL persistence, error handling (`401`/`402`/`408`/`429`/`502`/`503`, MySQL unavailable, empty input) | Weeks 1–13 |
| 5 | **Code quality & patterns** | 10 | Clean layered architecture under `uz.inha.donatikovai.*`, design patterns: **Singleton** (`DatabaseManager`), **Builder** (`ChatRequest.Builder`), **Observer** (`StreamListener` + JavaFX callbacks), **Strategy** (`LlmProvider`), **Repository** (`ChatRepository`) | Weeks 7, 9 |
| 6 | **Error handling & robustness** | 5 | Abstract checked base `DonatikovException` → `ApiException` (HTTP/network) and `DatabaseException` (JDBC), `try-with-resources`, user-friendly JavaFX `Alert` dialogs | Week 6 |
| 7 | **UI & usability** | 10 | Modern JavaFX `BorderPane`: chat sidebar with Rename/Delete context menu, welcome screen, native Markdown renderer (tables, code blocks with Copy button, clickable links), Light/Dark theme switch in Settings | Week 11 |
| 8 | **Teamwork & contribution** | 10 | 4 feature branches (`feat/api-core`, `feat/ui-chat`, `feat/db-mysql`, `feat/settings-export`), Conventional Commits, PR reviews, up-to-date viva reference | Git |
| 9 | **Documentation & report** | 5 | `README.md` (MySQL + Maven setup instructions, SVG UML 2.5 & Crow's Foot ERD, library references), `PLAN.md` | — |
| 10 | **Demo, presentation & Q&A** | 10 | Rehearsed 5-minute Live Demo using an OpenRouter `:free` model and live MySQL persistence | — |

---

## 3. Shared Contracts & Infrastructure

### 3.1. Dependencies in `pom.xml` (Maven, JDK 21)
- `org.openjfx:javafx-controls:21.0.6` (GUI)
- `com.google.code.gson:gson:2.15.0` (JSON parsing)
- `com.mysql:mysql-connector-j:9.1.0` (MySQL 8.0 compatible)
- `org.commonmark:commonmark:0.33.0` + `org.commonmark:commonmark-ext-gfm-tables:0.33.0` (native Markdown AST + GFM tables)
- Plugins: `maven-compiler-plugin:3.13.0` (release 21), `javafx-maven-plugin:0.0.8` (`mainClass = uz.inha.donatikovai.Launcher`)

> **Important (from Week 11):** A separate `Launcher.java` (which does NOT extend `Application`) calls `Application.launch(MainApp.class, args)` — this prevents the `Error: JavaFX runtime components are missing` failure when launching from the classpath.

### 3.2. Four Core Module-Boundary Interfaces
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

### 3.3. MySQL Schema (`src/main/resources/db/schema.sql`)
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

## 4. Final Scope of the 4 Modules (Completed)

### Role 1 — Core Domain, OpenRouter API & Exceptions (`feat/api-core`)
**Packages:** `model`, `api`, `exception`, `pom.xml`
- [x] `pom.xml` and base package layout.
- [x] Encapsulated models (`AppConfig`, `ChatSession`, immutable `ChatMessage`, `ModelInfo` with `:free` check) and `ChatRequest` using the **Builder** pattern.
- [x] Checked exception hierarchy: abstract `DonatikovException` → `ApiException` (HTTP `401`/`402`/`408`/`429`/`502`/`503` & network errors, with `userTitle`) and `DatabaseException`.
- [x] `OpenRouterProvider implements LlmProvider` built on `java.net.http.HttpClient` + **Gson**:
  - `POST https://openrouter.ai/api/v1/chat/completions` with SSE streaming (`"stream": true`, `BodyHandlers.ofLines()` inside `try-with-resources`, iterating over `data: {...}` lines and exiting via `break` on `[DONE]`).
  - `GET https://openrouter.ai/api/v1/models` — fetches the available model catalog.

### Role 2 — JavaFX Main Chat UI & Multithreading (`feat/ui-chat`)
**Packages:** `Launcher`, `MainApp`, `ui.ChatView`, `ui.MarkdownRenderer`, `ui.Icons`, `service.ChatService`
- [x] `Launcher.java` and `MainApp.java` (Composition Root: wires all 4 modules, checks MySQL on startup, opens Settings / Export / Stats dialogs, launches URLs via `HostServices`).
- [x] Main `ChatView` layout on `BorderPane`:
  - **Left (Sidebar):** brand header, `+ New chat`, `ListView<ChatSession>` with `Rename` / `Delete` context menu, plus `Analytics & search`, `Export Markdown`, and `Settings` buttons.
  - **Center:** header with chat title and token counter, message feed (`ScrollPane` + `VBox`) with time-of-day greeting, bottom-docked composer (`TextArea`, `ComboBox<ModelInfo>`, `:free` filter, send button).
- [x] `MarkdownRenderer` — parses CommonMark + GFM Tables into native JavaFX nodes (`TextFlow`, `GridPane`, code blocks with `Copy` button, `sanitizeUrl` for safe links) with 50 ms streaming throttling (`PauseTransition`).
- [x] `Icons` — monochrome `SVGPath` vector icons.
- [x] `ChatService` — background daemon threads (`Thread`) pushing UI updates strictly through `Platform.runLater(...)`.

### Role 3 — MySQL Database & JDBC Repository (`feat/db-mysql`)
**Packages:** `db`, `resources/db/schema.sql`  
**Course Alignment:** Week 7 (`Singleton`) + Week 12 (`JDBC & MySQL`)
- [x] `src/main/resources/db/schema.sql` (`chat_sessions`, `messages`, `idx_messages_session_created`, `ON DELETE CASCADE`).
- [x] `DatabaseManager` — **Eager Singleton** (`private static final DatabaseManager INSTANCE`, `configure(AppConfig)`, `getConnection()`, `testConnection()`).
- [x] `MySqlChatRepository implements ChatRepository`: all 6 SQL queries using `PreparedStatement` and `try-with-resources`, `Statement.RETURN_GENERATED_KEYS`, wrapping `SQLException` → `DatabaseException`.

### Role 4 — Settings UI, Export, Streams Analytics & CSS/Docs (`feat/settings-export`)
**Packages:** `ui.SettingsDialog`, `service.ConfigService`, `service.MarkdownExporter`, `service.ChatAnalyticsService`, `resources/css/styles.css`  
**Course Alignment:** Week 11 (JavaFX forms + CSS) + Week 13 (`Collections & Streams`)
- [x] `ConfigService` (`java.nio.file` + `java.util.Properties`, UTF-8) for loading and saving `config.properties`.
- [x] `SettingsDialog` (modal `Stage` with a single `GridPane` card): Light/Dark theme toggle (live-synced with the main window), `PasswordField` for the OpenRouter API key with show/hide button, Default Model field, Temperature `Slider` (`0.0–2.0`), System Prompt `TextArea`, `Save` / `Cancel`.
- [x] `MarkdownExporter implements ChatExporter` (`Files.createDirectories` + `Files.writeString` in UTF-8; `FileChooser` handled in `MainApp`).
- [x] `ChatAnalyticsService` using the **Java Streams API**: message search (`filter`), `:free` model filtering (`filter` + `sorted`), token totals (`mapToInt().sum()`), grouping by role (`Collectors.groupingBy(..., Collectors.counting())`), `record ConversationMetrics`.
- [x] `styles.css` — Light/Dark CSS tokens (`-app-*`), chat/Markdown/Settings styling with system fonts (`System` / `Monospaced`), plus SVG UML 2.5 and ERD diagrams.

---

## 5. Git Workflow & BYOK Security

1. **Feature branches:** `feat/api-core`, `feat/ui-chat`, `feat/db-mysql`, `feat/settings-export` merged into `main` via Pull Requests.
2. **Conventional Commits** in English (`feat(db): ...`, `fix(api): ...`, `refactor: ...`).
3. **BYOK Security:** `config.properties` is listed in `.gitignore` — always inspect `git status` before `git push` so API keys and MySQL passwords never enter the repository.

---

## 6. OpenRouter API Cheat Sheet

- **Chat Completions (SSE):** `POST https://openrouter.ai/api/v1/chat/completions` (`"stream": true`)
  - Headers: `Authorization: Bearer <KEY>`, `Content-Type: application/json`, `HTTP-Referer: https://github.com/a23r/java_project`, `X-OpenRouter-Title: DonatikovAI`.
  - SSE reading via `BodyHandlers.ofLines()` inside `try-with-resources`: ignore comment lines (`:` and any line not starting with `data:`), parse `choices[0].delta.content`, and exit (`break`) on `data: [DONE]`.
- **Model Catalog:** `GET https://openrouter.ai/api/v1/models` (free models: `:free` suffix or `openrouter/free`).
- **Error Codes (`ApiException`):** `401` (Authentication Failed), `402` (Insufficient Credits), `408` (Request Timed Out), `429` (Rate Limit Exceeded), `502`/`503` (Upstream Provider Unavailable).

---

## 7. Live Demo Script (5 Minutes at Week 14)

1. **Problem & Architecture (45 sec):** Show `docs/diagrams/uml-class-diagram.svg` and `docs/diagrams/db-schema.svg`; explain the `ChatView → ChatService → LlmProvider / ChatRepository` layering.
2. **BYOK & Settings (45 sec):** Open Settings → demonstrate Light/Dark theme switching, API key reveal toggle, `temperature` slider → optionally trigger `401` error handling on an invalid key and then save a valid key.
3. **Live Chat, Markdown & MySQL (1.5 min):** Select a `:free` model → send a prompt asking for a **table and code block** → show smooth SSE streaming (responsive UI), code copying, right-click chat renaming → restart the app and verify the history reloads from **MySQL**.
4. **Streams & Export (1 min):** Open **Analytics & search** (live message search + role/token stats via Java Streams) → click **Export Markdown** and open the saved `.md` file.
5. **OOP & Q&A Transition (45 sec):** Briefly summarize the patterns (Singleton, Builder, Observer, Strategy, Repository) and abstract `DonatikovException`, then open the floor for examiner Q&A.
