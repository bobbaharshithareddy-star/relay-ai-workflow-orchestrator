package com.relay.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/** Validates AI output against the node's {@code output_schema} (JSON Schema draft 2020-12 semantics). */
@Component
public class SchemaValidator {

    private final JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);

    /** @return human-readable violations; empty means valid. */
    public List<String> validate(JsonNode schema, JsonNode instance) {
        JsonSchema s = factory.getSchema(schema);
        Set<ValidationMessage> errors = s.validate(instance);
        return errors.stream().map(ValidationMessage::getMessage).sorted().toList();
    }
}
