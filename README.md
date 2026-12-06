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
- Users bring their own OpenRouter API key (stored locally, never committed to Git) and can even use **free-tier models** (`:free` / `openrouter/free`) at \$0 cost.
- All conversations and messages are persisted locally in **MySQL 8.0** via **JDBC (`PreparedStatement`)**.
- A clean **JavaFX** desktop interface provides a ChatGPT-like experience with responsive multithreaded inference, model switching, local search, analytics, and Markdown export.

---

## 2. Planned Features

### Core MVP
- **BYOK API Key Management:** Masked input (`PasswordField`), local config storage, and live key verification via `GET /api/v1/key`.
- **Multi-Session Chat Management:** Create, rename, switch, and delete chat sessions persisted in MySQL (`chat_sessions` & `messages`).
- **Dynamic Model Selector:** Fetch available models from `GET /api/v1/models` with quick filtering (including `:free` models).
- **Non-Blocking Inference:** Background worker threads (`Thread` / `Runnable` + `Platform.runLater`) keep the JavaFX UI responsive during API calls.
- **Customizable Parameters:** Per-app system prompt and sampling `temperature` control.
- **Robust Error Handling:** Typed custom exceptions for OpenRouter HTTP errors `401`, `402`, `408`, `429`, `502`/`503` (any other status falls back to the base `DonatikovException`) with clear user-facing alerts.

### Implemented Enhancements
- **Real-Time SSE Streaming:** Token-by-token typing effect via `java.net.http.HttpClient` (`BodyHandlers.ofLines()`).
- **Native Markdown Rendering:** Assistant replies are parsed with **CommonMark** (GFM tables, strikethrough, task lists, autolinks) into native JavaFX nodes (`MarkdownRenderer`), with a 50 ms render throttle while streaming (`StreamRenderThrottler`). Links are sanitized (`http`/`https`/`mailto` only) and opened via `HostServices`.
- **OpenRouter Web Search:** Composer toggle that adds the OpenRouter `web` plugin to the request; the choice is persisted as `openrouter.web.search`. *Note: the plugin is billed by OpenRouter, so it needs account credits (HTTP `402` is reported with a clear message).*
- **Offline `MockProvider`:** Polymorphic drop-in provider implementing `LlmProvider` for unit testing and offline demo fallback.
- **In-Memory Fallback Storage:** If MySQL is unreachable at startup, the app switches to a RAM-backed `ChatRepository` and shows a warning banner.
- **Export Conversations:** Export any chat session to `.md` or `.txt` using `java.nio.file`.
- **Search & Usage Analytics:** Filter messages in a chat and compute token/message statistics using `java.util.stream`.

---

## 3. Architecture & UML Class Diagram

The project follows a layered, interface-driven OOP design under `uz.inha.donatikovai`:

```text
src/main/java/uz/inha/donatikovai/
├── Launcher.java                  # Non-Application entry point for JavaFX classpath launch
├── MainApp.java                   # JavaFX Application (Stage, Scene, CSS)
├── model/                         # Encapsulated domain entities & DTOs
│   ├── ChatSession.java
│   ├── ChatMessage.java
│   ├── ModelInfo.java
│   ├── AppConfig.java
│   └── ChatRequest.java           # Builder pattern for LLM requests
├── api/                           # Networking & LLM providers (Strategy + Factory)
│   ├── LlmProvider.java           # Core provider interface
│   ├── StreamListener.java        # @FunctionalInterface callback (Observer)
│   ├── AbstractLlmProvider.java   # Shared validation & base logic
│   ├── OpenRouterProvider.java    # java.net.http.HttpClient + Gson + SSE
│   ├── MockProvider.java          # Offline/demo polymorphic implementation
│   └── ProviderFactory.java       # Factory pattern
├── db/                            # MySQL JDBC persistence
│   ├── DatabaseManager.java       # Singleton pattern for JDBC connection config
│   ├── ChatRepository.java        # Repository interface
│   └── MySqlChatRepository.java   # PreparedStatement CRUD implementation
├── service/                       # Business logic, Streams & NIO export
│   ├── ChatService.java
│   ├── ChatAnalyticsService.java  # java.util.stream search & stats
│   ├── ChatExporter.java          # Exporter interface
│   ├── MarkdownExporter.java      # java.nio.file .md export
│   └── ConfigService.java         # Local properties persistence
├── exception/                     # Custom checked exception hierarchy
│   ├── DonatikovException.java
│   ├── ApiAuthException.java
│   ├── InsufficientCreditsException.java
│   ├── ApiTimeoutException.java
│   ├── RateLimitException.java
│   ├── UpstreamProviderException.java
│   └── DatabaseException.java
└── ui/                            # JavaFX views, icons & controllers
    ├── ChatView.java              # BorderPane: sidebar + message list + input bar
    ├── MarkdownRenderer.java      # CommonMark AST -> native JavaFX nodes (tables, code, lists)
    ├── StreamRenderThrottler.java # 50 ms leading+trailing throttle for streaming renders
    ├── SettingsDialog.java        # API key, model, system prompt, temperature, web search
    └── Icons.java                 # Vector icons & bundled Geist/JetBrains Mono fonts
```

