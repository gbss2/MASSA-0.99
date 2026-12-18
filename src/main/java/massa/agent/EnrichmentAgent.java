package massa.agent;

import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.domain.FIPAException;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import massa.enrich.Enrichment;
import massa.enrich.EnrichmentResult;
import massa.enrich.GeneSets;
import massa.enrich.OraEngine;
import massa.store.MassaStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Papel de enriquecimento (DF tipo enrichment): roda o ORA (OraEngine) sobre os genes da execucao e
 * grava a tabela enrichment. Sem conjuntos de genes configurados, responde SKIPPED.
 */
public final class EnrichmentAgent extends Agent {
    private static final long serialVersionUID = 1L;
    private static final Logger LOG = LoggerFactory.getLogger(EnrichmentAgent.class);

    /** Conjuntos e universo passados como argumento do agente. */
    public record Setup(List<GeneSets.GeneSet> sets, Set<String> universe) {}

    private transient Setup setup;

    @Override
    protected void setup() {
        Object[] args = getArguments();
        setup = args != null && args.length > 0 && args[0] instanceof Setup s ? s : null;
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
                    Messages.fill(reply, new Messages.EnrichResult(req.runId(), run(req)));
                } catch (IllegalArgumentException e) {
                    reply.setPerformative(ACLMessage.NOT_UNDERSTOOD);
                }
                myAgent.send(reply);
            }
        });
    }

    /** "SKIPPED", "DONE:<conjuntos testados>" ou "ERROR". */
    String run(Messages.EnrichRequest req) {
        if (setup == null || req.dbPath() == null) return "SKIPPED";
        try (MassaStore store = MassaStore.open(Path.of(req.dbPath()))) {
            List<EnrichmentResult> res = new OraEngine().run(Enrichment.genesOfRun(store, req.runId()), setup.universe(), setup.sets());
            Enrichment.save(store, req.runId(), res);
            return "DONE:" + res.size();
        } catch (java.sql.SQLException e) {
            LOG.error("enriquecimento falhou: {}", e.getMessage());
            return "ERROR";
        }
    }

    @Override
    protected void takeDown() {
        Df.deregister(this);
    }
}
