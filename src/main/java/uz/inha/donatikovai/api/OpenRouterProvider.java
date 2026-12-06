package uz.inha.donatikovai.api;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import uz.inha.donatikovai.exception.ApiAuthException;
import uz.inha.donatikovai.exception.ApiTimeoutException;
import uz.inha.donatikovai.exception.DonatikovException;
import uz.inha.donatikovai.exception.InsufficientCreditsException;
import uz.inha.donatikovai.exception.RateLimitException;
import uz.inha.donatikovai.exception.UpstreamProviderException;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatRequest;
import uz.inha.donatikovai.model.ModelInfo;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * Live {@link LlmProvider} implementation backed by the OpenRouter REST and SSE APIs.
 */
public class OpenRouterProvider extends AbstractLlmProvider {

    public static final String CHAT_COMPLETIONS_URL = "https://openrouter.ai/api/v1/chat/completions";
    public static final String MODELS_URL = "https://openrouter.ai/api/v1/models";
    public static final String KEY_URL = "https://openrouter.ai/api/v1/key";

    private static final String HTTP_REFERER = "https://github.com/a23r/java_project";
    private static final String APP_TITLE = "DonatikovAI";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

    private final HttpClient httpClient;
    private final Gson gson;
    private final String apiKey;

    /**
     * Creates an {@link OpenRouterProvider} with a default {@link HttpClient}.
     *
     * @param apiKey OpenRouter BYOK API key
     */
    public OpenRouterProvider(String apiKey) {
        this(apiKey, HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
    }

    /**
     * Creates an {@link OpenRouterProvider} with a custom {@link HttpClient}.
     *
     * @param apiKey     OpenRouter BYOK API key
     * @param httpClient configured HTTP client
     */
    public OpenRouterProvider(String apiKey, HttpClient httpClient) {
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.httpClient = Objects.requireNonNull(httpClient, "HttpClient must not be null");
        this.gson = new Gson();
    }

    @Override
    public ChatMessage sendMessage(ChatRequest request) throws DonatikovException {
        validateRequest(request);
        String key = requireApiKey();
        String payload = buildChatPayload(request, false);

        HttpRequest httpRequest = basePostRequest(CHAT_COMPLETIONS_URL, key, payload);
        HttpResponse<String> response = executeStringRequest(httpRequest);
        if (response.statusCode() != 200) {
            throw mapHttpError(response.statusCode(), response.body(), response.headers().firstValue("Retry-After").orElse(null));
        }

        return parseCompletionResponse(response.body());
    }

    @Override
    public void streamMessage(ChatRequest request, StreamListener listener) throws DonatikovException {
        validateRequest(request);
        validateStreamListener(listener);
        String key = requireApiKey();
        String payload = buildChatPayload(request, true);

        HttpRequest httpRequest = basePostRequest(CHAT_COMPLETIONS_URL, key, payload);
        HttpResponse<Stream<String>> response = executeStreamRequest(httpRequest);
        try (Stream<String> lines = response.body()) {
            if (response.statusCode() != 200) {
                String errorBody = lines.limit(50).reduce("", (a, b) -> a + "\n" + b);
                throw mapHttpError(
                        response.statusCode(),
                        errorBody,
                        response.headers().firstValue("Retry-After").orElse(null)
                );
            }

            AtomicBoolean done = new AtomicBoolean(false);
            lines.forEach(line -> {
                if (done.get() || line == null || line.isBlank() || line.startsWith(":")) {
                    return;
                }
                if (!line.startsWith("data:")) {
                    return;
                }
                String data = line.substring("data:".length()).trim();
                if ("[DONE]".equals(data)) {
                    done.set(true);
                    return;
                }
                String delta = extractDeltaContent(data);
                if (delta != null && !delta.isEmpty()) {
                    listener.onToken(delta);
                }
            });
        }
    }

    @Override
    public List<ModelInfo> fetchModels() throws DonatikovException {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(MODELS_URL))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("HTTP-Referer", HTTP_REFERER)
                .header("X-OpenRouter-Title", APP_TITLE)
                .GET();
        if (!apiKey.isBlank()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }

        HttpResponse<String> response = executeStringRequest(builder.build());
        if (response.statusCode() != 200) {
            throw mapHttpError(response.statusCode(), response.body(), response.headers().firstValue("Retry-After").orElse(null));
        }
        return parseModelsResponse(response.body());
    }

