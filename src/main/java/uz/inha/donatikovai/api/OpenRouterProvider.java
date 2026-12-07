package uz.inha.donatikovai.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import uz.inha.donatikovai.exception.ApiException;
import uz.inha.donatikovai.exception.DonatikovException;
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
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Live {@link LlmProvider} implementation backed by the OpenRouter REST and SSE APIs.
 */
public class OpenRouterProvider implements LlmProvider {

    private static final String CHAT_COMPLETIONS_URL = "https://openrouter.ai/api/v1/chat/completions";
    private static final String MODELS_URL = "https://openrouter.ai/api/v1/models";

    private static final String HTTP_REFERER = "https://github.com/a23r/java_project";
    private static final String APP_TITLE = "DonatikovAI";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

    private final HttpClient httpClient;
    private final String apiKey;

    public OpenRouterProvider(String apiKey) {
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.httpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
    }

    @Override
    public void streamMessage(ChatRequest request, StreamListener listener) throws DonatikovException {
        if (request == null || listener == null) {
            throw new ApiException("ChatRequest and StreamListener must not be null.");
        }
        if (apiKey.isBlank()) {
            throw new ApiException(
                    "Authentication Failed (HTTP 401)",
                    "OpenRouter API key is missing. Open Settings to enter your BYOK API key.");
        }

        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(CHAT_COMPLETIONS_URL))
                .timeout(REQUEST_TIMEOUT)
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .header("HTTP-Referer", HTTP_REFERER)
                .header("X-OpenRouter-Title", APP_TITLE)
                .POST(HttpRequest.BodyPublishers.ofString(buildChatPayload(request)))
                .build();

        HttpResponse<Stream<String>> response = executeRequest(httpRequest, HttpResponse.BodyHandlers.ofLines());
        try (Stream<String> lines = response.body()) {
            if (response.statusCode() != 200) {
                String errorBody = lines.limit(50).collect(Collectors.joining("\n"));
                throw mapHttpError(response.statusCode(), errorBody);
            }

            Iterator<String> iterator = lines.iterator();
            while (iterator.hasNext()) {
                String line = iterator.next();
                if (line == null || !line.startsWith("data:")) {
                    continue;
                }
                String data = line.substring("data:".length()).trim();
                if ("[DONE]".equals(data)) {
                    break;
                }
                String delta = extractDeltaContent(data);
                if (delta != null && !delta.isEmpty()) {
                    listener.onToken(delta);
                }
            }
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

        HttpResponse<String> response = executeRequest(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw mapHttpError(response.statusCode(), response.body());
        }
        return parseModelsResponse(response.body());
    }

    private <T> HttpResponse<T> executeRequest(
            HttpRequest request,
            HttpResponse.BodyHandler<T> bodyHandler) throws ApiException {
        try {
            return httpClient.send(request, bodyHandler);
        } catch (HttpTimeoutException e) {
            throw new ApiException("Request Timed Out (HTTP 408)", "OpenRouter request timed out.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException("OpenRouter request was interrupted.", e);
        } catch (IOException e) {
            throw new ApiException("Network error while communicating with OpenRouter: " + e.getMessage(), e);
        }
    }

    private static String buildChatPayload(ChatRequest request) {
        JsonObject root = new JsonObject();
        root.addProperty("model", request.getModel());
        root.addProperty("temperature", request.getTemperature());
        root.addProperty("stream", true);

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
        return root.toString();
    }

    private static String extractDeltaContent(String jsonData) {
        try {
            JsonArray choices = JsonParser.parseString(jsonData).getAsJsonObject().getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) {
                return null;
            }
            JsonObject firstChoice = choices.get(0).getAsJsonObject();
            if (!firstChoice.has("delta") || !firstChoice.get("delta").isJsonObject()) {
                return null;
            }
            return getString(firstChoice.getAsJsonObject("delta"), "content", null);
        } catch (JsonParseException | IllegalStateException ignored) {
            return null;
        }
    }

    private static List<ModelInfo> parseModelsResponse(String body) throws ApiException {
        try {
            JsonArray data = JsonParser.parseString(body).getAsJsonObject().getAsJsonArray("data");
            if (data == null) {
                throw new ApiException("OpenRouter models response missing 'data' array.");
            }
            List<ModelInfo> models = new ArrayList<>();
            for (JsonElement element : data) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject obj = element.getAsJsonObject();
                String id = getString(obj, "id", "");
                if (!id.isBlank()) {
                    models.add(new ModelInfo(id, getString(obj, "name", id)));
                }
            }
            return models;
        } catch (JsonParseException | IllegalStateException e) {
            throw new ApiException("Failed to parse OpenRouter models response.", e);
        }
    }

    private static ApiException mapHttpError(int statusCode, String body) {
        String apiMessage = extractApiErrorMessage(body);
        String detail = (apiMessage != null && !apiMessage.isBlank())
                ? apiMessage
                : ("OpenRouter API returned HTTP " + statusCode);

        String title = switch (statusCode) {
            case 401 -> "Authentication Failed (HTTP 401)";
            case 402 -> "Insufficient Credits (HTTP 402)";
            case 408 -> "Request Timed Out (HTTP 408)";
            case 429 -> "Rate Limit Exceeded (HTTP 429)";
            case 502, 503 -> "Upstream Provider Unavailable (HTTP " + statusCode + ")";
            default -> "OpenRouter API Error (HTTP " + statusCode + ")";
        };
        return new ApiException(title, detail);
    }

    private static String extractApiErrorMessage(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            if (root.has("error") && root.get("error").isJsonObject()) {
                return getString(root.getAsJsonObject("error"), "message", null);
            }
            return getString(root, "message", null);
        } catch (JsonParseException | IllegalStateException ignored) {
            return null;
        }
    }

    private static String getString(JsonObject obj, String field, String fallback) {
        return (obj.has(field) && !obj.get(field).isJsonNull()) ? obj.get(field).getAsString() : fallback;
    }
}
