package massa.analysis;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import massa.config.MassaConfig;
import massa.core.FastaReference;
import massa.core.GenomeBuild;
import massa.core.VariantNormalizer;
import massa.enrich.Enrichment;
import massa.enrich.EnrichmentResult;
import massa.enrich.GeneSets;
import massa.enrich.OraEngine;
import massa.gene.HgncTable;
import massa.io.BedRegions;
import massa.io.InputStats;
import massa.io.RegionFilterInput;
import massa.io.RsVariantInput;
import massa.io.TsvInput;
import massa.io.VcfInput;
import massa.io.out.HtmlReport;
import massa.io.out.JsonlOutput;
import massa.io.out.ParquetOutput;
import massa.io.out.TsvOutput;
import massa.io.out.VcfOutput;
import massa.pipeline.AnnotationPipeline;
import massa.pipeline.PipelineConfig;
import massa.pipeline.VariantInput;
import massa.prioritize.hpo.HpoAnnotations;
import massa.prioritize.hpo.HpoOntology;
import massa.prioritize.hpo.PhenotypeScorer;
import massa.prioritize.inherit.Pedigree;
import massa.source.AnnotationSource;
import massa.source.HostPolicy;
import massa.source.HttpGateway;
import massa.source.SourceRegistry;
import massa.source.dbsnp.RsResolver;
import massa.store.AnnotationCache;
import massa.store.MassaStore;
import massa.store.RunManifest;
import massa.store.RunRecord;

/**
 * Fluxo completo de uma analise, usado pelo CLI (annotate) e pelo servidor web: entrada -> BED -> anotacao
 * -> filtros -> evidencias -> ranking (fenotipo, heranca) -> enriquecimento -> exportacao.
 */
public final class AnalysisRunner {
    /** Fontes usadas quando nenhuma e pedida; so as instaladas sao abertas. */
    public static final List<String> DEFAULT_SOURCES = List.of("clinvar", "alphamissense", "revel", "gnomad", "hgnc", "clingen");
    public static final List<String> FORMATS = List.of("vcf", "tsv", "jsonl", "parquet", "html");
    public static final List<String> STAGES = List.of("leitura", "anotacao", "priorizacao", "enriquecimento", "exportacao");

    public enum InputType { VCF, TSV, RS }

    /** sourcesOrNull = null usa DEFAULT_SOURCES (so as instaladas). */
    public record Request(InputType type, Path input, String assemblyOrNull, Path bedOrNull, String sampleOrNull,
                          Path pedOrNull, List<String> hpo, List<String> sourcesOrNull, Path configOrNull, Path dbFile,
                          Path dataDir, boolean allowOnline, Path fastaOrNull, boolean prioritize, boolean enrich,
                          List<String> formats, Path outDir) {
        public Request {
            hpo = List.copyOf(hpo);
            formats = List.copyOf(formats);
            if (sourcesOrNull != null) sourcesOrNull = List.copyOf(sourcesOrNull);
        }
    }

    public record Result(String runId, Path db, List<Path> outputs, long variants, Map<String, Long> errorsBySource) {}

    /** Progresso: mensagens livres (stderr no CLI) e etapas com contagem (SSE no servidor). */
    public interface Listener {
        void message(String text);

        default void progress(String stage, long variantsDone, Map<String, Long> errorsBySource) { }
    }

    private final SourceRegistry registry;

    public AnalysisRunner(SourceRegistry registry) { this.registry = registry; }

    /** Falha cedo (antes de abrir a entrada) com IllegalArgumentException para opcoes invalidas. */
    public static void validate(Request r) {
        for (String f : r.formats()) {
            if (!FORMATS.contains(f.trim())) {
                throw new IllegalArgumentException("formato desconhecido: " + f + " (use vcf, tsv, jsonl, parquet, html)");
            }
        }
        if (r.pedOrNull() != null && r.type() != InputType.VCF) {
            throw new IllegalArgumentException("--ped exige --vcf com as amostras do trio");
        }
        for (String t : r.hpo()) {
            if (!t.trim().matches("HP:\\d{7}")) throw new IllegalArgumentException("termo HPO invalido: " + t + " (formato HP:0000000)");
        }
    }

