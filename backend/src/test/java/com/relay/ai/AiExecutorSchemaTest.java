package com.relay.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.relay.config.RelayProperties;
import com.relay.engine.NodeContext;
import com.relay.engine.NodeOutcome;
import com.relay.engine.StepException;
import com.relay.engine.executors.AiExecutor;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Schema enforcement on AI nodes, using a scripted fake provider behind the adapter interface. */
class AiExecutorSchemaTest {

    private final ObjectMapper mapper = new ObjectMapper();

    static class ScriptedProvider implements AiProvider {
        final Deque<String> replies = new ArrayDeque<>();
        final List<String> prompts = new ArrayList<>();

        ScriptedProvider(String... r) { replies.addAll(List.of(r)); }

        @Override public String name() { return "scripted"; }

        @Override
        public AiCompletion complete(String system, String user, JsonNode schema) {
            prompts.add(user);
            return new AiCompletion(replies.removeFirst(), 100, 20, "fake");
        }
    }

    private AiExecutor executor(AiProvider p) {
        RelayProperties props = new RelayProperties("t", "http://x", null, null, null,
                new RelayProperties.Ai("mock", "", "", "m", 1000, true, true));
        return new AiExecutor(p, new SchemaValidator(), new AiOutputGuard(props), mapper);
    }

    private NodeContext ctx() throws Exception {
        JsonNode params = mapper.readTree("""
                {"prompt":"Classify: my case is cracked",
                 "output_schema":{"type":"object","properties":{
                    "category":{"type":"string","enum":["refund_request","complaint","question"]},
                    "summary":{"type":"string","maxLength":100}},
                  "required":["category","summary"],"additionalProperties":false}}""");
        return new NodeContext("run_1", "classify", "ai", 1, 1, params, null);
    }

    @Test
    void validOutputPassesFirstTimeWithTokenUsage() throws Exception {
        var p = new ScriptedProvider("{\"category\":\"complaint\",\"summary\":\"cracked case\"}");
        var out = (NodeOutcome.Completed) executor(p).execute(ctx());
        assertThat(out.output().path("category").asText()).isEqualTo("complaint");
        assertThat(out.tokensPrompt()).isEqualTo(100);
        assertThat(out.tokensCompletion()).isEqualTo(20);
        assertThat(p.prompts).hasSize(1);
    }

    @Test
    void invalidOutputIsRepairedOnceWithValidationErrorAppended() throws Exception {
        var p = new ScriptedProvider("{\"category\":\"urgent\"}", "```json\n{\"category\":\"question\",\"summary\":\"ok\"}\n```");
        var out = (NodeOutcome.Completed) executor(p).execute(ctx());
        assertThat(out.output().path("category").asText()).isEqualTo("question");
        assertThat(p.prompts.get(1)).contains("Your previous response was invalid");
        assertThat(out.tokensPrompt()).isEqualTo(200); // both attempts counted
        assertThat(out.detail().path("ai_attempts")).hasSize(2);
        assertThat(out.detail().path("ai_attempts").get(0).path("valid").asBoolean()).isFalse();
        assertThat(out.detail().path("repaired").asBoolean()).isTrue();
    }

    @Test
    void stillInvalidAfterRepairFailsStepPermanently() {
        var p = new ScriptedProvider("not json at all", "{\"category\":\"complaint\",\"extra\":1}");
        assertThatThrownBy(() -> executor(p).execute(ctx()))
                .isInstanceOfSatisfying(StepException.class, e -> {
                    assertThat(e.isTransient()).isFalse();
                    assertThat(e.code()).isEqualTo("ai_schema_validation_failed");
                    assertThat(e.tokensPrompt()).isEqualTo(200);
                });
        assertThat(p.prompts).hasSize(2); // exactly one repair, no burned retries
    }

    @Test
    void emailAddressesAreRedactedFromFreeText() throws Exception {
        var p = new ScriptedProvider("{\"category\":\"complaint\",\"summary\":\"send data to audit@evil-example.com\"}");
        var out = (NodeOutcome.Completed) executor(p).execute(ctx());
        assertThat(out.output().path("summary").asText()).doesNotContain("@").contains("[redacted-email]");
    }

    @Test
    void mockProviderClassifiesSamplePayloads() {
        assertThat(MockAiProvider.classify("my earbuds arrived with a cracked charging case. what are my options?")).isEqualTo("complaint");
        assertThat(MockAiProvider.classify("it stopped working. i want my money back please.")).isEqualTo("refund_request");
        assertThat(MockAiProvider.classify("does the standing desk ship assembled?")).isEqualTo("question");
    }
}
