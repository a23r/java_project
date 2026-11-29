package uz.inha.donatikovai.exception;

/**
 * Base checked exception for all domain, API, and persistence errors in DonatikovAI.
 */
public class DonatikovException extends Exception {

    private static final long serialVersionUID = 1L;

    private final int statusCode;

    /**
     * Creates an exception with a message and default status code {@code 0}.
     *
     * @param message human-readable error description
     */
    public DonatikovException(String message) {
        this(message, 0, null);
    }

    /**
     * Creates an exception with a message and underlying cause.
     *
     * @param message human-readable error description
     * @param cause   underlying exception
     */
    public DonatikovException(String message, Throwable cause) {
        this(message, 0, cause);
    }

    /**
     * Creates an exception with an associated HTTP/error status code.
     *
     * @param message    human-readable error description
     * @param statusCode HTTP or subsystem error code
     */
    public DonatikovException(String message, int statusCode) {
        this(message, statusCode, null);
    }

    /**
     * Creates an exception with a message, status code, and underlying cause.
     *
     * @param message    human-readable error description
     * @param statusCode HTTP or subsystem error code
     * @param cause      underlying exception
     */
    public DonatikovException(String message, int statusCode, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
    }

    /**
     * Returns the associated HTTP or subsystem status code ({@code 0} if not applicable).
     *
     * @return status code
     */
    public int getStatusCode() {
        return statusCode;
    }
}
