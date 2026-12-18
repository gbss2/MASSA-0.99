package massa.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import massa.analysis.Prioritization;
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
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * massa annotate (--vcf | --tsv | --rs) arquivo --out dir: entrada -> BED -> anotacao -> filtros -> evidencias
 * -> ranking (com fenotipo e heranca, se houver) -> enriquecimento -> exportacao. Resumo JSON em uma linha no stdout.
 */
@Command(name = "annotate", description = "Anota e prioriza variantes de um VCF, TSV ou lista de rsIDs",
        mixinStandardHelpOptions = true)
public final class AnnotateCommand implements Callable<Integer> {
    /** Fontes usadas quando --sources nao e informado; so as instaladas sao abertas. */
    public static final List<String> DEFAULT_SOURCES = List.of("clinvar", "alphamissense", "revel", "gnomad", "hgnc", "clingen");
    static final List<String> FORMATS = List.of("vcf", "tsv", "jsonl", "parquet", "html");

    /** Registro de fontes; os testes trocam por um com fontes falsas. */
    static SourceRegistry registry = SourceRegistry.defaults();

    @Option(names = "--rs", description = "arquivo com um rsID por linha") Path rs;
    @Option(names = "--vcf", description = "VCF, VCF.gz ou BCF; nao precisa de indice") Path vcf;
    @Option(names = "--tsv", description = "TSV ou CSV com cabecalho chrom,pos,ref,alt[,id]; exige --assembly") Path tsv;
    @Option(names = "--format", split = ",", defaultValue = "tsv,html",
            description = "saidas em --out: vcf, tsv, jsonl, parquet, html (padrao: tsv,html)") List<String> formats;
    @Option(names = "--bed", description = "BED: anota so as variantes dentro das regioes") Path bed;
    @Option(names = "--sample", description = "amostra do VCF cujo genotipo e guardado (padrao: a primeira)") String sample;
    @Option(names = "--ped", description = "PED do trio (so com --vcf); ativa a analise de heranca") Path ped;
    @Option(names = "--hpo", split = ",", description = "termos HPO do paciente, ex.: HP:0001250,HP:0001263")
    List<String> hpo = new ArrayList<>();
    @Option(names = "--assembly", description = "GRCh38 ou GRCh37; para --rs o padrao e GRCh38") String assembly;
    @Option(names = "--out", required = true, description = "diretorio de saida") Path out;
    @Option(names = "--sources", split = ",", description = "fontes (padrao: as instaladas entre "
            + "clinvar,alphamissense,revel,gnomad,hgnc,clingen)") List<String> sources;
    @Option(names = "--config", description = "YAML que sobrepoe o default.yaml (chaves desconhecidas sao erro)") Path config;
    @Option(names = "--db", description = "arquivo DuckDB (padrao: <out>/massa.duckdb)") Path db;
    @Option(names = "--data-dir", defaultValue = "massa-data", description = "bases baixadas por 'massa data'") Path dataDir;
    @Option(names = "--allow-online", description = "permite fontes que enviam variantes a servicos externos (ex.: vep)") boolean allowOnline;
    @Option(names = "--fasta", description = "FASTA indexada (.fai) do build; necessaria para indels") Path fasta;
    @Option(names = "--no-prioritize", description = "so anota: sem filtros, evidencias e ranking") boolean noPrioritize;
    @Option(names = "--no-enrich", description = "nao roda o enriquecimento de vias") boolean noEnrich;

    /** Abre fontes de arquivo pelo nome (sem rede e sem cache); usado pelo bench e pelos agentes. */
    static List<AnnotationSource> openSources(List<String> names, Path dataDir, GenomeBuild build, VariantNormalizer n) {
        return registry.create(names, new SourceRegistry.Context(dataDir, build, n, null, null, false));
    }

