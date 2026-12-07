package uz.inha.donatikovai.model;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Domain entity representing a persisted chat conversation session.
 */
public class ChatSession {

    private final int id;
    private String title;
    private final String model;
    private final LocalDateTime createdAt;

    public ChatSession(int id, String title, String model, LocalDateTime createdAt) {
        this.id = id;
        this.title = title;
        this.model = model;
        this.createdAt = createdAt != null ? createdAt : LocalDateTime.now();
    }

    public int getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getModel() {
        return model;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    @Override
    public String toString() {
        return title != null ? title : ("Chat #" + id);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ChatSession other)) {
            return false;
        }
        return id == other.id;
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
