package massa.prioritize.hpo;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Anotacoes gene -> termos HPO de genes_to_phenotype.txt (colunas gene_symbol e hpo_id, pelo cabecalho). */
public final class HpoAnnotations {
    private final Map<String, Set<String>> byGene;

    HpoAnnotations(Map<String, Set<String>> byGene) {
        Map<String, Set<String>> m = new HashMap<>();
        byGene.forEach((g, t) -> m.put(key(g), Set.copyOf(t)));
        this.byGene = Map.copyOf(m);
    }

    static String key(String gene) { return gene.trim().toUpperCase(Locale.ROOT); }

    public static HpoAnnotations read(Path file) throws IOException {
        try (BufferedReader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return parse(r);
        }
    }

    static HpoAnnotations parse(BufferedReader r) throws IOException {
        String header = r.readLine();
        if (header == null) throw new IOException("genes_to_phenotype vazio");
        List<String> cols = List.of(header.replaceFirst("^#", "").split("\t"));
        int g = cols.indexOf("gene_symbol");
        int h = cols.indexOf("hpo_id");
        if (g < 0 || h < 0) throw new IOException("cabecalho sem gene_symbol/hpo_id: " + header);
        Map<String, Set<String>> m = new HashMap<>();
        String line;
        while ((line = r.readLine()) != null) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] p = line.split("\t", -1);
            if (p.length <= Math.max(g, h) || p[g].isBlank() || p[h].isBlank()) continue;
            m.computeIfAbsent(p[g].trim(), k -> new HashSet<>()).add(p[h].trim());
        }
        return new HpoAnnotations(m);
    }

    public Set<String> genes() { return byGene.keySet(); }

    /** Termos anotados diretamente ao gene; vazio se o gene nao tem anotacao. */
    public Set<String> terms(String gene) { return byGene.getOrDefault(key(gene), Set.of()); }
}
