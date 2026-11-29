package uz.inha.donatikovai.api;

import uz.inha.donatikovai.exception.ApiAuthException;
import uz.inha.donatikovai.exception.ApiTimeoutException;
import uz.inha.donatikovai.exception.DatabaseException;
import uz.inha.donatikovai.exception.DonatikovException;
import uz.inha.donatikovai.exception.InsufficientCreditsException;
import uz.inha.donatikovai.exception.RateLimitException;
import uz.inha.donatikovai.exception.UpstreamProviderException;
import uz.inha.donatikovai.model.AppConfig;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatRequest;
import uz.inha.donatikovai.model.ModelInfo;

import java.util.List;

/**
 * Standalone smoke test verifying Role 1 core domain models, exceptions,
 * {@link ChatRequest.Builder}, {@link AbstractLlmProvider} validation,
 * {@link MockProvider}, {@link OpenRouterProvider} key checks, and {@link ProviderFactory}.
 */
public final class CoreApiSmokeTest {

    private CoreApiSmokeTest() {
    }

    public static void main(String[] args) throws DonatikovException {
        testExceptionsHierarchy();
        testAppConfigMasking();
        testModelInfoFreeDetection();
        testValidationRules();
        testMockProviderSyncAndStreaming();
        testProviderFactoryPolymorphism();
        testOpenRouterMissingOrBlankKey();
        System.out.println("ALL ROLE 1 CORE API SMOKE TESTS PASSED.");
    }

    private static void testExceptionsHierarchy() {
        ApiAuthException auth = new ApiAuthException("bad key");
        InsufficientCreditsException credits = new InsufficientCreditsException("no credits");
        RateLimitException rateLimit = new RateLimitException("too many", 12);
        ApiTimeoutException timeout = new ApiTimeoutException("timeout");
        UpstreamProviderException upstream = new UpstreamProviderException("gateway", 503);
        DatabaseException db = new DatabaseException("db error");

        assertTrue(auth.getStatusCode() == 401, "ApiAuthException status must be 401");
        assertTrue(credits.getStatusCode() == 402, "InsufficientCreditsException status must be 402");
        assertTrue(rateLimit.getStatusCode() == 429 && rateLimit.getRetryAfterSeconds() == 12,
                "RateLimitException status/retryAfter mismatch");
        assertTrue(timeout.getStatusCode() == 408, "ApiTimeoutException status must be 408");
        assertTrue(upstream.getStatusCode() == 503, "UpstreamProviderException status must be 503");
        assertTrue(db instanceof DonatikovException, "DatabaseException must extend DonatikovException");
    }

    private static void testAppConfigMasking() {
        AppConfig config = new AppConfig();
        config.setApiKey("sk-or-v1-secret-value");
        config.setDbPassword("super-secret-password");
        String repr = config.toString();
        assertTrue(!repr.contains("sk-or-v1-secret-value"), "AppConfig.toString() must mask API key");
        assertTrue(!repr.contains("super-secret-password"), "AppConfig.toString() must mask DB password");
    }

    private static void testModelInfoFreeDetection() {
        ModelInfo routerFree = new ModelInfo("openrouter/free", "OpenRouter Free");
        ModelInfo suffixFree = new ModelInfo("meta-llama/llama-3.3-70b-instruct:free", "Llama 3.3", "", 131072, 0.001, 0.001);
        ModelInfo paid = new ModelInfo("openai/gpt-4o", "GPT-4o", "", 128000, 0.0000025, 0.00001);

        assertTrue(routerFree.isFree(), "openrouter/free must be detected as free");
        assertTrue(suffixFree.isFree(), ":free suffix must be detected as free");
        assertTrue(!paid.isFree(), "Paid model must not be reported as free");
    }

    private static void testValidationRules() {
        MockProvider provider = new MockProvider(0);

        // Temperature out of range (> 2.0)
        ChatRequest badTemp = ChatRequest.builder()
                .model("openrouter/free")
                .temperature(2.5)
                .addMessage("user", "Hello")
                .build();
        assertThrowsDonatikov(() -> provider.sendMessage(badTemp), "Temperature > 2.0 must fail validation");

        // Empty messages list
        ChatRequest emptyMsgs = ChatRequest.builder()
                .model("openrouter/free")
                .temperature(0.7)
                .build();
        assertThrowsDonatikov(() -> provider.sendMessage(emptyMsgs), "Empty messages must fail validation");

        // Blank message content
        ChatRequest blankContent = ChatRequest.builder()
                .model("openrouter/free")
                .addMessage("user", "   ")
                .build();
        assertThrowsDonatikov(() -> provider.sendMessage(blankContent), "Blank message must fail validation");
    }

    private static void testMockProviderSyncAndStreaming() throws DonatikovException {
        MockProvider provider = new MockProvider(0);
        ChatRequest request = ChatRequest.builder()
                .model("openrouter/free")
                .systemPrompt("Be concise")
                .temperature(0.5)
                .addMessage("user", "What is Java?")
                .build();

        ChatMessage reply = provider.sendMessage(request);
        assertTrue("assistant".equals(reply.getRole()), "Reply role must be assistant");
        assertTrue(reply.getContent().contains("What is Java?"), "Reply must reference prompt");
        assertTrue(reply.getTokens() > 0, "Reply tokens must be positive");

        StringBuilder streamed = new StringBuilder();
        provider.streamMessage(request, streamed::append);
        assertTrue(streamed.toString().equals(reply.getContent()), "Streamed output must match sync reply");

        List<ModelInfo> models = provider.fetchModels();
        assertTrue(!models.isEmpty() && models.stream().anyMatch(ModelInfo::isFree),
                "MockProvider must return at least one free model");
        assertTrue(provider.validateKey("any-non-blank-key") && !provider.validateKey("  "),
                "MockProvider key check mismatch");
    }

    private static void testProviderFactoryPolymorphism() {
        LlmProvider offline = ProviderFactory.create(true, "");
        LlmProvider live = ProviderFactory.create(false, "sk-or-v1-test");
        assertTrue(offline instanceof MockProvider, "offlineMode=true must return MockProvider");
        assertTrue(live instanceof OpenRouterProvider, "offlineMode=false must return OpenRouterProvider");
    }

    private static void testOpenRouterMissingOrBlankKey() throws DonatikovException {
        OpenRouterProvider noKey = new OpenRouterProvider("  ");
        assertTrue(!noKey.validateKey(null), "Null key must validate as false");
        assertTrue(!noKey.validateKey("   "), "Blank key must validate as false");

        ChatRequest req = ChatRequest.builder()
                .model("openrouter/free")
                .addMessage("user", "Hi")
                .build();
        boolean threwAuth = false;
        try {
            noKey.sendMessage(req);
        } catch (ApiAuthException expected) {
            threwAuth = true;
        }
        assertTrue(threwAuth, "sendMessage with blank API key must throw ApiAuthException");
    }

    @FunctionalInterface
    private interface ThrowingAction {
        void run() throws DonatikovException;
    }

    private static void assertThrowsDonatikov(ThrowingAction action, String message) {
        try {
            action.run();
            throw new AssertionError(message);
        } catch (DonatikovException expected) {
            // Expected path
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
