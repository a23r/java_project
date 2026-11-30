package uz.inha.donatikovai.db;

import uz.inha.donatikovai.exception.DatabaseException;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatSession;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * MySQL JDBC implementation of {@link ChatRepository}.
 *
 * <p>All database operations use parameterized {@link PreparedStatement} queries inside
 * {@code try-with-resources} blocks to prevent SQL injection and resource leaks, and wrap
 * {@link SQLException} instances into {@link DatabaseException}.</p>
 */
public class MySqlChatRepository implements ChatRepository {

    private static final String DEFAULT_MODEL = "openrouter/free";
    private static final int MAX_TITLE_LENGTH = 150;
    private static final int MAX_MODEL_LENGTH = 120;
    private static final int MAX_ROLE_LENGTH = 20;

    private static final String INSERT_SESSION_SQL =
            "INSERT INTO chat_sessions (title, model) VALUES (?, ?)";

    private static final String SELECT_ALL_SESSIONS_SQL =
            "SELECT id, title, model, created_at FROM chat_sessions ORDER BY created_at DESC, id DESC";

    private static final String UPDATE_SESSION_TITLE_SQL =
            "UPDATE chat_sessions SET title = ? WHERE id = ?";

    private static final String DELETE_SESSION_SQL =
            "DELETE FROM chat_sessions WHERE id = ?";

    private static final String INSERT_MESSAGE_SQL =
            "INSERT INTO messages (session_id, role, content, tokens) VALUES (?, ?, ?, ?)";

    private static final String SELECT_MESSAGES_BY_SESSION_SQL =
            "SELECT id, session_id, role, content, tokens, created_at FROM messages "
                    + "WHERE session_id = ? ORDER BY created_at ASC, id ASC";

    private final DatabaseManager dbManager;

    /**
     * Creates a repository backed by the shared {@link DatabaseManager} singleton.
     */
    public MySqlChatRepository() {
        this(DatabaseManager.getInstance());
    }

    /**
     * Creates a repository using the provided {@link DatabaseManager}.
     *
     * @param dbManager database manager used to open JDBC connections
     */
    public MySqlChatRepository(DatabaseManager dbManager) {
        this.dbManager = Objects.requireNonNull(dbManager, "DatabaseManager must not be null");
    }

    /**
     * Inserts a new chat session into {@code chat_sessions} and returns it with its generated ID.
     *
     * @param title non-blank session title (max 150 characters)
     * @param model model identifier (defaults to {@code openrouter/free} when null or blank)
     * @return persisted {@link ChatSession} with database-generated ID
     * @throws DatabaseException if validation fails or a JDBC error occurs
     */
    @Override
    public ChatSession createSession(String title, String model) throws DatabaseException {
        String trimmedTitle = requireNonBlankWithMaxLength(title, "Session title", MAX_TITLE_LENGTH);
        String effectiveModel = (model == null || model.isBlank())
                ? DEFAULT_MODEL
                : requireNonBlankWithMaxLength(model, "Model name", MAX_MODEL_LENGTH);

        try (Connection conn = dbManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(INSERT_SESSION_SQL, Statement.RETURN_GENERATED_KEYS)) {

            stmt.setString(1, trimmedTitle);
            stmt.setString(2, effectiveModel);

            int affectedRows = stmt.executeUpdate();
            if (affectedRows == 0) {
                throw new DatabaseException("Creating chat session failed: no rows affected.");
            }

            int generatedId = readGeneratedId(stmt, "chat session");
            return new ChatSession(generatedId, trimmedTitle, effectiveModel, LocalDateTime.now());
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create chat session '" + trimmedTitle + "'.", e);
        }
    }