    @Override
    public Integer call() throws Exception {
        for (String f : formats) {
            if (!FORMATS.contains(f.trim())) {
                throw new IllegalArgumentException("formato desconhecido: " + f + " (use vcf, tsv, jsonl, parquet, html)");
            }
        }
        int inputs = (rs != null ? 1 : 0) + (vcf != null ? 1 : 0) + (tsv != null ? 1 : 0);
        if (inputs != 1) throw new IllegalArgumentException("Informe exatamente uma entrada: --rs, --vcf ou --tsv");
        if (ped != null && vcf == null) throw new IllegalArgumentException("--ped exige --vcf com as amostras do trio");
        Map<String, Object> cfgYaml = MassaConfig.load(config);
        Prioritization.check(cfgYaml);
        Pedigree.Trio trio = null;
        if (ped != null) {
            trio = Pedigree.read(ped).trio()
                    .orElseThrow(() -> new IllegalArgumentException("o PED nao descreve um trio (filho com pai e mae)"));
        }
        GenomeBuild declared = assembly == null ? null : GenomeBuild.parse(assembly);
        Files.createDirectories(out);
        Path dbFile = db != null ? db : out.resolve("massa.duckdb");
        FastaReference ref = fasta == null ? null : new FastaReference(fasta);
        VariantNormalizer n = new VariantNormalizer(ref);
        List<AnnotationSource> srcs = new ArrayList<>();
        VariantInput input = null;
        HttpGateway http = new HttpGateway(HttpGateway.defaults(), new HostPolicy(1, 4, Duration.ofSeconds(30)));
        MassaStore store = MassaStore.open(dbFile);
        try {
            Path inputPath;
            GenomeBuild build;
            RsVariantInput rsInput = null;
            VcfInput vcfInput = null;
            TsvInput tsvInput = null;
            if (rs != null) {
                build = declared != null ? declared : GenomeBuild.GRCH38;
                rsInput = new RsVariantInput(rs, new RsResolver(http, n), build);
                input = rsInput;
                inputPath = rs;
            } else if (tsv != null) {
                tsvInput = new TsvInput(tsv, declared, n);
                build = tsvInput.build();
                input = tsvInput;
                inputPath = tsv;
            } else {
                vcfInput = trio == null ? new VcfInput(vcf, declared, n, sample)
                        : new VcfInput(vcf, declared, n, sample != null ? sample : trio.child().id(), trio.samples());
                build = vcfInput.build();
                input = vcfInput;
                inputPath = vcf;
            }
            PhenotypeScorer phenotype = hpo.isEmpty() ? null : phenotype(build);
            RegionFilterInput bedFilter = null;
            if (bed != null) {
                bedFilter = new RegionFilterInput(input, BedRegions.read(bed));
                input = bedFilter;
            }
            SourceRegistry.Context ctx = new SourceRegistry.Context(dataDir, build, n, http, new AnnotationCache(store), allowOnline);
            List<String> used = new ArrayList<>();
            if (sources != null) {
                srcs.addAll(registry.create(sources, ctx));
                for (String s : sources) used.add(s.trim());
            } else {
                for (String name : DEFAULT_SOURCES) {
                    if (!registry.names().contains(name)) continue;
                    try {
                        srcs.addAll(registry.create(List.of(name), ctx));
                        used.add(name);
                    } catch (SourceRegistry.NotInstalledException e) {
                        System.err.println("aviso: fonte '" + name + "' nao instalada; campos dela ficam NQ. "
                                + "Para instalar: massa data download " + name);
                    }
                }
            }
            Map<String, Object> cfg = new LinkedHashMap<>();
            cfg.put("assembly", build.label());
            cfg.put("sources", used);
            cfg.put("fasta", fasta != null);
            if (bed != null) cfg.put("bed", bed.toString());
            if (config != null) cfg.put("config", config.toString());
            if (!hpo.isEmpty()) cfg.put("hpo", hpo);
            if (ped != null) cfg.put("ped", ped.toString());
            cfg.put("prioritize", !noPrioritize);
            RunRecord rec = new RunRecord(Main.version(), build, inputPath.toString(), RunManifest.sha256(inputPath),
                    new ObjectMapper().writeValueAsString(cfg));
            AtomicReference<Map<String, Long>> errors = new AtomicReference<>(Map.of());
            String runId = new AnnotationPipeline(store, srcs, PipelineConfig.defaults(build), (done, err) -> {
                errors.set(err);
                System.err.println("variantes anotadas: " + done + " erros por fonte: " + err);
            }).run(input, rec);
            if (rsInput != null && rsInput.unresolved() > 0) {
                System.err.println(rsInput.unresolved() + " de " + rsInput.size() + " rsIDs sem variante (ver avisos).");
            }
            if (vcfInput != null) printStats(vcfInput.stats());
            if (tsvInput != null) printStats(tsvInput.stats());
            if (bedFilter != null) System.err.println("fora das regioes do BED: " + bedFilter.discarded());
            if (!noPrioritize) {
                Prioritization.Summary s = Prioritization.run(store, runId,
                        new Prioritization.Request(cfgYaml, srcs, trio, phenotype, hpo));
                System.err.println("aprovadas nos filtros: " + s.passed() + "; ranqueadas: " + s.ranked()
                        + (trio != null ? "; com padrao de heranca: " + s.inheritanceCandidates() : ""));
            }
            if (!noEnrich) enrich(store, runId, build);
            List<Path> outputs = ExportCommand.write(store, runId, formats, out);
            Map<String, Long> err = new TreeMap<>(errors.get());
            err.values().removeIf(v -> v == 0);
            System.out.println(summary(runId, dbFile, outputs, count(store, runId), err));
            return err.isEmpty() ? Main.OK : Main.SOURCE_ERRORS;
        } finally {
            for (AnnotationSource s : srcs) s.close();
            if (input != null) input.close();
            if (ref != null) ref.close();
            store.close();
        }
    }

    private PhenotypeScorer phenotype(GenomeBuild build) throws IOException {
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
    private void enrich(MassaStore store, String runId, GenomeBuild build) throws Exception {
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
            System.err.println("aviso: enriquecimento pulado (precisa de um .gmt em " + dataDir + "/reactome ou /go "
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
        System.err.println(OraEngine.GENE_LENGTH_WARNING);
        System.err.println("enriquecimento: " + res.size() + " conjuntos testados");
    }

    static long count(MassaStore store, String runId) throws java.sql.SQLException {
        try (var ps = store.connection().prepareStatement("SELECT count(*) FROM variant WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (var r = ps.executeQuery()) {
                r.next();
                return r.getLong(1);
            }
        }
    }

    static String summary(String runId, Path db, List<Path> outputs, long variants, Map<String, Long> errors)
            throws IOException {
        ObjectMapper om = new ObjectMapper();
        ObjectNode o = om.createObjectNode();
        o.put("run_id", runId);
        o.put("db", db.toAbsolutePath().toString());
        ArrayNode arr = o.putArray("outputs");
        for (Path p : outputs) arr.add(p.toAbsolutePath().toString());
        o.put("variants", variants);
        ObjectNode e = o.putObject("errors_by_source");
        errors.forEach(e::put);
        return om.writeValueAsString(o);
    }

    static void printStats(InputStats st) {
        System.err.println(st.summary());
        for (String m : st.messages()) System.err.println("  " + m);
    }
}
