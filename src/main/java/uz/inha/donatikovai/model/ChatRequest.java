package uz.inha.donatikovai.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Immutable LLM completion request constructed using the Builder pattern.
 */
public final class ChatRequest {

    private final String model;
    private final List<ChatMessage> messages;
    private final String systemPrompt;
    private final double temperature;

    private ChatRequest(Builder builder) {
        this.model = builder.model;
        this.messages = List.copyOf(builder.messages);
        this.systemPrompt = builder.systemPrompt;
        this.temperature = builder.temperature;
    }

    public static Builder builder() {
        return new Builder();
    }

    public String getModel() {
        return model;
    }

    public List<ChatMessage> getMessages() {
        return messages;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public double getTemperature() {
        return temperature;
    }

    /**
     * Fluent builder for creating {@link ChatRequest} instances.
     */
    public static final class Builder {

        private String model = AppConfig.DEFAULT_MODEL;
        private final List<ChatMessage> messages = new ArrayList<>();
        private String systemPrompt = "";
        private double temperature = AppConfig.DEFAULT_TEMPERATURE;

        private Builder() {
        }

        public Builder model(String model) {
            this.model = model;
            return this;
        }

        public Builder messages(List<ChatMessage> messages) {
            this.messages.clear();
            if (messages != null) {
                this.messages.addAll(messages);
            }
            return this;
        }

        public Builder systemPrompt(String systemPrompt) {
            this.systemPrompt = systemPrompt != null ? systemPrompt : "";
            return this;
        }

        public Builder temperature(double temperature) {
            this.temperature = temperature;
            return this;
        }

        public ChatRequest build() {
            return new ChatRequest(this);
        }
    }
}
