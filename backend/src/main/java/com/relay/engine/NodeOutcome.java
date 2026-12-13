package com.relay.engine;

import com.fasterxml.jackson.databind.JsonNode;

/** What a node executor asks the engine to do next. */
public sealed interface NodeOutcome {

    /** The node finished; persist its output and advance. */
    record Completed(JsonNode output, JsonNode detail, Integer tokensPrompt, Integer tokensCompletion) implements NodeOutcome {
        public static Completed of(JsonNode output) { return new Completed(output, null, null, null); }
        public static Completed of(JsonNode output, JsonNode detail) { return new Completed(output, detail, null, null); }
    }

    /** Durable timer: persist a resume_at timestamp and release the run until then. */
    record Delay(long seconds) implements NodeOutcome {}

    /** Human gate: create an approval record and park the run in waiting_approval. */
    record AwaitApproval(String message) implements NodeOutcome {}
}
