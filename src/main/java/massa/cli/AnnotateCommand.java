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

/** massa annotate (--rs | --vcf | --tsv) arquivo [--assembly GRCh38] --out dir [--sources clinvar] [--db arquivo] */
@Command(name = "annotate", description = "Anota uma lista de rsIDs ou um VCF", mixinStandardHelpOptions = true)
public final class AnnotateCommand implements Callable<Integer> {
    @Option(names = "--rs", description = "arquivo com um rsID por linha") Path rs;
    @Option(names = "--vcf", description = "VCF, VCF.gz ou BCF; nao precisa de indice") Path vcf;
    @Option(names = "--tsv", description = "TSV ou CSV com cabecalho chrom,pos,ref,alt[,id]; exige --assembly") Path tsv;
    @Option(names = "--format", split = ",", defaultValue = "tsv",
            description = "saidas em --out: vcf, tsv, jsonl, parquet, html (padrao: tsv)") List<String> formats;
    @Option(names = "--bed", description = "BED: anota so as variantes dentro das regioes") Path bed;
    @Option(names = "--sample", description = "amostra do VCF cujo genotipo e guardado (padrao: a primeira)") String sample;
    @Option(names = "--assembly", description = "GRCh38 ou GRCh37; para --rs o padrao e GRCh38") String assembly;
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
        for (String f : formats) {
            if (!List.of("vcf", "tsv", "jsonl", "parquet", "html").contains(f.trim())) {
                throw new IllegalArgumentException("formato desconhecido: " + f + " (use vcf, tsv, jsonl, parquet, html)");
            }
        }
        int inputs = (rs != null ? 1 : 0) + (vcf != null ? 1 : 0) + (tsv != null ? 1 : 0);
        if (inputs != 1) throw new IllegalArgumentException("Informe exatamente uma entrada: --rs, --vcf ou --tsv");
        GenomeBuild declared = assembly == null ? null : GenomeBuild.parse(assembly);
        Files.createDirectories(out);
        Path dbFile = db != null ? db : out.resolve("massa.duckdb");
        FastaReference ref = fasta == null ? null : new FastaReference(fasta);
        VariantNormalizer n = new VariantNormalizer(ref);
        List<AnnotationSource> srcs = new ArrayList<>();
        VariantInput input = null;
        try {
            Path inputPath;
            GenomeBuild build;
            RsVariantInput rsInput = null;
            VcfInput vcfInput = null;
            TsvInput tsvInput = null;
            if (rs != null) {
                build = declared != null ? declared : GenomeBuild.GRCH38;
                HttpGateway http = new HttpGateway(HttpGateway.defaults(), new HostPolicy(1, 4, Duration.ofSeconds(30)));
                rsInput = new RsVariantInput(rs, new RsResolver(http, n), build);
                input = rsInput;
                inputPath = rs;
            } else if (tsv != null) {
                tsvInput = new TsvInput(tsv, declared, n);
                build = tsvInput.build();
                input = tsvInput;
                inputPath = tsv;
            } else {
                vcfInput = new VcfInput(vcf, declared, n, sample);
                build = vcfInput.build();
                input = vcfInput;
                inputPath = vcf;
            }
            RegionFilterInput bedFilter = null;
            if (bed != null) {
                bedFilter = new RegionFilterInput(input, BedRegions.read(bed));
                input = bedFilter;
            }
            srcs.addAll(openSources(sources, dataDir, build, n));
            Map<String, Object> cfg = new LinkedHashMap<>();
            cfg.put("assembly", build.label());
            cfg.put("sources", sources);
            cfg.put("fasta", fasta != null);
            if (bed != null) cfg.put("bed", bed.toString());
            RunRecord rec = new RunRecord(Main.version(), build, inputPath.toString(), RunManifest.sha256(inputPath),
                    new ObjectMapper().writeValueAsString(cfg));
            try (MassaStore store = MassaStore.open(dbFile)) {
                String runId = new AnnotationPipeline(store, srcs, PipelineConfig.defaults(build),
                        (done, err) -> System.err.println("variantes anotadas: " + done + " erros por fonte: " + err))
                        .run(input, rec);
                System.out.println("run_id=" + runId);
                writeOutputs(store, runId);
                System.out.println("db=" + dbFile.toAbsolutePath());
                if (rsInput != null && rsInput.unresolved() > 0) {
                    System.err.println(rsInput.unresolved() + " de " + rsInput.size() + " rsIDs sem variante (ver avisos).");
                }
                if (vcfInput != null) printStats(vcfInput.stats());
                if (tsvInput != null) printStats(tsvInput.stats());
                if (bedFilter != null) System.err.println("fora das regioes do BED: " + bedFilter.discarded());
            }
            return 0;
        } finally {
            for (AnnotationSource s : srcs) s.close();
            if (input != null) input.close();
            if (ref != null) ref.close();
        }
    }

    private void writeOutputs(MassaStore store, String runId) throws Exception {
        for (String f : formats) {
            Path file = switch (f.trim()) {
                case "vcf" -> out.resolve("massa.vcf.gz");
                case "tsv" -> out.resolve("massa.tsv");
                case "jsonl" -> out.resolve("massa.jsonl");
                case "parquet" -> out.resolve("massa.parquet");
                default -> out.resolve("massa.html");
            };
            switch (f.trim()) {
                case "vcf" -> VcfOutput.write(store, runId, file);
                case "tsv" -> TsvOutput.write(store, runId, file);
                case "jsonl" -> JsonlOutput.write(store, runId, file);
                case "parquet" -> ParquetOutput.write(store, runId, file);
                default -> HtmlReport.write(store, runId, file, HtmlReport.DEFAULT_MAX_ROWS);
            }
            System.out.println(f.trim() + "=" + file.toAbsolutePath());
        }
    }

    static void printStats(InputStats st) {
        System.err.println(st.summary());
        for (String m : st.messages()) System.err.println("  " + m);
    }
}
