package massa.source.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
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

/**
 * Ensembl VEP pela API REST (ADR-07): consequencia por transcrito, gene, HGVS e MANE, em lotes de
 * ate 200 variantes por POST. Envia so contig, posicao e alelos; nunca amostras ou genotipos.
 */
public final class VepRestSource implements AnnotationSource {
    static final int MAX_BATCH = 200;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpFetcher http;
    private final GenomeBuild build;
    private final String base;
    private final SourceInfo info;

    public VepRestSource(HttpFetcher http, GenomeBuild build) throws SourceException {
        this.http = http;
        this.build = build;
        this.base = build == GenomeBuild.GRCH38 ? "https://rest.ensembl.org" : "https://grch37.rest.ensembl.org";
        this.info = new SourceInfo("vep", fetchVersion(), LocalDate.now(), AccessMode.API, "EMBL-EBI terms of use",
                base + "/vep/homo_sapiens/region");
    }

    private String fetchVersion() throws SourceException {
        try {
            JsonNode n = MAPPER.readTree(http.get(URI.create(base + "/info/data?content-type=application/json")));
            JsonNode r = n.path("releases").path(0);
            if (!r.canConvertToInt()) throw new SourceException("resposta de /info/data sem releases[0]");
            return "e" + r.asInt();
        } catch (IOException e) {
            throw new SourceException("falha ao ler a versao do Ensembl: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SourceException("interrompido ao ler a versao do Ensembl", e);
        }
    }

    @Override public SourceInfo info() { return info; }

    @Override public Set<GenomeBuild> supportedBuilds() { return Set.of(build); }

    @Override public List<String> fields() { return VepJson.FIELDS; }

    @Override public int maxBatchSize() { return MAX_BATCH; }

    /** Linha no formato VCF que o VEP aceita: "<contig> <pos> . <ref> <alt> . . .". */
    static String input(VariantKey k) {
        return k.contig() + " " + k.pos() + " . " + k.ref() + " " + k.alt() + " . . .";
    }

    @Override
    public Map<VariantKey, Map<String, AnnotationValue>> annotate(List<VariantKey> batch) throws SourceException {
        Map<VariantKey, Map<String, AnnotationValue>> out = new LinkedHashMap<>();
        for (int i = 0; i < batch.size(); i += MAX_BATCH) {
            out.putAll(post(batch.subList(i, Math.min(batch.size(), i + MAX_BATCH))));
        }
        return out;
    }

    private Map<VariantKey, Map<String, AnnotationValue>> post(List<VariantKey> keys) throws SourceException {
        ObjectNode body = MAPPER.createObjectNode();
        ArrayNode vs = body.putArray("variants");
        for (VariantKey k : keys) vs.add(input(k));
        body.put("mane", 1).put("hgvs", 1).put("canonical", 1);
        JsonNode resp;
        try {
            resp = MAPPER.readTree(http.postJson(URI.create(base + "/vep/homo_sapiens/region"), body.toString()));
        } catch (IOException e) {
            throw new SourceException("falha no VEP: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SourceException("interrompido no VEP", e);
        }
        if (!resp.isArray()) throw new SourceException("resposta do VEP nao e uma lista");
        Map<String, JsonNode> byInput = new HashMap<>();
        for (JsonNode item : resp) byInput.put(VepJson.text(item, "input"), item);
        Map<VariantKey, Map<String, AnnotationValue>> out = new LinkedHashMap<>();
        for (VariantKey k : keys) {
            JsonNode item = byInput.get(input(k));
            if (item == null) {
                Map<String, AnnotationValue> err = new LinkedHashMap<>();
                for (String f : VepJson.FIELDS) err.put(f, AnnotationValue.error("sem resposta do VEP"));
                out.put(k, err);
            } else {
                out.put(k, VepJson.fields(item));
            }
        }
        return out;
    }
}
