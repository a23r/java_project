package uz.inha.donatikovai.db;

import uz.inha.donatikovai.exception.DatabaseException;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatSession;

import java.util.List;

/**
 * Persistence contract for storing and querying chat sessions and messages.
 */
public interface ChatRepository {

    /**
     * Creates and persists a new chat session.
     *
     * @param title display title of the session
     * @param model default model identifier
     * @return created {@link ChatSession} with generated ID
     * @throws DatabaseException if persistence fails
     */
    ChatSession createSession(String title, String model) throws DatabaseException;

    /**
     * Loads all saved chat sessions.
     *
     * @return list of sessions
     * @throws DatabaseException if query fails
     */
    List<ChatSession> findAllSessions() throws DatabaseException;

    /**
     * Updates the title of an existing chat session.
     *
     * @param sessionId session ID
     * @param newTitle  updated title
     * @throws DatabaseException if the session does not exist or update fails
     */
    void renameSession(int sessionId, String newTitle) throws DatabaseException;

    /**
     * Deletes a chat session and its associated messages.
     *
     * @param sessionId session ID
     * @throws DatabaseException if the session does not exist or deletion fails
     */
    void deleteSession(int sessionId) throws DatabaseException;

    /**
     * Saves a chat message for a session.
     *
     * @param message message to persist
     * @return persisted {@link ChatMessage} with generated ID
     * @throws DatabaseException if persistence fails
     */
    ChatMessage saveMessage(ChatMessage message) throws DatabaseException;

    /**
     * Retrieves all messages belonging to a session in chronological order.
     *
     * @param sessionId session ID
     * @return ordered list of messages
     * @throws DatabaseException if query fails
     */
    List<ChatMessage> findMessagesBySession(int sessionId) throws DatabaseException;
}
