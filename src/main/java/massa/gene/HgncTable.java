package massa.gene;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Tabela de genes do HGNC (hgnc_complete_set.json), lida em streaming (response.docs[]).
 * Busca por simbolo aprovado, por Ensembl e por simbolo anterior ou sinonimo; um sinonimo que
 * aponta para mais de um gene nao resolve.
 */
public final class HgncTable {
    /** Resultado de uma busca por simbolo: gene, ou vazio com o motivo. */
    public record Lookup(Optional<GeneRecord> gene, String reasonOrNull) {
        static Lookup of(GeneRecord g) { return new Lookup(Optional.of(g), null); }
        static Lookup none(String why) { return new Lookup(Optional.empty(), why); }
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final List<GeneRecord> genes;
    private final Map<String, GeneRecord> bySymbol = new HashMap<>();
    private final Map<String, GeneRecord> byEnsembl = new HashMap<>();
    private final Map<String, Set<GeneRecord>> byOther = new HashMap<>();

    private HgncTable(List<GeneRecord> genes) {
        this.genes = List.copyOf(genes);
        for (GeneRecord g : genes) {
            bySymbol.put(key(g.symbol()), g);
            if (g.ensemblGeneId() != null) byEnsembl.put(g.ensemblGeneId(), g);
            for (String s : g.prevSymbols()) byOther.computeIfAbsent(key(s), x -> new HashSet<>()).add(g);
            for (String s : g.aliasSymbols()) byOther.computeIfAbsent(key(s), x -> new HashSet<>()).add(g);
        }
    }

    private static String key(String s) { return s.toUpperCase(Locale.ROOT); }

    public static HgncTable load(Path json) throws IOException {
        try (InputStream in = Files.newInputStream(json)) {
            return load(in);
        }
    }

    public static HgncTable load(InputStream in) throws IOException {
        List<GeneRecord> out = new ArrayList<>();
        try (JsonParser p = new JsonFactory(MAPPER).createParser(in)) {
            if (p.nextToken() != JsonToken.START_OBJECT) throw new IOException("HGNC: JSON nao comeca com objeto");
            if (!seek(p, "response") || !seek(p, "docs") || p.currentToken() != JsonToken.START_ARRAY) {
                throw new IOException("HGNC: sem response.docs");
            }
            while (p.nextToken() == JsonToken.START_OBJECT) {
                JsonNode d = p.readValueAsTree();
                if (d.path("symbol").asText("").isEmpty()) continue;
                out.add(new GeneRecord(text(d, "hgnc_id"), d.get("symbol").asText(), text(d, "name"),
                        text(d, "locus_group"), text(d, "locus_type"), list(d, "alias_symbol"), list(d, "prev_symbol"),
                        text(d, "ensembl_gene_id"), text(d, "entrez_id"), list(d, "omim_id"), list(d, "mane_select")));
            }
        }
        return new HgncTable(out);
    }

    /** Avanca dentro do objeto atual ate o campo name e posiciona no seu valor. */
    private static boolean seek(JsonParser p, String name) throws IOException {
        while (p.nextToken() == JsonToken.FIELD_NAME) {
            String f = p.currentName();
            p.nextToken();
            if (f.equals(name)) {
                if (p.currentToken() == JsonToken.START_OBJECT) return true;
                return p.currentToken() == JsonToken.START_ARRAY;
            }
            p.skipChildren();
        }
        return false;
    }

    private static String text(JsonNode d, String f) {
        JsonNode n = d.get(f);
        return n == null || n.isNull() || n.asText().isEmpty() ? null : n.asText();
    }

    private static List<String> list(JsonNode d, String f) {
        JsonNode n = d.get(f);
        List<String> out = new ArrayList<>();
        if (n == null || n.isNull()) return out;
        if (n.isArray()) n.forEach(x -> out.add(x.asText()));
        else out.add(n.asText());
        return out;
    }

    public int size() { return genes.size(); }

    /** Simbolo aprovado; se nao for, simbolo anterior ou sinonimo que aponte para um gene so. */
    public Lookup bySymbol(String symbol) {
        GeneRecord g = bySymbol.get(key(symbol));
        if (g != null) return Lookup.of(g);
        Set<GeneRecord> other = byOther.get(key(symbol));
        if (other == null) return Lookup.none("simbolo desconhecido: " + symbol);
        if (other.size() > 1) {
            Set<String> names = new TreeSet<>();
            other.forEach(x -> names.add(x.symbol()));
            return Lookup.none("simbolo ambiguo: " + symbol + " -> " + String.join(",", names));
        }
        return Lookup.of(other.iterator().next());
    }

    public Optional<GeneRecord> byEnsembl(String ensemblGeneId) {
        if (ensemblGeneId == null) return Optional.empty();
        int dot = ensemblGeneId.indexOf('.');
        return Optional.ofNullable(byEnsembl.get(dot > 0 ? ensemblGeneId.substring(0, dot) : ensemblGeneId));
    }

    /** Simbolos aprovados de locus_group "protein-coding gene" (universo do ORA no M5). */
    public Set<String> proteinCodingSymbols() {
        Set<String> out = new TreeSet<>();
        for (GeneRecord g : genes) if (g.proteinCoding()) out.add(g.symbol());
        return out;
    }
}
