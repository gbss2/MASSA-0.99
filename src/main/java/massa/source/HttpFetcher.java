package massa.source;

import java.io.IOException;
import java.net.URI;

/** Busca o corpo de uma URL; permite trocar a rede por fixtures nos testes. */
public interface HttpFetcher {
    String get(URI uri) throws IOException, InterruptedException;

    /** POST com corpo JSON; so as implementacoes que falam com APIs de lote precisam dele. */
    default String postJson(URI uri, String body) throws IOException, InterruptedException {
        throw new UnsupportedOperationException("POST nao suportado por " + getClass().getSimpleName());
    }

    /** POST application/x-www-form-urlencoded. */
    default String postForm(URI uri, String body) throws IOException, InterruptedException {
        throw new UnsupportedOperationException("POST nao suportado por " + getClass().getSimpleName());
    }
}
