package massa.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import massa.source.HttpFetcher;

/** Confere no PubMed (esummary) que um PMID existe; guarda as respostas em memoria. */
public final class CitationVerifier {
    static final String BASE = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esummary.fcgi?db=pubmed&retmode=json&id=";
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpFetcher http;
    private final Map<String, Boolean> cache = new ConcurrentHashMap<>();

    public CitationVerifier(HttpFetcher http) {
        this.http = http;
    }

    /** {@code true} se o esummary devolve o PMID sem campo {@code error}. */
    public boolean exists(String pmid) throws IOException {
        if (pmid == null || !pmid.matches("\\d{1,9}")) return false;
        Boolean known = cache.get(pmid);
        if (known != null) return known;
        String body;
        try {
            body = http.get(URI.create(BASE + pmid));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("consulta ao PubMed interrompida", e);
        }
        JsonNode item = JSON.readTree(body).path("result").path(pmid);
        boolean ok = item.isObject() && !item.has("error");
        cache.put(pmid, ok);
        return ok;
    }
}
