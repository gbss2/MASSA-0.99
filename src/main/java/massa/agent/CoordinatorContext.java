package massa.agent;

import java.util.Map;
import massa.source.AnnotationSource;
import massa.source.dbsnp.RsResolver;

/** O que o CoordinatorAgent precisa do nucleo: as fontes por nome e o resolvedor de rsIDs. */
public record CoordinatorContext(Map<String, AnnotationSource> sources, RsResolver resolver) {
    public CoordinatorContext {
        sources = Map.copyOf(sources);
    }
}
