package com.relay.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TemplateResolverTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode ctx() throws Exception {
        return mapper.readTree("""
                {"trigger":{"body":{"email":"maya@example.com","amount_usd":250,"items":[{"sku":"A1"}]}},
                 "nodes":{"classify":{"output":{"category":"complaint","priority":"high"}},
                          "ship":{"output":{"body":{"shipment_id":"shp_1"}}}}}""");
    }

    @Test
    void interpolatesTriggerAndNodeOutputs() throws Exception {
        JsonNode r = TemplateResolver.resolve(mapper.valueToTree(
                "[{{nodes.classify.output.priority}}] for {{trigger.body.email}}"), ctx());
        assertThat(r.asText()).isEqualTo("[high] for maya@example.com");
    }

    @Test
    void wholeStringTemplateKeepsJsonType() throws Exception {
        JsonNode r = TemplateResolver.resolve(mapper.valueToTree("{{trigger.body.amount_usd}}"), ctx());
        assertThat(r.isNumber()).isTrue();
        assertThat(r.asInt()).isEqualTo(250);
    }

    @Test
    void resolvesNestedObjectsArraysAndIndexes() throws Exception {
        JsonNode params = mapper.readTree("""
                {"url":"http://w/{{nodes.ship.output.body.shipment_id}}","body":{"sku":"{{trigger.body.items.0.sku}}"}}""");
        JsonNode r = TemplateResolver.resolve(params, ctx());
        assertThat(r.path("url").asText()).isEqualTo("http://w/shp_1");
        assertThat(r.path("body").path("sku").asText()).isEqualTo("A1");
    }

    @Test
    void dollarSignsAndPlainTextAreLeftAlone() throws Exception {
        JsonNode r = TemplateResolver.resolve(mapper.valueToTree("Expense of ${{trigger.body.amount_usd}} ok"), ctx());
        assertThat(r.asText()).isEqualTo("Expense of $250 ok");
    }

    @Test
    void unresolvablePathFailsLoudly() {
        assertThatThrownBy(() -> TemplateResolver.resolve(mapper.valueToTree("{{nodes.missing.output.x}}"), ctx()))
                .isInstanceOf(TemplateResolver.TemplateException.class)
                .hasMessageContaining("nodes.missing");
    }
}
