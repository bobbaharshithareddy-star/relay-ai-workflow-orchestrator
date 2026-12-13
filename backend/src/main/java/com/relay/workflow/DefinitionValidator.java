package com.relay.workflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.relay.catalog.NodeCatalog;
import com.relay.catalog.NodeCatalog.NodeTypeSpec;
import com.relay.catalog.NodeCatalog.ParamSpec;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Validates a workflow definition against the node catalog.
 *
 * <p>Rejected (each with a distinct error code): unknown node / trigger type, missing required param,
 * enum violations, {@code next}/{@code on_true}/{@code on_false} pointing at a nonexistent node,
 * a bad {@code entry}, duplicate node ids and branch fields on the wrong node type.
 *
 * <p>Backward jumps (loops) are legal - the engine's max_steps cap bounds them at run time.
 * A sensitive node reachable without a preceding approval only produces a warning, because the
 * engine enforces the approval gate at run time regardless.
 */
@Component
public class DefinitionValidator {

    private final NodeCatalog catalog;

    public DefinitionValidator(NodeCatalog catalog) {
        this.catalog = catalog;
    }

    /** Structural checks run when a draft is created/updated (cheap, shape-only). */
    public ValidationResult validateShape(JsonNode def) {
        ValidationResult r = new ValidationResult();
        if (def == null || !def.isObject()) {
            r.error("invalid_definition", null, "Workflow definition must be a JSON object");
            return r;
        }
        if (!def.hasNonNull("id") || def.get("id").asText().isBlank()) {
            r.error("missing_field", null, "Workflow is missing required field 'id'");
        } else if (!def.get("id").asText().matches("[A-Za-z0-9_\\-]{1,100}")) {
            r.error("invalid_id", null, "Workflow id may only contain letters, digits, '_' and '-'");
        }
        if (!def.path("nodes").isArray()) {
            r.error("missing_field", null, "Workflow is missing required array 'nodes'");
        }
        return r;
    }

    /** Full catalog validation run at publish time. */
    public ValidationResult validateForPublish(JsonNode def) {
        ValidationResult r = validateShape(def);
        if (!r.valid()) return r;

        if (!def.hasNonNull("name") || def.get("name").asText().isBlank()) {
            r.error("missing_field", null, "Workflow is missing required field 'name'");
        }
        validateTrigger(def.path("trigger"), r);
        validateLimits(def.path("limits"), r);

        JsonNode nodes = def.get("nodes");
        if (nodes.isEmpty()) {
            r.error("empty_workflow", null, "Workflow must contain at least one node");
            return r;
        }

        Set<String> ids = new HashSet<>();
        for (JsonNode n : nodes) {
            String id = n.path("id").asText("");
            if (id.isBlank()) {
                r.error("missing_node_id", null, "Every node needs a non-empty 'id'");
            } else if (!ids.add(id)) {
                r.error("duplicate_node_id", id, "Duplicate node id '" + id + "'");
            }
        }

        String entry = def.path("entry").asText("");
        if (entry.isBlank()) {
            r.error("missing_entry", null, "Workflow is missing required field 'entry'");
        } else if (!ids.contains(entry)) {
            r.error("invalid_entry", null, "Entry points to nonexistent node '" + entry + "'");
        }

        for (JsonNode n : nodes) {
            validateNode(n, ids, r);
        }

        if (r.valid()) checkApprovalCoverage(new WorkflowDefinition(def), r);
        return r;
    }

    private void validateTrigger(JsonNode trigger, ValidationResult r) {
        if (!trigger.isObject()) {
            r.error("missing_field", null, "Workflow is missing required object 'trigger'");
            return;
        }
        String type = trigger.path("type").asText("");
        var spec = catalog.trigger(type);
        if (spec.isEmpty()) {
            r.error("invalid_trigger_type", null, "Unknown trigger type '" + type + "'");
            return;
        }
        for (ParamSpec p : spec.get().config().values()) {
            if (p.required() && (!trigger.hasNonNull(p.name()) || trigger.get(p.name()).asText().isBlank())) {
                r.error("missing_trigger_config", null, "Trigger '" + type + "' is missing required config '" + p.name() + "'");
            }
        }
    }

