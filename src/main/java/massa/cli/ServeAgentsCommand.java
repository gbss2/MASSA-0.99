package massa.cli;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import massa.agent.AgentPlatform;
import massa.agent.CoordinatorContext;
import massa.agent.Messages;
import massa.core.FastaReference;
import massa.core.GenomeBuild;
import massa.core.VariantNormalizer;
import massa.source.AnnotationSource;
import massa.source.HostPolicy;
import massa.source.HttpGateway;
import massa.source.dbsnp.RsResolver;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** Roda a mesma anotacao do 'annotate' pelo sistema multiagente JADE (perfil SMA, ADR-01). */
@Command(name = "serve-agents", description = "Anota uma lista de rsIDs pelos agentes JADE", mixinStandardHelpOptions = true)
public final class ServeAgentsCommand implements Callable<Integer> {
    @Option(names = "--rs", required = true) Path rs;
    @Option(names = "--assembly", defaultValue = "GRCh38") String assembly;
    @Option(names = "--out", required = true) Path out;
    @Option(names = "--sources", split = ",") List<String> sources = new ArrayList<>();
    @Option(names = "--data-dir", defaultValue = "massa-data") Path dataDir;
    @Option(names = "--fasta") Path fasta;
    @Option(names = "--gmt", description = "GMT para o enriquecimento (repita); exige --hgnc") List<Path> gmt = new ArrayList<>();
    @Option(names = "--hgnc", description = "hgnc_complete_set.json: simbolos e universo (genes codificantes)") Path hgnc;
    @Option(names = "--port", defaultValue = "8888", description = "porta local da plataforma (so 127.0.0.1)") int port;

    @Override
    public Integer call() throws Exception {
        GenomeBuild build = GenomeBuild.parse(assembly);
        FastaReference ref = fasta == null ? null : new FastaReference(fasta);
        VariantNormalizer n = new VariantNormalizer(ref);
        List<AnnotationSource> srcs = AnnotateCommand.openSources(sources, dataDir, build, n);
        try {
            Map<String, AnnotationSource> byName = new LinkedHashMap<>();
            for (AnnotationSource s : srcs) byName.put(s.info().name(), s);
            HttpGateway http = new HttpGateway(HttpGateway.defaults(), new HostPolicy(1, 4, Duration.ofSeconds(30)));
            CoordinatorContext ctx = new CoordinatorContext(byName, new RsResolver(http, n));
            Messages.JobRequest job = new Messages.JobRequest(rs.toAbsolutePath().toString(), build.label(),
                    out.toAbsolutePath().toString(), sources);
            massa.agent.EnrichmentAgent.Setup enrich = null;
            if (!gmt.isEmpty()) {
                if (hgnc == null) throw new IllegalArgumentException("--gmt exige --hgnc (universo = genes codificantes)");
                massa.gene.HgncTable table = massa.gene.HgncTable.load(hgnc);
                List<massa.enrich.GeneSets.GeneSet> sets = new ArrayList<>();
                for (Path g : gmt) sets.addAll(massa.enrich.GeneSets.readGmt(g, g.getFileName().toString().replaceFirst("\\.gmt$", ""), table).sets());
                enrich = new massa.agent.EnrichmentAgent.Setup(sets, table.proteinCodingSymbols());
            }
            Messages.JobResult r = AgentPlatform.start(job, srcs, ctx, port, enrich).get();
            System.out.println("status=" + r.status());
            System.out.println("run_id=" + r.runId());
            System.out.println("db=" + r.dbPath());
            return "DONE".equals(r.status()) ? 0 : 1;
        } finally {
            srcs.forEach(AnnotationSource::close);
            if (ref != null) ref.close();
        }
    }
}
