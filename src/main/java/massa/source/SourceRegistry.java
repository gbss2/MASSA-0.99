package massa.source;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import massa.core.GenomeBuild;
import massa.core.VariantNormalizer;
import massa.data.DataManager;
import massa.source.api.MyVariantSource;
import massa.source.api.VepRestSource;
import massa.source.file.AlphaMissenseSource;
import massa.source.file.CaddSource;
import massa.source.file.ClinvarSource;
import massa.source.file.GnomadSource;
import massa.source.file.GwasCatalogSource;
import massa.source.file.RevelSource;
import massa.store.AnnotationCache;

/** Fontes disponiveis pelo nome usado em --sources. Fontes API exigem --allow-online e passam pelo cache. */
public final class SourceRegistry {
    /** O que uma fabrica de fonte pode usar. cacheOrNull = sem cache (testes, bench). */
    public record Context(Path dataDir, GenomeBuild build, VariantNormalizer normalizer, HttpFetcher http,
                          AnnotationCache cacheOrNull, boolean allowOnline) {
        public DataManager data() { return new DataManager(dataDir); }
    }

    @FunctionalInterface
    public interface Factory {
        AnnotationSource create(Context ctx) throws Exception;
    }

    private record Entry(AccessMode mode, Factory factory) {}

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public SourceRegistry register(String name, AccessMode mode, Factory f) {
        entries.put(name, new Entry(mode, f));
        return this;
    }

    public static SourceRegistry defaults() {
        return new SourceRegistry()
                .register("clinvar", AccessMode.FILE,
                        c -> new ClinvarSource(c.data().resolve("clinvar", c.build()), c.build(), c.normalizer()))
                .register("gnomad", AccessMode.FILE,
                        c -> new GnomadSource(c.data().dir("gnomad", c.build()), c.build(), c.normalizer()))
                .register("alphamissense", AccessMode.FILE,
                        c -> new AlphaMissenseSource(c.data().resolve("alphamissense", c.build()), c.build()))
                .register("revel", AccessMode.FILE, c -> new RevelSource(c.data().dir("revel", c.build())
                        .resolve("revel_" + c.build().label().toLowerCase(java.util.Locale.ROOT) + ".tsv.gz"), c.build()))
                .register("cadd", AccessMode.FILE, c -> new CaddSource(c.data().dir("cadd", c.build())
                        .resolve(CaddSource.FILE), c.build()))
                .register("hgnc", AccessMode.FILE, c -> massa.gene.HgncSource.open(c.data().resolve("hgnc", c.build())))
                .register("gwas", AccessMode.FILE, c -> new GwasCatalogSource(c.data().resolve("gwas", c.build())))
                .register("omim", AccessMode.FILE, c -> new massa.gene.OmimSource(omimFile(c)))
                .register("clingen", AccessMode.FILE, c -> new massa.gene.ClinGenSource(
                        required(c, "clingen", "gene_validity.csv"), required(c, "clingen", "dosage.csv")))
                .register("vep", AccessMode.API, c -> new VepRestSource(c.http(), c.build()))
                .register("myvariant", AccessMode.API, c -> new MyVariantSource(c.http(), c.build()))
                .register("clinpgx", AccessMode.API, c -> new massa.pgx.ClinPgxSource(c.http()));
    }

    /** genemap2.txt fica em <dir>/omim/ (nao depende do build). */
    private static Path omimFile(Context c) {
        return required(c, "omim", "genemap2.txt");
    }

    /** Arquivo baixado a mao em <dir>/<base>/ (independente do build); falta -> mensagem com o comando de ajuda. */
    private static Path required(Context c, String base, String file) {
        Path p = c.dataDir().resolve(base).resolve(file);
        if (!java.nio.file.Files.isRegularFile(p)) {
            throw new IllegalStateException("Base '" + base + "' nao instalada: falta " + p + ". Veja: massa data download " + base);
        }
        return p;
    }

    public Set<String> names() { return entries.keySet(); }

    /** Modo de acesso de uma fonte registrada. */
    public AccessMode mode(String name) {
        Entry e = entries.get(name);
        if (e == null) throw new IllegalArgumentException("fonte desconhecida: " + name);
        return e.mode();
    }

    /** Fonte de arquivo que nao abriu (base nao instalada, sem indice ou arquivo ausente). Codigo de saida 3. */
    public static final class NotInstalledException extends IllegalStateException {
        public NotInstalledException(String msg, Throwable cause) { super(msg, cause); }
    }

    public List<AnnotationSource> create(List<String> names, Context ctx) {
        for (String raw : names) {
            Entry e = entries.get(raw.trim());
            if (e == null) throw new IllegalArgumentException("fonte desconhecida: " + raw + " (disponiveis: " + names() + ")");
            if (e.mode() == AccessMode.API && !ctx.allowOnline()) {
                throw new IllegalArgumentException("A fonte '" + raw.trim()
                        + "' envia variantes a um servico externo. Use --allow-online.");
            }
        }
        List<AnnotationSource> out = new ArrayList<>();
        try {
            for (String raw : names) {
                Entry e = entries.get(raw.trim());
                AnnotationSource s;
                try {
                    s = e.factory().create(ctx);
                } catch (RuntimeException | java.io.IOException ex) {
                    if (e.mode() == AccessMode.FILE) {
                        throw new NotInstalledException("fonte '" + raw.trim() + "' nao instalada ou incompleta: " + ex.getMessage(), ex);
                    }
                    throw ex instanceof RuntimeException r ? r : new IllegalStateException(ex.getMessage(), ex);
                } catch (Exception ex) {
                    throw new IllegalStateException("fonte '" + raw.trim() + "' nao abriu: " + ex.getMessage(), ex);
                }
                // o cache e por variante; uma derivada (por gene) guarda as consultas dela em memoria
                if (e.mode() == AccessMode.API && ctx.cacheOrNull() != null && !(s instanceof massa.pipeline.DerivedSource)) {
                    s = new CachingSource(s, ctx.cacheOrNull(), CachingSource.API_TTL);
                }
                out.add(s);
            }
            return out;
        } catch (RuntimeException ex) {
            out.forEach(AnnotationSource::close);
            throw ex;
        }
    }
}
