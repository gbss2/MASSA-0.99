package massa.source;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Cliente HTTP simples: timeout de 30 s, User-Agent fixo e 1 s entre chamadas. */
public final class SimpleHttpFetcher implements HttpFetcher {
    static final String USER_AGENT = "MASSA/0.99 (+https://github.com/gbss2/MASSA-0.99)";
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final long MIN_INTERVAL_MS = 1000;

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private long lastCallMs;

    @Override
    public String get(URI uri) throws IOException, InterruptedException {
        pace();
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(TIMEOUT)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            // sem a query: pode conter chave de API
            throw new IOException("HTTP " + resp.statusCode() + " " + uri.getScheme() + "://" + uri.getHost() + uri.getPath());
        }
        return resp.body();
    }

    private synchronized void pace() throws InterruptedException {
        long wait = lastCallMs + MIN_INTERVAL_MS - System.currentTimeMillis();
        if (wait > 0) Thread.sleep(wait);
        lastCallMs = System.currentTimeMillis();
    }
}
