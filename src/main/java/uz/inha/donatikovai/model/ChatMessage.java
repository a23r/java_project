package uz.inha.donatikovai.model;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Domain entity representing a single message inside a {@link ChatSession}.
 */
public class ChatMessage {

    private int id;
    private int sessionId;
    private String role;
    private String content;
    private int tokens;
    private LocalDateTime createdAt;

    /**
     * Creates a fully populated message record.
     *
     * @param id        database message ID ({@code 0} if not yet persisted)
     * @param sessionId parent {@link ChatSession} ID
     * @param role      message role ({@code system}, {@code user}, or {@code assistant})
     * @param content   message text content
     * @param tokens    token count reported by the provider or estimated locally
     * @param createdAt creation timestamp
     */
    public ChatMessage(
            int id,
            int sessionId,
            String role,
            String content,
            int tokens,
            LocalDateTime createdAt) {
        this.id = id;
        this.sessionId = sessionId;
        this.role = role;
        this.content = content;
        this.tokens = Math.max(0, tokens);
        this.createdAt = createdAt != null ? createdAt : LocalDateTime.now();
    }

    /**
     * Creates an unsaved message linked to a session.
     *
     * @param sessionId parent {@link ChatSession} ID
     * @param role      message role ({@code user}, {@code assistant}, or {@code system})
     * @param content   message text content
     * @param tokens    token count
     */
    public ChatMessage(int sessionId, String role, String content, int tokens) {
        this(0, sessionId, role, content, tokens, LocalDateTime.now());
    }

    /**
     * Creates an in-memory message without a persisted ID or session link.
     *
     * @param role    message role ({@code user}, {@code assistant}, or {@code system})
     * @param content message text content
     */
    public ChatMessage(String role, String content) {
        this(0, 0, role, content, 0, LocalDateTime.now());
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public int getSessionId() {
        return sessionId;
    }

    public void setSessionId(int sessionId) {
        this.sessionId = sessionId;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public int getTokens() {
        return tokens;
    }

    public void setTokens(int tokens) {
        this.tokens = Math.max(0, tokens);
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    @Override
    public String toString() {
        return "[" + role + "] " + (content != null ? content : "");
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ChatMessage other)) {
            return false;
        }
        return id == other.id
                && sessionId == other.sessionId
                && tokens == other.tokens
                && Objects.equals(role, other.role)
                && Objects.equals(content, other.content)
                && Objects.equals(createdAt, other.createdAt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, sessionId, role, content, tokens, createdAt);
    }
}