    public Result run(Request r, Listener log) throws Exception {
        validate(r);
        Map<String, Object> cfgYaml = MassaConfig.load(r.configOrNull());
        Prioritization.check(cfgYaml);
        Pedigree.Trio trio = null;
        if (r.pedOrNull() != null) {
            trio = Pedigree.read(r.pedOrNull()).trio()
                    .orElseThrow(() -> new IllegalArgumentException("o PED nao descreve um trio (filho com pai e mae)"));
        }
        GenomeBuild declared = r.assemblyOrNull() == null ? null : GenomeBuild.parse(r.assemblyOrNull());
        Files.createDirectories(r.outDir());
        FastaReference ref = r.fastaOrNull() == null ? null : new FastaReference(r.fastaOrNull());
        VariantNormalizer n = new VariantNormalizer(ref);
        List<AnnotationSource> srcs = new ArrayList<>();
        VariantInput input = null;
        HttpGateway http = new HttpGateway(HttpGateway.defaults(), new HostPolicy(1, 4, Duration.ofSeconds(30)));
        MassaStore store = MassaStore.open(r.dbFile());
        try {
            log.progress("leitura", 0, Map.of());
            GenomeBuild build;
            RsVariantInput rsInput = null;
            VcfInput vcfInput = null;
            TsvInput tsvInput = null;
            switch (r.type()) {
                case RS -> {
                    build = declared != null ? declared : GenomeBuild.GRCH38;
                    rsInput = new RsVariantInput(r.input(), new RsResolver(http, n), build);
                    input = rsInput;
                }
                case TSV -> {
                    tsvInput = new TsvInput(r.input(), declared, n);
                    build = tsvInput.build();
                    input = tsvInput;
                }
                default -> {
                    vcfInput = trio == null ? new VcfInput(r.input(), declared, n, r.sampleOrNull())
                            : new VcfInput(r.input(), declared, n,
                                    r.sampleOrNull() != null ? r.sampleOrNull() : trio.child().id(), trio.samples());
                    build = vcfInput.build();
                    input = vcfInput;
                }
            }
            PhenotypeScorer phenotype = r.hpo().isEmpty() ? null : phenotype(r.dataDir(), build);
            RegionFilterInput bedFilter = null;
            if (r.bedOrNull() != null) {
                bedFilter = new RegionFilterInput(input, BedRegions.read(r.bedOrNull()));
                input = bedFilter;
            }
            SourceRegistry.Context ctx = new SourceRegistry.Context(r.dataDir(), build, n, http, new AnnotationCache(store),
                    r.allowOnline());
            List<String> used = new ArrayList<>();
            if (r.sourcesOrNull() != null) {
                srcs.addAll(registry.create(r.sourcesOrNull(), ctx));
                for (String s : r.sourcesOrNull()) used.add(s.trim());
            } else {
                for (String name : DEFAULT_SOURCES) {
                    if (!registry.names().contains(name)) continue;
                    try {
                        srcs.addAll(registry.create(List.of(name), ctx));
                        used.add(name);
                    } catch (SourceRegistry.NotInstalledException e) {
                        log.message("aviso: fonte '" + name + "' nao instalada; campos dela ficam NQ. "
                                + "Para instalar: massa data download " + name);
                    }
                }
            }
            Map<String, Object> cfg = new LinkedHashMap<>();
            cfg.put("assembly", build.label());
            cfg.put("sources", used);
            cfg.put("fasta", r.fastaOrNull() != null);
            if (r.bedOrNull() != null) cfg.put("bed", r.bedOrNull().toString());
            if (r.configOrNull() != null) cfg.put("config", r.configOrNull().toString());
            if (!r.hpo().isEmpty()) cfg.put("hpo", r.hpo());
            if (r.pedOrNull() != null) cfg.put("ped", r.pedOrNull().toString());
            cfg.put("prioritize", r.prioritize());
            cfg.put("allow_online", r.allowOnline());
            RunRecord rec = new RunRecord(massa.cli.Main.version(), build, r.input().toString(), RunManifest.sha256(r.input()),
                    new ObjectMapper().writeValueAsString(cfg));
            AtomicReference<Map<String, Long>> errors = new AtomicReference<>(Map.of());
            String runId = new AnnotationPipeline(store, srcs, PipelineConfig.defaults(build), (done, err) -> {
                errors.set(err);
                log.message("variantes anotadas: " + done + " erros por fonte: " + err);
                log.progress("anotacao", done, err);
            }).run(input, rec);
            if (rsInput != null && rsInput.unresolved() > 0) {
                log.message(rsInput.unresolved() + " de " + rsInput.size() + " rsIDs sem variante (ver avisos).");
            }
            if (vcfInput != null) stats(vcfInput.stats(), log);
            if (tsvInput != null) stats(tsvInput.stats(), log);
            if (bedFilter != null) log.message("fora das regioes do BED: " + bedFilter.discarded());
            long variants = count(store, runId);
            if (r.prioritize()) {
                log.progress("priorizacao", variants, errors.get());
                Prioritization.Summary s = Prioritization.run(store, runId,
                        new Prioritization.Request(cfgYaml, srcs, trio, phenotype, r.hpo()));
                log.message("aprovadas nos filtros: " + s.passed() + "; ranqueadas: " + s.ranked()
                        + (trio != null ? "; com padrao de heranca: " + s.inheritanceCandidates() : ""));
            }
            if (r.enrich()) {
                log.progress("enriquecimento", variants, errors.get());
                enrich(store, runId, build, r.dataDir(), log);
            }
            log.progress("exportacao", variants, errors.get());
            List<Path> outputs = export(store, runId, r.formats(), r.outDir());
            Map<String, Long> err = new TreeMap<>(errors.get());
            err.values().removeIf(v -> v == 0);
            return new Result(runId, r.dbFile(), outputs, variants, err);
        } finally {
            for (AnnotationSource s : srcs) s.close();
            if (input != null) input.close();
            if (ref != null) ref.close();
            store.close();
        }
    }

