package com.relay.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.relay.config.RelayProperties;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

/**
 * Calls any OpenAI-compatible {@code /chat/completions} endpoint with a hard timeout.
 * Works with Groq, OpenAI, Google Gemini (OpenAI endpoint), Ollama, LM Studio and scripts/mock_provider.py.
 */
public class OpenAiCompatibleProvider implements AiProvider {

    private final HttpClient client;
    private final ObjectMapper mapper;
    private final RelayProperties.Ai cfg;

    public OpenAiCompatibleProvider(HttpClient client, ObjectMapper mapper, RelayProperties.Ai cfg) {
        this.client = client;
        this.mapper = mapper;
        this.cfg = cfg;
    }

    @Override
    public String name() { return "openai-compatible:" + cfg.model(); }

    @Override
    public AiCompletion complete(String systemPrompt, String userPrompt, JsonNode outputSchema) throws AiProviderException {
        ObjectNode body = mapper.createObjectNode();
        body.put("model", cfg.model());
        body.put("temperature", 0);
        ArrayNode messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", systemPrompt);
        messages.addObject().put("role", "user").put("content", userPrompt);
        if (cfg.jsonMode()) body.putObject("response_format").put("type", "json_object");

        String base = cfg.baseUrl().endsWith("/") ? cfg.baseUrl().substring(0, cfg.baseUrl().length() - 1) : cfg.baseUrl();
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(base + "/chat/completions"))
                .timeout(Duration.ofMillis(cfg.timeoutMs()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        if (cfg.apiKey() != null && !cfg.apiKey().isBlank()) req.header("Authorization", "Bearer " + cfg.apiKey());

        HttpResponse<String> resp;
        try {
            resp = client.send(req.build(), HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException e) {
            throw new AiProviderException("Model provider timed out after " + cfg.timeoutMs() + " ms", true);
        } catch (IOException e) {
            throw new AiProviderException("Model provider unreachable: " + e.getMessage(), true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiProviderException("Interrupted calling model provider", true);
        }
        int status = resp.statusCode();
        if (status == 429 || status >= 500) {
            throw new AiProviderException("Model provider returned " + status, true);
        }
        if (status >= 400) {
            // Do not echo the response body: some providers reflect request headers (credentials) in errors.
            throw new AiProviderException("Model provider rejected the request with HTTP " + status, false);
        }
        try {
            JsonNode json = mapper.readTree(resp.body());
            String text = json.path("choices").path(0).path("message").path("content").asText("");
            JsonNode usage = json.path("usage");
            return new AiCompletion(text, usage.path("prompt_tokens").asInt(0),
                    usage.path("completion_tokens").asInt(0), json.path("model").asText(cfg.model()));
        } catch (IOException e) {
            throw new AiProviderException("Model provider returned a non-JSON envelope", true);
        }
    }
}
