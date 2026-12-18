package massa.pipeline;

import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.VariantKey;
import massa.source.AnnotationSource;
import massa.source.SourceException;

/**
 * Fonte que nao consulta a variante, e sim campos de outras fontes do mesmo lote (ex.: HGNC a
 * partir de vep.gene_id). O pipeline roda as derivadas depois das primarias.
 */
public interface DerivedSource extends AnnotationSource {
    /** Campos de outras fontes que esta usa. */
    List<String> requires();

    /**
     * upstream traz, para cada chave do lote, os campos ja anotados pelas fontes primarias
     * (um campo de requires() pode faltar se a fonte dele nao rodou).
     */
    Map<VariantKey, Map<String, AnnotationValue>> derive(List<VariantKey> batch,
                                                         Map<VariantKey, Map<String, AnnotationValue>> upstream)
            throws SourceException;

    /** Sem fontes primarias: tudo fica NOT_QUERIED. */
    @Override
    default Map<VariantKey, Map<String, AnnotationValue>> annotate(List<VariantKey> batch) throws SourceException {
        return derive(batch, Map.of());
    }
}
