package massa.agent;

import jade.core.AID;
import jade.core.Agent;
import jade.domain.DFService;
import jade.domain.FIPAAgentManagement.DFAgentDescription;
import jade.domain.FIPAAgentManagement.ServiceDescription;
import jade.domain.FIPAException;
import java.util.ArrayList;
import java.util.List;

/** Registro e busca no Directory Facilitator. */
final class Df {
    private Df() {}

    static void register(Agent a, String type, String name) throws FIPAException {
        DFAgentDescription d = new DFAgentDescription();
        d.setName(a.getAID());
        ServiceDescription sd = new ServiceDescription();
        sd.setType(type);
        sd.setName(name);
        d.addServices(sd);
        DFService.register(a, d);
    }

    static void deregister(Agent a) {
        try {
            DFService.deregister(a);
        } catch (FIPAException e) {
            // plataforma ja encerrando: nada a desfazer
        }
    }

    static List<AID> search(Agent a, String type) throws FIPAException {
        DFAgentDescription t = new DFAgentDescription();
        ServiceDescription sd = new ServiceDescription();
        sd.setType(type);
        t.addServices(sd);
        List<AID> out = new ArrayList<>();
        for (DFAgentDescription d : DFService.search(a, t)) out.add(d.getName());
        return out;
    }
}
