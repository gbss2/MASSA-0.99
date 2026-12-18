package massa.cli;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import massa.io.out.StoredVariants;
import massa.store.MassaStore;
import massa.validate.Validation;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** massa validate --db massa.duckdb --run ID --labels rotulos.tsv [--spike-in] [--k 10]. */
@Command(name = "validate", mixinStandardHelpOptions = true,
        description = "Mede AUROC, AUPRC e recall@k do score contra variantes rotuladas (ver docs/validation.md)")
public final class ValidateCommand implements Callable<Integer> {
    @Option(names = "--db", required = true, description = "banco de uma execucao do annotate") Path db;
    @Option(names = "--run", required = true, description = "run_id") String run;
    @Option(names = "--labels", required = true, description = "TSV: vkey<TAB>P|LP|B|LB") Path labels;
    @Option(names = "--spike-in", description = "insere cada positivo no fundo (nao rotulados + negativos) e mede recall@k")
    boolean spikeIn;
    @Option(names = "--k", defaultValue = "10") int k;

    @Override
    public Integer call() throws Exception {
        Map<String, Boolean> l = Validation.readLabels(labels);
        try (MassaStore store = MassaStore.open(db)) {
            Validation.Result r = Validation.defaults().run(store, StoredVariants.checkRunId(run), l, spikeIn, k);
            System.out.println("positivos\tnegativos\tsem_score\tauroc\tauprc\trecall_at_k\tk");
            System.out.println(String.join("\t", Integer.toString(r.positives()), Integer.toString(r.negatives()),
                    Integer.toString(r.unscored()), fmt(r.auroc()), fmt(r.auprc()),
                    r.recallAtK() == null ? "." : fmt(r.recallAtK()), Integer.toString(r.k())));
        }
        return 0;
    }

    private static String fmt(double x) { return Double.isNaN(x) ? "NA" : String.format(Locale.ROOT, "%.4f", x); }
}
