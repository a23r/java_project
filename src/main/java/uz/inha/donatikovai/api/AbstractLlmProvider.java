package uz.inha.donatikovai.api;

import uz.inha.donatikovai.exception.DonatikovException;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatRequest;

/**
 * Base class providing shared request and listener validation for {@link LlmProvider} implementations.
 */
public abstract class AbstractLlmProvider implements LlmProvider {

    protected static final double MIN_TEMPERATURE = 0.0;
    protected static final double MAX_TEMPERATURE = 2.0;

    /**
     * Validates that a {@link ChatRequest} has a model, valid temperature ({@code 0.0..2.0}),
     * and at least one non-blank message.
     *
     * @param request request to validate
     * @throws DonatikovException if any validation rule fails
     */
    protected void validateRequest(ChatRequest request) throws DonatikovException {
        if (request == null) {
            throw new DonatikovException("Chat request must not be null.");
        }
        if (request.getModel() == null || request.getModel().isBlank()) {
            throw new DonatikovException("Model ID must not be null or blank.");
        }
        double temperature = request.getTemperature();
        if (Double.isNaN(temperature) || temperature < MIN_TEMPERATURE || temperature > MAX_TEMPERATURE) {
            throw new DonatikovException(
                    "Temperature must be between 0.0 and 2.0, got: " + temperature
            );
        }
        if (request.getMessages() == null || request.getMessages().isEmpty()) {
            throw new DonatikovException("Chat request must contain at least one message.");
        }
        for (ChatMessage message : request.getMessages()) {
            if (message == null) {
                throw new DonatikovException("Chat request contains a null message.");
            }
            if (message.getRole() == null || message.getRole().isBlank()) {
                throw new DonatikovException("Each chat message must have a non-blank role.");
            }
            if (message.getContent() == null || message.getContent().isBlank()) {
                throw new DonatikovException("Prompt/message content must not be empty.");
            }
        }
    }

    /**
     * Validates that a {@link StreamListener} is provided for streaming requests.
     *
     * @param listener stream listener
     * @throws DonatikovException if {@code listener} is {@code null}
     */
    protected void validateStreamListener(StreamListener listener) throws DonatikovException {
        if (listener == null) {
            throw new DonatikovException("StreamListener must not be null.");
        }
    }
}
