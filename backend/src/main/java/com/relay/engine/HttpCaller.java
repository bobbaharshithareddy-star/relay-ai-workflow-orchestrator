package com.relay.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.TextNode;
import com.relay.config.RelayProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;

/**
 * Outbound HTTP for nodes (mock world + http_request). Every call has a timeout, and failures are
 * classified for the engine: timeouts / connection errors / 5xx / 408 / 429 are transient (retry with
 * backoff, same idempotency key), other 4xx are permanent.
 */
@Component
public class HttpCaller {

    public record Result(int status, JsonNode body, boolean replayed) {}

    private final HttpClient client;
    private final ObjectMapper mapper;
    private final Duration timeout;

    public HttpCaller(HttpClient client, ObjectMapper mapper, RelayProperties props) {
        this.client = client;
        this.mapper = mapper;
        this.timeout = Duration.ofMillis(props.http().readTimeoutMs());
    }

    public Result call(String method, String url, JsonNode body, Map<String, String> headers, String idempotencyKey)
            throws StepException {
        HttpRequest.Builder b;
        try {
            b = HttpRequest.newBuilder(URI.create(url)).timeout(timeout);
        } catch (IllegalArgumentException e) {
            throw StepException.permanent("invalid_url", "Invalid URL '" + url + "': " + e.getMessage());
        }
        b.header("Accept", "application/json");
        if (headers != null) headers.forEach(b::header);
        if (idempotencyKey != null) b.header("Idempotency-Key", idempotencyKey);
        String m = method.toUpperCase();
        if ("GET".equals(m) || "DELETE".equals(m) && (body == null || body.isNull())) {
            b.method(m, HttpRequest.BodyPublishers.noBody());
        } else {
            b.header("Content-Type", "application/json");
            String payload = body == null || body.isNull() || body.isMissingNode() ? "{}" : body.toString();
            b.method(m, HttpRequest.BodyPublishers.ofString(payload));
        }

        HttpResponse<String> resp;
        try {
            resp = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException e) {
            throw StepException.transientError("timeout", m + " " + url + " timed out after " + timeout.toMillis() + " ms");
        } catch (IOException e) {
            throw StepException.transientError("connection_error", m + " " + url + " failed: "
                    + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw StepException.transientError("interrupted", m + " " + url + " interrupted");
        }

        JsonNode parsed = parse(resp.body());
        int status = resp.statusCode();
        boolean replayed = resp.headers().firstValue("x-mockworld-replayed").map("true"::equalsIgnoreCase).orElse(false);
        if (status >= 500 || status == 408 || status == 429) {
            throw StepException.transientError("http_" + status, m + " " + url + " returned " + status + ": " + abbreviate(resp.body()));
        }
        if (status >= 400) {
            throw StepException.permanent("http_" + status, m + " " + url + " returned " + status + ": " + abbreviate(resp.body()));
        }
        return new Result(status, parsed, replayed);
    }

    private JsonNode parse(String body) {
        if (body == null || body.isBlank()) return mapper.createObjectNode();
        try {
            return mapper.readTree(body);
        } catch (IOException e) {
            return TextNode.valueOf(body);
        }
    }

    private static String abbreviate(String s) {
        if (s == null) return "";
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }
}
