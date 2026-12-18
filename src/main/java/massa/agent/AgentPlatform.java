package massa.agent;

import jade.core.Profile;
import jade.core.ProfileImpl;
import jade.core.Runtime;
import jade.wrapper.AgentController;
import jade.wrapper.ContainerController;
import jade.wrapper.StaleProxyException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import massa.source.AnnotationSource;

/**
 * Sobe um conteiner principal JADE preso a 127.0.0.1 (como em M0-T09), cria os agentes e devolve
 * o resultado da execucao. O futuro so completa depois que a plataforma encerra.
 */
public final class AgentPlatform {
    public static final int DEFAULT_PORT = 8888;
    private static final AtomicInteger RUNS = new AtomicInteger();

    private AgentPlatform() {}

    public static CompletableFuture<Messages.JobResult> start(Messages.JobRequest job, List<AnnotationSource> sources,
                                                              CoordinatorContext ctx) throws StaleProxyException {
        return start(job, sources, ctx, DEFAULT_PORT);
    }

    public static CompletableFuture<Messages.JobResult> start(Messages.JobRequest job,
            List<AnnotationSource> sources, CoordinatorContext ctx, int port) throws StaleProxyException {
        return start(job, sources, ctx, port, null);
    }

    /** enrichOrNull: conjuntos de genes e universo do EnrichmentAgent; null = enriquecimento SKIPPED. */
    public static synchronized CompletableFuture<Messages.JobResult> start(Messages.JobRequest job,
            List<AnnotationSource> sources, CoordinatorContext ctx, int port, EnrichmentAgent.Setup enrichOrNull)
            throws StaleProxyException {
        CompletableFuture<Messages.JobResult> future = new CompletableFuture<>();
        AtomicReference<Messages.JobResult> result = new AtomicReference<>();
        Runtime rt = Runtime.instance();
        rt.setCloseVM(false);
        rt.resetTerminators();
        rt.invokeOnTermination(() -> {
            Messages.JobResult r = result.get();
            if (r != null) future.complete(r);
            else future.completeExceptionally(new IllegalStateException("plataforma encerrou sem resultado"));
        });
        Profile p = new ProfileImpl("127.0.0.1", port, null);
        p.setParameter(Profile.LOCAL_HOST, "127.0.0.1");
        p.setParameter(Profile.LOCAL_PORT, Integer.toString(port));
        p.setParameter("nomtp", "true");
        p.setParameter("jade_imtp_leap_JICP_JICPServer_acceptlocalhostonly", "true");
        ContainerController main = rt.createMainContainer(p);
        if (main == null) throw new IllegalStateException("nao foi possivel criar o conteiner JADE na porta " + port);
        String suffix = "-" + RUNS.incrementAndGet();
        List<AgentController> agents = new ArrayList<>();
        for (AnnotationSource s : sources) {
            agents.add(main.createNewAgent("source-" + s.info().name() + suffix, SourceAgent.class.getName(),
                    new Object[] {s}));
        }
        agents.add(main.createNewAgent("coordinator" + suffix, CoordinatorAgent.class.getName(), new Object[] {ctx}));
        agents.add(main.createNewAgent("enrichment" + suffix, EnrichmentAgent.class.getName(),
                enrichOrNull == null ? new Object[0] : new Object[] {enrichOrNull}));
        java.util.function.Consumer<Messages.JobResult> onResult = result::set;
        agents.add(main.createNewAgent("interface" + suffix, InterfaceAgent.class.getName(),
                new Object[] {job, onResult}));
        for (AgentController a : agents) a.start();
        return future;
    }
}
