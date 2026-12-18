package massa.llm.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import massa.source.HttpFetcher;

/** Busca artigos no Europe PMC por gene e alteracao proteica; so devolve artigos com PMID e resumo. */
public final class EuropePmcTool {
    /** Artigo com o resumo usado como evidencia. */
    public record Article(String pmid, String title, String year, String journal, String abstractText) {}

    static final String BASE = "https://www.ebi.ac.uk/europepmc/webservices/rest/search";
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpFetcher http;

    public EuropePmcTool(HttpFetcher http) {
        this.http = http;
    }

    /**
     * Consulta {@code GENE_PROTEIN:<gene> AND "p.<alteracao>"}; se o servico falhar ou nao achar nada,
     * repete com {@code <gene> AND "<alteracao sem p.>"}. Conferido na API real em 18/12/2026: o campo
     * {@code GENE:} nao existe (0 resultados para APOE); {@code GENE_PROTEIN:} e o campo do servico.
     */
    public List<Article> search(String gene, String proteinChangeOrNull, int max) throws IOException {
        String change = shortChange(proteinChangeOrNull);
        String primary = "GENE_PROTEIN:" + gene + (change == null ? "" : " AND \"p." + change + "\"");
        String fallback = gene + (change == null ? "" : " AND \"" + change + "\"");
        String body;
        try {
            body = get(primary, max);
            if (JSON.readTree(body).path("hitCount").asInt(0) == 0) body = get(fallback, max);
        } catch (IOException e) {
            body = get(fallback, max);
        }
        List<Article> out = new ArrayList<>();
        for (JsonNode r : JSON.readTree(body).path("resultList").path("result")) {
            String pmid = r.path("pmid").asText("");
            String abs = r.path("abstractText").asText("");
            if (pmid.isBlank() || abs.isBlank() || !pmid.matches("\\d{1,9}")) continue;
            String journal = r.path("journalInfo").path("journal").path("title").asText(r.path("journalTitle").asText(""));
            out.add(new Article(pmid, r.path("title").asText(""), r.path("pubYear").asText(""), journal, abs));
            if (out.size() >= max) break;
        }
        return out;
    }

    /** {@code NP_1.1:p.Cys130Arg} ou {@code p.Cys130Arg} vira {@code Cys130Arg}. */
    public static String shortChange(String hgvsp) {
        if (hgvsp == null || hgvsp.isBlank()) return null;
        String s = hgvsp.contains(":") ? hgvsp.substring(hgvsp.indexOf(':') + 1) : hgvsp;
        s = s.startsWith("p.") ? s.substring(2) : s;
        s = s.replace("(", "").replace(")", "");
        return s.isBlank() ? null : s;
    }

    private String get(String query, int max) throws IOException {
        URI uri = URI.create(BASE + "?query=" + URLEncoder.encode(query, StandardCharsets.UTF_8).replace("+", "%20")
                + "&format=json&pageSize=" + max + "&resultType=core");
        try {
            return http.get(uri);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("busca no Europe PMC interrompida", e);
        }
    }
}
