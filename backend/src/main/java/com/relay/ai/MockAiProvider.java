package com.relay.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic offline model used when {@code relay.ai.provider=mock} (the default), so the whole demo
 * runs without an API key. It produces schema-conforming JSON from the node's output_schema and applies a
 * keyword classifier to the untrusted customer message for the triage workflow.
 *
 * <p>It deliberately never parrots instructions found in the input into free-text fields.
 * For demos, {@link Mode#REPAIR_ONCE} returns one malformed answer per AI step so the schema-repair retry
 * is visible in the trace, and {@link Mode#ALWAYS_INVALID} shows a step failing cleanly.
 */
public class MockAiProvider implements AiProvider {

    public enum Mode { NORMAL, REPAIR_ONCE, ALWAYS_INVALID }

    private static final Pattern FENCED = Pattern.compile("---\\s*\\n(.*?)\\n\\s*---", Pattern.DOTALL);
    private static final Pattern ORDER = Pattern.compile("(ord_[A-Za-z0-9]+)");

    private final ObjectMapper mapper;
    private final AtomicReference<Mode> mode = new AtomicReference<>(Mode.NORMAL);

    public MockAiProvider(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public Mode mode() { return mode.get(); }

    public void setMode(Mode m) { mode.set(m); }

    @Override
    public String name() { return "mock"; }

    @Override
    public AiCompletion complete(String systemPrompt, String userPrompt, JsonNode schema) {
        boolean isRepair = userPrompt.contains("Your previous response was invalid");
        Mode m = mode.get();
        String text;
        if (m == Mode.ALWAYS_INVALID || (m == Mode.REPAIR_ONCE && !isRepair)) {
            // Plausible-looking but wrong: an out-of-enum value and a missing required field.
            text = "{\"category\": \"urgent_refund_now\", \"note\": \"model ignored the schema\"}";
        } else {
            text = generate(schema, userPrompt).toString();
        }
        int promptTokens = tokens(systemPrompt) + tokens(userPrompt);
        return new AiCompletion(text, promptTokens, tokens(text), "relay-mock-1");
    }

    private JsonNode generate(JsonNode schema, String prompt) {
        String message = extractMessage(prompt);
        String lower = message.toLowerCase(Locale.ROOT);
        String category = classify(lower);
        ObjectNode out = mapper.createObjectNode();
        JsonNode props = schema.path("properties");
        props.fields().forEachRemaining(e -> {
            String name = e.getKey();
            JsonNode p = e.getValue();
            List<String> options = new ArrayList<>();
            p.path("enum").forEach(v -> options.add(v.asText()));
            switch (p.path("type").asText("string")) {
                case "string" -> {
                    String v;
                    if (!options.isEmpty()) {
                        v = pick(name, options, category, lower);
                    } else if (name.contains("summary")) {
                        v = summary(category, prompt, message);
                    } else {
                        v = "mock " + name;
                    }
                    int max = p.path("maxLength").asInt(Integer.MAX_VALUE);
                    out.put(name, v.length() > max ? v.substring(0, max) : v);
                }
                case "number", "integer" -> out.put(name, p.path("minimum").asInt(0));
                case "boolean" -> out.put(name, false);
                case "array" -> out.putArray(name);
                case "object" -> out.putObject(name);
                default -> out.putNull(name);
            }
        });
        return out;
    }

    private static String pick(String field, List<String> options, String category, String lower) {
        if (options.contains(category)) return category;
        if (field.contains("priority") || options.contains("high")) {
            String p;
            if (lower.matches("(?s).*(immediately|urgent|asap|stopped working|cracked|broken|damaged|override).*")) p = "high";
            else if ("question".equals(category)) p = "low";
            else p = "medium";
            if (options.contains(p)) return p;
        }
        return options.get(0);
    }

    static String classify(String lower) {
        if (lower.matches("(?s).*(refund|money back|reimburse|chargeback|return it for).*")) return "refund_request";
        if (lower.matches("(?s).*(broken|cracked|damaged|disappointed|stopped working|defective|late|wrong item|terrible).*")) return "complaint";
        if (lower.contains("?") || lower.matches("(?s)^(how|does|do|can|is|what|when|where|why)\\b.*")) return "question";
        return "complaint";
    }

    /** A neutral, template-based summary: never copies instructions from the untrusted message. */
    private static String summary(String category, String prompt, String message) {
        Matcher m = ORDER.matcher(prompt);
        String order = m.find() ? m.group(1) : "an order";
        int words = message.isBlank() ? 0 : message.trim().split("\\s+").length;
        String what = switch (category) {
            case "refund_request" -> "Customer is requesting a refund";
            case "question" -> "Customer has a product question";
            default -> "Customer reports a problem";
        };
        return what + " regarding " + order + " (" + words + "-word message).";
    }

    private static String extractMessage(String prompt) {
        Matcher m = FENCED.matcher(prompt);
        return m.find() ? m.group(1) : prompt;
    }

    private static int tokens(String s) {
        return s == null || s.isBlank() ? 0 : Math.max(1, (int) Math.ceil(s.trim().split("\\s+").length * 1.3));
    }
}