    @Override
    public boolean validateKey(String keyToValidate) throws DonatikovException {
        if (keyToValidate == null || keyToValidate.isBlank()) {
            return false;
        }
        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(KEY_URL))
                .timeout(REQUEST_TIMEOUT)
                .header("Authorization", "Bearer " + keyToValidate.trim())
                .header("HTTP-Referer", HTTP_REFERER)
                .header("X-OpenRouter-Title", APP_TITLE)
                .GET()
                .build();

        HttpResponse<String> response = executeStringRequest(httpRequest);
        if (response.statusCode() == 200) {
            return true;
        }
        if (response.statusCode() == 401 || response.statusCode() == 403) {
            return false;
        }
        throw mapHttpError(response.statusCode(), response.body(), response.headers().firstValue("Retry-After").orElse(null));
    }

    private String requireApiKey() throws ApiAuthException {
        if (apiKey.isBlank()) {
            throw new ApiAuthException("OpenRouter API key is missing. Please add your key in Settings.");
        }
        return apiKey;
    }

    private HttpRequest basePostRequest(String url, String key, String jsonBody) {
        return HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Authorization", "Bearer " + key)
                .header("Content-Type", "application/json")
                .header("HTTP-Referer", HTTP_REFERER)
                .header("X-OpenRouter-Title", APP_TITLE)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();
    }

    private HttpResponse<String> executeStringRequest(HttpRequest request) throws DonatikovException {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException e) {
            throw new ApiTimeoutException("OpenRouter request timed out.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DonatikovException("OpenRouter request was interrupted.", e);
        } catch (IOException e) {
            throw new DonatikovException("Network error while communicating with OpenRouter: " + e.getMessage(), e);
        }
    }

    private HttpResponse<Stream<String>> executeStreamRequest(HttpRequest request) throws DonatikovException {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofLines());
        } catch (HttpTimeoutException e) {
            throw new ApiTimeoutException("OpenRouter streaming request timed out.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DonatikovException("OpenRouter streaming request was interrupted.", e);
        } catch (IOException e) {
            throw new DonatikovException("Network error while streaming from OpenRouter: " + e.getMessage(), e);
        }
    }

    private String buildChatPayload(ChatRequest request, boolean stream) {
        JsonObject root = new JsonObject();
        root.addProperty("model", request.getModel());
        root.addProperty("temperature", request.getTemperature());
        root.addProperty("stream", stream);
        if (request.getMaxTokens() > 0) {
            root.addProperty("max_tokens", request.getMaxTokens());
        }
        if (request.isWebSearch()) {
            JsonArray plugins = new JsonArray();
            JsonObject webPlugin = new JsonObject();
            webPlugin.addProperty("id", "web");
            plugins.add(webPlugin);
            root.add("plugins", plugins);
        }

        JsonArray messagesArray = new JsonArray();
        if (request.getSystemPrompt() != null && !request.getSystemPrompt().isBlank()) {
            JsonObject sysObj = new JsonObject();
            sysObj.addProperty("role", "system");
            sysObj.addProperty("content", request.getSystemPrompt());
            messagesArray.add(sysObj);
        }
        for (ChatMessage msg : request.getMessages()) {
            JsonObject msgObj = new JsonObject();
            msgObj.addProperty("role", msg.getRole());
            msgObj.addProperty("content", msg.getContent());
            messagesArray.add(msgObj);
        }
        root.add("messages", messagesArray);
        return gson.toJson(root);
    }

    private ChatMessage parseCompletionResponse(String body) throws DonatikovException {
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonArray choices = root.getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) {
                throw new DonatikovException("OpenRouter returned an empty choices array.");
            }
            JsonObject firstChoice = choices.get(0).getAsJsonObject();
            JsonObject messageObj = firstChoice.getAsJsonObject("message");
            if (messageObj == null || !messageObj.has("content") || messageObj.get("content").isJsonNull()) {
                throw new DonatikovException("OpenRouter response did not include assistant message content.");
            }

            String content = messageObj.get("content").getAsString();
            String role = messageObj.has("role") && !messageObj.get("role").isJsonNull()
                    ? messageObj.get("role").getAsString()
                    : "assistant";

            int totalTokens = 0;
            if (root.has("usage") && root.get("usage").isJsonObject()) {
                JsonObject usage = root.getAsJsonObject("usage");
                if (usage.has("total_tokens") && !usage.get("total_tokens").isJsonNull()) {
                    totalTokens = usage.get("total_tokens").getAsInt();
                }
            }

            return new ChatMessage(0, 0, role, content, totalTokens, LocalDateTime.now());
        } catch (JsonParseException | IllegalStateException e) {
            throw new DonatikovException("Failed to parse OpenRouter chat completion response.", e);
        }
    }

    private String extractDeltaContent(String jsonData) {
        try {
            JsonObject root = JsonParser.parseString(jsonData).getAsJsonObject();
            JsonArray choices = root.getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) {
                return null;
            }
            JsonObject firstChoice = choices.get(0).getAsJsonObject();
            if (!firstChoice.has("delta") || !firstChoice.get("delta").isJsonObject()) {
                return null;
            }
            JsonObject delta = firstChoice.getAsJsonObject("delta");
            if (!delta.has("content") || delta.get("content").isJsonNull()) {
                return null;
            }
            return delta.get("content").getAsString();
        } catch (JsonParseException | IllegalStateException ignored) {
            return null;
        }
    }

    private List<ModelInfo> parseModelsResponse(String body) throws DonatikovException {
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonArray data = root.getAsJsonArray("data");
            if (data == null) {
                throw new DonatikovException("OpenRouter models response missing 'data' array.");
            }
            List<ModelInfo> models = new ArrayList<>();
            for (JsonElement element : data) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject obj = element.getAsJsonObject();
                String id = getStringOrDefault(obj, "id", "");
                if (id.isBlank()) {
                    continue;
                }
                String name = getStringOrDefault(obj, "name", id);
                String description = getStringOrDefault(obj, "description", "");
                int contextLength = obj.has("context_length") && !obj.get("context_length").isJsonNull()
                        ? obj.get("context_length").getAsInt()
                        : 0;

                double promptPrice = 0.0;
                double completionPrice = 0.0;
                if (obj.has("pricing") && obj.get("pricing").isJsonObject()) {
                    JsonObject pricing = obj.getAsJsonObject("pricing");
                    promptPrice = parseDoubleSafe(getStringOrDefault(pricing, "prompt", "0"));
                    completionPrice = parseDoubleSafe(getStringOrDefault(pricing, "completion", "0"));
                }

                models.add(new ModelInfo(id, name, description, contextLength, promptPrice, completionPrice));
            }
            return models;
        } catch (JsonParseException | IllegalStateException e) {
            throw new DonatikovException("Failed to parse OpenRouter models response.", e);
        }
    }

    private DonatikovException mapHttpError(int statusCode, String body, String retryAfterHeader) {
        String apiMessage = extractApiErrorMessage(body);
        String detail = apiMessage != null && !apiMessage.isBlank()
                ? apiMessage
                : ("OpenRouter API returned HTTP " + statusCode);

        return switch (statusCode) {
            case 401 -> new ApiAuthException("Invalid OpenRouter API key (401): " + detail);
            case 402 -> new InsufficientCreditsException(
                    "Insufficient OpenRouter credits (402). Paid models and Web Search require account credits: " + detail);
            case 408 -> new ApiTimeoutException("OpenRouter request timeout (408): " + detail);
            case 429 -> new RateLimitException("Rate limit exceeded (429): " + detail, parseRetryAfter(retryAfterHeader));
            case 502, 503 -> new UpstreamProviderException("Upstream provider error (" + statusCode + "): " + detail, statusCode);
            default -> new DonatikovException("OpenRouter API error (" + statusCode + "): " + detail, statusCode);
        };
    }

    private static String extractApiErrorMessage(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(body);
            if (!parsed.isJsonObject()) {
                return null;
            }
            JsonObject root = parsed.getAsJsonObject();
            if (root.has("error") && root.get("error").isJsonObject()) {
                JsonObject errorObj = root.getAsJsonObject("error");
                return getStringOrDefault(errorObj, "message", null);
            }
            return getStringOrDefault(root, "message", null);
        } catch (JsonParseException | IllegalStateException ignored) {
            return null;
        }
    }

    private static String getStringOrDefault(JsonObject obj, String field, String fallback) {
        if (obj.has(field) && !obj.get(field).isJsonNull()) {
            return obj.get(field).getAsString();
        }
        return fallback;
    }

    private static double parseDoubleSafe(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0.0;
        }
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }

    private static long parseRetryAfter(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return 0L;
        }
        try {
            return Math.max(0L, Long.parseLong(headerValue.trim()));
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }
}
