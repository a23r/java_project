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
    private final int maxTokens;
    private final boolean stream;
    private final boolean webSearch;

    private ChatRequest(Builder builder) {
        this.model = builder.model;
        this.messages = List.copyOf(builder.messages);
        this.systemPrompt = builder.systemPrompt;
        this.temperature = builder.temperature;
        this.maxTokens = builder.maxTokens;
        this.stream = builder.stream;
        this.webSearch = builder.webSearch;
    }

    /**
     * Returns a new {@link Builder} initialized with default parameters.
     *
     * @return request builder
     */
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

    public int getMaxTokens() {
        return maxTokens;
    }

    public boolean isStream() {
        return stream;
    }

    public boolean isWebSearch() {
        return webSearch;
    }

    /**
     * Fluent builder for creating {@link ChatRequest} instances.
     */
    public static final class Builder {

        private String model = AppConfig.DEFAULT_MODEL;
        private final List<ChatMessage> messages = new ArrayList<>();
        private String systemPrompt = "";
        private double temperature = AppConfig.DEFAULT_TEMPERATURE;
        private int maxTokens = 0;
        private boolean stream = false;
        private boolean webSearch = false;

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

        public Builder addMessage(ChatMessage message) {
            if (message != null) {
                this.messages.add(message);
            }
            return this;
        }

        public Builder addMessage(String role, String content) {
            this.messages.add(new ChatMessage(role, content));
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

        public Builder maxTokens(int maxTokens) {
            this.maxTokens = Math.max(0, maxTokens);
            return this;
        }

        public Builder stream(boolean stream) {
            this.stream = stream;
            return this;
        }

        public Builder webSearch(boolean webSearch) {
            this.webSearch = webSearch;
            return this;
        }

        /**
         * Builds an immutable {@link ChatRequest}.
         *
         * @return constructed request
         */
        public ChatRequest build() {
            return new ChatRequest(this);
        }
    }
}
