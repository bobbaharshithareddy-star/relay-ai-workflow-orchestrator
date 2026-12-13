package com.relay.engine;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Everything an executor needs for one attempt.
 *
 * @param idempotencyKey stable across retries and resumes of this step: {@code {run_id}:{node_id}:{sequence}}.
 *                       The sequence only distinguishes loop iterations (distinct effects); the attempt number
 *                       is deliberately NOT part of it, so a retry/resume replays instead of repeating.
 */
public record NodeContext(String runId, String nodeId, String nodeType, int sequence, int attempt,
                          JsonNode params, String idempotencyKey) {

    public String text(String param) {
        JsonNode v = params.path(param);
        return v.isMissingNode() || v.isNull() ? null : v.asText();
    }
}
