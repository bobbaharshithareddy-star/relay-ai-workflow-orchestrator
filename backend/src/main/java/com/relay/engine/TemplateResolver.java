package com.relay.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;

import java.util.Iterator;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves {@code {{path}}} references against the run context
 * ({@code trigger.body.*}, {@code nodes.<id>.output.*}, {@code run.id}).
 *
 * <p>Rules: path lookups only (no expressions). A string that is exactly one template keeps the referenced
 * value's JSON type (so numbers stay numbers); templates embedded in text are interpolated as text.
 * An unresolvable path fails with {@link TemplateException} - it never silently renders an empty string.
 */
public final class TemplateResolver {

    private static final Pattern TEMPLATE = Pattern.compile("\\{\\{\\s*([^{}]+?)\\s*}}");

    private TemplateResolver() {}

    public static class TemplateException extends Exception {
        public TemplateException(String message) { super(message); }
    }

    public static JsonNode resolve(JsonNode value, JsonNode context) throws TemplateException {
        if (value == null || value.isNull() || value.isMissingNode()) return value;
        if (value.isTextual()) return resolveString(value.asText(), context);
        if (value.isObject()) {
            ObjectNode out = JsonNodeFactory.instance.objectNode();
            Iterator<Map.Entry<String, JsonNode>> it = value.fields();
            while (it.hasNext()) {
                var e = it.next();
                out.set(e.getKey(), resolve(e.getValue(), context));
            }
            return out;
        }
        if (value.isArray()) {
            ArrayNode out = JsonNodeFactory.instance.arrayNode();
            for (JsonNode v : value) out.add(resolve(v, context));
            return out;
        }
        return value;
    }

    static JsonNode resolveString(String s, JsonNode context) throws TemplateException {
        Matcher whole = TEMPLATE.matcher(s);
        if (whole.matches()) {
            return lookup(whole.group(1), context).deepCopy();
        }
        Matcher m = TEMPLATE.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            JsonNode v = lookup(m.group(1), context);
            String text = v.isNull() ? "" : v.isValueNode() ? v.asText() : v.toString();
            m.appendReplacement(sb, Matcher.quoteReplacement(text));
        }
        m.appendTail(sb);
        return TextNode.valueOf(sb.toString());
    }

    static JsonNode lookup(String path, JsonNode context) throws TemplateException {
        JsonNode cur = context;
        String[] parts = path.trim().split("\\.");
        StringBuilder walked = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) throw new TemplateException("Malformed template reference '{{" + path + "}}'");
            if (walked.length() > 0) walked.append('.');
            walked.append(part);
            JsonNode next;
            if (cur.isArray() && part.matches("\\d+")) {
                next = cur.path(Integer.parseInt(part));
            } else if (cur.isObject()) {
                next = cur.path(part);
            } else {
                next = null;
            }
            if (next == null || next.isMissingNode()) {
                throw new TemplateException("Unresolvable template reference '{{" + path + "}}': '" + walked + "' does not exist");
            }
            cur = next;
        }
        return cur;
    }
}
