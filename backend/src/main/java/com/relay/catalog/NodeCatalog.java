package com.relay.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

/**
 * The node / trigger type registry loaded from {@code data/node_catalog.json}.
 * It is the single source of truth for publish validation and for engine flags
 * such as {@code side_effect} and {@code requires_approval}.
 */
@Component
public class NodeCatalog {

    /** One parameter declared by a node type. */
    public record ParamSpec(String name, String type, boolean required, boolean templatable, List<String> allowed) {}

    /** One node type from the catalog. */
    public record NodeTypeSpec(String type, boolean sideEffect, boolean requiresApproval,
                               Map<String, ParamSpec> params, boolean branching) {}

    /** One trigger type from the catalog. */
    public record TriggerSpec(String type, Map<String, ParamSpec> config) {}

    private final Map<String, NodeTypeSpec> nodes = new LinkedHashMap<>();
    private final Map<String, TriggerSpec> triggers = new LinkedHashMap<>();
    private final JsonNode raw;

    public NodeCatalog(ObjectMapper mapper) throws IOException {
        try (InputStream in = new ClassPathResource("data/node_catalog.json").getInputStream()) {
            this.raw = mapper.readTree(in);
        }
        for (JsonNode n : raw.path("nodes")) {
            String type = n.path("type").asText();
            nodes.put(type, new NodeTypeSpec(type,
                    n.path("side_effect").asBoolean(false),
                    n.path("requires_approval").asBoolean(false),
                    parseParams(n.path("params")),
                    n.has("branches")));
        }
        for (JsonNode t : raw.path("triggers")) {
            String type = t.path("type").asText();
            triggers.put(type, new TriggerSpec(type, parseParams(t.path("config"))));
        }
    }

    private static Map<String, ParamSpec> parseParams(JsonNode params) {
        Map<String, ParamSpec> out = new LinkedHashMap<>();
        params.fields().forEachRemaining(e -> {
            JsonNode p = e.getValue();
            List<String> allowed = new ArrayList<>();
            p.path("enum").forEach(v -> allowed.add(v.asText()));
            out.put(e.getKey(), new ParamSpec(e.getKey(), p.path("type").asText("string"),
                    p.path("required").asBoolean(false), p.path("templatable").asBoolean(false), allowed));
        });
        return out;
    }

    public Optional<NodeTypeSpec> node(String type) { return Optional.ofNullable(nodes.get(type)); }

    public Optional<TriggerSpec> trigger(String type) { return Optional.ofNullable(triggers.get(type)); }

    public Set<String> nodeTypes() { return nodes.keySet(); }

    public boolean requiresApproval(String type) { return node(type).map(NodeTypeSpec::requiresApproval).orElse(false); }

    public boolean isSideEffect(String type) { return node(type).map(NodeTypeSpec::sideEffect).orElse(false); }

    public JsonNode raw() { return raw; }
}
