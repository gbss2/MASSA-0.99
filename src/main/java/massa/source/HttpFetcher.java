package massa.source;

import java.io.IOException;
import java.net.URI;

/** Busca o corpo de uma URL; permite trocar a rede por fixtures nos testes. */
public interface HttpFetcher {
    String get(URI uri) throws IOException, InterruptedException;
}
