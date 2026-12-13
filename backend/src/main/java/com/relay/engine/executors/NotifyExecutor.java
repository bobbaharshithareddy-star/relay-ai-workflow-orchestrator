package com.relay.engine.executors;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.relay.common.Json;
import com.relay.config.RelayProperties;
import com.relay.engine.*;
import org.springframework.stereotype.Component;

/**
 * {@code notify}: email -> POST {world}/email/send, chat -> POST {world}/chat/message.
 * Targets come only from the (resolved) workflow definition params - AI output cannot add recipients.
 */
@Component
public class NotifyExecutor implements NodeExecutor {

    private final HttpCaller http;
    private final RelayProperties props;

    public NotifyExecutor(HttpCaller http, RelayProperties props) {
        this.http = http;
        this.props = props;
    }

    @Override
    public String type() { return "notify"; }

    @Override
    public NodeOutcome execute(NodeContext ctx) throws StepException {
        String channel = ctx.text("channel");
        ObjectNode body = Json.object();
        String path;
        if ("email".equals(channel)) {
            path = "/email/send";
            body.put("to", ctx.text("to"));
            if (ctx.text("subject") != null) body.put("subject", ctx.text("subject"));
            body.put("message", ctx.text("message"));
        } else if ("chat".equals(channel)) {
            path = "/chat/message";
            body.put("channel", ctx.text("to"));
            body.put("message", ctx.text("message"));
        } else {
            throw StepException.permanent("invalid_channel", "Unsupported notify channel '" + channel + "'");
        }
        HttpCaller.Result r = http.call("POST", props.mockWorldBase() + path, body, null, ctx.idempotencyKey());
        ObjectNode out = Json.object();
        out.put("delivered", r.body().path("delivered").asBoolean(true));
        out.put("notification_id", r.body().path("notification_id").asText(null));
        ObjectNode detail = Json.object();
        detail.put("idempotent_replay", r.replayed());
        detail.put("endpoint", path);
        return NodeOutcome.Completed.of(out, detail);
    }
}
