package com.relay.workflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Keeps webhook secrets out of API responses, traces and the console. */
public final class SecretRedactor {
    private SecretRedactor() {}

    public static JsonNode redact(JsonNode definition) {
        if (definition == null || !definition.isObject()) return definition;
        JsonNode copy = definition.deepCopy();
        JsonNode trigger = copy.path("trigger");
        if (trigger.isObject() && trigger.has("secret")) {
            ((ObjectNode) trigger).put("secret", "********");
        }
        return copy;
    }
}
