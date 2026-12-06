package uz.inha.donatikovai.model;

/**
 * Local application configuration for OpenRouter BYOK credentials, model defaults, and MySQL.
 */
public class AppConfig {

    public static final String DEFAULT_MODEL = "openrouter/free";
    /** Empty default system prompt: users can configure one in Settings when needed. */
    public static final String DEFAULT_SYSTEM_PROMPT = "";
    public static final double DEFAULT_TEMPERATURE = 0.7;
    public static final boolean DEFAULT_WEB_SEARCH = false;
    public static final String DEFAULT_DB_URL =
            "jdbc:mysql://localhost:3306/donatikovai_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    public static final String DEFAULT_DB_USER = "root";

    private String apiKey;
    private String defaultModel;
    private String systemPrompt;
    private double temperature;
    private volatile boolean webSearchEnabled;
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
        this.webSearchEnabled = DEFAULT_WEB_SEARCH;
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

    public boolean isWebSearchEnabled() {
        return webSearchEnabled;
    }

    public void setWebSearchEnabled(boolean webSearchEnabled) {
        this.webSearchEnabled = webSearchEnabled;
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
                + ", webSearchEnabled=" + webSearchEnabled
                + ", dbUrl='" + dbUrl + '\''
                + ", dbUser='" + dbUser + '\''
                + ", dbPassword='" + maskSecret(dbPassword) + '\''
                + '}';
    }

    private static String maskSecret(String secret) {
        return (secret == null || secret.isBlank()) ? "<empty>" : "****";
    }
}
