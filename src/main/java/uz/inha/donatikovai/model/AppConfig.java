package uz.inha.donatikovai.model;

/**
 * Local application configuration for OpenRouter BYOK credentials, model defaults, and MySQL.
 */
public class AppConfig {

    public static final String DEFAULT_MODEL = "openrouter/free";
    /** Пустой системный промпт по умолчанию: пользователь задаёт его в Settings только при необходимости. */
    public static final String DEFAULT_SYSTEM_PROMPT = "";
    public static final double DEFAULT_TEMPERATURE = 0.7;
    public static final String DEFAULT_DB_URL =
            "jdbc:mysql://localhost:3306/donatikovai_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    public static final String DEFAULT_DB_USER = "root";

    private String apiKey;
    private String defaultModel;
    private String systemPrompt;
    private double temperature;
    private String dbUrl;
    private String dbUser;
    private String dbPassword;

    /**
     * Creates an {@link AppConfig} populated with safe default values.
     */
    public AppConfig() {
        this.apiKey = "";
        this.defaultModel = DEFAULT_MODEL;
        this.systemPrompt = DEFAULT_SYSTEM_PROMPT;
        this.temperature = DEFAULT_TEMPERATURE;
        this.dbUrl = DEFAULT_DB_URL;
        this.dbUser = DEFAULT_DB_USER;
        this.dbPassword = "";
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey != null ? apiKey.trim() : "";
    }

    public String getDefaultModel() {
        return defaultModel;
    }

    public void setDefaultModel(String defaultModel) {
        this.defaultModel = (defaultModel != null && !defaultModel.isBlank())
                ? defaultModel.trim()
                : DEFAULT_MODEL;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public void setSystemPrompt(String systemPrompt) {
        this.systemPrompt = systemPrompt != null ? systemPrompt : "";
    }

    public double getTemperature() {
        return temperature;
    }

    public void setTemperature(double temperature) {
        this.temperature = temperature;
    }

    public String getDbUrl() {
        return dbUrl;
    }

    public void setDbUrl(String dbUrl) {
        this.dbUrl = (dbUrl != null && !dbUrl.isBlank()) ? dbUrl.trim() : DEFAULT_DB_URL;
    }

    public String getDbUser() {
        return dbUser;
    }

    public void setDbUser(String dbUser) {
        this.dbUser = (dbUser != null && !dbUser.isBlank()) ? dbUser.trim() : DEFAULT_DB_USER;
    }

    public String getDbPassword() {
        return dbPassword;
    }

    public void setDbPassword(String dbPassword) {
        this.dbPassword = dbPassword != null ? dbPassword : "";
    }

    @Override
    public String toString() {
        return "AppConfig{"
                + "apiKey='" + maskSecret(apiKey) + '\''
                + ", defaultModel='" + defaultModel + '\''
                + ", temperature=" + temperature
                + ", dbUrl='" + dbUrl + '\''
                + ", dbUser='" + dbUser + '\''
                + ", dbPassword='" + maskSecret(dbPassword) + '\''
                + '}';
    }

    private static String maskSecret(String secret) {
        return (secret == null || secret.isBlank()) ? "<empty>" : "****";
    }
}
