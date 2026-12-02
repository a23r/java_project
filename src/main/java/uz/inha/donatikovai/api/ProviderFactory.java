package uz.inha.donatikovai.api;

import uz.inha.donatikovai.model.AppConfig;

/**
 * Factory creating the appropriate {@link LlmProvider} implementation (live vs offline mock).
 */
public final class ProviderFactory {

    private ProviderFactory() {
    }

    /**
     * Creates an {@link LlmProvider} using explicit mode and API key.
     *
     * @param offlineMode {@code true} to return {@link MockProvider}; {@code false} for {@link OpenRouterProvider}
     * @param apiKey      OpenRouter BYOK API key (used when {@code offlineMode} is {@code false})
     * @return configured {@link LlmProvider}
     */
    public static LlmProvider create(boolean offlineMode, String apiKey) {
        if (offlineMode) {
            return new MockProvider();
        }
        return new OpenRouterProvider(apiKey);
    }

    /**
     * Creates an {@link LlmProvider} from an {@link AppConfig} instance.
     *
     * @param config      application configuration (may be {@code null} in offline mode)
     * @param offlineMode {@code true} to force {@link MockProvider}
     * @return configured {@link LlmProvider}
     */
    public static LlmProvider create(AppConfig config, boolean offlineMode) {
        String apiKey = config != null ? config.getApiKey() : "";
        return create(offlineMode, apiKey);
    }
}