### UML Class Diagram (OMG UML 2.5)

![DonatikovAI — Formal UML 2.5 Class Diagram](docs/diagrams/uml-class-diagram.svg)

> **Note:** the diagram above was drawn before the Markdown renderer and Web Search were added; it does not yet show `MarkdownRenderer`, `StreamRenderThrottler`, `Icons`, or the `webSearch` field of `ChatRequest` / `AppConfig`.

*Full-resolution vector diagram: [`docs/diagrams/uml-class-diagram.svg`](docs/diagrams/uml-class-diagram.svg) — formal textbook notation with visibility markers (`+`, `−`, `#`), italic abstract classes/interfaces and abstract operations, underlined `static` members, package frames, and standard UML 2.5 relationship arrows (Generalization, Realization, Composition, Aggregation, Directed Association, Dependency, and Nested Class Containment).*

---

## 4. Database Schema (MySQL 8.0)

![DonatikovAI — Physical Database Schema (Crow's Foot ERD & Relational Schema)](docs/diagrams/db-schema.svg)

*Full-resolution vector diagram: [`docs/diagrams/db-schema.svg`](docs/diagrams/db-schema.svg) — Crow's Foot (Information Engineering) ERD with `1 : 0..N` cardinality, underlined primary keys (`PK`), italicized foreign keys (`FK`), composite index `idx_messages_session_created (session_id, created_at)`, and `ON DELETE CASCADE` referential integrity (source DDL: [`src/main/resources/db/schema.sql`](src/main/resources/db/schema.sql)).*

**Formal Relational Schema (3NF / BCNF):**
- **chat_sessions**(<u>id</u>, title, model, system_prompt, temperature, created_at)
- **messages**(<u>id</u>, *session_id* → `chat_sessions.id`, role, content, tokens, created_at)

---

## 5. Java Packages & Design Patterns Used

| Package / Concept | Real Purpose in DonatikovAI | Course Reference |
| :--- | :--- | :--- |
| **OOP & Interfaces** | `LlmProvider`, `AbstractLlmProvider`, `ChatRepository`, `ChatExporter`, polymorphic `OpenRouterProvider` / `MockProvider` | Weeks 3–5 |
| **Custom Exceptions** | `DonatikovException` hierarchy mapped to OpenRouter HTTP 401/402/429/502/503 & JDBC errors | Week 6 |
| **Design Patterns** | **Singleton** (`DatabaseManager`), **Factory** (`ProviderFactory`), **Builder** (`ChatRequest`), **Observer** (`StreamListener` + JavaFX handlers) | Weeks 7, 9 |
| **`javafx.*` + CSS** | Desktop UI (`Stage`, `Scene`, `BorderPane`, `VBox`, `HBox`, `ListView`, `ComboBox`, `PasswordField`) | Week 11 |
| **`java.sql.*` (JDBC)** | MySQL 8.0 persistence using `DriverManager`, `Connection`, `PreparedStatement`, `ResultSet`, `try-with-resources` | Week 12 |
| **`java.net.http`** | HTTPS communication with OpenRouter REST & SSE endpoints (`HttpClient`, `HttpRequest`, `BodyHandlers.ofLines()`) | Week 10 (Networking) |
| **`java.util` & Streams** | Collections (`List`, `Map`, `Set`), lambdas, `Stream` pipelines for model filtering, message search, and token stats | Week 13 |
| **Multithreading** | Background worker threads (`Runnable` / `Thread`) + `Platform.runLater()` so UI never freezes during LLM replies | Week 13 |
| **`java.nio.file`** | Exporting chat history to `.md` / `.txt` and reading/writing local user settings | Standard I/O |
| **Third-party libraries (Maven)** | `gson` (JSON), `mysql-connector-j` (JDBC driver), `commonmark` + GFM extensions (Markdown AST), `junit-jupiter` (tests) | Build tooling |

---

## 6. Setup & Run Instructions

### Prerequisites
- **JDK 21+** (`java -version`, `javac -version`)
- **Apache Maven 3.9+** (`mvn -version`)
- **MySQL Server 8.0+** running on `localhost:3306`
- An **OpenRouter API key** from [openrouter.ai/keys](https://openrouter.ai/keys) *(free models like `openrouter/free` require \$0 balance)*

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
openrouter.web.search=false
```
*(You can also enter or update the OpenRouter API key directly inside the app's **Settings** dialog.)*

### 4. Build & Run
```bash
mvn clean javafx:run
```

#### Quick-Launch Scripts (Cross-Platform)
| Platform | Script | How to Run |
| :--- | :--- | :--- |
| **Windows (CMD / Explorer)** | [`run.bat`](run.bat) | Double-click `run.bat` or run `run.bat` in CMD |
| **Windows (PowerShell)** | [`run.ps1`](run.ps1) | `.\run.ps1` *(works in PowerShell 5.1+ and `pwsh`)* |
| **Linux / macOS (Terminal)** | [`run.sh`](run.sh) | `chmod +x run.sh run.command` (once), then `./run.sh` |
| **macOS (Finder)** | [`run.command`](run.command) | Double-click `run.command` after `chmod +x run.sh run.command` |

All scripts automatically detect `mvnw`, `mvn` on `PATH`, `MAVEN_HOME`/`M2_HOME`, Homebrew (macOS), and IntelliJ IDEA's bundled Maven.

### 5. Run the Tests
```bash
mvn test
```
The JUnit 5 suite (28 tests) covers `ChatService` (headless, with an injected UI executor and `MockProvider`), settings/export services, OpenRouter request payloads (including Web Search and the `402` error), the Markdown parser, and the stream render throttler. `CoreApiSmokeTest` and `DbSmokeTest` are manual `main()` smoke scripts (they need a real API key / live MySQL) and are not run by Surefire.

---

## 7. Team Members & Division of Work

| Student ID | Name | Module & Responsibilities |
| :--- | :--- | :--- |
| `U2510049` | **Muxamedjanov Artyom** | *(Assigned in [PLAN.md](PLAN.md) kickoff — Role 1–4)* |
| `U2510042` | **Sirazetdinov Asxar** | *(Assigned in [PLAN.md](PLAN.md) kickoff — Role 1–4)* |
| `U2510017` | **Vershkov Yan** | *(Assigned in [PLAN.md](PLAN.md) kickoff — Role 1–4)* |
| `U2510025` | **Bazarov Akbar** | *(Assigned in [PLAN.md](PLAN.md) kickoff — Role 1–4)* |

**4-Module Split Strategy (Option A — Parallel Development via Interfaces):**
1. **Role 1 — Core Domain & OpenRouter API (`model`, `api`, `exception`):** Maven setup, domain models, `LlmProvider`, `OpenRouterProvider` (`HttpClient` + Gson + SSE), `MockProvider`, custom exceptions.
2. **Role 2 — JavaFX Main Chat UI & Multithreading (`ui.ChatView`, `MainApp`, `Launcher`):** Main chat layout, sidebar, message bubbles, background worker threads + `Platform.runLater`, module integration.
3. **Role 3 — MySQL Persistence (`db`):** `schema.sql`, `DatabaseManager` (Singleton), `MySqlChatRepository` (`PreparedStatement` CRUD).
4. **Role 4 — Settings, Export, Streams & Styling (`ui.SettingsDialog`, `service`, `styles.css`, Docs):** Settings modal, Markdown export (`java.nio.file`), Streams search & token analytics, CSS theme, UML & presentation.

---

## 8. References & Libraries

- [OpenRouter API Documentation](https://openrouter.ai/docs/api_reference/overview) — Chat Completions, Streaming (SSE), Models, Key Info, Error Codes
- [OpenJFX Documentation](https://openjfx.io/openjfx-docs/) & [`javafx-maven-plugin`](https://github.com/openjfx/javafx-maven-plugin) — JavaFX 21 desktop UI & Maven integration
- [Google Gson](https://github.com/google/gson) — JSON serialization/deserialization (`com.google.code.gson:gson`)
- [CommonMark Java](https://github.com/commonmark/commonmark-java) — Markdown parser and GFM extensions (`org.commonmark:commonmark*`)
- [MySQL Connector/J Documentation](https://dev.mysql.com/doc/connector-j/en/) — Official JDBC driver (`com.mysql:mysql-connector-j`)
- [Oracle Java SE 21 Documentation](https://docs.oracle.com/en/java/javase/21/docs/api/) — `java.net.http`, `java.sql`, `java.util.stream`, `java.nio.file`
