package massa.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import massa.source.HttpFetcher;

/**
 * Cliente para servidores com a API de chat do OpenAI ({@code POST <base>/chat/completions}), o que cobre
 * servidores locais como Ollama, llama.cpp e vLLM. Temperatura sempre 0. A chave, quando existe, so vai no
 * cabecalho Authorization e nunca e registrada.
 */
public final class OpenAiCompatibleClient implements LlmClient {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpFetcher http;
    private final URI endpoint;
    private final String model;
    private final String apiKeyOrNull;
    private final boolean local;

    public OpenAiCompatibleClient(HttpFetcher http, URI baseUrl, String model, String apiKeyOrNull) {
        if (model == null || model.isBlank()) throw new IllegalArgumentException("llm.model vazio");
        String scheme = baseUrl.getScheme();
        this.local = isLocalHost(baseUrl.getHost());
        if (!"https".equals(scheme) && !("http".equals(scheme) && local)) {
            throw new IllegalArgumentException("llm.base_url precisa ser https (http so para 127.0.0.1 ou localhost)");
        }
        String base = baseUrl.toString();
        this.endpoint = URI.create((base.endsWith("/") ? base : base + "/") + "chat/completions");
        this.http = http;
        this.model = model;
        this.apiKeyOrNull = apiKeyOrNull == null || apiKeyOrNull.isBlank() ? null : apiKeyOrNull;
    }

    /** Host local: {@code 127.0.0.1} ou {@code localhost}. */
    public static boolean isLocalHost(String host) {
        return "127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host);
    }

    @Override
    public LlmResponse complete(LlmRequest r) throws IOException {
        ObjectNode body = JSON.createObjectNode();
        body.put("model", model);
        body.put("temperature", 0);
        body.put("max_tokens", r.maxTokens());
        String system = r.jsonSchemaOrNull() == null ? r.system()
                : r.system() + "\n\nEsquema JSON da resposta:\n" + r.jsonSchemaOrNull();
        var messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", system);
        messages.addObject().put("role", "user").put("content", r.user());
        if (r.jsonSchemaOrNull() != null) {
            body.putObject("response_format").put("type", "json_object");
        }
        Map<String, String> headers = apiKeyOrNull == null ? Map.of() : Map.of("Authorization", "Bearer " + apiKeyOrNull);
        long t0 = System.nanoTime();
        String raw;
        try {
            raw = http.postJson(endpoint, JSON.writeValueAsString(body), headers);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("chamada ao modelo interrompida", e);
        }
        long millis = (System.nanoTime() - t0) / 1_000_000;
        JsonNode root = JSON.readTree(raw);
        JsonNode content = root.path("choices").path(0).path("message").path("content");
        if (!content.isTextual()) throw new IOException("resposta do modelo sem choices[0].message.content");
        JsonNode usage = root.path("usage");
        return new LlmResponse(content.asText(), usage.path("prompt_tokens").asInt(0),
                usage.path("completion_tokens").asInt(0), millis);
    }

    @Override
    public String modelId() {
        return model;
    }

    @Override
    public boolean isLocal() {
        return local;
    }
}
