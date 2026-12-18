package massa.agent;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import java.util.List;

/** Conteudo das mensagens ACL: sempre texto JSON (nunca setContentObject); o tipo vai na ontologia. */
public final class Messages {
    public static final String LANGUAGE = "application/json";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private Messages() {}

    public record JobRequest(@JsonProperty("input") String input, @JsonProperty("assembly") String assembly,
                             @JsonProperty("out") String out, @JsonProperty("sources") List<String> sources) {}

    public record JobProgress(@JsonProperty("variants_done") long variantsDone) {}

    public record JobResult(@JsonProperty("run_id") String runId, @JsonProperty("status") String status,
                            @JsonProperty("db_path") String dbPath) {}

    public record SourceStatus(@JsonProperty("name") String name, @JsonProperty("version") String version,
                               @JsonProperty("mode") String mode, @JsonProperty("available") boolean available) {}

    public record EnrichRequest(@JsonProperty("run_id") String runId, @JsonProperty("db_path") String dbPath) {}

    public record EnrichResult(@JsonProperty("run_id") String runId, @JsonProperty("status") String status) {}

    /** Preenche conteudo, linguagem e ontologia (= nome simples do tipo). */
    public static ACLMessage fill(ACLMessage msg, Object body) {
        try {
            msg.setContent(MAPPER.writeValueAsString(body));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("nao serializavel: " + body.getClass().getSimpleName(), e);
        }
        msg.setLanguage(LANGUAGE);
        msg.setOntology(body.getClass().getSimpleName());
        return msg;
    }

    public static <T> T read(ACLMessage msg, Class<T> type) {
        if (!type.getSimpleName().equals(msg.getOntology())) {
            throw new IllegalArgumentException("esperado " + type.getSimpleName() + ", recebido " + msg.getOntology());
        }
        try {
            return MAPPER.readValue(msg.getContent(), type);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("JSON invalido em " + type.getSimpleName(), e);
        }
    }

    /** Performativa + tipo do conteudo. */
    public static MessageTemplate of(int performative, Class<?> type) {
        return MessageTemplate.and(MessageTemplate.MatchPerformative(performative),
                MessageTemplate.and(MessageTemplate.MatchLanguage(LANGUAGE),
                        MessageTemplate.MatchOntology(type.getSimpleName())));
    }
}