    private void validateLimits(JsonNode limits, ValidationResult r) {
        if (limits.isMissingNode() || limits.isNull()) return;
        JsonNode maxSteps = limits.path("max_steps");
        if (!maxSteps.isMissingNode() && (!maxSteps.canConvertToInt() || maxSteps.asInt() <= 0)) {
            r.error("invalid_limits", null, "limits.max_steps must be a positive integer");
        }
    }

    private void validateNode(JsonNode n, Set<String> ids, ValidationResult r) {
        String id = n.path("id").asText("?");
        String type = n.path("type").asText("");
        Optional<NodeTypeSpec> specOpt = catalog.node(type);
        if (specOpt.isEmpty()) {
            r.error("invalid_node_type", id, "Node '" + id + "' has unknown type '" + type + "'");
            return;
        }
        NodeTypeSpec spec = specOpt.get();
        JsonNode params = n.path("params");
        if (!params.isMissingNode() && !params.isObject()) {
            r.error("invalid_params", id, "Node '" + id + "' params must be an object");
            return;
        }
        for (ParamSpec p : spec.params().values()) {
            JsonNode v = params.path(p.name());
            boolean missing = v.isMissingNode() || v.isNull() || (v.isTextual() && v.asText().isBlank());
            if (p.required() && missing) {
                r.error("missing_param", id, "Node '" + id + "' (" + type + ") is missing required param '" + p.name() + "'");
                continue;
            }
            if (!missing && !p.allowed().isEmpty() && !p.allowed().contains(v.asText())) {
                r.error("invalid_param_value", id, "Node '" + id + "' param '" + p.name() + "' must be one of "
                        + p.allowed() + " (got '" + v.asText() + "')");
            }
            if (!missing && "number".equals(p.type()) && !v.isNumber()) {
                r.error("invalid_param_type", id, "Node '" + id + "' param '" + p.name() + "' must be a number");
            }
            if (!missing && "object".equals(p.type()) && !v.isObject()) {
                r.error("invalid_param_type", id, "Node '" + id + "' param '" + p.name() + "' must be an object");
            }
        }

        if (spec.branching()) {
            for (String f : List.of("on_true", "on_false")) {
                if (!n.hasNonNull(f)) {
                    r.error("missing_branch", id, "Condition node '" + id + "' is missing '" + f + "'");
                } else if (!ids.contains(n.get(f).asText())) {
                    r.error("invalid_reference", id, "Node '" + id + "' " + f + " points to nonexistent node '" + n.get(f).asText() + "'");
                }
            }
            if (n.hasNonNull("next")) {
                r.error("invalid_edge", id, "Condition node '" + id + "' must use on_true/on_false, not 'next'");
            }
        } else {
            if (n.hasNonNull("on_true") || n.hasNonNull("on_false")) {
                r.error("invalid_edge", id, "Only condition nodes may use on_true/on_false (node '" + id + "' is " + type + ")");
            }
            if (n.hasNonNull("next") && !ids.contains(n.get("next").asText())) {
                r.error("invalid_reference", id, "Node '" + id + "' next points to nonexistent node '" + n.get("next").asText() + "'");
            }
        }
    }

    /**
     * Static path analysis: warn when a requires_approval node is reachable on some path that has not
     * passed an approval node. Explores (node, approvedSoFar) states so loops terminate.
     */
    private void checkApprovalCoverage(WorkflowDefinition def, ValidationResult r) {
        Deque<Map.Entry<String, Boolean>> stack = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        Set<String> warned = new HashSet<>();
        stack.push(Map.entry(def.entry(), false));
        while (!stack.isEmpty()) {
            var cur = stack.pop();
            String nodeId = cur.getKey();
            if (nodeId == null || !seen.add(nodeId + "|" + cur.getValue())) continue;
            JsonNode node = def.node(nodeId).orElse(null);
            if (node == null) continue;
            String type = node.path("type").asText();
            boolean approved = cur.getValue() || "approval".equals(type);
            if (catalog.requiresApproval(type) && !cur.getValue() && warned.add(nodeId)) {
                r.warn("unguarded_sensitive_node", nodeId, "Node '" + nodeId + "' (" + type
                        + ") is reachable without a preceding approval node; the engine will refuse to execute it at run time");
            }
            for (String f : List.of("next", "on_true", "on_false")) {
                if (node.hasNonNull(f)) stack.push(Map.entry(node.get(f).asText(), approved));
            }
        }
    }
}
