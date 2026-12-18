package massa.cli;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import massa.enrich.Enrichment;
import massa.enrich.EnrichmentResult;
import massa.enrich.GeneSets;
import massa.enrich.OraEngine;
import massa.gene.HgncTable;
import massa.io.out.StoredVariants;
import massa.store.MassaStore;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** massa enrich --db massa.duckdb --run ID --gmt go_bp.gmt [--gmt reactome.gmt] (--hgnc hgnc.json | --universe genes.txt). */
@Command(name = "enrich", mixinStandardHelpOptions = true,
        description = "Enriquecimento (ORA hipergeometrico) dos genes das variantes aprovadas de uma execucao")
public final class EnrichCommand implements Callable<Integer> {
    @Option(names = "--db", required = true) Path db;
    @Option(names = "--run", required = true) String run;
    @Option(names = "--gmt", required = true, description = "arquivo GMT; repita para varias colecoes") List<Path> gmt;
    @Option(names = "--hgnc", description = "hgnc_complete_set.json: padroniza simbolos; universo = genes codificantes")
    Path hgnc;
    @Option(names = "--universe", description = "um gene por linha (ex.: genes do painel ou do BED); substitui o do HGNC")
    Path universeFile;
    @Option(names = "--top", defaultValue = "20") int top;
    @Option(names = "--gprofiler", description = "consulta tambem o g:Profiler (envia a lista de genes e o universo; exige --allow-online)")
    boolean gprofiler;
    @Option(names = "--allow-online", description = "permite enviar a lista de genes a um servico externo") boolean allowOnline;

    @Override
    public Integer call() throws Exception {
        if (gprofiler && !allowOnline) {
            System.err.println("--gprofiler envia a lista de genes ao g:Profiler. Use tambem --allow-online.");
            return 2;
        }
        if (hgnc == null && universeFile == null) {
            System.err.println("Informe --hgnc (universo = genes codificantes) ou --universe (ex.: genes do painel).");
            return 2;
        }
        HgncTable table = hgnc == null ? null : HgncTable.load(hgnc);
        Set<String> universe = new TreeSet<>();
        if (universeFile != null) {
            for (String l : Files.readAllLines(universeFile, StandardCharsets.UTF_8)) {
                if (!l.isBlank() && !l.startsWith("#")) universe.add(l.trim().toUpperCase(Locale.ROOT));
            }
        } else {
            universe.addAll(table.proteinCodingSymbols());
        }
        List<GeneSets.GeneSet> sets = new ArrayList<>();
        for (Path g : gmt) {
            String name = g.getFileName().toString().replaceFirst("\\.gmt$", "");
            GeneSets.Loaded l = GeneSets.readGmt(g, name, table);
            sets.addAll(l.sets());
            if (l.unknownSymbols() > 0) System.err.println(name + ": " + l.unknownSymbols() + " simbolos nao reconhecidos pelo HGNC");
        }
        try (MassaStore store = MassaStore.open(db)) {
            String runId = StoredVariants.checkRunId(run);
            Set<String> genes = Enrichment.genesOfRun(store, runId);
            List<EnrichmentResult> res = new ArrayList<>(new OraEngine().run(genes, universe, sets));
            if (gprofiler) {
                massa.source.HttpGateway http = new massa.source.HttpGateway(massa.source.HttpGateway.defaults(),
                        new massa.source.HostPolicy(1, 1, java.time.Duration.ofSeconds(60)));
                res.addAll(new massa.enrich.GProfilerClient(http).profile(genes, universe));
                System.err.println("g:Profiler recebeu " + genes.size() + " genes e o universo de " + universe.size());
            }
            Enrichment.save(store, runId, res);
            System.err.println(OraEngine.GENE_LENGTH_WARNING);
            System.out.println("colecao\ttermo\tdescricao\tk\tK\tn\tN\trazao\tp\tq\tgenes");
            for (EnrichmentResult r : res.subList(0, Math.min(top, res.size()))) {
                System.out.println(String.join("\t", r.collection(), r.termId(), r.description(), Integer.toString(r.k()),
                        Integer.toString(r.bigK()), Integer.toString(r.n()), Integer.toString(r.bigN()),
                        String.format(Locale.ROOT, "%.2f", r.ratio()), String.format(Locale.ROOT, "%.3g", r.p()),
                        String.format(Locale.ROOT, "%.3g", r.q()), String.join(",", r.genes())));
            }
        }
        return 0;
    }
}
