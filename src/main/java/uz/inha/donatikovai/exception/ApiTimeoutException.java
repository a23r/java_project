package uz.inha.donatikovai.exception;

/**
 * Thrown when an API request times out on the client or server side (HTTP 408).
 */
public class ApiTimeoutException extends DonatikovException {

    private static final long serialVersionUID = 1L;
    private static final int HTTP_REQUEST_TIMEOUT = 408;

    /**
     * Creates a timeout exception for HTTP 408.
     *
     * @param message human-readable error description
     */
    public ApiTimeoutException(String message) {
        super(message, HTTP_REQUEST_TIMEOUT);
    }

    /**
     * Creates a timeout exception for HTTP 408 with a cause.
     *
     * @param message human-readable error description
     * @param cause   underlying exception
     */
    public ApiTimeoutException(String message, Throwable cause) {
        super(message, HTTP_REQUEST_TIMEOUT, cause);
    }
}
