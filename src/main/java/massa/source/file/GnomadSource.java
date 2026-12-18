package massa.source.file;

import htsjdk.variant.variantcontext.VariantContext;
import htsjdk.variant.vcf.VCFHeaderLine;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.core.VariantNormalizer;
import massa.source.AccessMode;
import massa.source.AnnotationSource;
import massa.source.SourceException;
import massa.source.SourceInfo;

/**
 * gnomAD em arquivos locais: um VCF bgzip + tabix por cromossomo no diretorio. Cromossomo sem
 * arquivo fica NOT_QUERIED. Nao encontrado no arquivo e ABSENT (nao e frequencia zero).
 */
public final class GnomadSource implements AnnotationSource {
    public static final List<String> FIELDS = List.of("gnomad.af", "gnomad.ac", "gnomad.an", "gnomad.nhomalt",
            "gnomad.af_grpmax", "gnomad.grpmax", "gnomad.filter", "gnomad.covered");
    static final int MAX_OPEN = 4;
    private static final Pattern FILE = Pattern.compile(".*chr([0-9XYM]+|MT)\\.vcf\\.(bgz|gz)$");

    private final GenomeBuild build;
    private final VariantNormalizer normalizer;
    private final Map<String, Path> files = new HashMap<>();
    private final LinkedHashMap<String, ChromFile> open = new LinkedHashMap<>(16, 0.75f, true);
    private final SourceInfo info;

    public GnomadSource(Path dir, GenomeBuild build, VariantNormalizer normalizer) throws IOException {
        this.build = build;
        this.normalizer = normalizer;
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : s.sorted().toList()) {
                Matcher m = FILE.matcher(p.getFileName().toString());
                if (m.matches()) files.putIfAbsent(m.group(1).equals("M") ? "MT" : m.group(1), p);
            }
        }
        if (files.isEmpty()) throw new IllegalArgumentException("nenhum VCF *chr<N>.vcf.bgz em " + dir);
        this.info = new SourceInfo("gnomad", version(dir), null, AccessMode.FILE, "gnomAD terms of use",
                "https://gnomad.broadinstitute.org/downloads");
    }

    private String version(Path dir) {
        ChromFile f = new ChromFile(files.values().iterator().next(), build, normalizer);
        try {
            for (VCFHeaderLine l : f.header()) {
                String t = (l.getKey() + "=" + l.getValue()).toLowerCase(Locale.ROOT);
                if (t.contains("gnomad") && t.contains("version")) return l.getValue();
            }
        } finally {
            f.close();
        }
        return dir.getFileName().toString();
    }

    @Override public SourceInfo info() { return info; }

    @Override public Set<GenomeBuild> supportedBuilds() { return Set.of(build); }

    @Override public List<String> fields() { return FIELDS; }

    @Override
    public synchronized Map<VariantKey, Map<String, AnnotationValue>> annotate(List<VariantKey> batch) throws SourceException {
        Map<String, List<VariantKey>> byContig = new LinkedHashMap<>();
        for (VariantKey k : batch) byContig.computeIfAbsent(k.contig(), c -> new ArrayList<>()).add(k);
        Map<VariantKey, Map<String, AnnotationValue>> found = new HashMap<>();
        for (Map.Entry<String, List<VariantKey>> e : byContig.entrySet()) {
            ChromFile f = file(e.getKey());
            if (f == null) {
                for (VariantKey k : e.getValue()) found.put(k, fill(AnnotationValue.notQueried()));
            } else {
                found.putAll(f.annotate(e.getValue()));
            }
        }
        Map<VariantKey, Map<String, AnnotationValue>> out = new LinkedHashMap<>();
        for (VariantKey k : batch) out.put(k, found.get(k));
        return out;
    }

    private ChromFile file(String contig) {
        ChromFile f = open.get(contig);
        if (f != null) return f;
        Path p = files.get(contig);
        if (p == null) return null;
        if (open.size() >= MAX_OPEN) {
            String eldest = open.keySet().iterator().next();
            open.remove(eldest).close();
        }
        f = new ChromFile(p, build, normalizer);
        open.put(contig, f);
        return f;
    }

    private static Map<String, AnnotationValue> fill(AnnotationValue v) {
        Map<String, AnnotationValue> m = new LinkedHashMap<>();
        for (String f : FIELDS) m.put(f, v);
        return m;
    }

    /** Numero de arquivos abertos agora (para teste). */
    synchronized int openFiles() { return open.size(); }

    @Override
    public synchronized void close() {
        open.values().forEach(ChromFile::close);
        open.clear();
    }

    /** Um cromossomo: a busca e a normalizacao vem de TabixVcfSource. */
    private static final class ChromFile extends TabixVcfSource {
        ChromFile(Path vcf, GenomeBuild b, VariantNormalizer n) {
            super(vcf, b, n);
        }

        List<VCFHeaderLine> header() { return new ArrayList<>(reader.getFileHeader().getMetaDataInInputOrder()); }

        @Override public SourceInfo info() { return new SourceInfo("gnomad", ".", null, AccessMode.FILE, null, null); }

        @Override public List<String> fields() { return FIELDS; }

        @Override
        protected Map<String, AnnotationValue> extract(VariantContext vc, int altIndex) {
            Map<String, AnnotationValue> m = new LinkedHashMap<>();
            m.put("gnomad.af", perAlt(vc, "AF", altIndex));
            m.put("gnomad.ac", perAlt(vc, "AC", altIndex));
            m.put("gnomad.an", info(vc, "AN"));
            m.put("gnomad.nhomalt", perAlt(vc, "nhomalt", altIndex));
            AnnotationValue grp = perAlt(vc, "AF_grpmax", altIndex);
            m.put("gnomad.af_grpmax", grp.status() == AnnotationValue.Status.PRESENT ? grp : perAlt(vc, "AF_popmax", altIndex));
            AnnotationValue g = perAlt(vc, "grpmax", altIndex);
            m.put("gnomad.grpmax", g.status() == AnnotationValue.Status.PRESENT ? g : perAlt(vc, "popmax", altIndex));
            m.put("gnomad.filter", AnnotationValue.present(vc.isFiltered() ? String.join(";", vc.getFilters()) : "PASS"));
            m.put("gnomad.covered", AnnotationValue.present("true"));
            return m;
        }

        /** Campo Number=A: pega o valor do ALT; escalar fica como esta. */
        private static AnnotationValue perAlt(VariantContext vc, String key, int altIndex) {
            Object v = vc.getAttribute(key);
            if (v instanceof List<?> l) {
                if (altIndex >= l.size()) return AnnotationValue.absent();
                String s = String.valueOf(l.get(altIndex));
                return s.isEmpty() || s.equals(".") ? AnnotationValue.absent() : AnnotationValue.present(s);
            }
            if (v instanceof String s && s.contains(",")) {
                String[] parts = s.split(",");
                if (altIndex >= parts.length || parts[altIndex].equals(".")) return AnnotationValue.absent();
                return AnnotationValue.present(parts[altIndex]);
            }
            return info(vc, key);
        }
    }
}
