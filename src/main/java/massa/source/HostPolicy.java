package massa.source;

import java.time.Duration;

/** Limites de acesso a um host: requisicoes por segundo, tentativas e timeout. */
public record HostPolicy(int requestsPerSecond, int maxAttempts, Duration timeout) {
    public HostPolicy {
        if (requestsPerSecond < 1) throw new IllegalArgumentException("requestsPerSecond < 1");
        if (maxAttempts < 1) throw new IllegalArgumentException("maxAttempts < 1");
        if (timeout == null || timeout.isNegative() || timeout.isZero()) throw new IllegalArgumentException("timeout invalido");
    }
}
