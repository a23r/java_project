package uz.inha.donatikovai.exception;

/**
 * Thrown when the OpenRouter account has insufficient credits for the selected model (HTTP 402).
 */
public class InsufficientCreditsException extends DonatikovException {

    private static final long serialVersionUID = 1L;
    private static final int HTTP_PAYMENT_REQUIRED = 402;

    /**
     * Creates an insufficient-credits exception for HTTP 402.
     *
     * @param message human-readable error description
     */
    public InsufficientCreditsException(String message) {
        super(message, HTTP_PAYMENT_REQUIRED);
    }

    /**
     * Creates an insufficient-credits exception for HTTP 402 with a cause.
     *
     * @param message human-readable error description
     * @param cause   underlying exception
     */
    public InsufficientCreditsException(String message, Throwable cause) {
        super(message, HTTP_PAYMENT_REQUIRED, cause);
    }
}
