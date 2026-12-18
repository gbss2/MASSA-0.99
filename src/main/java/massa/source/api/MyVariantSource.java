package massa.source.api;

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
import java.util.Map;
import java.util.Set;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.source.AccessMode;
import massa.source.AnnotationSource;
import massa.source.HttpFetcher;
import massa.source.SourceException;
import massa.source.SourceInfo;

/** MyVariant.info em lote (1 POST por 1000 variantes): frequencia do gnomAD, CADD e rsID, para quem nao tem os arquivos. */
public final class MyVariantSource implements AnnotationSource {
    static final int MAX_BATCH = 1000;
    static final List<String> FIELDS = List.of("myvariant.gnomad_genome_af", "myvariant.gnomad_exome_af",
            "myvariant.cadd_phred", "myvariant.rsid");
    private static final Map<String, String> PATHS = Map.of(
            "myvariant.gnomad_genome_af", "/gnomad_genome/af/af",
            "myvariant.gnomad_exome_af", "/gnomad_exome/af/af",
            "myvariant.cadd_phred", "/cadd/phred",
            "myvariant.rsid", "/dbsnp/rsid");
    /**
     * Na resposta real (18/12/2026) o hg38 nao traz cadd.phred; o CADD vem do dbNSFP (so SNVs nao
     * sinonimas). Usa cadd.phred quando existe e dbnsfp.cadd.phred como segunda opcao.
     */
    private static final Map<String, String> FALLBACK = Map.of("myvariant.cadd_phred", "/dbnsfp/cadd/phred");
    private static final String REQUEST_FIELDS =
            "gnomad_genome.af,gnomad_exome.af,cadd.phred,dbnsfp.cadd.phred,dbsnp.rsid,clinvar.variant_id";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpFetcher http;
    private final GenomeBuild build;
    private final SourceInfo info;

    public MyVariantSource(HttpFetcher http, GenomeBuild build) throws SourceException {
        this.http = http;
        this.build = build;
        this.info = new SourceInfo("myvariant", fetchVersion(), LocalDate.now(), AccessMode.API,
                "MyVariant.info (dados com licencas das fontes de origem)", "https://myvariant.info/v1/variant");
    }

    private String assembly() { return build == GenomeBuild.GRCH38 ? "hg38" : "hg19"; }

    private String fetchVersion() throws SourceException {
        try {
            JsonNode src = MAPPER.readTree(http.get(URI.create("https://myvariant.info/v1/metadata?assembly=" + assembly()))).path("src");
            List<String> parts = new ArrayList<>();
            // metadata real: as versoes ficam em src.gnomad (genoma e exoma juntos), src.cadd,
            // src.dbnsfp e src.dbsnp; versao nula e ignorada
            for (String name : List.of("gnomad", "gnomad_genome", "gnomad_exome", "cadd", "dbnsfp", "dbsnp")) {
                JsonNode v = src.path(name).path("version");
                if (!v.isMissingNode() && !v.isNull()) parts.add(name + "=" + v.asText());
            }
            if (parts.isEmpty()) throw new SourceException("metadata do MyVariant sem versoes das fontes");
            return String.join(";", parts);
        } catch (IOException e) {
            throw new SourceException("falha ao ler a versao do MyVariant: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SourceException("interrompido ao ler a versao do MyVariant", e);
        }
    }

    @Override public SourceInfo info() { return info; }

    @Override public Set<GenomeBuild> supportedBuilds() { return Set.of(build); }

    @Override public List<String> fields() { return FIELDS; }

    @Override public int maxBatchSize() { return MAX_BATCH; }

    /** Id HGVS genomico a partir da chave normalizada. */
    static String hgvs(VariantKey k) {
        String c = "chr" + k.contig();
        String ref = k.ref();
        String alt = k.alt();
        int pos = k.pos();
        if (ref.length() == 1 && alt.length() == 1) return c + ":g." + pos + ref + ">" + alt;
        if (alt.length() == 1 && ref.length() > 1 && ref.charAt(0) == alt.charAt(0)) {
            int start = pos + 1;
            int end = pos + ref.length() - 1;
            return start == end ? c + ":g." + start + "del" : c + ":g." + start + "_" + end + "del";
        }
        if (ref.length() == 1 && alt.length() > 1 && ref.charAt(0) == alt.charAt(0)) {
            return c + ":g." + pos + "_" + (pos + 1) + "ins" + alt.substring(1);
        }
        return c + ":g." + pos + "_" + (pos + ref.length() - 1) + "delins" + alt;
    }

    @Override
    public Map<VariantKey, Map<String, AnnotationValue>> annotate(List<VariantKey> batch) throws SourceException {
        Map<VariantKey, Map<String, AnnotationValue>> out = new LinkedHashMap<>();
        for (int i = 0; i < batch.size(); i += MAX_BATCH) out.putAll(post(batch.subList(i, Math.min(batch.size(), i + MAX_BATCH))));
        return out;
    }

    private Map<VariantKey, Map<String, AnnotationValue>> post(List<VariantKey> keys) throws SourceException {
        List<String> ids = new ArrayList<>();
        for (VariantKey k : keys) ids.add(hgvs(k));
        String body = "ids=" + URLEncoder.encode(String.join(",", ids), StandardCharsets.UTF_8)
                + "&fields=" + URLEncoder.encode(REQUEST_FIELDS, StandardCharsets.UTF_8);
        JsonNode resp;
        try {
            resp = MAPPER.readTree(http.postForm(URI.create("https://myvariant.info/v1/variant?assembly=" + assembly()), body));
        } catch (IOException e) {
            throw new SourceException("falha no MyVariant: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SourceException("interrompido no MyVariant", e);
        }
        if (!resp.isArray()) throw new SourceException("resposta do MyVariant nao e uma lista");
        Map<String, JsonNode> byQuery = new HashMap<>();
        for (JsonNode item : resp) byQuery.putIfAbsent(item.path("query").asText(), item); // id repetido: 1o hit
        Map<VariantKey, Map<String, AnnotationValue>> out = new LinkedHashMap<>();
        for (int i = 0; i < keys.size(); i++) {
            JsonNode item = byQuery.get(ids.get(i));
            Map<String, AnnotationValue> m = new LinkedHashMap<>();
            for (String f : FIELDS) {
                if (item == null) m.put(f, AnnotationValue.error("sem resposta do MyVariant"));
                else if (item.path("notfound").asBoolean(false)) m.put(f, AnnotationValue.absent());
                else {
                    AnnotationValue v = value(item.at(PATHS.get(f)));
                    if (v.status() == AnnotationValue.Status.ABSENT && FALLBACK.containsKey(f)) v = value(item.at(FALLBACK.get(f)));
                    m.put(f, v);
                }
            }
            out.put(keys.get(i), m);
        }
        return out;
    }

    private static AnnotationValue value(JsonNode n) {
        if (n.isMissingNode() || n.isNull()) return AnnotationValue.absent();
        if (n.isArray()) {
            List<String> parts = new ArrayList<>();
            for (JsonNode x : n) if (x.isValueNode()) parts.add(x.asText());
            return parts.isEmpty() ? AnnotationValue.absent() : AnnotationValue.present(String.join(",", parts));
        }
        String s = n.isValueNode() ? n.asText() : n.toString();
        return s.isEmpty() ? AnnotationValue.absent() : AnnotationValue.present(s);
    }
}
