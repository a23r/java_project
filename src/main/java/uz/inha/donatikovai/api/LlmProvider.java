package uz.inha.donatikovai.api;

import uz.inha.donatikovai.exception.DonatikovException;
import uz.inha.donatikovai.model.ChatRequest;
import uz.inha.donatikovai.model.ModelInfo;

import java.util.List;

/**
 * Strategy interface for interacting with an LLM backend (OpenRouter API in production, stubs in tests).
 */
public interface LlmProvider {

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
}