    private static PhenotypeScorer phenotype(Path dataDir, GenomeBuild build) throws IOException {
        Path dir = dataDir.resolve("hpo").resolve(build.label());
        Path obo = dir.resolve("hp.obo");
        Path g2p = dir.resolve("genes_to_phenotype.txt");
        if (!Files.isRegularFile(obo) || !Files.isRegularFile(g2p)) {
            throw new SourceRegistry.NotInstalledException("--hpo precisa da base HPO em " + dir
                    + ". Execute: massa data download hpo", null);
        }
        return new PhenotypeScorer(HpoOntology.read(obo), HpoAnnotations.read(g2p));
    }

    /** ORA com os GMT instalados (reactome, go) e o universo de genes codificantes do HGNC; sem eles, so avisa. */
    private static void enrich(MassaStore store, String runId, GenomeBuild build, Path dataDir, Listener log) throws Exception {
        List<Path> gmts = new ArrayList<>();
        for (String base : List.of("reactome", "go")) {
            Path d = dataDir.resolve(base).resolve(build.label());
            if (!Files.isDirectory(d)) continue;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(d, "*.gmt")) {
                for (Path p : ds) gmts.add(p);
            }
        }
        Path hgncJson = dataDir.resolve("hgnc").resolve(build.label()).resolve("hgnc_complete_set.json");
        if (gmts.isEmpty() || !Files.isRegularFile(hgncJson)) {
            log.message("aviso: enriquecimento pulado (precisa de um .gmt em " + dataDir + "/reactome ou /go "
                    + "e da base hgnc; ou use 'massa enrich').");
            return;
        }
        HgncTable table = HgncTable.load(hgncJson);
        Set<String> universe = new TreeSet<>(table.proteinCodingSymbols());
        List<GeneSets.GeneSet> sets = new ArrayList<>();
        for (Path g : gmts) {
            sets.addAll(GeneSets.readGmt(g, g.getFileName().toString().replaceFirst("\\.gmt$", ""), table).sets());
        }
        List<EnrichmentResult> res = new OraEngine().run(Enrichment.genesOfRun(store, runId), universe, sets);
        Enrichment.save(store, runId, res);
        log.message(OraEngine.GENE_LENGTH_WARNING);
        log.message("enriquecimento: " + res.size() + " conjuntos testados");
    }

    /** Grava cada formato em dir (massa.tsv, massa.html, ...) e devolve os caminhos. */
    public static List<Path> export(MassaStore store, String runId, List<String> formats, Path dir) throws Exception {
        for (String f : formats) {
            if (!FORMATS.contains(f.trim())) {
                throw new IllegalArgumentException("formato desconhecido: " + f + " (use vcf, tsv, jsonl, parquet, html)");
            }
        }
        Files.createDirectories(dir);
        List<Path> written = new ArrayList<>();
        for (String raw : formats) {
            String f = raw.trim();
            Path file = dir.resolve(fileName(f));
            switch (f) {
                case "vcf" -> VcfOutput.write(store, runId, file);
                case "tsv" -> TsvOutput.write(store, runId, file);
                case "jsonl" -> JsonlOutput.write(store, runId, file);
                case "parquet" -> ParquetOutput.write(store, runId, file);
                default -> HtmlReport.write(store, runId, file, HtmlReport.DEFAULT_MAX_ROWS);
            }
            written.add(file);
        }
        return written;
    }

    public static String fileName(String format) {
        return switch (format) {
            case "vcf" -> "massa.vcf.gz";
            case "tsv" -> "massa.tsv";
            case "jsonl" -> "massa.jsonl";
            case "parquet" -> "massa.parquet";
            case "html" -> "massa.html";
            default -> throw new IllegalArgumentException("formato desconhecido: " + format);
        };
    }

    public static long count(MassaStore store, String runId) throws java.sql.SQLException {
        try (var ps = store.connection().prepareStatement("SELECT count(*) FROM variant WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (var rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static void stats(InputStats st, Listener log) {
        log.message(st.summary());
        for (String m : st.messages()) log.message("  " + m);
    }
}
