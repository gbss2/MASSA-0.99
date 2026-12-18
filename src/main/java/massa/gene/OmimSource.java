package massa.gene;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.pipeline.DerivedSource;
import massa.source.AccessMode;
import massa.source.SourceException;
import massa.source.SourceInfo;

/**
 * OMIM a partir do genemap2.txt que o usuario baixa com o token pessoal dele. O MASSA nao baixa
 * nem redistribui dados do OMIM. Derivada de vep.gene; so fenotipos com chave de mapeamento 3
 * (base molecular conhecida).
 */
public final class OmimSource implements DerivedSource {
    static final List<String> FIELDS = List.of("omim.gene_mim", "omim.phenotypes", "omim.inheritance");
    private static final int MAX_PHENOTYPES = 10;
    private static final Pattern WITH_MIM = Pattern.compile("^(.*?),\\s*(\\d{6})\\s*\\((\\d)\\)(?:,\\s*(.*))?$");
    private static final Pattern NO_MIM = Pattern.compile("^(.*?)\\s*\\((\\d)\\)(?:,\\s*(.*))?$");
    private static final Map<String, String> INHERITANCE = Map.of(
            "autosomal dominant", "AD", "autosomal recessive", "AR", "x-linked", "XL",
            "x-linked dominant", "XLD", "x-linked recessive", "XLR", "mitochondrial", "MT");

    public record Phenotype(String name, String mimOrNull, int mappingKey, Set<String> inheritance) {}

    record Gene(String mim, List<Phenotype> phenotypes) {}

    private final Map<String, Gene> bySymbol = new HashMap<>();
    private final SourceInfo info;

    public OmimSource(Path genemap2) throws IOException, SourceException {
        String generated = null;
        Map<String, Integer> idx = null;
        try (BufferedReader r = Files.newBufferedReader(genemap2, StandardCharsets.UTF_8)) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("#")) {
                    String t = line.substring(1).trim();
                    if (t.startsWith("Generated:")) generated = t.substring("Generated:".length()).trim();
                    if (t.startsWith("Chromosome\t")) idx = header(t);
                    continue;
                }
                if (idx == null) throw new SourceException("genemap2 sem a linha de cabecalho '# Chromosome'");
                String[] f = line.split("\t", -1);
                int max = Math.max(idx.get("Approved Gene Symbol"), Math.max(idx.get("MIM Number"), idx.get("Phenotypes")));
                if (f.length <= max) continue;
                String sym = f[idx.get("Approved Gene Symbol")].trim();
                if (sym.isEmpty()) continue;
                bySymbol.put(sym.toUpperCase(Locale.ROOT), new Gene(f[idx.get("MIM Number")].trim(), phenotypes(f[idx.get("Phenotypes")])));
            }
        }
        if (idx == null) throw new SourceException("genemap2 sem a linha de cabecalho '# Chromosome'");
        this.info = new SourceInfo("omim", generated == null ? "." : generated, null, AccessMode.FILE,
                "OMIM: uso academico individual; proibida redistribuicao", "https://omim.org/downloads");
    }

    private static Map<String, Integer> header(String t) throws SourceException {
        List<String> cols = List.of(t.split("\t", -1));
        Map<String, Integer> idx = new HashMap<>();
        for (String c : List.of("Approved Gene Symbol", "MIM Number", "Phenotypes")) {
            int i = cols.indexOf(c);
            if (i < 0) throw new SourceException("genemap2 sem a coluna '" + c + "'. Colunas: " + String.join(", ", cols));
            idx.put(c, i);
        }
        return idx;
    }

    /** Separa a coluna Phenotypes; devolve todos (com a chave), o filtro de chave 3 fica no uso. */
    static List<Phenotype> phenotypes(String cell) {
        List<Phenotype> out = new ArrayList<>();
        for (String raw : cell.split(";")) {
            String s = raw.trim();
            if (s.isEmpty()) continue;
            Matcher m = WITH_MIM.matcher(s);
            if (m.matches()) {
                out.add(new Phenotype(m.group(1).trim(), m.group(2), Integer.parseInt(m.group(3)), inheritance(m.group(4))));
                continue;
            }
            m = NO_MIM.matcher(s);
            if (m.matches()) out.add(new Phenotype(m.group(1).trim(), null, Integer.parseInt(m.group(2)), inheritance(m.group(3))));
        }
        return out;
    }

    private static Set<String> inheritance(String s) {
        Set<String> out = new TreeSet<>();
        if (s == null) return out;
        for (String p : s.split(",")) {
            String code = INHERITANCE.get(p.trim().toLowerCase(Locale.ROOT));
            if (code != null) out.add(code);
        }
        return out;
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
            Gene g = gene == null || gene.status() != AnnotationValue.Status.PRESENT ? null
                    : bySymbol.get(gene.value().toUpperCase(Locale.ROOT));
            if (gene == null || gene.status() != AnnotationValue.Status.PRESENT) {
                for (String f : FIELDS) m.put(f, AnnotationValue.notQueried());
            } else if (g == null) {
                for (String f : FIELDS) m.put(f, AnnotationValue.absent());
            } else {
                List<String> names = new ArrayList<>();
                Set<String> inh = new TreeSet<>();
                for (Phenotype p : g.phenotypes()) {
                    if (p.mappingKey() != 3) continue;
                    if (names.size() < MAX_PHENOTYPES) names.add(p.mimOrNull() == null ? p.name() : p.name() + " [" + p.mimOrNull() + "]");
                    inh.addAll(p.inheritance());
                }
                m.put("omim.gene_mim", g.mim().isEmpty() ? AnnotationValue.absent() : AnnotationValue.present(g.mim()));
                m.put("omim.phenotypes", names.isEmpty() ? AnnotationValue.absent() : AnnotationValue.present(String.join("|", names)));
                m.put("omim.inheritance", inh.isEmpty() ? AnnotationValue.absent() : AnnotationValue.present(String.join(",", inh)));
            }
            out.put(k, m);
        }
        return out;
    }
}
