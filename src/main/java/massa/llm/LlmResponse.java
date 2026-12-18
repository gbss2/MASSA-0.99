package massa.llm;

/** Resposta de um modelo de linguagem, com contagem de tokens e tempo de parede. */
public record LlmResponse(String text, int inputTokens, int outputTokens, long millis) {}
