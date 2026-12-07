package uz.inha.donatikovai.db;

import uz.inha.donatikovai.exception.DatabaseException;
import uz.inha.donatikovai.model.AppConfig;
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
 * MySQL JDBC implementation of {@link ChatRepository} using {@link PreparedStatement}
 * and {@code try-with-resources} for SQL injection safety and resource cleanup.
 */
public class MySqlChatRepository implements ChatRepository {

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

    public MySqlChatRepository(DatabaseManager dbManager) {
        this.dbManager = Objects.requireNonNull(dbManager, "DatabaseManager must not be null");
    }

    @Override
    public ChatSession createSession(String title, String model) throws DatabaseException {
        if (title == null || title.isBlank()) {
            throw new DatabaseException("Session title must not be blank.");
        }
        String trimmedTitle = title.trim();
        String effectiveModel = (model == null || model.isBlank()) ? AppConfig.DEFAULT_MODEL : model.trim();

        try (Connection conn = dbManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(INSERT_SESSION_SQL, Statement.RETURN_GENERATED_KEYS)) {

            stmt.setString(1, trimmedTitle);
            stmt.setString(2, effectiveModel);
            stmt.executeUpdate();

            int generatedId = readGeneratedId(stmt, "chat session");
            return new ChatSession(generatedId, trimmedTitle, effectiveModel, LocalDateTime.now());
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create chat session '" + trimmedTitle + "'.", e);
        }
    }

    @Override
    public List<ChatSession> findAllSessions() throws DatabaseException {
        List<ChatSession> sessions = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(SELECT_ALL_SESSIONS_SQL);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                sessions.add(new ChatSession(
                        rs.getInt("id"),
                        rs.getString("title"),
                        rs.getString("model"),
                        toLocalDateTime(rs.getTimestamp("created_at"))
                ));
            }
            return sessions;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load chat sessions from database.", e);
        }
    }

    @Override
    public void renameSession(int sessionId, String newTitle) throws DatabaseException {
        if (newTitle == null || newTitle.isBlank()) {
            throw new DatabaseException("New session title must not be blank.");
        }
        try (Connection conn = dbManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(UPDATE_SESSION_TITLE_SQL)) {

            stmt.setString(1, newTitle.trim());
            stmt.setInt(2, sessionId);
            if (stmt.executeUpdate() == 0) {
                throw new DatabaseException("Chat session not found with id: " + sessionId);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to rename chat session with id: " + sessionId, e);
        }
    }

    @Override
    public void deleteSession(int sessionId) throws DatabaseException {
        try (Connection conn = dbManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(DELETE_SESSION_SQL)) {

            stmt.setInt(1, sessionId);
            if (stmt.executeUpdate() == 0) {
                throw new DatabaseException("Chat session not found with id: " + sessionId);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to delete chat session with id: " + sessionId, e);
        }
    }

    @Override
    public ChatMessage saveMessage(ChatMessage message) throws DatabaseException {
        if (message == null || message.getContent() == null || message.getContent().isBlank()) {
            throw new DatabaseException("Message content must not be blank.");
        }
        try (Connection conn = dbManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(INSERT_MESSAGE_SQL, Statement.RETURN_GENERATED_KEYS)) {

            stmt.setInt(1, message.getSessionId());
            stmt.setString(2, message.getRole().trim());
            stmt.setString(3, message.getContent());
            stmt.setInt(4, message.getTokens());
            stmt.executeUpdate();

            int generatedId = readGeneratedId(stmt, "message");
            return new ChatMessage(
                    generatedId,
                    message.getSessionId(),
                    message.getRole().trim(),
                    message.getContent(),
                    message.getTokens(),
                    message.getCreatedAt()
            );
        } catch (SQLException e) {
            throw new DatabaseException("Failed to save message for session id: " + message.getSessionId(), e);
        }
    }

    @Override
    public List<ChatMessage> findMessagesBySession(int sessionId) throws DatabaseException {
        List<ChatMessage> messages = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(SELECT_MESSAGES_BY_SESSION_SQL)) {

            stmt.setInt(1, sessionId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    messages.add(new ChatMessage(
                            rs.getInt("id"),
                            rs.getInt("session_id"),
                            rs.getString("role"),
                            rs.getString("content"),
                            rs.getInt("tokens"),
                            toLocalDateTime(rs.getTimestamp("created_at"))
                    ));
                }
            }
            return messages;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load messages for session id: " + sessionId, e);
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

    private static LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp != null ? timestamp.toLocalDateTime() : LocalDateTime.now();
    }
}
