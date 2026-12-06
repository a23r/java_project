package uz.inha.donatikovai.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import uz.inha.donatikovai.exception.InsufficientCreditsException;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatRequest;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import java.io.ByteArrayOutputStream;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests verifying {@link OpenRouterProvider} Web Search payload generation
 * for both streaming and non-streaming requests, plus HTTP 402 error messaging.
 */
class OpenRouterProviderWebSearchTest {

    private static final String SAMPLE_COMPLETION_JSON = """
            {
              "choices": [
                {
                  "message": {
                    "role": "assistant",
                    "content": "Hello from OpenRouter"
                  }
                }
              ],
              "usage": {
                "total_tokens": 12
              }
            }
            """;

    private static final List<String> SAMPLE_SSE_LINES = List.of(
            "data: {\"choices\":[{\"delta\":{\"content\":\"Hello \"}}]}",
            "data: {\"choices\":[{\"delta\":{\"content\":\"web\"}}]}",
            "data: [DONE]"
    );

    @Test
    void sendMessageOmitsPluginsWhenWebSearchDisabled() throws Exception {
        CapturingHttpClient client = CapturingHttpClient.returningString(200, SAMPLE_COMPLETION_JSON);
        OpenRouterProvider provider = new OpenRouterProvider("sk-or-v1-test", client);

        ChatRequest request = ChatRequest.builder()
                .model("openrouter/free")
                .addMessage("user", "Hello")
                .build();

        assertFalse(request.isWebSearch(), "ChatRequest.webSearch must default to false");
        ChatMessage reply = provider.sendMessage(request);
        assertEquals("Hello from OpenRouter", reply.getContent());

        JsonObject payload = JsonParser.parseString(client.getCapturedBody()).getAsJsonObject();
        assertFalse(payload.get("stream").getAsBoolean());
        assertFalse(payload.has("plugins"), "Payload must omit 'plugins' when webSearch=false");
    }

    @Test
    void sendMessageIncludesWebPluginWhenWebSearchEnabled() throws Exception {
        CapturingHttpClient client = CapturingHttpClient.returningString(200, SAMPLE_COMPLETION_JSON);
        OpenRouterProvider provider = new OpenRouterProvider("sk-or-v1-test", client);

        ChatRequest request = ChatRequest.builder()
                .model("openrouter/free")
                .addMessage("user", "Latest Java release?")
                .webSearch(true)
                .build();

        assertTrue(request.isWebSearch());
        provider.sendMessage(request);

        JsonObject payload = JsonParser.parseString(client.getCapturedBody()).getAsJsonObject();
        assertFalse(payload.get("stream").getAsBoolean());
        assertWebPluginPresent(payload);
    }

    @Test
    void streamMessageOmitsPluginsWhenWebSearchDisabled() throws Exception {
        CapturingHttpClient client = CapturingHttpClient.returningStream(200, SAMPLE_SSE_LINES);
        OpenRouterProvider provider = new OpenRouterProvider("sk-or-v1-test", client);

        ChatRequest request = ChatRequest.builder()
                .model("openrouter/free")
                .addMessage("user", "Stream without web search")
                .stream(true)
                .webSearch(false)
                .build();

        StringBuilder received = new StringBuilder();
        provider.streamMessage(request, received::append);
        assertEquals("Hello web", received.toString());

        JsonObject payload = JsonParser.parseString(client.getCapturedBody()).getAsJsonObject();
        assertTrue(payload.get("stream").getAsBoolean());
        assertFalse(payload.has("plugins"), "Streaming payload must omit 'plugins' when webSearch=false");
    }

    @Test
    void streamMessageIncludesWebPluginWhenWebSearchEnabled() throws Exception {
        CapturingHttpClient client = CapturingHttpClient.returningStream(200, SAMPLE_SSE_LINES);
        OpenRouterProvider provider = new OpenRouterProvider("sk-or-v1-test", client);

        ChatRequest request = ChatRequest.builder()
                .model("openrouter/free")
                .addMessage("user", "Stream with web search")
                .stream(true)
                .webSearch(true)
                .build();

        List<String> tokens = new ArrayList<>();
        provider.streamMessage(request, tokens::add);
        assertEquals(List.of("Hello ", "web"), tokens);

        JsonObject payload = JsonParser.parseString(client.getCapturedBody()).getAsJsonObject();
        assertTrue(payload.get("stream").getAsBoolean());
        assertWebPluginPresent(payload);
    }

