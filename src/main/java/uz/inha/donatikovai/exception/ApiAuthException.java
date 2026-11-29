package uz.inha.donatikovai.exception;

/**
 * Thrown when the OpenRouter API key is missing, invalid, or rejected (HTTP 401).
 */
public class ApiAuthException extends DonatikovException {

    private static final long serialVersionUID = 1L;
    private static final int HTTP_UNAUTHORIZED = 401;

    /**
     * Creates an authentication exception for HTTP 401.
     *
     * @param message human-readable error description
     */
    public ApiAuthException(String message) {
        super(message, HTTP_UNAUTHORIZED);
    }

    /**
     * Creates an authentication exception for HTTP 401 with a cause.
     *
     * @param message human-readable error description
     * @param cause   underlying exception
     */
    public ApiAuthException(String message, Throwable cause) {
        super(message, HTTP_UNAUTHORIZED, cause);
    }
}
