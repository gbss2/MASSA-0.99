package massa.llm;

/**
 * Pedido a um modelo de linguagem.
 *
 * @param system instrucao de sistema
 * @param user conteudo do usuario
 * @param jsonSchemaOrNull esquema JSON esperado na resposta, ou {@code null} para texto livre
 * @param maxTokens limite de tokens da resposta
 */
public record LlmRequest(String system, String user, String jsonSchemaOrNull, int maxTokens) {
    public LlmRequest {
        if (system == null || user == null) throw new IllegalArgumentException("system e user sao obrigatorios");
        if (maxTokens < 1) throw new IllegalArgumentException("maxTokens < 1");
    }

    /** Texto completo enviado, usado no hash de auditoria e nas verificacoes do guarda. */
    public String fullText() {
        return system + "\n" + user + (jsonSchemaOrNull == null ? "" : "\n" + jsonSchemaOrNull);
    }
}
