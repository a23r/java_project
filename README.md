# DonatikovAI

> **Desktop BYOK (Bring Your Own Key) AI Chatbot Client** built in Java with **JavaFX**, **OpenRouter API**, and **MySQL (JDBC)**.

![Java](https://img.shields.io/badge/Java-21%2B-ED8B00?style=flat-square&logo=openjdk&logoColor=white)
![JavaFX](https://img.shields.io/badge/GUI-JavaFX_21-007396?style=flat-square)
![MySQL](https://img.shields.io/badge/Database-MySQL_8.0_(JDBC)-4479A1?style=flat-square&logo=mysql&logoColor=white)
![Maven](https://img.shields.io/badge/Build-Maven-C71A36?style=flat-square&logo=apachemaven&logoColor=white)
![OpenRouter](https://img.shields.io/badge/API-OpenRouter_BYOK-6366F1?style=flat-square)
![Gson](https://img.shields.io/badge/JSON-Google_Gson-4285F4?style=flat-square)

**Course:** Application Programming in Java (APJ) — Inha University in Tashkent (Sophomore)  
**Repository:** [github.com/a23r/java_project](https://github.com/a23r/java_project)  
**Detailed Team Execution Plan:** [PLAN.md](PLAN.md)

---

## 1. Problem Definition & Scope

Modern AI assistants lock users into a single vendor subscription, store chat history on remote servers, and make it hard to switch between models (e.g., GPT, Claude, Gemini, Llama, DeepSeek) without juggling multiple web tabs.

**DonatikovAI** solves this as a lightweight, privacy-first **desktop LLM client** powered by **OpenRouter BYOK (Bring Your Own Key)**:
- Users bring their own OpenRouter API key (stored locally in `config.properties`, never committed to Git) and can use **free-tier models** (`:free` / `openrouter/free`) at $0 cost.
- All conversations and messages are persisted locally in **MySQL 8.0** via **JDBC (`PreparedStatement`)**.
- A clean **JavaFX** desktop interface (with Light/Dark theme switching) provides responsive multithreaded SSE streaming, Markdown rendering, model switching, local search, usage analytics, and Markdown export.

---

## 2. Implemented Features

- **BYOK API Key Management:** Masked input (`PasswordField`) with show/hide toggle and local `config.properties` persistence.
- **Multi-Session Chat Management:** Create, rename, switch, and delete chat sessions persisted in MySQL (`chat_sessions` & `messages` with `ON DELETE CASCADE`).
- **Dynamic Model Selector:** Fetches models from `GET /api/v1/models` with quick `:free` filtering.
- **Real-Time SSE Streaming:** Non-blocking background threads (`Thread` + `Platform.runLater`) stream tokens via `java.net.http.HttpClient` (`BodyHandlers.ofLines()`).
- **Native Markdown Rendering:** Assistant replies are parsed with **CommonMark** (headings, emphasis, lists, quotes, GFM tables, code blocks with Copy button, sanitized links) into native JavaFX nodes (`MarkdownRenderer`), throttled at 50 ms during streaming via `PauseTransition`.
- **Customizable Parameters & Theme:** Default model, sampling `temperature` slider (`0.0–2.0`), global system prompt, and Light/Dark CSS theme switch in Settings.
- **Robust Error Handling:** Abstract `DonatikovException` hierarchy (`ApiException` for HTTP `401`/`402`/`408`/`429`/`502`/`503` & network errors, `DatabaseException` for JDBC errors) surfaced as clear JavaFX alerts.
- **Export & Analytics:** Export any chat session to `.md` via `java.nio.file.Files.writeString`, and search messages / compute token and role metrics using `java.util.stream`.

---

## 3. Architecture & UML Class Diagram

The project follows a layered, interface-driven OOP design under `uz.inha.donatikovai`:

```text
src/main/java/uz/inha/donatikovai/
├── Launcher.java                  # Non-Application entry point for JavaFX classpath launch
├── MainApp.java                   # JavaFX Application (Composition Root, Export, Stats dialog)
├── model/                         # Encapsulated domain entities & DTOs
│   ├── ChatSession.java
│   ├── ChatMessage.java           # Immutable message entity
│   ├── ModelInfo.java             # OpenRouter model metadata + :free check
│   ├── AppConfig.java             # BYOK API, model, and MySQL settings
│   └── ChatRequest.java           # Builder pattern for immutable LLM requests
├── api/                           # Networking & LLM provider (Strategy + Observer)
│   ├── LlmProvider.java           # Provider interface
│   ├── StreamListener.java        # @FunctionalInterface callback (Observer)
│   └── OpenRouterProvider.java    # java.net.http.HttpClient + Gson + SSE
├── db/                            # MySQL JDBC persistence
│   ├── DatabaseManager.java       # Eager Singleton for JDBC connection config
│   ├── ChatRepository.java        # Repository interface
│   └── MySqlChatRepository.java   # PreparedStatement CRUD implementation
├── service/                       # Business logic, Streams & NIO export
│   ├── ChatService.java           # Multithreading (Thread + Platform.runLater)
│   ├── ChatAnalyticsService.java  # java.util.stream search & stats
│   ├── ChatExporter.java          # Exporter interface
│   ├── MarkdownExporter.java      # java.nio.file .md export
│   └── ConfigService.java         # Local properties persistence
├── exception/                     # Custom checked exception hierarchy
│   ├── DonatikovException.java    # Abstract base checked exception
│   ├── ApiException.java          # OpenRouter HTTP / network errors
│   └── DatabaseException.java     # MySQL / JDBC errors
└── ui/                            # JavaFX views, icons & Markdown renderer
    ├── ChatView.java              # BorderPane: sidebar + chat stream + composer
    ├── MarkdownRenderer.java      # CommonMark AST -> native JavaFX nodes (incl. GFM tables)
    ├── SettingsDialog.java        # API key (show/hide), model, temperature, system prompt, theme
    └── Icons.java                 # Monochrome SVGPath vector icons
```

### UML Class Diagram (OMG UML 2.5)

![DonatikovAI — Formal UML 2.5 Class Diagram](docs/diagrams/uml-class-diagram.svg)

*Full-resolution vector diagram: [`docs/diagrams/uml-class-diagram.svg`](docs/diagrams/uml-class-diagram.svg) — formal OMG UML 2.5 notation with visibility markers (`+`, `−`, `#`), italic abstract classes/interfaces, underlined `static` members, package frames, and standard UML 2.5 relationship arrows.*

---

## 4. Database Schema (MySQL 8.0)

![DonatikovAI — Physical Database Schema (Crow's Foot ERD & Relational Schema)](docs/diagrams/db-schema.svg)

*Full-resolution vector diagram: [`docs/diagrams/db-schema.svg`](docs/diagrams/db-schema.svg) — Crow's Foot ERD with `1 : 0..N` cardinality, primary keys (`PK`), foreign keys (`FK`), composite index `idx_messages_session_created (session_id, created_at)`, and `ON DELETE CASCADE` referential integrity (source DDL: [`src/main/resources/db/schema.sql`](src/main/resources/db/schema.sql)).*

**Formal Relational Schema (3NF / BCNF):**
- **chat_sessions**(<u>id</u>, title, model, created_at)
- **messages**(<u>id</u>, *session_id* → `chat_sessions.id`, role, content, tokens, created_at)

---

## 5. Java Packages & Design Patterns Used

| Package / Concept | Real Purpose in DonatikovAI | Course Reference |
| :--- | :--- | :--- |
| **OOP & Interfaces** | Abstract `DonatikovException`, interfaces `LlmProvider`, `ChatRepository`, `ChatExporter`, `StreamListener`, immutable domain models | Weeks 3–5 |
| **Custom Exceptions** | Abstract `DonatikovException` → `ApiException` (HTTP 401/402/408/429/502/503 & network) & `DatabaseException` (JDBC) | Week 6 |
| **Design Patterns** | **Singleton** (`DatabaseManager`), **Builder** (`ChatRequest.Builder`), **Observer** (`StreamListener` + JavaFX handlers), **Strategy** (`LlmProvider`), **Repository** (`ChatRepository`) | Weeks 7, 9 |
| **`javafx.*` + CSS** | Desktop UI (`Stage`, `Scene`, `BorderPane`, `VBox`, `HBox`, `ListView`, `ComboBox`, `PasswordField`, `Slider`, Light/Dark CSS tokens) | Week 11 |
| **`java.sql.*` (JDBC)** | MySQL 8.0 persistence using `DriverManager`, `Connection`, `PreparedStatement`, `ResultSet`, `try-with-resources` | Week 12 |
| **`java.net.http`** | HTTPS communication with OpenRouter REST & SSE endpoints (`HttpClient`, `HttpRequest`, `BodyHandlers.ofLines()`) | Week 10 (Networking) |
| **`java.util` & Streams** | Collections (`List`, `Map`), lambdas, `Stream` pipelines (`filter`, `sorted`, `mapToInt().sum()`, `Collectors.groupingBy`) | Week 13 |
| **Multithreading** | Background daemon threads (`Thread` / `Runnable`) + `Platform.runLater()` so UI never freezes during LLM replies | Week 13 |
| **`java.nio.file`** | Exporting chat history to `.md` and reading/writing `config.properties` | Standard I/O |
| **Third-party libraries (Maven)** | `gson` (JSON), `mysql-connector-j` (JDBC driver), `commonmark` + `commonmark-ext-gfm-tables` (Markdown AST) | Build tooling |

---

## 6. Setup & Run Instructions

### Prerequisites
- **JDK 21+** (`java -version`, `javac -version`)
- **Apache Maven 3.9+** (`mvn -version`)
- **MySQL Server 8.0+** running on `localhost:3306`
- An **OpenRouter API key** from [openrouter.ai/keys](https://openrouter.ai/keys) *(free models like `openrouter/free` require $0 balance)*

### 1. Clone the repository
```bash
git clone https://github.com/a23r/java_project.git
cd java_project
```

### 2. Initialize MySQL Database
Run the SQL schema script (`src/main/resources/db/schema.sql`) in MySQL:
```bash
mysql -u root -p < src/main/resources/db/schema.sql
```

### 3. Configure Local Credentials (BYOK)
Create a local `config.properties` file in the project root *(already in `.gitignore` — never commit your key!)*:
```properties
db.url=jdbc:mysql://localhost:3306/donatikovai_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
db.user=root
db.password=abcd1234
openrouter.api.key=sk-or-v1-your-key-here
```
*(You can also enter or update the OpenRouter API key directly inside the app's **Settings** dialog.)*

### 4. Build & Run
```bash
mvn clean javafx:run
```
Or via the launch script on Linux / macOS:
```bash
./run.sh
```

---

## 7. Team Members & Division of Work

| Student ID | Name | Module & Responsibilities |
| :--- | :--- | :--- |
| `U2510049` | **Muxamedjanov Artyom** | *(Assigned in [PLAN.md](PLAN.md) kickoff — Role 1–4)* |
| `U2510042` | **Sirazetdinov Asxar** | *(Assigned in [PLAN.md](PLAN.md) kickoff — Role 1–4)* |
| `U2510017` | **Vershkov Yan** | *(Assigned in [PLAN.md](PLAN.md) kickoff — Role 1–4)* |
| `U2510025` | **Bazarov Akbar** | *(Assigned in [PLAN.md](PLAN.md) kickoff — Role 1–4)* |

**4-Module Split Strategy (Option A — Parallel Development via Interfaces):**
1. **Role 1 — Core Domain & OpenRouter API (`model`, `api`, `exception`):** Maven setup, domain models, `ChatRequest.Builder`, `LlmProvider`, `OpenRouterProvider` (`HttpClient` + Gson + SSE), custom exception hierarchy.
2. **Role 2 — JavaFX Main Chat UI & Multithreading (`ui.ChatView`, `ui.MarkdownRenderer`, `ui.Icons`, `service.ChatService`, `MainApp`, `Launcher`):** Main chat layout, Markdown rendering, SVG icons, background worker threads + `Platform.runLater`, module integration.
3. **Role 3 — MySQL Persistence (`db`):** `schema.sql`, `DatabaseManager` (Eager Singleton), `MySqlChatRepository` (`PreparedStatement` CRUD).
4. **Role 4 — Settings, Export, Streams & Styling (`ui.SettingsDialog`, `service.ConfigService`, `service.MarkdownExporter`, `service.ChatAnalyticsService`, `styles.css`, Docs):** Settings modal, Markdown export (`java.nio.file`), Streams search & token analytics, Light/Dark CSS theme, UML & presentation.

---

## 8. References & Libraries

- [OpenRouter API Documentation](https://openrouter.ai/docs/api_reference/overview) — Chat Completions, Streaming (SSE), Models, Error Codes
- [OpenJFX Documentation](https://openjfx.io/openjfx-docs/) & [`javafx-maven-plugin`](https://github.com/openjfx/javafx-maven-plugin) — JavaFX 21 desktop UI & Maven integration
- [Google Gson](https://github.com/google/gson) — JSON serialization/deserialization (`com.google.code.gson:gson`)
- [CommonMark Java](https://github.com/commonmark/commonmark-java) — Markdown parser and GFM tables extension (`org.commonmark:commonmark*`)
- [MySQL Connector/J Documentation](https://dev.mysql.com/doc/connector-j/en/) — Official JDBC driver (`com.mysql:mysql-connector-j`)
- [Oracle Java SE 21 Documentation](https://docs.oracle.com/en/java/javase/21/docs/api/) — `java.net.http`, `java.sql`, `java.util.stream`, `java.nio.file`
