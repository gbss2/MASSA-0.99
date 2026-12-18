package massa.llm;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Modelo falso para testes: devolve respostas enfileiradas e guarda os pedidos recebidos. */
public final class FakeLlmClient implements LlmClient {
    private final Deque<String> answers = new ArrayDeque<>();
    private final List<LlmRequest> requests = new ArrayList<>();
    private final boolean local;
    private final String modelId;

    public FakeLlmClient(boolean local, String... answers) {
        this.local = local;
        this.modelId = local ? "fake-local" : "fake-externo";
        this.answers.addAll(List.of(answers));
    }

    public FakeLlmClient answer(String text) {
        answers.add(text);
        return this;
    }

    public List<LlmRequest> requests() {
        return requests;
    }

    @Override
    public LlmResponse complete(LlmRequest r) throws IOException {
        requests.add(r);
        if (answers.isEmpty()) throw new IOException("FakeLlmClient sem resposta enfileirada");
        String a = answers.poll();
        return new LlmResponse(a, r.fullText().length() / 4, a.length() / 4, 1);
    }

    @Override
    public String modelId() {
        return modelId;
    }

    @Override
    public boolean isLocal() {
        return local;
    }
}
