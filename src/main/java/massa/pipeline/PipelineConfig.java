package massa.pipeline;

import java.time.Duration;
import massa.core.GenomeBuild;

/** Parametros do pipeline: lote padrao 1000, fila de 4 lotes, 120 s por fonte e lote. */
public record PipelineConfig(GenomeBuild build, int batchSize, int maxQueuedBatches, Duration sourceTimeout) {
    public PipelineConfig {
        if (batchSize < 1 || maxQueuedBatches < 1) throw new IllegalArgumentException("lote e fila devem ser >= 1");
    }

    public static PipelineConfig defaults(GenomeBuild build) {
        return new PipelineConfig(build, 1000, 4, Duration.ofSeconds(120));
    }
}
