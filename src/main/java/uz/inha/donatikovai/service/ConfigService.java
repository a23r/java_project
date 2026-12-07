package uz.inha.donatikovai.service;

import uz.inha.donatikovai.model.AppConfig;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Properties;

/**
 * Loads and persists local application configuration ({@code config.properties})
 * using {@link Files} and {@link Properties}.
 */
public class ConfigService {

    public static final Path DEFAULT_CONFIG_PATH = Path.of("config.properties");

    private static final String KEY_API_KEY = "openrouter.api.key";
    private static final String KEY_DEFAULT_MODEL = "openrouter.default.model";
    private static final String KEY_TEMPERATURE = "openrouter.temperature";
    private static final String KEY_SYSTEM_PROMPT = "openrouter.system.prompt";
    private static final String KEY_DB_URL = "db.url";
    private static final String KEY_DB_USER = "db.user";
    private static final String KEY_DB_PASSWORD = "db.password";

    private final Path configPath;

    public ConfigService() {
        this(DEFAULT_CONFIG_PATH);
    }

    public ConfigService(Path configPath) {
        this.configPath = Objects.requireNonNull(configPath, "Config path must not be null");
    }

    public Path getConfigPath() {
        return configPath;
    }

    public AppConfig load() {
        AppConfig config = new AppConfig();
        if (!Files.isRegularFile(configPath)) {
            return config;
        }

        Properties props = new Properties();
        try (BufferedReader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
            props.load(reader);
        } catch (IOException e) {
            System.err.println("Warning: could not read config from " + configPath + ": " + e.getMessage());
            return config;
        }

        config.setApiKey(props.getProperty(KEY_API_KEY, ""));
        config.setDefaultModel(props.getProperty(KEY_DEFAULT_MODEL, AppConfig.DEFAULT_MODEL));
        config.setSystemPrompt(props.getProperty(KEY_SYSTEM_PROMPT, AppConfig.DEFAULT_SYSTEM_PROMPT));
        config.setTemperature(parseTemperature(props.getProperty(KEY_TEMPERATURE)));
        config.setDbUrl(props.getProperty(KEY_DB_URL, AppConfig.DEFAULT_DB_URL));
        config.setDbUser(props.getProperty(KEY_DB_USER, AppConfig.DEFAULT_DB_USER));
        config.setDbPassword(props.getProperty(KEY_DB_PASSWORD, ""));
        return config;
    }

    public void save(AppConfig config) throws IOException {
        Objects.requireNonNull(config, "AppConfig must not be null");
        double temperature = config.getTemperature();
        if (Double.isNaN(temperature)
                || temperature < AppConfig.MIN_TEMPERATURE
                || temperature > AppConfig.MAX_TEMPERATURE) {
            throw new IllegalArgumentException("Temperature must be between 0.0 and 2.0, got: " + temperature);
        }

        Path parent = configPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        Properties props = new Properties();
        props.setProperty(KEY_API_KEY, config.getApiKey());
        props.setProperty(KEY_DEFAULT_MODEL, config.getDefaultModel());
        props.setProperty(KEY_TEMPERATURE, String.format(Locale.US, "%.2f", temperature));
        props.setProperty(KEY_SYSTEM_PROMPT, config.getSystemPrompt());
        props.setProperty(KEY_DB_URL, config.getDbUrl());
        props.setProperty(KEY_DB_USER, config.getDbUser());
        props.setProperty(KEY_DB_PASSWORD, config.getDbPassword());

        try (BufferedWriter writer = Files.newBufferedWriter(configPath, StandardCharsets.UTF_8)) {
            props.store(writer, "DonatikovAI Local Configuration (BYOK - DO NOT COMMIT)");
        }
    }

    private static double parseTemperature(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return AppConfig.DEFAULT_TEMPERATURE;
        }
        try {
            double parsed = Double.parseDouble(rawValue.trim());
            if (Double.isNaN(parsed)
                    || parsed < AppConfig.MIN_TEMPERATURE
                    || parsed > AppConfig.MAX_TEMPERATURE) {
                return AppConfig.DEFAULT_TEMPERATURE;
            }
            return parsed;
        } catch (NumberFormatException e) {
            return AppConfig.DEFAULT_TEMPERATURE;
        }
    }
}
