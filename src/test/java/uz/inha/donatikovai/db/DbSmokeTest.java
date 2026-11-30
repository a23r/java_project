package uz.inha.donatikovai.db;

import uz.inha.donatikovai.exception.DatabaseException;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatSession;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Standalone JDBC smoke test for {@link DatabaseManager} and {@link MySqlChatRepository}.
 *
 * <p>Verifies the full CRUD lifecycle: create session -> save 2 messages -> read sessions &amp;
 * messages -> rename session -> delete session and verify {@code ON DELETE CASCADE}.</p>
 *
 * <p>Reads connection settings from {@code config.properties} (automatically loaded by
 * {@link DatabaseManager}) or optional environment variables {@code DB_URL}, {@code DB_USER},
 * and {@code DB_PASSWORD}.</p>
 */
public final class DbSmokeTest {

    private static final String INITIAL_TITLE = "Smoke Test Chat";
    private static final String RENAMED_TITLE = "Renamed Smoke Test Chat";
    private static final String TEST_MODEL = "openrouter/free";
    private static final String USER_PROMPT = "Hello DonatikovAI! SQL test: ' OR '1'='1; --";
    private static final String ASSISTANT_REPLY = "Hi! PreparedStatement keeps your database safe.";

    private DbSmokeTest() {
    }

    /**
     * Entry point for running the MySQL smoke test.
     *
     * @param args unused CLI arguments
     */
    public static void main(String[] args) {
        DatabaseManager dbManager = DatabaseManager.getInstance();
        applyOptionalEnvOverrides(dbManager);

        System.out.println("[Step 0] Checking MySQL connection to: " + dbManager.getUrl()
                + " (user=" + dbManager.getUser() + ")");
        if (!dbManager.testConnection()) {
            System.err.println("[FAIL] Cannot connect to MySQL. Ensure MySQL80 is running, schema.sql "
                    + "is applied, and config.properties (or DB_URL/DB_USER/DB_PASSWORD) is configured.");
            System.exit(1);
        }
        System.out.println("[OK] MySQL connection is valid.");

        ChatRepository repository = new MySqlChatRepository(dbManager);
        Integer createdSessionId = null;

        try {
            // Step 1: Create session
            ChatSession created = repository.createSession(INITIAL_TITLE, TEST_MODEL);
            assertTrue(created.getId() > 0, "Generated session ID must be positive");
            final int sessionId = created.getId();
            createdSessionId = sessionId;
            System.out.println("[Step 1 OK] Created session id=" + sessionId
                    + ", title='" + created.getTitle() + "', model='" + created.getModel() + "'");

            // Step 2: Save 2 messages (including SQL-injection-like characters)
            ChatMessage userMessage = repository.saveMessage(new ChatMessage(
                    0, sessionId, "user", USER_PROMPT, 12, LocalDateTime.now()));
            assertTrue(userMessage.getId() > 0, "Generated user message ID must be positive");

            ChatMessage assistantMessage = repository.saveMessage(new ChatMessage(
                    0, sessionId, "assistant", ASSISTANT_REPLY, 18, LocalDateTime.now()));
            assertTrue(assistantMessage.getId() > 0, "Generated assistant message ID must be positive");
            System.out.println("[Step 2 OK] Saved 2 messages (ids="
                    + userMessage.getId() + ", " + assistantMessage.getId() + ")");

            // Step 3: Read sessions and messages
            List<ChatSession> sessions = repository.findAllSessions();
            boolean sessionFound = sessions.stream()
                    .anyMatch(s -> s.getId() == sessionId && INITIAL_TITLE.equals(s.getTitle()));
            assertTrue(sessionFound, "Created session must be returned by findAllSessions()");

            List<ChatMessage> messages = repository.findMessagesBySession(sessionId);
            assertTrue(messages.size() == 2, "Expected 2 messages, found " + messages.size());
            assertTrue("user".equals(messages.get(0).getRole())
                    && USER_PROMPT.equals(messages.get(0).getContent())
                    && messages.get(0).getTokens() == 12,
                    "First message must match saved user prompt");
            assertTrue("assistant".equals(messages.get(1).getRole())
                    && ASSISTANT_REPLY.equals(messages.get(1).getContent())
                    && messages.get(1).getTokens() == 18,
                    "Second message must match saved assistant reply");
            System.out.println("[Step 3 OK] Read back session and 2 messages in chronological order.");

            // Step 4: Rename session
            repository.renameSession(sessionId, RENAMED_TITLE);
            boolean renamedFound = repository.findAllSessions().stream()
                    .anyMatch(s -> s.getId() == sessionId && RENAMED_TITLE.equals(s.getTitle()));
            assertTrue(renamedFound, "Renamed session title must be persisted in MySQL");
            System.out.println("[Step 4 OK] Renamed session id=" + sessionId
                    + " to '" + RENAMED_TITLE + "'");

            // Step 5: Delete session and verify ON DELETE CASCADE
            repository.deleteSession(sessionId);
            createdSessionId = null;

            boolean stillPresent = repository.findAllSessions().stream()
                    .anyMatch(s -> s.getId() == sessionId);
            assertTrue(!stillPresent, "Deleted session must not appear in findAllSessions()");

            List<ChatMessage> remainingMessages = repository.findMessagesBySession(sessionId);
            assertTrue(remainingMessages.isEmpty(),
                    "Expected 0 messages after ON DELETE CASCADE, found " + remainingMessages.size());
            System.out.println("[Step 5 OK] Deleted session and verified ON DELETE CASCADE on messages.");
            System.out.println("ALL SMOKE TEST CHECKS PASSED.");
        } catch (DatabaseException | AssertionError e) {
            System.err.println("[FAIL] Smoke test failed: " + e.getMessage());
            e.printStackTrace(System.err);
            System.exit(1);
        } finally {
            if (createdSessionId != null) {
                try {
                    repository.deleteSession(createdSessionId);
                    System.out.println("[Cleanup] Removed temporary smoke test session id=" + createdSessionId);
                } catch (DatabaseException cleanupError) {
                    System.err.println("[Cleanup Warning] Failed to remove session id="
                            + createdSessionId + ": " + cleanupError.getMessage());
                }
            }
        }
    }

    private static void applyOptionalEnvOverrides(DatabaseManager dbManager) {
        String envUrl = System.getenv("DB_URL");
        String envUser = System.getenv("DB_USER");
        String envPassword = System.getenv("DB_PASSWORD");
        if (envUrl != null || envUser != null || envPassword != null) {
            String effectiveUrl = (envUrl != null && !envUrl.isBlank()) ? envUrl : dbManager.getUrl();
            String effectiveUser = (envUser != null && !envUser.isBlank()) ? envUser : dbManager.getUser();
            String effectivePassword = envPassword != null ? envPassword : "";
            dbManager.configure(effectiveUrl, effectiveUser, effectivePassword);
        }
    }

    private static void assertTrue(boolean condition, String failureMessage) {
        if (!condition) {
            throw new AssertionError(failureMessage);
        }
    }
}
