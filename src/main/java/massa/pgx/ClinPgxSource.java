package massa.pgx;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.pipeline.DerivedSource;
import massa.source.AccessMode;
import massa.source.HttpFetcher;
import massa.source.SourceInfo;

/**
 * Anotacoes clinicas de farmacogenomica do ClinPGx (antigo PharmGKB), por gene. Derivada de
 * vep.gene: uma consulta por gene distinto (nunca por variante), guardada em memoria durante a
 * corrida. Rota: /v1/data/clinicalAnnotation?location.genes.symbol=GENE&view=base.
 */
public final class ClinPgxSource implements DerivedSource {
    static final List<String> FIELDS = List.of("clinpgx.n_clinical_annotations", "clinpgx.best_level",
            "clinpgx.drugs", "clinpgx.url");
    static final String BASE = "https://api.clinpgx.org/v1/data/clinicalAnnotation";
    static final int MAX_DRUGS = 20;
    /** Ordem dos niveis de evidencia, do mais forte ao mais fraco. */
    static final List<String> LEVELS = List.of("1A", "1B", "2A", "2B", "3", "4");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Resumo de um gene; null no cache = sem anotacoes. */
    record Summary(int count, String bestLevel, String drugs, String geneIdOrNull) {}

    private final HttpFetcher http;
    private final SourceInfo info;
    private final Map<String, Summary> cache = new HashMap<>();
    private final Map<String, String> failures = new HashMap<>();

    public ClinPgxSource(HttpFetcher http) {
        this(http, LocalDate.now());
    }

    ClinPgxSource(HttpFetcher http, LocalDate today) {
        this.http = http;
        this.info = new SourceInfo("clinpgx", today.toString(), today, AccessMode.API, "CC BY-SA 4.0",
                "https://www.clinpgx.org");
    }

    @Override public SourceInfo info() { return info; }

    @Override public Set<GenomeBuild> supportedBuilds() { return Set.of(GenomeBuild.values()); }

    @Override public List<String> fields() { return FIELDS; }

    @Override public List<String> requires() { return List.of("vep.gene"); }

    @Override
    public Map<VariantKey, Map<String, AnnotationValue>> derive(List<VariantKey> batch,
                                                                Map<VariantKey, Map<String, AnnotationValue>> upstream) {
        Map<VariantKey, Map<String, AnnotationValue>> out = new LinkedHashMap<>();
        for (VariantKey k : batch) {
            AnnotationValue gene = upstream.getOrDefault(k, Map.of()).get("vep.gene");
            Map<String, AnnotationValue> m = new LinkedHashMap<>();
            if (gene == null || gene.status() != AnnotationValue.Status.PRESENT) {
                for (String f : FIELDS) m.put(f, AnnotationValue.notQueried());
                out.put(k, m);
                continue;
            }
            String symbol = gene.value().trim().toUpperCase(Locale.ROOT);
            Summary s;
            try {
                s = lookup(symbol);
            } catch (IOException e) {
                for (String f : FIELDS) m.put(f, AnnotationValue.error(e.getMessage()));
                out.put(k, m);
                continue;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                for (String f : FIELDS) m.put(f, AnnotationValue.error("interrompido"));
                out.put(k, m);
                continue;
            }
            if (s == null) {
                for (String f : FIELDS) m.put(f, AnnotationValue.absent());
            } else {
                m.put("clinpgx.n_clinical_annotations", AnnotationValue.present(Integer.toString(s.count())));
                m.put("clinpgx.best_level", s.bestLevel() == null ? AnnotationValue.absent() : AnnotationValue.present(s.bestLevel()));
                m.put("clinpgx.drugs", s.drugs().isEmpty() ? AnnotationValue.absent() : AnnotationValue.present(s.drugs()));
                m.put("clinpgx.url", s.geneIdOrNull() == null ? AnnotationValue.absent()
                        : AnnotationValue.present("https://www.clinpgx.org/gene/" + s.geneIdOrNull()));
            }
            out.put(k, m);
        }
        return out;
    }

    /** Uma consulta por gene na corrida; a falha tambem fica guardada para nao repetir a cada lote. */
    private Summary lookup(String symbol) throws IOException, InterruptedException {
        if (cache.containsKey(symbol)) return cache.get(symbol);
        String failed = failures.get(symbol);
        if (failed != null) throw new IOException(failed);
        URI uri = URI.create(BASE + "?location.genes.symbol=" + URLEncoder.encode(symbol, StandardCharsets.UTF_8) + "&view=base");
        String body;
        try {
            body = http.get(uri);
        } catch (IOException e) {
            if (String.valueOf(e.getMessage()).startsWith("HTTP 404")) {
                cache.put(symbol, null);
                return null;
            }
            failures.put(symbol, "ClinPGx: " + e.getMessage());
            throw e;
        }
        Summary s = summarize(symbol, MAPPER.readTree(body));
        cache.put(symbol, s);
        return s;
    }

    static Summary summarize(String symbol, JsonNode root) {
        JsonNode data = root.path("data");
        if (!data.isArray() || data.isEmpty()) return null;
        String best = null;
        String geneId = null;
        // remedio -> melhor nivel em que aparece; ordena por nivel e depois por nome
        Map<String, Integer> drugLevel = new HashMap<>();
        for (JsonNode a : data) {
            int level = LEVELS.indexOf(a.path("levelOfEvidence").path("term").asText(""));
            if (level >= 0 && (best == null || level < LEVELS.indexOf(best))) best = LEVELS.get(level);
            int rank = level >= 0 ? level : LEVELS.size();
            for (JsonNode c : a.path("relatedChemicals")) {
                String name = c.path("name").asText("").trim();
                if (!name.isEmpty()) drugLevel.merge(name, rank, Math::min);
            }
            if (geneId == null) {
                for (JsonNode g : a.path("location").path("genes")) {
                    if (symbol.equalsIgnoreCase(g.path("symbol").asText()) && !g.path("id").asText("").isEmpty()) {
                        geneId = g.path("id").asText();
                        break;
                    }
                }
            }
        }
        TreeMap<String, String> sorted = new TreeMap<>();
        drugLevel.forEach((name, rank) -> sorted.put(String.format(Locale.ROOT, "%02d|%s", rank, name.toLowerCase(Locale.ROOT)), name));
        List<String> drugs = new ArrayList<>(sorted.values());
        if (drugs.size() > MAX_DRUGS) drugs = drugs.subList(0, MAX_DRUGS);
        return new Summary(data.size(), best, String.join("|", drugs), geneId);
    }
}
