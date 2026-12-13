package com.relay.ai;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Model-provider adapter. The engine only depends on this interface, so engine tests can plug in a fake
 * and production can use any OpenAI-compatible endpoint (Groq, OpenAI, Gemini, Ollama).
 */
public interface AiProvider {

    /** Provider name for traces (never includes credentials). */
    String name();

    /**
     * @param systemPrompt engine-owned instructions (format + injection policy)
     * @param userPrompt   the node's resolved prompt (may contain untrusted payload text)
     * @param outputSchema the JSON Schema the answer must satisfy (adapters may use it for JSON mode)
     */
    AiCompletion complete(String systemPrompt, String userPrompt, JsonNode outputSchema) throws AiProviderException;

    record AiCompletion(String text, int promptTokens, int completionTokens, String model) {}

    class AiProviderException extends Exception {
        private final boolean transientFailure;

        public AiProviderException(String message, boolean transientFailure) {
            super(message);
            this.transientFailure = transientFailure;
        }

        public boolean isTransient() { return transientFailure; }
    }
}
