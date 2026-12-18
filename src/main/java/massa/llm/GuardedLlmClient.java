package massa.llm;

import java.io.IOException;

/**
 * Unico tipo de cliente que os agentes recebem. Com modelo local tudo passa; com modelo externo so passam
 * pedidos criados por {@link PayloadGuard#externalRequest}, e o texto e conferido de novo antes do envio.
 */
public final class GuardedLlmClient implements LlmClient {
    private final LlmClient delegate;
    private final PayloadGuard guard;

    public GuardedLlmClient(LlmClient delegate, PayloadGuard guard) {
        if (delegate instanceof GuardedLlmClient) throw new IllegalArgumentException("cliente ja protegido");
        this.delegate = delegate;
        this.guard = guard;
    }

    public PayloadGuard guard() {
        return guard;
    }

    @Override
    public LlmResponse complete(LlmRequest r) throws IOException {
        if (!delegate.isLocal()) {
            if (!guard.consume(r)) throw new SecurityException(PayloadGuard.NOT_AUTHORIZED);
            guard.checkText(r.fullText());
        }
        return delegate.complete(r);
    }

    @Override
    public String modelId() {
        return delegate.modelId();
    }

    @Override
    public boolean isLocal() {
        return delegate.isLocal();
    }
}
