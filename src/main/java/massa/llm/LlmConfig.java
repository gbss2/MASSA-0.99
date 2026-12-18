package massa.llm;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.function.Function;
import massa.source.HostPolicy;
import massa.source.HttpGateway;

/** Bloco {@code llm} da configuracao. */
public record LlmConfig(boolean enabled, URI baseUrl, String model, String apiKeyEnv, int maxTokens, Duration timeout) {
    public static final String DISABLED_MESSAGE = "Agentes de IA desligados (llm.enabled=false)";

    /** Agente pedido com {@code llm.enabled=false}; o CLI sai com codigo 2. */
    public static final class DisabledException extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        public DisabledException() {
            super(DISABLED_MESSAGE);
        }
    }

    @SuppressWarnings("unchecked")
    public static LlmConfig from(Map<String, Object> config) {
        Map<String, Object> m = (Map<String, Object>) config.getOrDefault("llm", Map.of());
        return new LlmConfig(Boolean.TRUE.equals(m.get("enabled")),
                URI.create(String.valueOf(m.getOrDefault("base_url", "http://127.0.0.1:11434/v1"))),
                String.valueOf(m.getOrDefault("model", "")),
                String.valueOf(m.getOrDefault("api_key_env", "MASSA_LLM_API_KEY")),
                ((Number) m.getOrDefault("max_tokens", 1024)).intValue(),
                Duration.ofSeconds(((Number) m.getOrDefault("timeout_seconds", 300)).longValue()));
    }

    /** Falha com {@link DisabledException} se os agentes estiverem desligados. */
    public LlmConfig requireEnabled() {
        if (!enabled) throw new DisabledException();
        return this;
    }

    /** Cria o cliente configurado; a chave e lida da variavel de ambiente indicada, nunca do arquivo. */
    public LlmClient client(Function<String, String> env) {
        requireEnabled();
        HttpGateway gw = new HttpGateway(Map.of(), new HostPolicy(5, 2, timeout));
        return new OpenAiCompatibleClient(gw, baseUrl, model, env.apply(apiKeyEnv));
    }
}
