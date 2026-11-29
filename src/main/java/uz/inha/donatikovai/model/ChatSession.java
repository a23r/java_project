package uz.inha.donatikovai.model;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Domain entity representing a persisted chat conversation session.
 */
public class ChatSession {

    private static final double DEFAULT_TEMPERATURE = 0.7;

    private int id;
    private String title;
    private String model;
    private String systemPrompt;
    private double temperature;
    private LocalDateTime createdAt;

    /**
     * Creates a session with default system prompt and temperature ({@code 0.7}).
     *
     * @param id        database session ID
     * @param title     display title of the chat
     * @param model     default model identifier for this session
     * @param createdAt creation timestamp
     */
    public ChatSession(int id, String title, String model, LocalDateTime createdAt) {
        this(id, title, model, "", DEFAULT_TEMPERATURE, createdAt);
    }

    /**
     * Creates a fully populated chat session.
     *
     * @param id           database session ID
     * @param title        display title of the chat
     * @param model        model identifier
     * @param systemPrompt optional session system prompt
     * @param temperature  sampling temperature
     * @param createdAt    creation timestamp
     */
    public ChatSession(
            int id,
            String title,
            String model,
            String systemPrompt,
            double temperature,
            LocalDateTime createdAt) {
        this.id = id;
        this.title = title;
        this.model = model;
        this.systemPrompt = systemPrompt != null ? systemPrompt : "";
        this.temperature = temperature;
        this.createdAt = createdAt != null ? createdAt : LocalDateTime.now();
    }

    /**
     * Creates an unsaved chat session with ID {@code 0}.
     *
     * @param title display title of the chat
     * @param model model identifier
     */
    public ChatSession(String title, String model) {
        this(0, title, model, "", DEFAULT_TEMPERATURE, LocalDateTime.now());
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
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

    public void setModel(String model) {
        this.model = model;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public void setSystemPrompt(String systemPrompt) {
        this.systemPrompt = systemPrompt != null ? systemPrompt : "";
    }

    public double getTemperature() {
        return temperature;
    }

    public void setTemperature(double temperature) {
        this.temperature = temperature;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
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
        return id == other.id
                && Double.compare(other.temperature, temperature) == 0
                && Objects.equals(title, other.title)
                && Objects.equals(model, other.model)
                && Objects.equals(systemPrompt, other.systemPrompt)
                && Objects.equals(createdAt, other.createdAt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, title, model, systemPrompt, temperature, createdAt);
    }
}
