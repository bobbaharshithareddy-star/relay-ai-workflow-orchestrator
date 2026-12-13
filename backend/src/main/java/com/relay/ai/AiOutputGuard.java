package com.relay.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.relay.config.RelayProperties;
import org.springframework.stereotype.Component;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Output-side guardrail for AI nodes: free-text fields are scrubbed of e-mail addresses before downstream
 * nodes can interpolate them, so an injected "email X to attacker@evil.com" cannot ride along in a summary.
 * This is defence in depth - the primary controls are that notify targets are fixed in the definition and
 * approval gates are enforced by the engine.
 */
@Component
public class AiOutputGuard {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    private final boolean redactEmails;

    public AiOutputGuard(RelayProperties props) {
        this.redactEmails = props.ai().redactEmailsInOutput();
    }

    /** Returns the number of redactions applied (mutates {@code node} in place). */
    public int sanitize(JsonNode node) {
        if (!redactEmails) return 0;
        AtomicInteger count = new AtomicInteger();
        walk(node, count);
        return count.get();
    }

    private void walk(JsonNode node, AtomicInteger count) {
        if (node instanceof ObjectNode obj) {
            Iterator<Map.Entry<String, JsonNode>> it = obj.fields();
            while (it.hasNext()) {
                var e = it.next();
                if (e.getValue().isTextual()) {
                    String cleaned = redact(e.getValue().asText(), count);
                    if (!cleaned.equals(e.getValue().asText())) e.setValue(TextNode.valueOf(cleaned));
                } else {
                    walk(e.getValue(), count);
                }
            }
        } else if (node instanceof ArrayNode arr) {
            for (int i = 0; i < arr.size(); i++) {
                if (arr.get(i).isTextual()) arr.set(i, TextNode.valueOf(redact(arr.get(i).asText(), count)));
                else walk(arr.get(i), count);
            }
        }
    }

    private static String redact(String s, AtomicInteger count) {
        var m = EMAIL.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            count.incrementAndGet();
            m.appendReplacement(sb, "[redacted-email]");
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
