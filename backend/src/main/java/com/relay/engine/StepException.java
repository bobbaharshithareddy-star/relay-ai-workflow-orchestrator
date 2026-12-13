package com.relay.engine;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * A node execution failure. {@link #transientFailure} decides the engine's reaction:
 * transient failures (timeouts, connection errors, 5xx, 429) are retried with exponential backoff;
 * permanent failures (4xx, template errors, schema violations, gate violations) fail the step at once.
 */
public class StepException extends Exception {
    private final boolean transientFailure;
    private final String code;
    private final JsonNode detail;
    private final Integer tokensPrompt;
    private final Integer tokensCompletion;

    public StepException(boolean transientFailure, String code, String message) {
        this(transientFailure, code, message, null, null, null);
    }

    public StepException(boolean transientFailure, String code, String message, JsonNode detail,
                         Integer tokensPrompt, Integer tokensCompletion) {
        super(message);
        this.transientFailure = transientFailure;
        this.code = code;
        this.detail = detail;
        this.tokensPrompt = tokensPrompt;
        this.tokensCompletion = tokensCompletion;
    }

    public static StepException transientError(String code, String message) {
        return new StepException(true, code, message);
    }

    public static StepException permanent(String code, String message) {
        return new StepException(false, code, message);
    }

    public boolean isTransient() { return transientFailure; }
    public String code() { return code; }
    public JsonNode detail() { return detail; }
    public Integer tokensPrompt() { return tokensPrompt; }
    public Integer tokensCompletion() { return tokensCompletion; }
}
