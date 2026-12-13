package com.relay.workflow;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Read-only view over a workflow definition in the canonical seed shape:
 * {@code id, name, trigger, entry, limits, nodes[]} with {@code next} / {@code on_true} / {@code on_false}.
 */
public final class WorkflowDefinition {

    public static final int DEFAULT_MAX_STEPS = 50;

    private final JsonNode json;
    private final Map<String, JsonNode> nodesById = new LinkedHashMap<>();

    public WorkflowDefinition(JsonNode json) {
        this.json = json;
        for (JsonNode n : json.path("nodes")) {
            if (n.hasNonNull("id")) nodesById.putIfAbsent(n.get("id").asText(), n);
        }
    }

    public JsonNode json() { return json; }
    public String id() { return json.path("id").asText(null); }
    public String name() { return json.path("name").asText(""); }
    public String description() { return json.path("description").asText(""); }
    public String entry() { return json.path("entry").isNull() ? null : json.path("entry").asText(null); }
    public JsonNode trigger() { return json.path("trigger"); }
    public String triggerType() { return trigger().path("type").asText("manual"); }
    public String webhookSecret() { return trigger().path("secret").asText(null); }

    public int maxSteps() {
        JsonNode v = json.path("limits").path("max_steps");
        return v.canConvertToInt() && v.asInt() > 0 ? v.asInt() : DEFAULT_MAX_STEPS;
    }

    public Map<String, JsonNode> nodes() { return nodesById; }

    public Optional<JsonNode> node(String id) { return Optional.ofNullable(nodesById.get(id)); }

    /** Next node after {@code node}. Condition nodes branch on their boolean result. */
    public static String nextOf(JsonNode node, Boolean conditionResult) {
        String field = "next";
        if ("condition".equals(node.path("type").asText())) {
            field = Boolean.TRUE.equals(conditionResult) ? "on_true" : "on_false";
        }
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? null : v.asText();
    }
}
