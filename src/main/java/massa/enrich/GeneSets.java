package massa.enrich;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import massa.gene.HgncTable;

/** Conjuntos de genes em GMT (id, descricao, genes...), com simbolos padronizados pelo HGNC quando dado. */
public final class GeneSets {
    public record GeneSet(String collection, String id, String description, Set<String> genes) {
        public GeneSet {
            genes = Set.copyOf(genes);
        }
    }

    /** Resultado da leitura: conjuntos e quantos simbolos nao foram reconhecidos pelo HGNC. */
    public record Loaded(List<GeneSet> sets, int unknownSymbols) {}

    private GeneSets() {}

    public static Loaded readGmt(Path gmt, String collection, HgncTable hgncOrNull) throws IOException {
        try (BufferedReader r = Files.newBufferedReader(gmt, StandardCharsets.UTF_8)) {
            return parse(r, collection, hgncOrNull);
        }
    }

    static Loaded parse(BufferedReader r, String collection, HgncTable hgnc) throws IOException {
        List<GeneSet> out = new ArrayList<>();
        int unknown = 0;
        String line;
        int n = 0;
        while ((line = r.readLine()) != null) {
            n++;
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] p = line.split("\t");
            if (p.length < 3) throw new IOException("GMT linha " + n + ": esperadas ao menos 3 colunas");
            Set<String> genes = new LinkedHashSet<>();
            for (int i = 2; i < p.length; i++) {
                String g = p[i].trim();
                if (g.isEmpty()) continue;
                if (hgnc == null) {
                    genes.add(g.toUpperCase(Locale.ROOT));
                    continue;
                }
                HgncTable.Lookup l = hgnc.bySymbol(g);
                if (l.gene().isPresent()) genes.add(l.gene().get().symbol());
                else unknown++;
            }
            out.add(new GeneSet(collection, p[0].trim(), p[1].trim(), genes));
        }
        return new Loaded(out, unknown);
    }
}
