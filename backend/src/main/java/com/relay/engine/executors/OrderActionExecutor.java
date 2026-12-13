package com.relay.engine.executors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.relay.common.Json;
import com.relay.config.RelayProperties;
import com.relay.engine.*;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * {@code order_action} (SENSITIVE, requires_approval). The engine refuses to call this executor unless the
 * run has an approved approval record - see {@link com.relay.engine.RunEngine}.
 */
@Component
public class OrderActionExecutor implements NodeExecutor {

    private final HttpCaller http;
    private final RelayProperties props;

    public OrderActionExecutor(HttpCaller http, RelayProperties props) {
        this.http = http;
        this.props = props;
    }

    @Override
    public String type() { return "order_action"; }

    @Override
    public NodeOutcome execute(NodeContext ctx) throws StepException {
        String action = ctx.text("action");
        String orderId = URLEncoder.encode(ctx.text("order_id"), StandardCharsets.UTF_8);
        ObjectNode body = Json.object();
        String path;
        if ("refund".equals(action)) {
            path = "/orders/" + orderId + "/refund";
            JsonNode amount = ctx.params().path("amount_usd");
            if (amount.isNumber()) body.set("amount_usd", amount);
        } else if ("replacement".equals(action)) {
            path = "/orders/" + orderId + "/replacement";
        } else {
            throw StepException.permanent("invalid_action", "Unsupported order action '" + action + "'");
        }
        HttpCaller.Result r = http.call("POST", props.mockWorldBase() + path, body, null, ctx.idempotencyKey());
        ObjectNode out = Json.object();
        out.put("status", r.body().path("status").asText(null));
        out.put("reference_id", r.body().path("reference_id").asText(null));
        if (r.body().has("amount_usd")) out.set("amount_usd", r.body().get("amount_usd"));
        ObjectNode detail = Json.object();
        detail.put("idempotent_replay", r.replayed());
        detail.put("endpoint", path);
        return NodeOutcome.Completed.of(out, detail);
    }
}
