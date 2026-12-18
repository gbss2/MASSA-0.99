package massa.llm;

import java.io.IOException;

/** Provedor de modelo de linguagem; isola o servico usado (ADR-11). */
public interface LlmClient {
    LlmResponse complete(LlmRequest r) throws IOException;

    String modelId();

    /** {@code true} quando o modelo roda nesta maquina (nenhum dado sai dela). */
    boolean isLocal();
}
