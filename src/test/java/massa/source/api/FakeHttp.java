package massa.source.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import massa.source.HttpFetcher;

/** HttpFetcher de teste: GET por URL exata; POST responde com uma funcao do corpo. */
public final class FakeHttp implements HttpFetcher {
    public final Map<String, String> gets = new HashMap<>();
    public final List<String> posts = new ArrayList<>();
    public Function<String, String> postHandler = b -> "[]";

    public static String resource(String path) throws IOException {
        try (InputStream in = FakeHttp.class.getResourceAsStream(path)) {
            if (in == null) throw new IOException("fixture ausente: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Override
    public String get(URI uri) throws IOException {
        String body = gets.get(uri.toString());
        if (body == null) throw new IOException("HTTP 404 " + uri);
        return body;
    }

    @Override
    public String postJson(URI uri, String body) {
        posts.add(body);
        return postHandler.apply(body);
    }

    @Override
    public String postForm(URI uri, String body) {
        posts.add(body);
        return postHandler.apply(body);
    }

    /** Resposta do VEP que devolve a fixture para as entradas conhecidas e um item minimo para as demais. */
    static Function<String, String> vepEcho(String fixtureJson, boolean dropUnknown) {
        ObjectMapper m = new ObjectMapper();
        return body -> {
            try {
                Map<String, JsonNode> known = new HashMap<>();
                for (JsonNode n : m.readTree(fixtureJson)) known.put(n.get("input").asText(), n);
                ArrayNode out = m.createArrayNode();
                for (JsonNode v : m.readTree(body).get("variants")) {
                    JsonNode k = known.get(v.asText());
                    if (k != null) out.add(k);
                    else if (!dropUnknown) out.addObject().put("input", v.asText()).put("most_severe_consequence", "intergenic_variant");
                }
                return out.toString();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        };
    }
}
