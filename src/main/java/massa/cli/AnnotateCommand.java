package massa.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import massa.core.FastaReference;
import massa.core.GenomeBuild;
import massa.core.VariantNormalizer;
import massa.data.DataManager;
import massa.io.RsVariantInput;
import massa.pipeline.AnnotationPipeline;
import massa.pipeline.PipelineConfig;
import massa.source.AnnotationSource;
import massa.source.HostPolicy;
import massa.source.HttpGateway;
import massa.source.dbsnp.RsResolver;
import massa.source.file.ClinvarSource;
import massa.store.MassaStore;
import massa.store.RunManifest;
import massa.store.RunRecord;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** massa annotate --rs arquivo --assembly GRCh38 --out dir [--sources clinvar] [--db arquivo] */
@Command(name = "annotate", description = "Anota uma lista de rsIDs", mixinStandardHelpOptions = true)
public final class AnnotateCommand implements Callable<Integer> {
    @Option(names = "--rs", required = true, description = "arquivo com um rsID por linha") Path rs;
    @Option(names = "--assembly", defaultValue = "GRCh38") String assembly;
    @Option(names = "--out", required = true, description = "diretorio de saida") Path out;
    @Option(names = "--sources", split = ",", description = "fontes, ex.: clinvar") List<String> sources = new ArrayList<>();
    @Option(names = "--db", description = "arquivo DuckDB (padrao: <out>/massa.duckdb)") Path db;
    @Option(names = "--data-dir", defaultValue = "massa-data", description = "bases baixadas por 'massa data'") Path dataDir;
    @Option(names = "--fasta", description = "FASTA indexada (.fai) do build; necessaria para indels") Path fasta;

    /** Abre as fontes pedidas pelo nome; base local ausente gera a mensagem de 'massa data download'. */
    static List<AnnotationSource> openSources(List<String> names, Path dataDir, GenomeBuild build, VariantNormalizer n) {
        DataManager data = new DataManager(dataDir);
        List<AnnotationSource> out = new ArrayList<>();
        try {
            for (String s : names) {
                switch (s.trim()) {
                    case "clinvar" -> out.add(new ClinvarSource(data.resolve("clinvar", build), build, n));
                    default -> throw new IllegalArgumentException("fonte desconhecida: " + s);
                }
            }
            return out;
        } catch (RuntimeException e) {
            out.forEach(AnnotationSource::close);
            throw e;
        }
    }

    @Override
    public Integer call() throws Exception {
        GenomeBuild build = GenomeBuild.parse(assembly);
        Files.createDirectories(out);
        Path dbFile = db != null ? db : out.resolve("massa.duckdb");
        FastaReference ref = fasta == null ? null : new FastaReference(fasta);
        VariantNormalizer n = new VariantNormalizer(ref);
        HttpGateway http = new HttpGateway(HttpGateway.defaults(), new HostPolicy(1, 4, Duration.ofSeconds(30)));
        List<AnnotationSource> srcs = new ArrayList<>();
        try {
            srcs.addAll(openSources(sources, dataDir, build, n));
            RsVariantInput input = new RsVariantInput(rs, new RsResolver(http, n), build);
            Map<String, Object> cfg = new LinkedHashMap<>();
            cfg.put("assembly", build.label());
            cfg.put("sources", sources);
            cfg.put("fasta", fasta != null);
            RunRecord rec = new RunRecord(Main.version(), build, rs.toString(), RunManifest.sha256(rs),
                    new ObjectMapper().writeValueAsString(cfg));
            try (MassaStore store = MassaStore.open(dbFile)) {
                String runId = new AnnotationPipeline(store, srcs, PipelineConfig.defaults(build),
                        (done, err) -> System.err.println("variantes anotadas: " + done + " erros por fonte: " + err))
                        .run(input, rec);
                System.out.println("run_id=" + runId);
                System.out.println("db=" + dbFile.toAbsolutePath());
                if (input.unresolved() > 0) {
                    System.err.println(input.unresolved() + " de " + input.size() + " rsIDs sem variante (ver avisos).");
                }
            }
            return 0;
        } finally {
            for (AnnotationSource s : srcs) s.close();
            if (ref != null) ref.close();
        }
    }
}