    /**
     * Retrieves all chat sessions ordered from newest to oldest.
     *
     * @return list of all saved {@link ChatSession} records
     * @throws DatabaseException if a JDBC error occurs
     */
    @Override
    public List<ChatSession> findAllSessions() throws DatabaseException {
        List<ChatSession> sessions = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(SELECT_ALL_SESSIONS_SQL);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                sessions.add(mapSession(rs));
            }
            return sessions;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load chat sessions from database.", e);
        }
    }

    /**
     * Renames an existing chat session.
     *
     * @param sessionId positive ID of the session to rename
     * @param newTitle  new non-blank session title (max 150 characters)
     * @throws DatabaseException if validation fails, the session does not exist, or a JDBC error occurs
     */
    @Override
    public void renameSession(int sessionId, String newTitle) throws DatabaseException {
        requirePositiveId(sessionId, "sessionId");
        String trimmedTitle = requireNonBlankWithMaxLength(newTitle, "New session title", MAX_TITLE_LENGTH);

        try (Connection conn = dbManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(UPDATE_SESSION_TITLE_SQL)) {

            stmt.setString(1, trimmedTitle);
            stmt.setInt(2, sessionId);

            int updatedRows = stmt.executeUpdate();
            if (updatedRows == 0) {
                throw new DatabaseException("Chat session not found with id: " + sessionId);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to rename chat session with id: " + sessionId, e);
        }
    }

    /**
     * Deletes a chat session by ID.
     *
     * <p>Associated rows in {@code messages} are deleted automatically by MySQL via the
     * {@code fk_messages_session ... ON DELETE CASCADE} foreign key constraint.</p>
     *
     * @param sessionId positive ID of the session to delete
     * @throws DatabaseException if the session does not exist or a JDBC error occurs
     */
    @Override
    public void deleteSession(int sessionId) throws DatabaseException {
        requirePositiveId(sessionId, "sessionId");

        try (Connection conn = dbManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(DELETE_SESSION_SQL)) {

            stmt.setInt(1, sessionId);

            int deletedRows = stmt.executeUpdate();
            if (deletedRows == 0) {
                throw new DatabaseException("Chat session not found with id: " + sessionId);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to delete chat session with id: " + sessionId, e);
        }
    }

    /**
     * Persists a message in {@code messages} and returns a {@link ChatMessage} with its generated ID.
     *
     * @param message message payload to persist
     * @return saved {@link ChatMessage} containing the database-generated ID
     * @throws DatabaseException if validation fails, the parent session does not exist, or a JDBC error occurs
     */
    @Override
    public ChatMessage saveMessage(ChatMessage message) throws DatabaseException {
        if (message == null) {
            throw new DatabaseException("Message must not be null.");
        }
        requirePositiveId(message.getSessionId(), "message.sessionId");
        String trimmedRole = requireNonBlankWithMaxLength(message.getRole(), "Message role", MAX_ROLE_LENGTH);
        if (message.getContent() == null || message.getContent().isBlank()) {
            throw new DatabaseException("Message content must not be null or blank.");
        }
        if (message.getTokens() < 0) {
            throw new DatabaseException("Message tokens must be non-negative.");
        }

        try (Connection conn = dbManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(INSERT_MESSAGE_SQL, Statement.RETURN_GENERATED_KEYS)) {

            stmt.setInt(1, message.getSessionId());
            stmt.setString(2, trimmedRole);
            stmt.setString(3, message.getContent());
            stmt.setInt(4, message.getTokens());

            int affectedRows = stmt.executeUpdate();
            if (affectedRows == 0) {
                throw new DatabaseException("Saving message failed: no rows affected.");
            }

            int generatedId = readGeneratedId(stmt, "message");
            LocalDateTime createdAt = message.getCreatedAt() != null
                    ? message.getCreatedAt()
                    : LocalDateTime.now();

            return new ChatMessage(
                    generatedId,
                    message.getSessionId(),
                    trimmedRole,
                    message.getContent(),
                    message.getTokens(),
                    createdAt
            );
        } catch (SQLException e) {
            throw new DatabaseException(
                    "Failed to save message for chat session id: " + message.getSessionId(),
                    e
            );
        }
    }

    /**
     * Retrieves all messages belonging to a chat session in chronological order.
     *
     * @param sessionId positive ID of the target chat session
     * @return ordered list of {@link ChatMessage} records for the session
     * @throws DatabaseException if {@code sessionId} is invalid or a JDBC error occurs
     */
    @Override
    public List<ChatMessage> findMessagesBySession(int sessionId) throws DatabaseException {
        requirePositiveId(sessionId, "sessionId");

        List<ChatMessage> messages = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(SELECT_MESSAGES_BY_SESSION_SQL)) {

            stmt.setInt(1, sessionId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    messages.add(mapMessage(rs));
                }
            }
            return messages;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load messages for chat session id: " + sessionId, e);
        }
    }

    private static int readGeneratedId(PreparedStatement stmt, String entityName)
            throws SQLException, DatabaseException {
        try (ResultSet keys = stmt.getGeneratedKeys()) {
            if (keys.next()) {
                return keys.getInt(1);
            }
            throw new DatabaseException("Creating " + entityName + " failed: no generated ID returned.");
        }
    }

    private static ChatSession mapSession(ResultSet rs) throws SQLException {
        return new ChatSession(
                rs.getInt("id"),
                rs.getString("title"),
                rs.getString("model"),
                toLocalDateTime(rs.getTimestamp("created_at"))
        );
    }

    private static ChatMessage mapMessage(ResultSet rs) throws SQLException {
        return new ChatMessage(
                rs.getInt("id"),
                rs.getInt("session_id"),
                rs.getString("role"),
                rs.getString("content"),
                rs.getInt("tokens"),
                toLocalDateTime(rs.getTimestamp("created_at"))
        );
    }

    private static LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp != null ? timestamp.toLocalDateTime() : LocalDateTime.now();
    }

    private static void requirePositiveId(int id, String fieldName) throws DatabaseException {
        if (id <= 0) {
            throw new DatabaseException(fieldName + " must be a positive integer, got: " + id);
        }
    }

    private static String requireNonBlankWithMaxLength(String value, String fieldName, int maxLength)
            throws DatabaseException {
        if (value == null || value.isBlank()) {
            throw new DatabaseException(fieldName + " must not be null or blank.");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new DatabaseException(
                    fieldName + " exceeds maximum length of " + maxLength + " characters."
            );
        }
        return trimmed;
    }
}
