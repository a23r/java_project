package uz.inha.donatikovai.exception;

/**
 * Thrown when an upstream LLM provider or gateway is unavailable (HTTP 502 / 503).
 */
public class UpstreamProviderException extends DonatikovException {

    private static final long serialVersionUID = 1L;
    private static final int DEFAULT_BAD_GATEWAY = 502;

    /**
     * Creates an upstream provider exception with default status code {@code 502}.
     *
     * @param message human-readable error description
     */
    public UpstreamProviderException(String message) {
        this(message, DEFAULT_BAD_GATEWAY, null);
    }

    /**
     * Creates an upstream provider exception with a specific HTTP status code.
     *
     * @param message    human-readable error description
     * @param statusCode HTTP status code (typically {@code 502} or {@code 503})
     */
    public UpstreamProviderException(String message, int statusCode) {
        this(message, statusCode, null);
    }

    /**
     * Creates an upstream provider exception with a status code and underlying cause.
     *
     * @param message    human-readable error description
     * @param statusCode HTTP status code (typically {@code 502} or {@code 503})
     * @param cause      underlying exception
     */
    public UpstreamProviderException(String message, int statusCode, Throwable cause) {
        super(message, statusCode, cause);
    }
}
