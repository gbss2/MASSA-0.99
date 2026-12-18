package massa.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import massa.config.MassaConfig;
import massa.llm.GuardedLlmClient;
import massa.llm.LlmAudit;
import massa.llm.LlmConfig;
import massa.llm.PayloadGuard;
import massa.llm.agent.QcCommentAgent;
import massa.prioritize.inherit.Pedigree;
import massa.qc.QcFlags;
import massa.qc.VcfQc;
import massa.store.MassaStore;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** massa qc --db massa.duckdb --run ID: metricas e alertas de QC (JSON no stdout); comentario opcional por modelo local. */
@Command(name = "qc", description = "Controle de qualidade de uma execucao (so avisa, nao bloqueia)", mixinStandardHelpOptions = true)
public final class QcCommand implements Callable<Integer> {
    @Option(names = "--db", required = true, description = "arquivo DuckDB") Path db;
    @Option(names = "--run", required = true, description = "run_id (veja 'massa runs')") String runId;
    @Option(names = "--data-type", defaultValue = "wgs", description = "wgs, wes ou panel (padrao: ${DEFAULT-VALUE})") String dataType;
    @Option(names = "--ped", description = "PED para conferir o sexo declarado") Path ped;
    @Option(names = "--config", description = "YAML do usuario") Path config;
    @Option(names = "--comment", description = "pede comentarios dos alertas ao modelo local (llm.enabled)") boolean comment;

    @Override
    public Integer call() throws Exception {
        if (!Files.isRegularFile(db)) throw new java.nio.file.NoSuchFileException(db.toString());
        QcFlags.DataType type;
        try {
            type = QcFlags.DataType.parse(dataType);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("--data-type deve ser wgs, wes ou panel");
        }
        Map<String, Object> cfg = MassaConfig.load(config);
        LlmConfig llm = comment ? LlmConfig.from(cfg).requireEnabled() : null;
        Pedigree pedigree = ped == null ? null : Pedigree.read(ped);
        try (MassaStore store = MassaStore.open(db)) {
            if (!RunsCommand.exists(store, runId)) throw new IllegalArgumentException("execucao inexistente: " + runId);
            VcfQc.Metrics m = VcfQc.compute(store, runId, pedigree);
            List<QcFlags.Flag> flags = QcFlags.evaluate(m, type, cfg);
            var om = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
            var out = om.createObjectNode();
            out.put("data_type", type.name().toLowerCase(java.util.Locale.ROOT));
            out.set("metrics", om.valueToTree(m));
            out.set("flags", om.valueToTree(flags));
            if (llm != null) {
                var guarded = new GuardedLlmClient(llm.client(System::getenv), new PayloadGuard(g -> false, h -> false, List.of(), List.of()));
                var r = new QcCommentAgent(guarded, new LlmAudit(store), llm.maxTokens()).comment(runId, m, flags);
                out.set("comments", om.valueToTree(r));
            }
            System.out.println(om.writeValueAsString(out));
        }
        return Main.OK;
    }
}
