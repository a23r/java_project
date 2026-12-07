package uz.inha.donatikovai.db;

import uz.inha.donatikovai.exception.DatabaseException;
import uz.inha.donatikovai.model.AppConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * Eager Singleton managing MySQL JDBC connection settings and connections.
 */
public final class DatabaseManager {

    private static final int CONNECTION_VALIDATION_TIMEOUT_SECONDS = 3;
    private static final DatabaseManager INSTANCE = new DatabaseManager();

    private String url = AppConfig.DEFAULT_DB_URL;
    private String user = AppConfig.DEFAULT_DB_USER;
    private String password = "";

    private DatabaseManager() {
    }

    public static DatabaseManager getInstance() {
        return INSTANCE;
    }

    public void configure(AppConfig config) {
        if (config == null) {
            return;
        }
        this.url = config.getDbUrl();
        this.user = config.getDbUser();
        this.password = config.getDbPassword();
    }

    public Connection getConnection() throws DatabaseException {
        try {
            return DriverManager.getConnection(url, user, password);
        } catch (SQLException e) {
            throw new DatabaseException(
                    "Unable to connect to MySQL at '" + url + "' as '" + user
                            + "'. Check that MySQL is running and credentials in config.properties are valid.",
                    e
            );
        }
    }

    public boolean testConnection() {
        try (Connection conn = getConnection()) {
            return conn.isValid(CONNECTION_VALIDATION_TIMEOUT_SECONDS);
        } catch (DatabaseException | SQLException e) {
            return false;
        }
    }
}
