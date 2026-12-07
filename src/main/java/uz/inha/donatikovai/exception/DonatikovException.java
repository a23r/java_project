package uz.inha.donatikovai.exception;

/**
 * Abstract base checked exception for API and persistence errors in DonatikovAI.
 */
public abstract class DonatikovException extends Exception {

    private final String userTitle;

    protected DonatikovException(String userTitle, String message, Throwable cause) {
        super(message, cause);
        this.userTitle = (userTitle != null && !userTitle.isBlank()) ? userTitle : "Application Error";
    }

    public String getUserTitle() {
        return userTitle;
    }
}
