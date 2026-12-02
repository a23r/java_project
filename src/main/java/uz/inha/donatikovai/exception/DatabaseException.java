package uz.inha.donatikovai.exception;

/**
 * Thrown when a MySQL / JDBC persistence operation or validation check fails.
 */
public class DatabaseException extends DonatikovException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates a database exception with a descriptive message.
     *
     * @param message human-readable error description
     */
    public DatabaseException(String message) {
        super(message);
    }

    /**
     * Creates a database exception wrapping an underlying {@link java.sql.SQLException} or I/O error.
     *
     * @param message human-readable error description
     * @param cause   underlying exception
     */
    public DatabaseException(String message, Throwable cause) {
        super(message, cause);
    }
}
