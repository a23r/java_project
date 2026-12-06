package uz.inha.donatikovai.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import uz.inha.donatikovai.model.AppConfig;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatSession;
import uz.inha.donatikovai.model.ModelInfo;
import uz.inha.donatikovai.ui.SettingsDialog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for Role 4 components: {@link ConfigService}, {@link MarkdownExporter},
 * {@link ChatAnalyticsService}, and {@link SettingsDialog} temperature validation.
 */
class Role4SettingsExportTest {

    @Test
    void configServiceReturnsDefaultsWhenFileIsMissing(@TempDir Path tempDir) {
        ConfigService service = new ConfigService(tempDir.resolve("nested/config.properties"));
        AppConfig loaded = service.load();

        assertEquals("", loaded.getApiKey());
        assertEquals(AppConfig.DEFAULT_MODEL, loaded.getDefaultModel());
        assertEquals(AppConfig.DEFAULT_TEMPERATURE, loaded.getTemperature(), 0.0001);
        assertEquals(AppConfig.DEFAULT_SYSTEM_PROMPT, loaded.getSystemPrompt());
        assertFalse(loaded.isWebSearchEnabled());
    }

    @Test
    void configServicePersistsSettingsAndPreservesExistingDbProperties(@TempDir Path tempDir) throws IOException {
        Path configFile = tempDir.resolve("sub/config.properties");
        Files.createDirectories(configFile.getParent());
        Files.writeString(configFile, """
                db.url=jdbc:mysql://localhost:3306/custom_db
                db.user=custom_user
                db.password=secret_pw
                """, StandardCharsets.UTF_8);

        ConfigService service = new ConfigService(configFile);
        AppConfig updated = new AppConfig();
        updated.setApiKey("sk-or-v1-test-key");
        updated.setDefaultModel("meta-llama/llama-3.3-70b-instruct:free");
        updated.setTemperature(1.25);
        updated.setSystemPrompt("Be concise.\nAlways cite Java 21 APIs.");

        service.save(updated);

        AppConfig reloaded = service.load();
        assertEquals("sk-or-v1-test-key", reloaded.getApiKey());
        assertEquals("meta-llama/llama-3.3-70b-instruct:free", reloaded.getDefaultModel());
        assertEquals(1.25, reloaded.getTemperature(), 0.001);
        assertEquals("Be concise.\nAlways cite Java 21 APIs.", reloaded.getSystemPrompt());
        assertEquals("jdbc:mysql://localhost:3306/custom_db", reloaded.getDbUrl());
        assertEquals("custom_user", reloaded.getDbUser());
        assertEquals("secret_pw", reloaded.getDbPassword());
    }

    @Test
    void configServiceHandlesInvalidTemperatureGracefully(@TempDir Path tempDir) throws IOException {
        Path configFile = tempDir.resolve("config.properties");
        Files.writeString(configFile, "openrouter.temperature=not-a-number\n", StandardCharsets.UTF_8);

        ConfigService service = new ConfigService(configFile);
        assertEquals(AppConfig.DEFAULT_TEMPERATURE, service.load().getTemperature(), 0.0001);

        AppConfig invalid = new AppConfig();
        invalid.setTemperature(2.5);
        assertThrows(IllegalArgumentException.class, () -> service.save(invalid));
    }

    @Test
    void configServiceRoundTripsWebSearchProperty(@TempDir Path tempDir) throws IOException {
        Path configFile = tempDir.resolve("config.properties");
        ConfigService service = new ConfigService(configFile);

        AppConfig enabledConfig = new AppConfig();
        enabledConfig.setWebSearchEnabled(true);
        service.save(enabledConfig);

        String savedText = Files.readString(configFile, StandardCharsets.UTF_8);
        assertTrue(savedText.contains(ConfigService.KEY_WEB_SEARCH + "=true"));
        assertTrue(service.load().isWebSearchEnabled());

        enabledConfig.setWebSearchEnabled(false);
        service.save(enabledConfig);
        assertFalse(service.load().isWebSearchEnabled());

        Files.writeString(configFile, ConfigService.KEY_WEB_SEARCH + "=not-a-bool\n", StandardCharsets.UTF_8);
        assertFalse(service.load().isWebSearchEnabled());
    }

