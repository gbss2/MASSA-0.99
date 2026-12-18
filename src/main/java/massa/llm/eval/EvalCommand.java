package massa.llm.eval;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.Callable;
import massa.config.MassaConfig;
import massa.core.GenomeBuild;
import massa.llm.CitationVerifier;
import massa.llm.LlmAudit;
import massa.llm.LlmClient;
import massa.llm.LlmConfig;
import massa.llm.tools.EuropePmcTool;
import massa.prioritize.hpo.HpoOntology;
import massa.source.HostPolicy;
import massa.source.HttpGateway;
import massa.store.MassaStore;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * Avaliacao offline de um agente de IA com os casos de referencia. Execucao manual (depende do
 * modelo configurado); nao roda no CI. Acrescenta uma secao em docs/llm-eval.md.
 */
@Command(name = "llm-eval", mixinStandardHelpOptions = true,
        description = "Avalia um agente de IA com casos de referencia (execucao manual; usa o modelo do bloco llm)")
public final class EvalCommand implements Callable<Integer> {
    @Option(names = "--agent", required = true, description = "literature, hpo ou acmg") String agent;
    @Option(names = "--cases", required = true, description = "arquivo .jsonl de casos (ex.: src/test/resources/llm-eval/hpo.jsonl)") Path cases;
    @Option(names = "--config", description = "YAML do usuario (bloco llm)") Path config;
    @Option(names = "--data", description = "diretorio de dados (hpo: <data>/hpo/<assembly>/hp.obo)") Path data;
    @Option(names = "--assembly", defaultValue = "GRCh38", description = "build da ontologia HPO (padrao: ${DEFAULT-VALUE})") String assembly;
    @Option(names = "--audit-db", defaultValue = "llm-eval-audit.duckdb", description = "DuckDB do registro de chamadas (padrao: ${DEFAULT-VALUE})") Path auditDb;
    @Option(names = "--out", defaultValue = "docs/llm-eval.md", description = "Markdown onde acrescentar o resultado (padrao: ${DEFAULT-VALUE})") Path out;
    @Option(names = "--allow-online", description = "literature: permite consultar o Europe PMC e o PubMed (envia gene e alteracao dos casos)") boolean allowOnline;

    static final String HEADER = "# Avaliacao offline dos agentes de IA\n\n"
            + "Gerado por `massa llm-eval`. Cada secao e uma execucao manual com os casos ficticios de "
            + "`src/test/resources/llm-eval/`. Criterio de uso: um agente so e habilitado na interface se a fracao "
            + "de respostas aceitas for >= 0,9 e, para HPO, a precisao for >= 0,8.\n";

    @Override
    public Integer call() throws Exception {
        EvalCases.Agent a;
        try {
            a = EvalCases.Agent.parse(agent);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("--agent deve ser literature, hpo ou acmg");
        }
        if (!Files.isRegularFile(cases)) throw new java.nio.file.NoSuchFileException(cases.toString());
        Map<String, Object> cfg = MassaConfig.load(config);
        LlmConfig llm = LlmConfig.from(cfg).requireEnabled();
        LlmClient client = llm.client(System::getenv);
        EvalRunner.Report r;
        try (MassaStore store = MassaStore.open(auditDb)) {
            EvalRunner runner = new EvalRunner(client, new LlmAudit(store), llm.maxTokens());
            switch (a) {
                case LITERATURE -> {
                    if (!allowOnline) throw new IllegalArgumentException("literature consulta o Europe PMC e o PubMed: use --allow-online");
                    HttpGateway http = new HttpGateway(HttpGateway.defaults(), new HostPolicy(1, 4, Duration.ofSeconds(30)));
                    r = runner.literature(EvalCases.literature(cases), new EuropePmcTool(http), new CitationVerifier(http));
                }
                case HPO -> {
                    if (data == null) throw new IllegalArgumentException("hpo precisa de --data com a ontologia instalada");
                    Path obo = data.resolve("hpo").resolve(GenomeBuild.parse(assembly).label()).resolve("hp.obo");
                    if (!Files.isRegularFile(obo)) throw new java.nio.file.NoSuchFileException(obo + " (massa data download hpo)");
                    r = runner.hpo(EvalCases.hpo(cases), HpoOntology.read(obo));
                }
                default -> r = runner.acmg(EvalCases.acmg(cases));
            }
        }
        String section = EvalRunner.markdown(r, LocalDate.now(), cases.toString());
        if (out.getParent() != null) Files.createDirectories(out.getParent());
        if (!Files.exists(out)) Files.writeString(out, HEADER, StandardCharsets.UTF_8);
        Files.writeString(out, section, StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        System.out.print(section);
        return 0;
    }
}
