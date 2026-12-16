package massa.agent;

import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.domain.FIPAException;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Papel de enriquecimento (DF tipo enrichment). Por ora responde SKIPPED; a analise real entra em M5-T10. */
public final class EnrichmentAgent extends Agent {
    private static final long serialVersionUID = 1L;
    private static final Logger LOG = LoggerFactory.getLogger(EnrichmentAgent.class);

    @Override
    protected void setup() {
        try {
            Df.register(this, "enrichment", "enrichment");
        } catch (FIPAException e) {
            LOG.error("falha ao registrar no DF: {}", e.getMessage());
            doDelete();
            return;
        }
        MessageTemplate t = Messages.of(ACLMessage.REQUEST, Messages.EnrichRequest.class);
        addBehaviour(new CyclicBehaviour(this) {
            private static final long serialVersionUID = 1L;

            @Override public void action() {
                ACLMessage m = myAgent.receive(t);
                if (m == null) {
                    block();
                    return;
                }
                ACLMessage reply = m.createReply();
                try {
                    Messages.EnrichRequest req = Messages.read(m, Messages.EnrichRequest.class);
                    reply.setPerformative(ACLMessage.INFORM);
                    Messages.fill(reply, new Messages.EnrichResult(req.runId(), "SKIPPED"));
                } catch (IllegalArgumentException e) {
                    reply.setPerformative(ACLMessage.NOT_UNDERSTOOD);
                }
                myAgent.send(reply);
            }
        });
    }

    @Override
    protected void takeDown() {
        Df.deregister(this);
    }
}
