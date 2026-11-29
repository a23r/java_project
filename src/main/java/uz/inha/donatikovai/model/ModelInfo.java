package uz.inha.donatikovai.model;

import java.util.Objects;

/**
 * Immutable metadata describing an LLM available through OpenRouter or offline mode.
 */
public class ModelInfo {

    private final String id;
    private final String name;
    private final String description;
    private final int contextLength;
    private final double promptPrice;
    private final double completionPrice;

    /**
     * Creates a minimal {@link ModelInfo} with zero pricing defaults.
     *
     * @param id   unique model identifier (e.g. {@code openrouter/free})
     * @param name human-readable model display name
     */
    public ModelInfo(String id, String name) {
        this(id, name, "", 0, 0.0, 0.0);
    }

    /**
     * Creates a complete {@link ModelInfo}.
     *
     * @param id              unique model identifier
     * @param name            display name
     * @param description     short model description
     * @param contextLength   maximum context window in tokens
     * @param promptPrice     cost per prompt token in USD
     * @param completionPrice cost per completion token in USD
     */
    public ModelInfo(
            String id,
            String name,
            String description,
            int contextLength,
            double promptPrice,
            double completionPrice) {
        this.id = Objects.requireNonNull(id, "Model id must not be null");
        this.name = (name != null && !name.isBlank()) ? name : id;
        this.description = description != null ? description : "";
        this.contextLength = Math.max(0, contextLength);
        this.promptPrice = Math.max(0.0, promptPrice);
        this.completionPrice = Math.max(0.0, completionPrice);
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public int getContextLength() {
        return contextLength;
    }

    public double getPromptPrice() {
        return promptPrice;
    }

    public double getCompletionPrice() {
        return completionPrice;
    }

    /**
     * Returns {@code true} if the model is free to use on OpenRouter.
     *
     * @return whether this model has zero cost or a {@code :free} / {@code openrouter/free} identifier
     */
    public boolean isFree() {
        return id.endsWith(":free")
                || "openrouter/free".equals(id)
                || (Double.compare(promptPrice, 0.0) == 0 && Double.compare(completionPrice, 0.0) == 0);
    }

    @Override
    public String toString() {
        return isFree() ? name + " [FREE]" : name;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ModelInfo other)) {
            return false;
        }
        return Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
