package com.relay.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.relay.ai.AiProvider;
import com.relay.ai.MockAiProvider;
import com.relay.catalog.NodeCatalog;
import com.relay.common.ApiException;
import com.relay.config.RelayProperties;
import com.relay.engine.WorkerLoop;
import com.relay.run.RunRepository;
import com.relay.run.RunStatus;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/**
 * Console helpers: node catalog, sample payloads, engine stats, mock-AI mode switch and a thin proxy to
 * the mock world's ledger/admin endpoints (the browser cannot call the mock world directly: no CORS).
 */
@RestController
public class AdminController {

    private final NodeCatalog catalog;
    private final ObjectMapper mapper;
    private final AiProvider aiProvider;
    private final RelayProperties props;
    private final HttpClient http;
    private final RunRepository runs;
    private final WorkerLoop worker;
    private final List<JsonNode> samples = new ArrayList<>();

    public AdminController(NodeCatalog catalog, ObjectMapper mapper, AiProvider aiProvider, RelayProperties props,
                           HttpClient http, RunRepository runs, WorkerLoop worker) throws Exception {
        this.catalog = catalog;
        this.mapper = mapper;
        this.aiProvider = aiProvider;
        this.props = props;
        this.http = http;
        this.runs = runs;
        this.worker = worker;
        try (var reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource("data/sample_payloads.jsonl").getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isBlank()) samples.add(mapper.readTree(line));
            }
        }
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("status", "ok", "service", "relay");
    }

    @GetMapping("/catalog")
    public JsonNode catalog() {
        return catalog.raw();
    }

    @GetMapping("/samples")
    public List<JsonNode> samples(@RequestParam(required = false) String workflowId) {
        if (workflowId == null) return samples;
        return samples.stream().filter(s -> workflowId.equals(s.path("workflow").asText())).toList();
    }

    @GetMapping("/admin/stats")
    public Map<String, Object> stats() {
        Map<String, Object> counts = new LinkedHashMap<>();
        for (RunStatus s : RunStatus.values()) counts.put(s.api(), runs.countByStatus(s));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("runs_by_status", counts);
        m.put("worker_id", worker.workerId());
        m.put("worker_enabled", props.worker().enabled());
        m.put("worker_in_flight", worker.inFlightCount());
        m.put("ai_provider", aiProvider.name());
        m.put("ai_mock_mode", aiProvider instanceof MockAiProvider mock ? mock.mode().name().toLowerCase() : null);
        m.put("mock_world_url", props.mockWorldBase());
        return m;
    }

    /** Switch the mock model between normal | repair_once | always_invalid (demo of schema enforcement). */
    @PostMapping("/admin/ai/mock-mode")
    public Map<String, Object> setMockMode(@RequestBody JsonNode body) {
        if (!(aiProvider instanceof MockAiProvider mock)) {
            throw ApiException.badRequest("not_mock_provider", "Mock mode only applies when RELAY_AI_PROVIDER=mock");
        }
        try {
            mock.setMode(MockAiProvider.Mode.valueOf(body.path("mode").asText("normal").toUpperCase()));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("invalid_mode", "mode must be normal, repair_once or always_invalid");
        }
        return Map.of("ai_mock_mode", mock.mode().name().toLowerCase());
    }

    @GetMapping("/admin/world/ledger")
    public ResponseEntity<JsonNode> ledger() { return world("GET", "/admin/ledger", null); }

    @PostMapping("/admin/world/reset")
    public ResponseEntity<JsonNode> resetWorld() { return world("POST", "/admin/reset", "{}"); }

    @GetMapping("/admin/world/config")
    public ResponseEntity<JsonNode> worldConfig() { return world("GET", "/admin/config", null); }

    @PostMapping("/admin/world/config")
    public ResponseEntity<JsonNode> setWorldConfig(@RequestBody JsonNode body) { return world("POST", "/admin/config", body.toString()); }

    private ResponseEntity<JsonNode> world(String method, String path, String body) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(props.mockWorldBase() + path))
                    .timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json");
            b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            return ResponseEntity.status(r.statusCode()).body(mapper.readTree(r.body()));
        } catch (Exception e) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_GATEWAY, "mock_world_unreachable",
                    "Mock world not reachable at " + props.mockWorldBase() + " - start it with: python3 scripts/mock_world.py --port 9210");
        }
    }
}
