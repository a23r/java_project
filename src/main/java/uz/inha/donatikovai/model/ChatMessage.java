package uz.inha.donatikovai.model;

import java.time.LocalDateTime;

/**
 * Immutable domain entity representing a single message inside a {@link ChatSession}.
 */
public final class ChatMessage {

    private final int id;
    private final int sessionId;
    private final String role;
    private final String content;
    private final int tokens;
    private final LocalDateTime createdAt;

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

    public ChatMessage(int sessionId, String role, String content, int tokens) {
        this(0, sessionId, role, content, tokens, LocalDateTime.now());
    }

    public int getId() {
        return id;
    }

    public int getSessionId() {
        return sessionId;
    }

    public String getRole() {
        return role;
    }

    public String getContent() {
        return content;
    }

    public int getTokens() {
        return tokens;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
