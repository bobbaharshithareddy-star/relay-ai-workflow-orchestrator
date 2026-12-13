package com.relay.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-process stand-in for scripts/mock_world.py used by engine tests: same endpoints, same
 * Idempotency-Key replay semantics, same ledger idea, plus failure injection.
 */
public class FakeWorld implements AutoCloseable {

    public record Entry(String action, JsonNode payload, String idempotencyKey, boolean replayed, int status) {}

    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpServer server;
    private final List<Entry> ledger = new CopyOnWriteArrayList<>();
    private final Map<String, String> idem = new ConcurrentHashMap<>();
    private final AtomicInteger failNext = new AtomicInteger();
    private final Set<String> refunded = ConcurrentHashMap.newKeySet();

    public FakeWorld() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    public String url() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

    public List<Entry> ledger() { return ledger; }

    public long executed(String action) {
        return ledger.stream().filter(e -> e.action().equals(action) && !e.replayed() && e.status() < 300).count();
    }

    public long replayed(String action) {
        return ledger.stream().filter(e -> e.action().equals(action) && e.replayed()).count();
    }

    public void failNext(int n) { failNext.set(n); }

    public void reset() { ledger.clear(); idem.clear(); refunded.clear(); failNext.set(0); }

    /** Lets a test simulate "the side effect landed but the worker died before persisting it". */
    public void send(String path, String body, String key) throws Exception {
        var req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url() + path))
                .header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build();
        java.net.http.HttpClient.newHttpClient().send(req, java.net.http.HttpResponse.BodyHandlers.ofString());
    }

    private void handle(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod();
        if ("GET".equals(method) && path.startsWith("/orders/")) {
            String id = path.split("/")[2];
            respond(ex, 200, "{\"order_id\":\"" + id + "\",\"status\":\"processing\",\"amount_usd\":45.5}", false);
            return;
        }
        if (failNext.get() > 0 && failNext.getAndDecrement() > 0) {
            respond(ex, 503, "{\"error\":{\"message\":\"down (injected)\"}}", false);
            return;
        }
        JsonNode payload = mapper.readTree(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        String action;
        String result;
        int status = 200;
        if (path.equals("/email/send")) {
            action = "email.send";
            result = "{\"delivered\":true,\"notification_id\":\"eml_" + UUID.randomUUID().toString().substring(0, 8) + "\"}";
        } else if (path.equals("/chat/message")) {
            action = "chat.message";
            result = "{\"delivered\":true,\"notification_id\":\"msg_" + UUID.randomUUID().toString().substring(0, 8) + "\"}";
        } else if (path.equals("/shipments")) {
            action = "shipment.create";
            status = 201;
            result = "{\"shipment_id\":\"shp_" + UUID.randomUUID().toString().substring(0, 8) + "\",\"status\":\"created\"}";
        } else if (path.endsWith("/refund")) {
            action = "order.refund";
            String id = path.split("/")[2];
            result = "{\"status\":\"refunded\",\"reference_id\":\"ref_" + UUID.randomUUID().toString().substring(0, 8) + "\"}";
            if (!idemHas(ex) && !refunded.add(id)) {
                status = 409;
                result = "{\"error\":{\"message\":\"already refunded\"}}";
            }
        } else {
            respond(ex, 404, "{\"error\":{\"message\":\"unknown path\"}}", false);
            return;
        }
        String key = ex.getRequestHeaders().getFirst("Idempotency-Key");
        if (key != null && idem.containsKey(key)) {
            ledger.add(new Entry(action, payload, key, true, 200));
            respond(ex, Integer.parseInt(idem.get(key).substring(0, 3)), idem.get(key).substring(3), true);
            return;
        }
        ledger.add(new Entry(action, payload, key, false, status));
        if (key != null && status < 300) idem.put(key, status + result);
        respond(ex, status, result, false);
    }

    private boolean idemHas(HttpExchange ex) {
        String key = ex.getRequestHeaders().getFirst("Idempotency-Key");
        return key != null && idem.containsKey(key);
    }

    private void respond(HttpExchange ex, int status, String body, boolean replayed) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        if (replayed) ex.getResponseHeaders().add("x-mockworld-replayed", "true");
        ex.sendResponseHeaders(status, bytes.length);
        ex.getResponseBody().write(bytes);
        ex.close();
    }

    @Override
    public void close() { server.stop(0); }
}
