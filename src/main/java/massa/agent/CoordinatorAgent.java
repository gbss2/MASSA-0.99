package massa.agent;

import jade.core.AID;
import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.core.behaviours.OneShotBehaviour;
import jade.core.behaviours.ThreadedBehaviourFactory;
import jade.domain.FIPAException;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import massa.core.GenomeBuild;
import massa.io.RsVariantInput;
import massa.pipeline.AnnotationPipeline;
import massa.pipeline.PipelineConfig;
import massa.source.AnnotationSource;
import massa.store.MassaStore;
import massa.store.RunManifest;
import massa.store.RunRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Recebe JobRequest, descobre as fontes disponiveis no DF, roda o AnnotationPipeline numa thread
 * propria (ThreadedBehaviourFactory, para nao bloquear o agente) e devolve progresso e resultado.
 * Depois pede o enriquecimento e repassa a resposta. Estado mantido por conversationId.
 */
public final class CoordinatorAgent extends Agent {
    private static final long serialVersionUID = 1L;
    private static final Logger LOG = LoggerFactory.getLogger(CoordinatorAgent.class);
    static final long STATUS_WAIT_MS = 5000;
    static final long ENRICH_WAIT_MS = 30000;

    private final transient ThreadedBehaviourFactory threads = new ThreadedBehaviourFactory();
    private final Map<String, Messages.JobRequest> jobs = new ConcurrentHashMap<>();
    private transient CoordinatorContext ctx;

    @Override
    protected void setup() {
        ctx = (CoordinatorContext) getArguments()[0];
        try {
            Df.register(this, "coordinator", "coordinator");
        } catch (FIPAException e) {
            LOG.error("falha ao registrar no DF: {}", e.getMessage());
            doDelete();
            return;
        }
        MessageTemplate t = Messages.of(ACLMessage.REQUEST, Messages.JobRequest.class);
        addBehaviour(new CyclicBehaviour(this) {
            private static final long serialVersionUID = 1L;

            @Override public void action() {
                ACLMessage m = myAgent.receive(t);
                if (m == null) {
                    block();
                    return;
                }
                String conv = m.getConversationId() == null ? UUID.randomUUID().toString() : m.getConversationId();
                Messages.JobRequest job;
                try {
                    job = Messages.read(m, Messages.JobRequest.class);
                } catch (IllegalArgumentException e) {
                    ACLMessage r = m.createReply();
                    r.setPerformative(ACLMessage.NOT_UNDERSTOOD);
                    myAgent.send(r);
                    return;
                }
                if (jobs.putIfAbsent(conv, job) != null) {
                    ACLMessage r = m.createReply();
                    r.setPerformative(ACLMessage.REFUSE);
                    myAgent.send(r);
                    return;
                }
                myAgent.addBehaviour(threads.wrap(new RunJob(conv, job, m)));
            }
        });
    }

    private final class RunJob extends OneShotBehaviour {
        private static final long serialVersionUID = 1L;
        private final String conv;
        private final Messages.JobRequest job;
        private final ACLMessage request;

        RunJob(String conv, Messages.JobRequest job, ACLMessage request) {
            this.conv = conv;
            this.job = job;
            this.request = request;
        }

        @Override
        public void action() {
            try {
                Messages.JobResult result = execute();
                reply(ACLMessage.INFORM, result);
                Messages.EnrichResult enrich = enrich(result.runId(), result.dbPath());
                reply(ACLMessage.INFORM, enrich);
            } catch (Exception e) {
                LOG.error("execucao {} falhou: {}", conv, e.toString());
                ACLMessage r = request.createReply();
                r.setPerformative(ACLMessage.FAILURE);
                r.setContent(e.getClass().getSimpleName() + ": " + e.getMessage());
                myAgent.send(r);
            } finally {
                jobs.remove(conv);
            }
        }

        private void reply(int performative, Object body) {
            ACLMessage r = request.createReply();
            r.setPerformative(performative);
            myAgent.send(Messages.fill(r, body));
        }

        private Set<String> availableSources() throws FIPAException {
            List<AID> agents = Df.search(myAgent, "annotation-source");
            for (AID a : agents) {
                ACLMessage q = new ACLMessage(ACLMessage.QUERY_REF);
                q.addReceiver(a);
                q.setConversationId(conv);
                q.setReplyWith(conv + "-" + a.getLocalName());
                myAgent.send(q);
            }
            Set<String> ok = new HashSet<>();
            long deadline = System.currentTimeMillis() + STATUS_WAIT_MS;
            MessageTemplate t = MessageTemplate.and(Messages.of(ACLMessage.INFORM, Messages.SourceStatus.class),
                    MessageTemplate.MatchConversationId(conv));
            int answers = 0;
            while (answers < agents.size()) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) break;
                ACLMessage m = myAgent.blockingReceive(t, left);
                if (m == null) break;
                answers++;
                Messages.SourceStatus s = Messages.read(m, Messages.SourceStatus.class);
                if (s.available()) ok.add(s.name());
            }
            return ok;
        }

        private Messages.JobResult execute() throws Exception {
            GenomeBuild build = GenomeBuild.parse(job.assembly());
            Set<String> available = availableSources();
            List<AnnotationSource> sources = new ArrayList<>();
            for (String name : job.sources() == null ? List.<String>of() : job.sources()) {
                AnnotationSource s = ctx.sources().get(name);
                if (s != null && available.contains(name)) {
                    sources.add(s);
                } else {
                    LOG.warn("fonte {} indisponivel; seguindo sem ela", name);
                }
            }
            Path in = Path.of(job.input());
            Path out = Path.of(job.out());
            Files.createDirectories(out);
            Path db = out.resolve("massa.duckdb");
            RsVariantInput input = new RsVariantInput(in, ctx.resolver(), build);
            RunRecord rec = new RunRecord(massa.cli.Main.version(), build, in.toString(), RunManifest.sha256(in),
                    "{\"via\":\"agents\"}");
            try (MassaStore store = MassaStore.open(db)) {
                String runId = new AnnotationPipeline(store, sources, PipelineConfig.defaults(build),
                        (done, err) -> reply(ACLMessage.INFORM, new Messages.JobProgress(done))).run(input, rec);
                return new Messages.JobResult(runId, "DONE", db.toAbsolutePath().toString());
            }
        }

        private Messages.EnrichResult enrich(String runId, String dbPath) throws FIPAException {
            List<AID> agents = Df.search(myAgent, "enrichment");
            if (agents.isEmpty()) return new Messages.EnrichResult(runId, "UNAVAILABLE");
            ACLMessage req = new ACLMessage(ACLMessage.REQUEST);
            req.addReceiver(agents.get(0));
            req.setConversationId(conv);
            req.setReplyWith(conv + "-enrich");
            myAgent.send(Messages.fill(req, new Messages.EnrichRequest(runId, dbPath)));
            MessageTemplate t = MessageTemplate.and(Messages.of(ACLMessage.INFORM, Messages.EnrichResult.class),
                    MessageTemplate.MatchInReplyTo(conv + "-enrich"));
            ACLMessage m = myAgent.blockingReceive(t, ENRICH_WAIT_MS);
            return m == null ? new Messages.EnrichResult(runId, "TIMEOUT") : Messages.read(m, Messages.EnrichResult.class);
        }
    }

    @Override
    protected void takeDown() {
        Df.deregister(this);
        threads.interrupt();
    }
}
