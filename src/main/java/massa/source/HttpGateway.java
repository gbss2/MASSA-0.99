package massa.source;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.IntervalBiFunction;
import io.github.resilience4j.core.functions.CheckedSupplier;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Acesso HTTP com limite de taxa, repeticao com backoff e circuit breaker por host (F-14, F-19).
 * Nunca registra a URL com query, que pode conter chave de API.
 */
public final class HttpGateway implements HttpFetcher {
    static final Set<Integer> RETRYABLE = Set.of(429, 500, 502, 503, 504);
    static final Duration MAX_RETRY_AFTER = Duration.ofSeconds(120);

    private final Map<String, HostPolicy> byHost;
    private final HostPolicy defaultPolicy;
    private final Duration baseBackoff;
    private final Map<String, Guards> guards = new ConcurrentHashMap<>();
    // HTTP/1.1 fixo: em 18/12/2026 o rest.ensembl.org devolveu "Broken pipe" ao cliente HTTP/2 do Java
    // (curl em HTTP/2 e o mesmo cliente em HTTP/1.1 funcionaram). As APIs usadas nao precisam de HTTP/2.
    private final HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NORMAL) // NORMAL nao segue https -> http
            .build();
    private final String userAgent;

    public HttpGateway(Map<String, HostPolicy> byHost, HostPolicy defaultPolicy) {
        this(byHost, defaultPolicy, Duration.ofSeconds(1));
    }

    HttpGateway(Map<String, HostPolicy> byHost, HostPolicy defaultPolicy, Duration baseBackoff) {
        this.byHost = Map.copyOf(byHost);
        this.defaultPolicy = defaultPolicy;
        this.baseBackoff = baseBackoff;
        String v = HttpGateway.class.getPackage().getImplementationVersion();
        this.userAgent = "MASSA/" + (v == null ? "0.99" : v);
    }

    public static Map<String, HostPolicy> defaults() {
        Duration t = Duration.ofSeconds(30);
        return Map.of(
                "api.ncbi.nlm.nih.gov", new HostPolicy(1, 4, t),
                "eutils.ncbi.nlm.nih.gov", new HostPolicy(3, 4, t), // 10 se MASSA_NCBI_API_KEY existir
                "rest.ensembl.org", new HostPolicy(10, 4, Duration.ofSeconds(120)),
                "grch37.rest.ensembl.org", new HostPolicy(10, 4, Duration.ofSeconds(120)),
                "myvariant.info", new HostPolicy(1, 4, Duration.ofSeconds(60)),
                "rest.genenames.org", new HostPolicy(5, 4, t),
                "api.clinpgx.org", new HostPolicy(2, 4, t),
                "www.ebi.ac.uk", new HostPolicy(5, 4, t),
                "biit.cs.ut.ee", new HostPolicy(1, 4, Duration.ofSeconds(120)));
    }

    @Override
    public String get(URI uri) throws IOException, InterruptedException {
        return send(uri, HttpRequest.newBuilder(uri).GET());
    }

    @Override
    public String postJson(URI uri, String body) throws IOException, InterruptedException {
        return send(uri, HttpRequest.newBuilder(uri).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    @Override
    public String postJson(URI uri, String body, Map<String, String> headers) throws IOException, InterruptedException {
        HttpRequest.Builder b = HttpRequest.newBuilder(uri).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        headers.forEach(b::header);
        return send(uri, b);
    }

    @Override
    public String postForm(URI uri, String body) throws IOException, InterruptedException {
        return send(uri, HttpRequest.newBuilder(uri).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    HostPolicy policyFor(String host) {
        return byHost.getOrDefault(host, defaultPolicy);
    }

    private String send(URI uri, HttpRequest.Builder builder) throws IOException, InterruptedException {
        String host = uri.getHost();
        HostPolicy policy = policyFor(host);
        Guards g = guards.computeIfAbsent(host, h -> new Guards(h, policy));
        HttpRequest req = builder.timeout(policy.timeout())
                .header("User-Agent", userAgent)
                .header("Accept", "application/json")
                .build();
        CheckedSupplier<String> call = () -> once(req, uri);
        call = RateLimiter.decorateCheckedSupplier(g.limiter, call);
        call = CircuitBreaker.decorateCheckedSupplier(g.breaker, call);
        call = Retry.decorateCheckedSupplier(g.retry, call);
        try {
            return call.get();
        } catch (IOException | InterruptedException e) {
            throw e;
        } catch (CallNotPermittedException e) {
            throw new IOException("circuito aberto para " + host);
        } catch (Throwable e) {
            throw new IOException("falha em " + safe(uri) + ": " + e.getClass().getSimpleName(), e);
        }
    }

    private String once(HttpRequest req, URI uri) throws IOException, InterruptedException {
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        int code = resp.statusCode();
        if (code >= 200 && code < 300) return resp.body();
        String msg = "HTTP " + code + " " + safe(uri);
        if (RETRYABLE.contains(code)) {
            Duration after = code == 429 ? retryAfter(resp) : null;
            throw new RetryableStatusException(msg, after);
        }
        throw new HttpStatusException(msg);
    }

    static String safe(URI uri) {
        return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : "") + uri.getPath();
    }

    private static Duration retryAfter(HttpResponse<String> resp) {
        return resp.headers().firstValue("Retry-After").map(v -> {
            try {
                Duration d = Duration.ofSeconds(Long.parseLong(v.trim()));
                return d.compareTo(MAX_RETRY_AFTER) > 0 ? MAX_RETRY_AFTER : d;
            } catch (NumberFormatException e) {
                return null; // formato de data HTTP: usa o backoff normal
            }
        }).orElse(null);
    }

    /** Status de erro que nao se repete (4xx exceto 429, e demais nao listados). */
    static final class HttpStatusException extends IOException {
        private static final long serialVersionUID = 1L;

        HttpStatusException(String msg) { super(msg); }
    }

    /** Status que merece nova tentativa; pode trazer o Retry-After do servidor. */
    static final class RetryableStatusException extends IOException {
        private static final long serialVersionUID = 1L;
        final transient Duration retryAfter;

        RetryableStatusException(String msg, Duration retryAfter) {
            super(msg);
            this.retryAfter = retryAfter;
        }
    }

    private final class Guards {
        final RateLimiter limiter;
        final Retry retry;
        final CircuitBreaker breaker;

        Guards(String host, HostPolicy p) {
            limiter = RateLimiter.of(host, RateLimiterConfig.custom()
                    .limitForPeriod(p.requestsPerSecond())
                    .limitRefreshPeriod(Duration.ofSeconds(1))
                    .timeoutDuration(Duration.ofSeconds(60))
                    .build());
            IntervalBiFunction<Object> interval = (attempt, either) -> {
                if (either.isLeft() && either.getLeft() instanceof RetryableStatusException r && r.retryAfter != null) {
                    return r.retryAfter.toMillis();
                }
                double base = baseBackoff.toMillis() * Math.pow(2, attempt - 1);
                double jitter = 1 + 0.5 * (ThreadLocalRandom.current().nextDouble() * 2 - 1);
                return (long) (base * jitter);
            };
            retry = Retry.of(host, RetryConfig.custom()
                    .maxAttempts(p.maxAttempts())
                    .intervalBiFunction(interval)
                    .retryOnException(e -> e instanceof IOException && !(e instanceof HttpStatusException))
                    .build());
            breaker = CircuitBreaker.of(host, CircuitBreakerConfig.custom()
                    .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                    .slidingWindowSize(5)
                    .minimumNumberOfCalls(5)
                    .failureRateThreshold(100)
                    .waitDurationInOpenState(Duration.ofSeconds(60))
                    .recordExceptions(IOException.class)
                    .ignoreExceptions(HttpStatusException.class) // 404 nao indica host com problema
                    .build());
        }
    }
}
