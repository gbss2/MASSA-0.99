package massa.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import massa.analysis.AnalysisRunner;
import massa.analysis.AnalysisRunner.InputType;
import massa.core.GenomeBuild;
import massa.core.VariantNormalizer;
import massa.source.AnnotationSource;
import massa.source.SourceRegistry;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * massa annotate (--vcf | --tsv | --rs) arquivo --out dir: entrada -> BED -> anotacao -> filtros -> evidencias
 * -> ranking (com fenotipo e heranca, se houver) -> enriquecimento -> exportacao. Resumo JSON em uma linha no stdout.
 */
@Command(name = "annotate", description = "Anota e prioriza variantes de um VCF, TSV ou lista de rsIDs",
        mixinStandardHelpOptions = true)
public final class AnnotateCommand implements Callable<Integer> {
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
        int inputs = (rs != null ? 1 : 0) + (vcf != null ? 1 : 0) + (tsv != null ? 1 : 0);
        if (inputs != 1) throw new IllegalArgumentException("Informe exatamente uma entrada: --rs, --vcf ou --tsv");
        InputType type = rs != null ? InputType.RS : tsv != null ? InputType.TSV : InputType.VCF;
        Path input = rs != null ? rs : tsv != null ? tsv : vcf;
        AnalysisRunner.Request req = new AnalysisRunner.Request(type, input, assembly, bed, sample, ped, hpo, sources, config,
                db != null ? db : out.resolve("massa.duckdb"), dataDir, allowOnline, fasta, !noPrioritize, !noEnrich,
                formats, out);
        AnalysisRunner.Result r = new AnalysisRunner(registry).run(req, System.err::println);
        System.out.println(summary(r));
        return r.errorsBySource().isEmpty() ? Main.OK : Main.SOURCE_ERRORS;
    }

    static String summary(AnalysisRunner.Result r) throws IOException {
        ObjectMapper om = new ObjectMapper();
        ObjectNode o = om.createObjectNode();
        o.put("run_id", r.runId());
        o.put("db", r.db().toAbsolutePath().toString());
        ArrayNode arr = o.putArray("outputs");
        for (Path p : r.outputs()) arr.add(p.toAbsolutePath().toString());
        o.put("variants", r.variants());
        ObjectNode e = o.putObject("errors_by_source");
        r.errorsBySource().forEach(e::put);
        return om.writeValueAsString(o);
    }
}
