package uz.inha.donatikovai.api;

import uz.inha.donatikovai.exception.DonatikovException;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatRequest;
import uz.inha.donatikovai.model.ModelInfo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Offline/demo {@link LlmProvider} implementation returning deterministic simulated replies.
 */
public class MockProvider extends AbstractLlmProvider {

    private static final long DEFAULT_DELAY_MILLIS = 350L;

    private final long delayMillis;

    /**
     * Creates a {@link MockProvider} with a default simulated latency of 350 ms.
     */
    public MockProvider() {
        this(DEFAULT_DELAY_MILLIS);
    }

    /**
     * Creates a {@link MockProvider} with a configurable simulated latency.
     *
     * @param delayMillis delay in milliseconds ({@code 0} for immediate responses in tests)
     */
    public MockProvider(long delayMillis) {
        this.delayMillis = Math.max(0L, delayMillis);
    }

    @Override
    public ChatMessage sendMessage(ChatRequest request) throws DonatikovException {
        validateRequest(request);
        sleepQuietly(delayMillis);

        String reply = buildMockReply(request);
        int estimatedTokens = Math.max(1, reply.split("\\s+").length);
        return new ChatMessage(0, 0, "assistant", reply, estimatedTokens, LocalDateTime.now());
    }

    @Override
    public void streamMessage(ChatRequest request, StreamListener listener) throws DonatikovException {
        validateRequest(request);
        validateStreamListener(listener);

        String reply = buildMockReply(request);
        String[] words = reply.split("(?<=\\s)");
        long perTokenDelay = delayMillis > 0 ? Math.max(10L, delayMillis / Math.max(1, words.length)) : 0L;

        for (String token : words) {
            sleepQuietly(perTokenDelay);
            listener.onToken(token);
        }
    }

    @Override
    public List<ModelInfo> fetchModels() {
        return List.of(
                new ModelInfo(
                        "openrouter/free",
                        "OpenRouter Free Router",
                        "Auto-routes to available free models on OpenRouter.",
                        128000,
                        0.0,
                        0.0
                ),
                new ModelInfo(
                        "meta-llama/llama-3.3-70b-instruct:free",
                        "Meta: Llama 3.3 70B Instruct",
                        "Free-tier open-weights instruct model.",
                        131072,
                        0.0,
                        0.0
                ),
                new ModelInfo(
                        "google/gemma-3-27b-it:free",
                        "Google: Gemma 3 27B IT",
                        "Free-tier multimodal-capable Gemma instruct model.",
                        131072,
                        0.0,
                        0.0
                ),
                new ModelInfo(
                        "openai/gpt-4o-mini",
                        "OpenAI: GPT-4o Mini",
                        "Fast low-cost model (requires OpenRouter credits).",
                        128000,
                        0.00000015,
                        0.00000060
                )
        );
    }

    @Override
    public boolean validateKey(String apiKey) {
        return apiKey != null && !apiKey.isBlank();
    }

    private static String buildMockReply(ChatRequest request) {
        List<ChatMessage> msgs = request.getMessages();
        String lastPrompt = msgs.get(msgs.size() - 1).getContent().trim();
        return "[MockProvider | " + request.getModel() + "] Offline response to: \"" + lastPrompt + "\"";
    }

    private static void sleepQuietly(long millis) throws DonatikovException {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DonatikovException("MockProvider response interrupted.", e);
        }
    }
}
