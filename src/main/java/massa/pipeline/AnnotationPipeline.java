package massa.pipeline;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import massa.core.AnnotationValue;
import massa.core.VariantKey;
import massa.source.AnnotationSource;
import massa.store.MassaStore;
import massa.store.RunRecord;
import massa.store.VariantRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Le a entrada em streaming, agrupa em lotes, consulta as fontes em paralelo por lote e grava
 * tudo no MassaStore. A fila limitada faz o leitor esperar (backpressure); a memoria nao cresce
 * com o tamanho da entrada. Falha de uma fonte vira ERROR no lote e a execucao continua.
 */
public final class AnnotationPipeline {
    private static final Logger LOG = LoggerFactory.getLogger(AnnotationPipeline.class);
    private static final List<VariantRow> END = new ArrayList<>(0);

    private final MassaStore store;
    private final List<AnnotationSource> sources;
    private final PipelineConfig cfg;
    private final ProgressListener listener;

    public AnnotationPipeline(MassaStore store, List<AnnotationSource> sources, PipelineConfig cfg,
                              ProgressListener listener) {
        this.store = store;
        this.sources = List.copyOf(sources);
        this.cfg = cfg;
        this.listener = listener == null ? ProgressListener.NONE : listener;
    }

    public String run(VariantInput in, RunRecord rec) throws Exception {
        String runId = store.beginRun(rec);
        BlockingQueue<List<VariantRow>> queue = new ArrayBlockingQueue<>(cfg.maxQueuedBatches());
        AtomicReference<Throwable> readerError = new AtomicReference<>();
        Thread reader = Thread.ofPlatform().name("massa-reader").daemon().unstarted(() -> read(in, queue, readerError));
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (AnnotationSource s : sources) store.addSource(runId, s.info());
            reader.start();
            long done = 0;
            Map<String, Long> errors = new LinkedHashMap<>();
            for (AnnotationSource s : sources) errors.put(s.info().name(), 0L);
            while (true) {
                List<VariantRow> batch = queue.take();
                if (batch == END) break;
                store.insertVariants(runId, batch);
                List<VariantKey> keys = new ArrayList<>(new LinkedHashSet<>(batch.stream().map(VariantRow::key).toList()));
                Map<VariantKey, String> inputIds = new LinkedHashMap<>();
                for (VariantRow r : batch) if (r.inputId() != null) inputIds.putIfAbsent(r.key(), r.inputId());
                annotateBatch(pool, runId, keys, inputIds, errors);
                done += batch.size();
                listener.onBatch(done, Map.copyOf(errors));
            }
            Throwable t = readerError.get();
            if (t != null) throw new IllegalStateException("falha ao ler a entrada " + in.describe(), t);
            store.finishRun(runId, "DONE");
            return runId;
        } catch (Exception | Error e) {
            reader.interrupt();
            try {
                store.finishRun(runId, "FAILED");
            } catch (Exception suppressed) {
                e.addSuppressed(suppressed);
            }
            throw e;
        }
    }

    private void read(VariantInput in, BlockingQueue<List<VariantRow>> queue, AtomicReference<Throwable> err) {
        try {
            Iterator<VariantRow> it = in.iterator();
            List<VariantRow> batch = new ArrayList<>(cfg.batchSize());
            while (it.hasNext()) {
                batch.add(it.next());
                if (batch.size() == cfg.batchSize()) {
                    queue.put(batch);
                    batch = new ArrayList<>(cfg.batchSize()); // nunca reutilizar a lista entregue
                }
            }
            if (!batch.isEmpty()) queue.put(batch);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (Throwable t) {
            err.set(t);
        }
        try {
            queue.put(END);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private record Pending(AnnotationSource source, List<VariantKey> keys, Future<Map<VariantKey, Map<String, AnnotationValue>>> future) {}

    /** Pseudo-campo visto pelas fontes derivadas: o id da entrada (ex.: rsID da linha do VCF). Nao e gravado. */
    public static final String INPUT_ID = "input.id";

    private void annotateBatch(ExecutorService pool, String runId, List<VariantKey> keys, Map<VariantKey, String> inputIds,
                               Map<String, Long> errors) throws Exception {
        List<Pending> pending = new ArrayList<>();
        List<DerivedSource> derived = new ArrayList<>();
        Map<VariantKey, Map<String, AnnotationValue>> upstream = new LinkedHashMap<>();
        inputIds.forEach((k, id) -> upstream.computeIfAbsent(k, x -> new LinkedHashMap<>())
                .put(INPUT_ID, AnnotationValue.present(id)));
        for (AnnotationSource s : sources) {
            if (s instanceof DerivedSource d) {
                derived.add(d);
                continue;
            }
            if (!s.supportedBuilds().contains(cfg.build())) {
                store.insertAnnotations(runId, s.info().name(), fill(keys, s.fields(), AnnotationValue.notQueried()));
                continue;
            }
            int max = Math.max(1, s.maxBatchSize());
            for (int i = 0; i < keys.size(); i += max) {
                List<VariantKey> part = List.copyOf(keys.subList(i, Math.min(keys.size(), i + max)));
                pending.add(new Pending(s, part, pool.submit(() -> s.annotate(part))));
            }
        }
        long deadline = System.nanoTime() + cfg.sourceTimeout().toNanos();
        for (Pending p : pending) {
            String name = p.source().info().name();
            Map<VariantKey, Map<String, AnnotationValue>> result;
            try {
                long left = Math.max(0, deadline - System.nanoTime());
                result = p.future().get(left, TimeUnit.NANOSECONDS);
                String missing = incomplete(result, p.keys(), p.source().fields());
                if (missing != null) result = error(p, "resultado incompleto: " + missing, errors);
            } catch (TimeoutException e) {
                p.future().cancel(true);
                result = error(p, "tempo esgotado (" + cfg.sourceTimeout().toSeconds() + " s)", errors);
            } catch (ExecutionException e) {
                Throwable c = e.getCause() == null ? e : e.getCause();
                result = error(p, c.getClass().getSimpleName() + ": " + c.getMessage(), errors);
            }
            store.insertAnnotations(runId, name, result);
            if (!derived.isEmpty()) {
                result.forEach((k, row) -> upstream.computeIfAbsent(k, x -> new LinkedHashMap<>()).putAll(row));
            }
        }
        for (DerivedSource d : derived) { // depois das primarias, com o que elas devolveram neste lote
            Map<VariantKey, Map<String, AnnotationValue>> result;
            Pending p = new Pending(d, keys, null);
            try {
                result = d.derive(keys, upstream);
                String missing = incomplete(result, keys, d.fields());
                if (missing != null) result = error(p, "resultado incompleto: " + missing, errors);
            } catch (Exception e) {
                result = error(p, e.getClass().getSimpleName() + ": " + e.getMessage(), errors);
            }
            store.insertAnnotations(runId, d.info().name(), result);
            result.forEach((k, row) -> upstream.computeIfAbsent(k, x -> new LinkedHashMap<>()).putAll(row));
        }
    }

    private static Map<VariantKey, Map<String, AnnotationValue>> error(Pending p, String msg, Map<String, Long> errors) {
        // o banco so guarda o estado ERROR, sem a mensagem; sem este aviso a causa da falha se perde
        LOG.warn("fonte {} falhou em {} variante(s): {}", p.source().info().name(), p.keys().size(), msg);
        errors.merge(p.source().info().name(), (long) p.keys().size(), Long::sum);
        return fill(p.keys(), p.source().fields(), AnnotationValue.error(msg));
    }

    private static String incomplete(Map<VariantKey, Map<String, AnnotationValue>> r, List<VariantKey> keys,
                                     List<String> fields) {
        if (r == null) return "nulo";
        for (VariantKey k : keys) {
            Map<String, AnnotationValue> row = r.get(k);
            if (row == null) return "sem " + k;
            for (String f : fields) if (row.get(f) == null) return "sem " + f + " para " + k;
        }
        return null;
    }

    private static Map<VariantKey, Map<String, AnnotationValue>> fill(List<VariantKey> keys, List<String> fields,
                                                                      AnnotationValue v) {
        Map<VariantKey, Map<String, AnnotationValue>> m = new LinkedHashMap<>();
        for (VariantKey k : keys) {
            Map<String, AnnotationValue> row = new LinkedHashMap<>();
            for (String f : fields) row.put(f, v);
            m.put(k, row);
        }
        return m;
    }
}
