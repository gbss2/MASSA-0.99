package massa.source.dbsnp;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import massa.source.HttpFetcher;

/** HttpFetcher que le src/test/resources/fixtures/refsnp/<id>.json em vez da rede. */
public final class FixtureFetcher implements HttpFetcher {
    public final List<URI> calls = new ArrayList<>();

    @Override
    public String get(URI uri) throws IOException {
        calls.add(uri);
        String path = uri.getPath();
        String id = path.substring(path.lastIndexOf('/') + 1);
        try (InputStream in = FixtureFetcher.class.getResourceAsStream("/fixtures/refsnp/" + id + ".json")) {
            if (in == null) throw new IOException("HTTP 404 fixture ausente: " + id);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public static String read(String id) throws IOException {
        return new FixtureFetcher().get(URI.create(RsResolver.BASE + id));
    }
}
