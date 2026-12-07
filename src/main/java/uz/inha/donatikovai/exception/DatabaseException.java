package uz.inha.donatikovai.exception;

/**
 * Thrown when a MySQL / JDBC persistence operation fails.
 */
public class DatabaseException extends DonatikovException {

    public DatabaseException(String message) {
        super("Database Error", message, null);
    }

    public DatabaseException(String message, Throwable cause) {
        super("Database Error", message, cause);
    }
}