    @Test
    void markdownExporterWritesFormattedConversation(@TempDir Path tempDir) throws IOException {
        ChatExporter exporter = new MarkdownExporter();
        ChatSession session = new ChatSession(
                1,
                "JavaFX Architecture",
                "openrouter/free",
                "Answer concisely.",
                0.7,
                LocalDateTime.of(2026, 11, 30, 18, 0)
        );
        List<ChatMessage> messages = List.of(
                new ChatMessage(1, 1, "user", "How does Platform.runLater work?", 12, LocalDateTime.of(2026, 11, 30, 18, 1)),
                new ChatMessage(2, 1, "assistant", "It schedules a Runnable on the JavaFX Application Thread.", 24, LocalDateTime.of(2026, 11, 30, 18, 2))
        );

        Path outFile = tempDir.resolve("exports/chat.md");
        exporter.export(session, messages, outFile);

        assertTrue(Files.isRegularFile(outFile));
        String content = Files.readString(outFile, StandardCharsets.UTF_8);
        assertTrue(content.contains("# JavaFX Architecture"));
        assertTrue(content.contains("`openrouter/free`"));
        assertTrue(content.contains("> **System Prompt:** Answer concisely."));
        assertTrue(content.contains("### You"));
        assertTrue(content.contains("### Assistant"));
        assertTrue(content.contains("24 tokens"));
    }

    @Test
    void chatAnalyticsServiceComputesStreamsSearchFilterAndMetrics() {
        ChatAnalyticsService analytics = new ChatAnalyticsService();

        List<ChatMessage> messages = List.of(
                new ChatMessage(1, 1, "user", "Explain Java Streams filter and map", 10, LocalDateTime.now()),
                new ChatMessage(2, 1, "assistant", "Streams process collections declaratively.", 25, LocalDateTime.now()),
                new ChatMessage(3, 1, "user", "Show a Collectors.groupingBy example", 15, LocalDateTime.now())
        );

        List<ChatMessage> matches = analytics.searchMessages(messages, "STREAMS");
        assertEquals(2, matches.size());

        assertEquals(3, analytics.countTotalMessages(messages));
        assertEquals(50, analytics.countTotalTokens(messages));

        Map<String, Long> byRole = analytics.countMessagesByRole(messages);
        assertEquals(2L, byRole.get("user"));
        assertEquals(1L, byRole.get("assistant"));

        ChatAnalyticsService.ConversationMetrics metrics = analytics.computeMetrics(messages);
        assertEquals(3, metrics.totalMessages());
        assertEquals(50, metrics.totalTokens());

        List<ModelInfo> models = List.of(
                new ModelInfo("openai/gpt-4o-mini", "OpenAI: GPT-4o Mini", "", 128000, 0.0001, 0.0002),
                new ModelInfo("meta-llama/llama-3.3-70b-instruct:free", "Meta: Llama 3.3 70B"),
                new ModelInfo("google/gemma-3-27b-it:free", "Google: Gemma 3 27B"),
                new ModelInfo("openrouter/free", "OpenRouter Free Router")
        );

        List<ModelInfo> freeSorted = analytics.filterFreeModels(models);
        assertEquals(3, freeSorted.size());
        assertEquals("Google: Gemma 3 27B", freeSorted.get(0).getName());
        assertEquals("Meta: Llama 3.3 70B", freeSorted.get(1).getName());
        assertEquals("OpenRouter Free Router", freeSorted.get(2).getName());
        assertFalse(freeSorted.stream().anyMatch(m -> m.getId().equals("openai/gpt-4o-mini")));
    }

    @Test
    void settingsDialogTemperatureValidationHandlesValidAndInvalidInputs() {
        assertEquals(0.0, SettingsDialog.parseAndValidateTemperature("0.0"), 0.0001);
        assertEquals(0.7, SettingsDialog.parseAndValidateTemperature(" 0.7 "), 0.0001);
        assertEquals(2.0, SettingsDialog.parseAndValidateTemperature("2.0"), 0.0001);

        assertThrows(NumberFormatException.class, () -> SettingsDialog.parseAndValidateTemperature(""));
        assertThrows(NumberFormatException.class, () -> SettingsDialog.parseAndValidateTemperature("abc"));
        assertThrows(IllegalArgumentException.class, () -> SettingsDialog.parseAndValidateTemperature("-0.1"));
        assertThrows(IllegalArgumentException.class, () -> SettingsDialog.parseAndValidateTemperature("2.01"));
        assertThrows(IllegalArgumentException.class, () -> SettingsDialog.parseAndValidateTemperature("NaN"));
    }
}
