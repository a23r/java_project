package uz.inha.donatikovai.db;

import uz.inha.donatikovai.exception.DatabaseException;
import uz.inha.donatikovai.model.AppConfig;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

/**
 * Thread-safe Singleton managing JDBC connection configuration and MySQL connections.
 *
 * <p>Reads {@code db.url}, {@code db.user}, and {@code db.password} from {@link AppConfig}
 * or a local {@code config.properties} file when available, falling back to local MySQL
 * defaults.</p>
 */
public final class DatabaseManager {

    private static final String DEFAULT_URL =
            "jdbc:mysql://localhost:3306/donatikovai_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    private static final String DEFAULT_USER = "root";
    private static final String DEFAULT_PASSWORD = "";
    private static final Path DEFAULT_CONFIG_PATH = Path.of("config.properties");
    private static final int CONNECTION_VALIDATION_TIMEOUT_SECONDS = 3;

    private static volatile DatabaseManager instance;

    private String url;
    private String user;
    private String password;

    private DatabaseManager() {
        this.url = DEFAULT_URL;
        this.user = DEFAULT_USER;
        this.password = DEFAULT_PASSWORD;
        loadFromLocalPropertiesSilently(DEFAULT_CONFIG_PATH);
    }

    /**
     * Returns the single shared {@link DatabaseManager} instance (double-checked locking).
     *
     * @return the singleton {@code DatabaseManager}
     */
    public static DatabaseManager getInstance() {
        DatabaseManager current = instance;
        if (current == null) {
            synchronized (DatabaseManager.class) {
                current = instance;
                if (current == null) {
                    current = new DatabaseManager();
                    instance = current;
                }
            }
        }
        return current;
    }

    /**
     * Updates connection settings from the application's {@link AppConfig}.
     *
     * @param config application configuration; ignored if {@code null}
     */
    public synchronized void configure(AppConfig config) {
        if (config == null) {
            return;
        }
        if (isNonBlank(config.getDbUrl())) {
            this.url = config.getDbUrl().trim();
        }
        if (isNonBlank(config.getDbUser())) {
            this.user = config.getDbUser().trim();
        }
        if (config.getDbPassword() != null) {
            this.password = config.getDbPassword();
        }
    }

    /**
     * Updates connection settings explicitly.
     *
     * @param url      JDBC URL (must not be null or blank)
     * @param user     database username (must not be null or blank)
     * @param password database password ({@code null} is treated as empty string)
     * @throws IllegalArgumentException if {@code url} or {@code user} is null or blank
     */
    public synchronized void configure(String url, String user, String password) {
        if (!isNonBlank(url)) {
            throw new IllegalArgumentException("Database URL must not be null or blank.");
        }
        if (!isNonBlank(user)) {
            throw new IllegalArgumentException("Database user must not be null or blank.");
        }
        this.url = url.trim();
        this.user = user.trim();
        this.password = password != null ? password : "";
    }

    /**
     * Loads {@code db.url}, {@code db.user}, and {@code db.password} from a {@code .properties} file.
     *
     * @param propertiesPath path to the properties file
     * @throws DatabaseException if the file cannot be read or does not exist
     */
    public synchronized void loadFromPropertiesFile(Path propertiesPath) throws DatabaseException {
        if (propertiesPath == null || !Files.isRegularFile(propertiesPath)) {
            throw new DatabaseException("Database properties file not found: " + propertiesPath);
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(propertiesPath)) {
            props.load(in);
        } catch (IOException e) {
            throw new DatabaseException("Failed to read database properties from: " + propertiesPath, e);
        }
        applyProperties(props);
    }

    /**
     * Opens a new JDBC {@link Connection} using the currently configured credentials.
     *
     * @return an active JDBC connection (caller must close via {@code try-with-resources})
     * @throws DatabaseException if MySQL is unreachable or authentication fails
     */
    public Connection getConnection() throws DatabaseException {
        final String targetUrl;
        final String targetUser;
        final String targetPassword;
        synchronized (this) {
            targetUrl = this.url;
            targetUser = this.user;
            targetPassword = this.password;
        }
        try {
            return DriverManager.getConnection(targetUrl, targetUser, targetPassword);
        } catch (SQLException e) {
            throw new DatabaseException(
                    "Unable to connect to MySQL database at '" + targetUrl
                            + "' as user '" + targetUser + "'. Check that MySQL is running and credentials are valid.",
                    e
            );
        }
    }

    /**
     * Checks whether a valid connection to the configured MySQL database can be established.
     *
     * @return {@code true} if the connection opens and passes validation, {@code false} otherwise
     */
    public boolean testConnection() {
        try (Connection conn = getConnection()) {
            return conn.isValid(CONNECTION_VALIDATION_TIMEOUT_SECONDS);
        } catch (DatabaseException | SQLException e) {
            return false;
        }
    }

    /**
     * Returns the currently configured JDBC URL.
     *
     * @return JDBC URL string
     */
    public synchronized String getUrl() {
        return url;
    }

    /**
     * Returns the currently configured database username.
     *
     * @return database username
     */
    public synchronized String getUser() {
        return user;
    }

    private void loadFromLocalPropertiesSilently(Path propertiesPath) {
        if (propertiesPath == null || !Files.isRegularFile(propertiesPath)) {
            return;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(propertiesPath)) {
            props.load(in);
            applyProperties(props);
        } catch (IOException ignored) {
            // Keep default configuration if optional local config.properties cannot be read during init.
        }
    }

    private void applyProperties(Properties props) {
        String loadedUrl = props.getProperty("db.url");
        String loadedUser = props.getProperty("db.user");
        String loadedPassword = props.getProperty("db.password");

        if (isNonBlank(loadedUrl)) {
            this.url = loadedUrl.trim();
        }
        if (isNonBlank(loadedUser)) {
            this.user = loadedUser.trim();
        }
        if (loadedPassword != null) {
            this.password = loadedPassword;
        }
    }

    private static boolean isNonBlank(String value) {
        return value != null && !value.isBlank();
    }
}
