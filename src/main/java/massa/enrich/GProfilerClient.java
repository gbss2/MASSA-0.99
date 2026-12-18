package massa.enrich;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import massa.source.HttpFetcher;

/**
 * Servico externo opcional g:Profiler (g:GOSt). Envia a lista de genes (e o universo) a um terceiro,
 * por isso so roda com --allow-online. Os nomes dos campos vem da documentacao lida no roadmap e de
 * uma fixture sintetica: a resposta real prevalece (regra 7), em especial o nome do campo de fundo.
 */
public final class GProfilerClient {
    static final URI ENDPOINT = URI.create("https://biit.cs.ut.ee/gprofiler/api/gost/profile/");
    /** Nome do campo do universo na requisicao: NAO CONFERIDO na API real. */
    /** Conferido na API real em 18/12/2026 (effective_domain_size = tamanho do universo). */
    static final String BACKGROUND_FIELD = "background";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpFetcher http;

    public GProfilerClient(HttpFetcher http) { this.http = http; }

    static String requestBody(Collection<String> genes, Collection<String> background) {
        ObjectNode b = MAPPER.createObjectNode();
        b.put("organism", "hsapiens");
        genes.forEach(b.putArray("query")::add);
        if (background != null && !background.isEmpty()) {
            b.put("domain_scope", "custom");
            background.forEach(b.putArray(BACKGROUND_FIELD)::add);
        }
        b.put("user_threshold", 1.0);
        b.put("significance_threshold_method", "fdr");
        b.put("no_evidences", false);
        return b.toString();
    }

    /**
     * Resultados no mesmo formato do ORA local. O g:Profiler devolve p ja corrigido: ele vai em p e em
     * q. Colecao = "gprofiler:" + fonte (GO:BP, REAC, KEGG...).
     */
    public List<EnrichmentResult> profile(Collection<String> genes, Collection<String> background)
            throws IOException, InterruptedException {
        JsonNode resp = MAPPER.readTree(http.postJson(ENDPOINT, requestBody(genes, background)));
        JsonNode result = resp.path("result");
        if (!result.isArray()) throw new IOException("resposta do g:Profiler sem 'result'");
        List<String> query = mappedOrder(resp, new ArrayList<>(genes));
        List<EnrichmentResult> out = new ArrayList<>();
        for (JsonNode r : result) {
            int k = r.path("intersection_size").asInt();
            int bigK = r.path("term_size").asInt();
            int n = r.path("query_size").asInt();
            int bigN = r.path("effective_domain_size").asInt();
            double p = r.path("p_value").asDouble(1.0);
            double ratio = n == 0 || bigK == 0 || bigN == 0 ? 0 : ((double) k / n) / ((double) bigK / bigN);
            out.add(new EnrichmentResult("gprofiler:" + r.path("source").asText(), r.path("native").asText(),
                    r.path("name").asText(), k, bigK, n, bigN, ratio, p, p, hits(r.path("intersections"), query)));
        }
        return out;
    }

    /**
     * intersections segue a lista meta.genes_metadata.query.query_1.ensgs (genes que mapearam), nao a
     * lista enviada: um simbolo sem mapeamento sai da lista e desloca os demais. Sem esses metadados,
     * usa a ordem enviada.
     */
    static List<String> mappedOrder(JsonNode resp, List<String> sent) {
        JsonNode q = resp.path("meta").path("genes_metadata").path("query").path("query_1");
        JsonNode ensgs = q.path("ensgs");
        JsonNode mapping = q.path("mapping");
        if (!ensgs.isArray() || !mapping.isObject()) return sent;
        java.util.Map<String, String> byEnsg = new java.util.HashMap<>();
        mapping.fields().forEachRemaining(e -> e.getValue().forEach(id -> byEnsg.putIfAbsent(id.asText(), e.getKey())));
        List<String> out = new ArrayList<>();
        for (JsonNode id : ensgs) out.add(byEnsg.getOrDefault(id.asText(), id.asText()));
        return out;
    }

    /** intersections: um item por gene mapeado, na ordem de mappedOrder; item nao vazio = gene no termo. */
    private static List<String> hits(JsonNode intersections, List<String> query) {
        List<String> out = new ArrayList<>();
        if (!intersections.isArray()) return out;
        for (int i = 0; i < intersections.size() && i < query.size(); i++) {
            JsonNode x = intersections.get(i);
            if (x.isArray() && !x.isEmpty()) out.add(query.get(i));
        }
        return out;
    }
}
