package uz.inha.donatikovai.api;

import uz.inha.donatikovai.exception.DonatikovException;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatRequest;
import uz.inha.donatikovai.model.ModelInfo;

import java.util.List;

/**
 * Strategy interface for interacting with an LLM backend (live OpenRouter or offline mock).
 */
public interface LlmProvider {

    /**
     * Sends a synchronous chat completion request and returns the assistant response.
     *
     * @param request chat completion request
     * @return assistant reply message
     * @throws DonatikovException if validation, network, auth, or provider errors occur
     */
    ChatMessage sendMessage(ChatRequest request) throws DonatikovException;

    /**
     * Sends a streaming chat completion request and emits incremental text chunks to {@code listener}.
     *
     * @param request  chat completion request
     * @param listener token observer callback
     * @throws DonatikovException if validation, network, auth, or provider errors occur
     */
    void streamMessage(ChatRequest request, StreamListener listener) throws DonatikovException;

    /**
     * Fetches available LLM models from the provider.
     *
     * @return list of available models
     * @throws DonatikovException if the provider request fails
     */
    List<ModelInfo> fetchModels() throws DonatikovException;

    /**
     * Validates a BYOK API key against the provider.
     *
     * @param apiKey OpenRouter API key to verify
     * @return {@code true} if the key is accepted, {@code false} if missing or unauthorized
     * @throws DonatikovException if a network or server error prevents validation
     */
    boolean validateKey(String apiKey) throws DonatikovException;
}
