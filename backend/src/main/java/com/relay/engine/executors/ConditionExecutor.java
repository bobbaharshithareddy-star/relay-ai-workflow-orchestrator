package com.relay.engine.executors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.relay.common.Json;
import com.relay.engine.*;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/** {@code condition}: equals / not_equals / contains on text; greater_than / less_than numerically. */
@Component
public class ConditionExecutor implements NodeExecutor {

    @Override
    public String type() { return "condition"; }

    @Override
    public NodeOutcome execute(NodeContext ctx) throws StepException {
        String left = asText(ctx.params().path("left"));
        String right = asText(ctx.params().path("right"));
        String op = ctx.text("op");
        boolean result = evaluate(left, op, right);
        ObjectNode out = Json.object();
        out.put("result", result);
        return NodeOutcome.Completed.of(out);
    }

    public static boolean evaluate(String left, String op, String right) throws StepException {
        return switch (op) {
            case "equals" -> left.equals(right);
            case "not_equals" -> !left.equals(right);
            case "contains" -> left.contains(right);
            case "greater_than" -> number(left, op).compareTo(number(right, op)) > 0;
            case "less_than" -> number(left, op).compareTo(number(right, op)) < 0;
            default -> throw StepException.permanent("invalid_operator", "Unknown condition operator '" + op + "'");
        };
    }

    private static BigDecimal number(String s, String op) throws StepException {
        try {
            return new BigDecimal(s.trim());
        } catch (NumberFormatException e) {
            throw StepException.permanent("not_a_number", "Condition '" + op + "' needs numeric operands, got '" + s + "'");
        }
    }

    private static String asText(JsonNode v) {
        if (v == null || v.isMissingNode() || v.isNull()) return "";
        return v.isValueNode() ? v.asText() : v.toString();
    }
}