    @Test
    void http402ThrowsInsufficientCreditsExceptionWithClearMessage() {
        String errorBody = "{\"error\":{\"message\":\"Insufficient credits for web plugin\"}}";
        CapturingHttpClient client = CapturingHttpClient.returningString(402, errorBody);
        OpenRouterProvider provider = new OpenRouterProvider("sk-or-v1-test", client);

        ChatRequest request = ChatRequest.builder()
                .model("openrouter/free")
                .addMessage("user", "Search news")
                .webSearch(true)
                .build();

        InsufficientCreditsException ex = assertThrows(
                InsufficientCreditsException.class,
                () -> provider.sendMessage(request)
        );
        assertEquals(402, ex.getStatusCode());
        assertTrue(ex.getMessage().contains("credits"), "402 message should mention credits");
        assertTrue(ex.getMessage().contains("Web Search"), "402 message should mention Web Search");
        assertTrue(ex.getMessage().contains("Insufficient credits for web plugin"));
    }

    private static void assertWebPluginPresent(JsonObject payload) {
        assertTrue(payload.has("plugins"), "Payload must include 'plugins' when webSearch=true");
        JsonArray plugins = payload.getAsJsonArray("plugins");
        assertNotNull(plugins);
        assertEquals(1, plugins.size());
        JsonObject pluginObj = plugins.get(0).getAsJsonObject();
        assertEquals("web", pluginObj.get("id").getAsString());
    }

    /**
     * Minimal in-memory {@link HttpClient} stub capturing request bodies without network I/O.
     */
    private static final class CapturingHttpClient extends HttpClient {

        private final int statusCode;
        private final Object responseBody;
        private String capturedBody;

        private CapturingHttpClient(int statusCode, Object responseBody) {
            this.statusCode = statusCode;
            this.responseBody = responseBody;
        }

        static CapturingHttpClient returningString(int statusCode, String body) {
            return new CapturingHttpClient(statusCode, body);
        }

        static CapturingHttpClient returningStream(int statusCode, List<String> lines) {
            return new CapturingHttpClient(statusCode, lines);
        }

        String getCapturedBody() {
            return capturedBody;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            this.capturedBody = readRequestBody(request);
            T body = (responseBody instanceof List<?> list)
                    ? (T) list.stream().map(String::valueOf)
                    : (T) responseBody;
            return new StubHttpResponse<>(statusCode, request, body);
        }

        private static String readRequestBody(HttpRequest request) {
            Optional<HttpRequest.BodyPublisher> publisherOpt = request.bodyPublisher();
            if (publisherOpt.isEmpty()) {
                return "";
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            CountDownLatch latch = new CountDownLatch(1);
            publisherOpt.get().subscribe(new Flow.Subscriber<>() {
                @Override
                public void onSubscribe(Flow.Subscription subscription) {
                    subscription.request(Long.MAX_VALUE);
                }

                @Override
                public void onNext(ByteBuffer item) {
                    byte[] bytes = new byte[item.remaining()];
                    item.get(bytes);
                    out.write(bytes, 0, bytes.length);
                }

                @Override
                public void onError(Throwable throwable) {
                    latch.countDown();
                }

                @Override
                public void onComplete() {
                    latch.countDown();
                }
            });
            try {
                latch.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return out.toString(StandardCharsets.UTF_8);
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request,
                HttpResponse.BodyHandler<T> responseBodyHandler,
                HttpResponse.PushPromiseHandler<T> pushPromiseHandler) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CookieHandler> cookieHandler() {
            return Optional.empty();
        }

        @Override
        public Optional<Duration> connectTimeout() {
            return Optional.empty();
        }

        @Override
        public Redirect followRedirects() {
            return Redirect.NEVER;
        }

        @Override
        public Optional<ProxySelector> proxy() {
            return Optional.empty();
        }

        @Override
        public SSLContext sslContext() {
            return null;
        }

        @Override
        public SSLParameters sslParameters() {
            return new SSLParameters();
        }

        @Override
        public Optional<Authenticator> authenticator() {
            return Optional.empty();
        }

        @Override
        public Version version() {
            return Version.HTTP_1_1;
        }

        @Override
        public Optional<Executor> executor() {
            return Optional.empty();
        }
    }

    private record StubHttpResponse<T>(int statusCode, HttpRequest request, T body) implements HttpResponse<T> {

        @Override
        public Optional<HttpResponse<T>> previousResponse() {
            return Optional.empty();
        }

        @Override
        public HttpHeaders headers() {
            return HttpHeaders.of(Map.of(), (k, v) -> true);
        }

        @Override
        public Optional<SSLSession> sslSession() {
            return Optional.empty();
        }

        @Override
        public URI uri() {
            return request.uri();
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_1_1;
        }
    }
}
