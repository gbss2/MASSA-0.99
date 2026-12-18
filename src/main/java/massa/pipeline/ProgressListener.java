package massa.pipeline;

import java.util.Map;

/** Avisado ao fim de cada lote. */
public interface ProgressListener {
    void onBatch(long variantsDone, Map<String, Long> errorsBySource);

    ProgressListener NONE = (done, errors) -> { };
}
