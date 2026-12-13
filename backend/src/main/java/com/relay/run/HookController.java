package com.relay.run;

import com.fasterxml.jackson.databind.JsonNode;
import com.relay.common.Json;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Public webhook endpoint. Authenticated only by the workflow's secret in X-Relay-Secret. */
@RestController
public class HookController {

    private final RunService runs;

    public HookController(RunService runs) {
        this.runs = runs;
    }

    @PostMapping("/hooks/{workflowId}")
    public ResponseEntity<Map<String, Object>> hook(@PathVariable String workflowId,
                                                    @RequestHeader(value = "X-Relay-Secret", required = false) String secret,
                                                    @RequestBody(required = false) JsonNode body) {
        RunEntity run = runs.triggerWebhook(workflowId, secret, body == null ? Json.object() : body);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(RunView.accepted(run));
    }
}
