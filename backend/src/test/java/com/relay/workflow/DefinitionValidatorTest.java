package com.relay.workflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.relay.catalog.NodeCatalog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;

class DefinitionValidatorTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private DefinitionValidator validator;

    @BeforeEach
    void setUp() throws Exception {
        validator = new DefinitionValidator(new NodeCatalog(mapper));
    }

    private JsonNode wf(String nodesJson) throws Exception {
        return mapper.readTree("""
                {"id":"wf_t","name":"t","trigger":{"type":"manual"},"entry":"n1",
                 "limits":{"max_steps":5},"nodes":%s}""".formatted(nodesJson));
    }

    @Test
    void allFourSeedWorkflowsAreValid() throws Exception {
        JsonNode seeds = mapper.readTree(new ClassPathResource("data/seed_workflows.json").getInputStream());
        for (JsonNode def : seeds.path("workflows")) {
            ValidationResult r = validator.validateForPublish(def);
            assertThat(r.errors()).as(def.path("id").asText()).isEmpty();
        }
    }

    @Test
    void rejectsUnknownNodeType() throws Exception {
        ValidationResult r = validator.validateForPublish(wf("[{\"id\":\"n1\",\"type\":\"teleport\",\"params\":{},\"next\":null}]"));
        assertThat(r.valid()).isFalse();
        assertThat(r.errors().get(0).code()).isEqualTo("invalid_node_type");
        assertThat(r.errors().get(0).message()).contains("teleport");
    }

    @Test
    void rejectsMissingRequiredParam() throws Exception {
        ValidationResult r = validator.validateForPublish(wf("[{\"id\":\"n1\",\"type\":\"notify\",\"params\":{\"channel\":\"chat\"},\"next\":null}]"));
        assertThat(r.errors()).extracting(ValidationResult.Issue::code).containsOnly("missing_param");
        assertThat(r.errors()).extracting(ValidationResult.Issue::message)
                .anyMatch(m -> m.contains("'to'")).anyMatch(m -> m.contains("'message'"));
    }

    @Test
    void rejectsReferenceToNonexistentNode() throws Exception {
        ValidationResult r = validator.validateForPublish(wf("[{\"id\":\"n1\",\"type\":\"delay\",\"params\":{\"seconds\":1},\"next\":\"ghost\"}]"));
        assertThat(r.errors().get(0).code()).isEqualTo("invalid_reference");
        assertThat(r.errors().get(0).message()).contains("ghost");
    }

    @Test
    void rejectsEntryPointingToNonexistentNode() throws Exception {
        ObjectNode def = (ObjectNode) wf("[{\"id\":\"n1\",\"type\":\"delay\",\"params\":{\"seconds\":1},\"next\":null}]");
        def.put("entry", "nowhere");
        assertThat(validator.validateForPublish(def).errors().get(0).code()).isEqualTo("invalid_entry");
    }

    @Test
    void rejectsBadConditionBranchAndEnum() throws Exception {
        ValidationResult r = validator.validateForPublish(wf("""
                [{"id":"n1","type":"condition","params":{"left":"a","op":"approximately","right":"b"},
                  "on_true":"n1","on_false":"missing"}]"""));
        assertThat(r.errors()).extracting(ValidationResult.Issue::code)
                .contains("invalid_param_value", "invalid_reference");
    }

    @Test
    void allowsBackwardJumpsLoops() throws Exception {
        ValidationResult r = validator.validateForPublish(wf("""
                [{"id":"n1","type":"delay","params":{"seconds":1},"next":"n2"},
                 {"id":"n2","type":"condition","params":{"left":"a","op":"equals","right":"b"},"on_true":"n3","on_false":"n1"},
                 {"id":"n3","type":"notify","params":{"channel":"chat","to":"#x","message":"m"},"next":null}]"""));
        assertThat(r.valid()).isTrue();
    }

    @Test
    void warnsButAllowsUnguardedSensitiveNode() throws Exception {
        ValidationResult r = validator.validateForPublish(wf("""
                [{"id":"n1","type":"order_action","params":{"action":"refund","order_id":"ord_1"},"next":null}]"""));
        assertThat(r.valid()).isTrue();
        assertThat(r.warnings()).extracting(ValidationResult.Issue::code).containsExactly("unguarded_sensitive_node");
    }

    @Test
    void webhookTriggerNeedsSecret() throws Exception {
        ObjectNode def = (ObjectNode) wf("[{\"id\":\"n1\",\"type\":\"delay\",\"params\":{\"seconds\":1},\"next\":null}]");
        def.set("trigger", mapper.readTree("{\"type\":\"webhook\"}"));
        assertThat(validator.validateForPublish(def).errors().get(0).code()).isEqualTo("missing_trigger_config");
    }
}
