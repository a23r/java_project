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
 * using {@link java.nio.file.Files} and {@link Properties}.
 */
public class ConfigService {

    public static final Path DEFAULT_CONFIG_PATH = Path.of("config.properties");
    public static final double MIN_TEMPERATURE = 0.0;
    public static final double MAX_TEMPERATURE = 2.0;

    public static final String KEY_API_KEY = "openrouter.api.key";
    public static final String KEY_DEFAULT_MODEL = "openrouter.default.model";
    public static final String KEY_TEMPERATURE = "openrouter.temperature";
    public static final String KEY_SYSTEM_PROMPT = "openrouter.system.prompt";
    public static final String KEY_WEB_SEARCH = "openrouter.web.search";
    public static final String KEY_DB_URL = "db.url";
    public static final String KEY_DB_USER = "db.user";
    public static final String KEY_DB_PASSWORD = "db.password";

    private final Path configPath;

    /**
     * Creates a {@link ConfigService} targeting {@code config.properties} in the working directory.
     */
    public ConfigService() {
        this(DEFAULT_CONFIG_PATH);
    }

    /**
     * Creates a {@link ConfigService} targeting a specific properties file path.
     *
     * @param configPath path to the {@code .properties} file
     */
    public ConfigService(Path configPath) {
        this.configPath = Objects.requireNonNull(configPath, "Config path must not be null");
    }

    /**
     * Returns the path managed by this service.
     *
     * @return configuration file path
     */
    public Path getConfigPath() {
        return configPath;
    }

    /**
     * Loads {@link AppConfig} from disk, falling back to safe defaults when the file
     * or individual keys are missing or malformed.
     *
     * @return populated {@link AppConfig}
     */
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

        if (props.containsKey(KEY_API_KEY)) {
            config.setApiKey(props.getProperty(KEY_API_KEY));
        }
        if (props.containsKey(KEY_DEFAULT_MODEL)) {
            config.setDefaultModel(props.getProperty(KEY_DEFAULT_MODEL));
        }
        if (props.containsKey(KEY_SYSTEM_PROMPT)) {
            config.setSystemPrompt(props.getProperty(KEY_SYSTEM_PROMPT));
        }
        config.setTemperature(parseTemperature(props.getProperty(KEY_TEMPERATURE)));
        if (props.containsKey(KEY_WEB_SEARCH)) {
            config.setWebSearchEnabled(Boolean.parseBoolean(props.getProperty(KEY_WEB_SEARCH, "false").trim()));
        }

        if (props.containsKey(KEY_DB_URL)) {
            config.setDbUrl(props.getProperty(KEY_DB_URL));
        }
        if (props.containsKey(KEY_DB_USER)) {
            config.setDbUser(props.getProperty(KEY_DB_USER));
        }
        if (props.containsKey(KEY_DB_PASSWORD)) {
            config.setDbPassword(props.getProperty(KEY_DB_PASSWORD));
        }

        return config;
    }

    /**
     * Persists the provided {@link AppConfig} to {@code config.properties}, creating parent
     * directories if needed and preserving existing non-empty database properties when unchanged.
     *
     * @param config configuration to save
     * @throws IOException              if writing to disk fails
     * @throws IllegalArgumentException if {@code temperature} is outside {@code 0.0..2.0}
     */
    public void save(AppConfig config) throws IOException {
        Objects.requireNonNull(config, "AppConfig must not be null");
        double temperature = config.getTemperature();
        if (Double.isNaN(temperature) || temperature < MIN_TEMPERATURE || temperature > MAX_TEMPERATURE) {
            throw new IllegalArgumentException(
                    "Temperature must be between 0.0 and 2.0, got: " + temperature
            );
        }

        Path parent = configPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        Properties props = new Properties();
        if (Files.isRegularFile(configPath)) {
            try (BufferedReader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
                props.load(reader);
            } catch (IOException ignored) {
                // Overwrite with fresh properties if existing file cannot be read.
            }
        }

        props.setProperty(KEY_API_KEY, config.getApiKey() != null ? config.getApiKey() : "");
        props.setProperty(KEY_DEFAULT_MODEL, config.getDefaultModel() != null ? config.getDefaultModel() : AppConfig.DEFAULT_MODEL);
        props.setProperty(KEY_TEMPERATURE, String.format(Locale.US, "%.2f", temperature));
        props.setProperty(KEY_SYSTEM_PROMPT, config.getSystemPrompt() != null ? config.getSystemPrompt() : "");
        props.setProperty(KEY_WEB_SEARCH, Boolean.toString(config.isWebSearchEnabled()));

        preserveOrUpdateDbProperty(props, KEY_DB_URL, config.getDbUrl(), AppConfig.DEFAULT_DB_URL);
        preserveOrUpdateDbProperty(props, KEY_DB_USER, config.getDbUser(), AppConfig.DEFAULT_DB_USER);
        if (!config.getDbPassword().isEmpty() || !props.containsKey(KEY_DB_PASSWORD)) {
            props.setProperty(KEY_DB_PASSWORD, config.getDbPassword());
        }

        try (BufferedWriter writer = Files.newBufferedWriter(configPath, StandardCharsets.UTF_8)) {
            props.store(writer, "DonatikovAI Local Configuration (BYOK - DO NOT COMMIT)");
        }
    }

    private static void preserveOrUpdateDbProperty(
            Properties props,
            String key,
            String configuredValue,
            String defaultValue) {
        if (!props.containsKey(key) || (configuredValue != null && !configuredValue.equals(defaultValue))) {
            props.setProperty(key, configuredValue != null ? configuredValue : defaultValue);
        }
    }

    private static double parseTemperature(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return AppConfig.DEFAULT_TEMPERATURE;
        }
        try {
            double parsed = Double.parseDouble(rawValue.trim());
            if (Double.isNaN(parsed) || parsed < MIN_TEMPERATURE || parsed > MAX_TEMPERATURE) {
                return AppConfig.DEFAULT_TEMPERATURE;
            }
            return parsed;
        } catch (NumberFormatException e) {
            return AppConfig.DEFAULT_TEMPERATURE;
        }
    }
}
