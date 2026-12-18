package massa.source;

import java.io.IOException;
import java.net.URI;
import java.util.Map;

/** Busca o corpo de uma URL; permite trocar a rede por fixtures nos testes. */
public interface HttpFetcher {
    String get(URI uri) throws IOException, InterruptedException;

    /** POST com corpo JSON; so as implementacoes que falam com APIs de lote precisam dele. */
    default String postJson(URI uri, String body) throws IOException, InterruptedException {
        throw new UnsupportedOperationException("POST nao suportado por " + getClass().getSimpleName());
    }

    /** POST com corpo JSON e cabecalhos extras (por exemplo Authorization); os valores nunca sao registrados. */
    default String postJson(URI uri, String body, Map<String, String> headers) throws IOException, InterruptedException {
        if (headers.isEmpty()) return postJson(uri, body);
        throw new UnsupportedOperationException("cabecalhos extras nao suportados por " + getClass().getSimpleName());
    }

    /** POST application/x-www-form-urlencoded. */
    default String postForm(URI uri, String body) throws IOException, InterruptedException {
        throw new UnsupportedOperationException("POST nao suportado por " + getClass().getSimpleName());
    }
}
