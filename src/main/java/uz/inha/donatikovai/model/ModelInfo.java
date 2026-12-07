package uz.inha.donatikovai.model;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable metadata describing an LLM available through OpenRouter.
 */
public final class ModelInfo {

    private final String id;
    private final String name;

    public ModelInfo(String id, String name) {
        this.id = Objects.requireNonNull(id, "Model id must not be null");
        this.name = (name != null && !name.isBlank()) ? name : id;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    /**
     * Returns {@code true} if this OpenRouter model is free ({@code :free} suffix or {@code openrouter/free}).
     */
    public boolean isFree() {
        String lowerId = id.toLowerCase(Locale.ROOT);
        return lowerId.endsWith(":free") || "openrouter/free".equals(lowerId);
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
