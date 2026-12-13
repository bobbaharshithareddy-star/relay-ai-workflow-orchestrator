package com.relay.engine.executors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.relay.common.Json;
import com.relay.engine.*;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** {@code http_request}: GET is read-only; any mutating method carries the step's Idempotency-Key. */
@Component
public class HttpRequestExecutor implements NodeExecutor {

    private final HttpCaller http;

    public HttpRequestExecutor(HttpCaller http) {
        this.http = http;
    }

    @Override
    public String type() { return "http_request"; }

    @Override
    public NodeOutcome execute(NodeContext ctx) throws StepException {
        String method = ctx.text("method").toUpperCase();
        String url = ctx.text("url");
        Map<String, String> headers = new LinkedHashMap<>();
        JsonNode h = ctx.params().path("headers");
        if (h.isObject()) h.fields().forEachRemaining(e -> {
            // Never let a workflow override the engine-managed idempotency key.
            if (!"idempotency-key".equalsIgnoreCase(e.getKey())) headers.put(e.getKey(), e.getValue().asText());
        });
        boolean mutating = !"GET".equals(method);
        HttpCaller.Result r = http.call(method, url, ctx.params().path("body"), headers,
                mutating ? ctx.idempotencyKey() : null);
        ObjectNode out = Json.object();
        out.put("status", r.status());
        out.set("body", r.body());
        ObjectNode detail = Json.object();
        detail.put("side_effect", mutating);
        detail.put("idempotent_replay", r.replayed());
        return NodeOutcome.Completed.of(out, detail);
    }
}
