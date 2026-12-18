package massa.source;

import java.util.List;
import java.util.Map;
import java.util.Set;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;

/** Contrato de toda base de anotacao (ADR-06). */
public interface AnnotationSource extends AutoCloseable {
    SourceInfo info();

    Set<GenomeBuild> supportedBuilds();

    /** Nomes estaveis dos campos, ex.: "clinvar.clnsig". */
    List<String> fields();

    default int maxBatchSize() { return 1000; }

    /**
     * Deve devolver uma entrada para CADA chave do lote e CADA campo de fields().
     * Variante nao encontrada e absent(); excecao so para falha da propria fonte.
     */
    Map<VariantKey, Map<String, AnnotationValue>> annotate(List<VariantKey> batch) throws SourceException;

    @Override
    default void close() {}
}
