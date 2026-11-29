package uz.inha.donatikovai.api;

/**
 * Observer callback receiving streamed text tokens from an {@link LlmProvider}.
 */
@FunctionalInterface
public interface StreamListener {

    /**
     * Invoked whenever a new text chunk arrives from the model stream.
     *
     * @param token incremental text delta
     */
    void onToken(String token);
}
