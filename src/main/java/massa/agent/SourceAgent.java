package massa.agent;

import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.domain.FIPAException;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import massa.source.AnnotationSource;
import massa.source.SourceInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Anuncia uma AnnotationSource no DF (tipo annotation-source) e responde QUERY_REF com SourceStatus. */
public final class SourceAgent extends Agent {
    private static final long serialVersionUID = 1L;
    private static final Logger LOG = LoggerFactory.getLogger(SourceAgent.class);

    @Override
    protected void setup() {
        AnnotationSource source = (AnnotationSource) getArguments()[0];
        SourceInfo info = source.info();
        try {
            Df.register(this, "annotation-source", info.name());
        } catch (FIPAException e) {
            LOG.error("falha ao registrar a fonte {} no DF: {}", info.name(), e.getMessage());
            doDelete();
            return;
        }
        MessageTemplate t = MessageTemplate.MatchPerformative(ACLMessage.QUERY_REF);
        addBehaviour(new CyclicBehaviour(this) {
            private static final long serialVersionUID = 1L;

            @Override public void action() {
                ACLMessage m = myAgent.receive(t);
                if (m == null) {
                    block();
                    return;
                }
                ACLMessage reply = m.createReply();
                reply.setPerformative(ACLMessage.INFORM);
                myAgent.send(Messages.fill(reply,
                        new Messages.SourceStatus(info.name(), info.version(), info.mode().name(), true)));
            }
        });
    }

    @Override
    protected void takeDown() {
        Df.deregister(this);
    }
}
