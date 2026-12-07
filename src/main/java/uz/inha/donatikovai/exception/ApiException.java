package uz.inha.donatikovai.exception;

/**
 * Thrown when an OpenRouter API request or network operation fails.
 */
public class ApiException extends DonatikovException {

    public ApiException(String message) {
        super("API Error", message, null);
    }

    public ApiException(String message, Throwable cause) {
        super("Network Error", message, cause);
    }

    public ApiException(String userTitle, String message) {
        super(userTitle, message, null);
    }

    public ApiException(String userTitle, String message, Throwable cause) {
        super(userTitle, message, cause);
    }
}
