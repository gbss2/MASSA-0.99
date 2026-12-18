package massa.agent;

import jade.content.lang.sl.SLCodec;
import jade.content.onto.basic.Action;
import jade.core.AID;
import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.core.behaviours.OneShotBehaviour;
import jade.domain.FIPAException;
import jade.domain.FIPANames;
import jade.domain.JADEAgentManagement.JADEManagementOntology;
import jade.domain.JADEAgentManagement.ShutdownPlatform;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Recebe o JobRequest na criacao, acha o coordinator no DF, envia o pedido, registra o progresso e,
 * com JobResult e EnrichResult em maos, pede ao AMS que encerre a plataforma.
 * Argumentos: [0] JobRequest, [1] Consumer&lt;JobResult&gt; avisado com o resultado.
 */
public final class InterfaceAgent extends Agent {
    private static final long serialVersionUID = 1L;
    private static final Logger LOG = LoggerFactory.getLogger(InterfaceAgent.class);
    static final long FIND_COORDINATOR_MS = 10000;

    private transient Messages.JobRequest job;
    private transient Consumer<Messages.JobResult> onResult;
    private final String conv = UUID.randomUUID().toString();
    private transient Messages.JobResult result;
    private boolean enriched;

    @Override
    @SuppressWarnings("unchecked")
    protected void setup() {
        job = (Messages.JobRequest) getArguments()[0];
        onResult = (Consumer<Messages.JobResult>) getArguments()[1];
        getContentManager().registerLanguage(new SLCodec(), FIPANames.ContentLanguage.FIPA_SL);
        getContentManager().registerOntology(JADEManagementOntology.getInstance());
        addBehaviour(new OneShotBehaviour(this) {
            private static final long serialVersionUID = 1L;

            @Override public void action() { sendJob(); }
        });
        MessageTemplate mine = MessageTemplate.MatchConversationId(conv);
        addBehaviour(new CyclicBehaviour(this) {
            private static final long serialVersionUID = 1L;

            @Override public void action() {
                ACLMessage m = myAgent.receive(mine);
                if (m == null) {
                    block();
                    return;
                }
                onMessage(m);
            }
        });
    }

    private void sendJob() {
        AID coordinator = null;
        long deadline = System.currentTimeMillis() + FIND_COORDINATOR_MS;
        try {
            while (coordinator == null && System.currentTimeMillis() < deadline) {
                List<AID> found = Df.search(this, "coordinator");
                if (!found.isEmpty()) {
                    coordinator = found.get(0);
                } else {
                    Thread.sleep(100);
                }
            }
        } catch (FIPAException e) {
            LOG.error("busca no DF falhou: {}", e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (coordinator == null) {
            finish(new Messages.JobResult(null, "FAILED", null));
            return;
        }
        ACLMessage req = new ACLMessage(ACLMessage.REQUEST);
        req.addReceiver(coordinator);
        req.setConversationId(conv);
        req.setReplyWith(conv + "-job");
        send(Messages.fill(req, job));
    }

    private void onMessage(ACLMessage m) {
        int p = m.getPerformative();
        String type = m.getOntology();
        if (p == ACLMessage.INFORM && "JobProgress".equals(type)) {
            LOG.info("variantes anotadas: {}", Messages.read(m, Messages.JobProgress.class).variantsDone());
        } else if (p == ACLMessage.INFORM && "JobResult".equals(type)) {
            result = Messages.read(m, Messages.JobResult.class);
            LOG.info("execucao {} terminou: {}", result.runId(), result.status());
        } else if (p == ACLMessage.INFORM && "EnrichResult".equals(type)) {
            enriched = true;
            LOG.info("enriquecimento: {}", Messages.read(m, Messages.EnrichResult.class).status());
        } else if (p == ACLMessage.FAILURE || p == ACLMessage.REFUSE || p == ACLMessage.NOT_UNDERSTOOD) {
            LOG.error("coordinator recusou ou falhou: {}", m.getContent());
            finish(new Messages.JobResult(null, "FAILED", null));
            return;
        }
        if (result != null && enriched) finish(result);
    }

    private void finish(Messages.JobResult r) {
        onResult.accept(r);
        shutdownPlatform();
    }

    private void shutdownPlatform() {
        ACLMessage req = new ACLMessage(ACLMessage.REQUEST);
        req.addReceiver(getAMS());
        req.setLanguage(FIPANames.ContentLanguage.FIPA_SL);
        req.setOntology(JADEManagementOntology.NAME);
        try {
            getContentManager().fillContent(req, new Action(getAMS(), new ShutdownPlatform()));
            send(req);
        } catch (Exception e) {
            LOG.error("pedido de encerramento ao AMS falhou: {}", e.toString());
        }
    }
}
