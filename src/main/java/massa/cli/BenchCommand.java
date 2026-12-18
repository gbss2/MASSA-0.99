package massa.cli;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import massa.bench.SyntheticVariants;
import massa.core.FastaReference;
import massa.core.GenomeBuild;
import massa.core.VariantNormalizer;
import massa.data.DataManager;
import massa.pipeline.AnnotationPipeline;
import massa.pipeline.PipelineConfig;
import massa.pipeline.VariantInput;
import massa.source.AccessMode;
import massa.source.AnnotationSource;
import massa.source.file.ClinvarSource;
import massa.store.MassaStore;
import massa.store.RunRecord;
import massa.store.VariantRow;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * massa bench --n N --sources clinvar --seed 42: roda o pipeline sobre variantes amostradas do
 * ClinVar instalado, em banco temporario, e imprime uma linha TSV com o resultado.
 */
@Command(name = "bench", description = "Mede o desempenho do pipeline com variantes amostradas do ClinVar",
        mixinStandardHelpOptions = true)
public final class BenchCommand implements Callable<Integer> {
    static final String HEADER = String.join("\t", "n", "sources", "segundos", "variantes_por_s", "heap_max_mb",
            "erros_por_fonte", "massa_versao", "os_name", "processadores");

    @Option(names = "--n", required = true, description = "numero de variantes") int n;
    @Option(names = "--sources", split = ",", required = true, description = "fontes, ex.: clinvar") List<String> sources;
    @Option(names = "--seed", defaultValue = "42") long seed;
    @Option(names = "--assembly", defaultValue = "GRCh38") String assembly;
    @Option(names = "--data-dir", defaultValue = "massa-data") Path dataDir;
    @Option(names = "--clinvar", description = "VCF do ClinVar (bgzip + tabix); padrao: o instalado em --data-dir") Path clinvar;
    @Option(names = "--fasta", description = "FASTA indexada do build; necessaria para indels fora da forma canonica") Path fasta;
    @Option(names = "--allow-online", description = "permite fontes que enviam variantes a servicos externos") boolean allowOnline;
    @Option(names = "--header", description = "imprime antes a linha de cabecalho") boolean header;

    @Override
    public Integer call() throws Exception {
        GenomeBuild build = GenomeBuild.parse(assembly);
        Path clinvarFile = clinvar != null ? clinvar : new DataManager(dataDir).resolve("clinvar", build);
        long t0 = System.nanoTime();
        SyntheticVariants.Sample sample = SyntheticVariants.fromClinvar(clinvarFile, n, seed);
        List<VariantRow> rows = SyntheticVariants.withBuild(sample.rows(), build);
        System.err.printf("amostra: %d variantes (%d completadas ao acaso) de %d registros em %.1f s%n",
                rows.size(), sample.filled(), sample.recordsRead(), (System.nanoTime() - t0) / 1e9);

        FastaReference ref = fasta == null ? null : new FastaReference(fasta);
        VariantNormalizer norm = new VariantNormalizer(ref);
        List<AnnotationSource> srcs = new ArrayList<>();
        Path tmp = Files.createTempDirectory("massa-bench");
        try {
            for (String s : sources) {
                if (s.trim().equals("clinvar") && clinvar != null) srcs.add(new ClinvarSource(clinvar, build, norm));
                else srcs.addAll(AnnotateCommand.openSources(List.of(s), dataDir, build, norm));
            }
            for (AnnotationSource s : srcs) {
                if (s.info().mode() == AccessMode.API && !allowOnline) {
                    throw new IllegalArgumentException("A fonte '" + s.info().name()
                            + "' envia variantes a um servico externo. Use --allow-online.");
                }
            }
            MemoryMXBean mem = ManagementFactory.getMemoryMXBean();
            AtomicLong peak = new AtomicLong(mem.getHeapMemoryUsage().getUsed());
            Thread sampler = Thread.ofPlatform().daemon().name("massa-bench-heap").start(() -> {
                while (!Thread.currentThread().isInterrupted()) {
                    peak.accumulateAndGet(mem.getHeapMemoryUsage().getUsed(), Math::max);
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            });
            AtomicReference<Map<String, Long>> errors = new AtomicReference<>(Map.of());
            RunRecord rec = new RunRecord(Main.version(), build, "bench:n=" + n + ",seed=" + seed, "-", "{}");
            long start = System.nanoTime();
            try (MassaStore store = MassaStore.open(tmp.resolve("bench.duckdb"))) {
                new AnnotationPipeline(store, srcs, PipelineConfig.defaults(build), (done, err) -> errors.set(err))
                        .run(listInput(rows), rec);
            } finally {
                sampler.interrupt();
            }
            double secs = (System.nanoTime() - start) / 1e9;
            peak.accumulateAndGet(mem.getHeapMemoryUsage().getUsed(), Math::max);
            StringJoiner errs = new StringJoiner(",");
            for (AnnotationSource s : srcs) errs.add(s.info().name() + "=" + errors.get().getOrDefault(s.info().name(), 0L));
            if (header) System.out.println(HEADER);
            System.out.println(String.join("\t",
                    String.valueOf(rows.size()),
                    String.join(",", sources),
                    String.format(java.util.Locale.ROOT, "%.1f", secs),
                    String.format(java.util.Locale.ROOT, "%.0f", rows.size() / Math.max(secs, 1e-9)),
                    String.valueOf(peak.get() / (1024 * 1024)),
                    errs.toString(),
                    Main.version(),
                    System.getProperty("os.name"),
                    String.valueOf(Runtime.getRuntime().availableProcessors())));
            return 0;
        } finally {
            for (AnnotationSource s : srcs) s.close();
            if (ref != null) ref.close();
            deleteTree(tmp);
        }
    }

    private static VariantInput listInput(List<VariantRow> rows) {
        return new VariantInput() {
            @Override public Iterator<VariantRow> iterator() { return rows.iterator(); }
            @Override public String describe() { return "bench (" + rows.size() + " variantes)"; }
        };
    }

    private static void deleteTree(Path dir) throws java.io.IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        }
    }
}
