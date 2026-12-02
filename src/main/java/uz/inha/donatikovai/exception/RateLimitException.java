package uz.inha.donatikovai.exception;

/**
 * Thrown when the OpenRouter API rejects a request due to rate limiting (HTTP 429).
 */
public class RateLimitException extends DonatikovException {

    private static final long serialVersionUID = 1L;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;

    private final long retryAfterSeconds;

    /**
     * Creates a rate-limit exception without a {@code Retry-After} hint.
     *
     * @param message human-readable error description
     */
    public RateLimitException(String message) {
        this(message, 0L, null);
    }

    /**
     * Creates a rate-limit exception with a {@code Retry-After} hint in seconds.
     *
     * @param message           human-readable error description
     * @param retryAfterSeconds suggested wait duration in seconds ({@code 0} if unknown)
     */
    public RateLimitException(String message, long retryAfterSeconds) {
        this(message, retryAfterSeconds, null);
    }

    /**
     * Creates a rate-limit exception with a {@code Retry-After} hint and underlying cause.
     *
     * @param message           human-readable error description
     * @param retryAfterSeconds suggested wait duration in seconds ({@code 0} if unknown)
     * @param cause             underlying exception
     */
    public RateLimitException(String message, long retryAfterSeconds, Throwable cause) {
        super(message, HTTP_TOO_MANY_REQUESTS, cause);
        this.retryAfterSeconds = Math.max(0L, retryAfterSeconds);
    }

    /**
     * Returns the suggested wait time in seconds from the {@code Retry-After} header.
     *
     * @return wait duration in seconds, or {@code 0} if not provided
     */
    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
