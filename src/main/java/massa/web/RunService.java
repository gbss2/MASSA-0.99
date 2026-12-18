package massa.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import massa.analysis.AnalysisRunner;
import massa.analysis.AnalysisRunner.InputType;
import massa.core.GenomeBuild;
import massa.core.VariantNormalizer;
import massa.source.AccessMode;
import massa.source.AnnotationSource;
import massa.source.SourceInfo;
import massa.source.SourceRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Execucoes do servidor web: uma por vez, cada uma em {@code <work-dir>/<id>/} com seu massa.duckdb.
 * O estado de cada execucao fica em run.json, relido ao subir o servidor.
 */
public final class RunService implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(RunService.class);
    public static final Pattern ID = Pattern.compile("^[0-9a-f-]{36}$");
    public static final List<String> FORMATS = List.of("tsv", "html");

    public enum State { QUEUED, RUNNING, DONE, FAILED, CANCELLED;
        boolean active() { return this == QUEUED || this == RUNNING; }
    }

    /** Pedido vindo do formulario; os arquivos ja estao gravados em {@link Run#inputDir()}. */
    public record Submission(InputType type, String assembly, List<String> hpo, List<String> sourcesOrNull,
                             boolean allowOnline, String displayName, Path inputFile, Path bedOrNull, Path pedOrNull,
                             Path configOrNull) {
        public Submission {
            hpo = List.copyOf(hpo);
            if (sourcesOrNull != null) sourcesOrNull = List.copyOf(sourcesOrNull);
        }
    }

    /** Uma execucao; os campos mudam enquanto ela roda. */
    public static final class Run {
        final String id;
        final Path dir;
        final Instant created;
        volatile State state;
        volatile String displayName = "";
        volatile String inputType = "";
        volatile String assembly = "";
        volatile boolean allowOnline;
        volatile String dbRunId;
        volatile long variants;
        volatile String stage = "";
        volatile long variantsDone;
        volatile Map<String, Long> errors = Map.of();
        volatile String message = "";
        volatile Future<?> future;
        final List<Consumer<ObjectNode>> listeners = new CopyOnWriteArrayList<>();

        Run(String id, Path dir, Instant created, State state) {
            this.id = id;
            this.dir = dir;
            this.created = created;
            this.state = state;
        }

        public String id() { return id; }
        public State state() { return state; }
        public Path dir() { return dir; }
        public Path inputDir() { return dir.resolve("input"); }
        public Path db() { return dir.resolve("massa.duckdb"); }
        public Optional<String> dbRunId() { return Optional.ofNullable(dbRunId); }
        public boolean allowOnline() { return allowOnline; }
        public String displayName() { return displayName; }
        public String assembly() { return assembly; }
    }

    private final Path workDir;
    private final Path dataDir;
    private final Path fastaOrNull;
    private final SourceRegistry registry;
    private final Map<String, Run> runs = new ConcurrentHashMap<>();
    private final ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "massa-run");
        t.setDaemon(true);
        return t;
    });
    private final ObjectMapper om = new ObjectMapper();

    public RunService(Path workDir, Path dataDir, Path fastaOrNull, SourceRegistry registry) throws IOException {
        this.workDir = workDir;
        this.dataDir = dataDir;
        this.fastaOrNull = fastaOrNull;
        this.registry = registry;
        Files.createDirectories(workDir);
        load();
    }

    public Path fastaOrNull() { return fastaOrNull; }

    public Path dataDir() { return dataDir; }

    public Path workDir() { return workDir; }

    /** Execucao ativa (fila de tamanho 1) -> excecao; senao cria o diretorio e devolve a execucao QUEUED. */
    public synchronized Run reserve() throws IOException {
        for (Run r : runs.values()) {
            if (r.state.active()) throw new BusyException(r.id);
        }
        String id = java.util.UUID.randomUUID().toString();
        Run run = new Run(id, workDir.resolve(id), Instant.now(), State.QUEUED);
        Files.createDirectories(run.inputDir());
        runs.put(id, run);
        return run;
    }

    /** Desfaz uma reserva cujo envio falhou. */
    public synchronized void release(Run run) throws IOException {
        runs.remove(run.id);
        deleteTree(run.dir);
    }

    public void start(Run run, Submission s) throws IOException {
        run.displayName = s.displayName();
        run.inputType = s.type().name().toLowerCase(java.util.Locale.ROOT);
        run.assembly = s.assembly();
        run.allowOnline = s.allowOnline();
        save(run);
        AnalysisRunner.Request req = new AnalysisRunner.Request(s.type(), s.inputFile(), s.assembly(), s.bedOrNull(), null,
                s.pedOrNull(), s.hpo(), s.sourcesOrNull(), s.configOrNull(), run.db(), dataDir, s.allowOnline(), fastaOrNull,
                true, true, FORMATS, run.dir.resolve("out"));
        run.future = exec.submit(() -> execute(run, req));
    }

    private void execute(Run run, AnalysisRunner.Request req) {
        if (run.state != State.QUEUED) return;
        run.state = State.RUNNING;
        saveQuietly(run);
        try {
            AnalysisRunner.Result res = new AnalysisRunner(registry).run(req, new AnalysisRunner.Listener() {
                @Override public void message(String text) { LOG.info("[{}] {}", run.id, text); }

                @Override public void progress(String stage, long done, Map<String, Long> err) {
                    run.stage = stage;
                    run.variantsDone = done;
                    run.errors = Map.copyOf(err);
                    publish(run, "progress");
                }
            });
            if (run.state == State.CANCELLED) return;
            run.dbRunId = res.runId();
            run.variants = res.variants();
            run.errors = res.errorsBySource();
            run.state = State.DONE;
        } catch (Exception | Error e) {
            if (run.state == State.CANCELLED) return;
            LOG.warn("execucao {} falhou", run.id, e);
            run.message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            run.state = State.FAILED;
        } finally {
            saveQuietly(run);
            publish(run, "done");
        }
    }

    public List<Run> list() {
        List<Run> out = new ArrayList<>(runs.values());
        out.sort(Comparator.comparing((Run r) -> r.created).reversed());
        return out;
    }

    public Optional<Run> get(String id) {
        if (id == null || !ID.matcher(id).matches()) throw new IllegalArgumentException("id invalido");
        return Optional.ofNullable(runs.get(id));
    }

    /** Cancela uma execucao ativa, mantendo o diretorio; false se nao existe. */
    public boolean cancel(String id) {
        Run run = get(id).orElse(null);
        if (run == null) return false;
        if (run.state.active()) {
            run.state = State.CANCELLED;
            Future<?> f = run.future;
            if (f != null) {
                f.cancel(true);
                awaitQuietly(f);
            }
            saveQuietly(run);
            publish(run, "done");
        }
        return true;
    }

    /** Cancela (se ativa) e apaga o diretorio. */
    public boolean delete(String id) throws IOException {
        if (!cancel(id)) return false;
        Run run = runs.remove(id);
        if (run != null) deleteTree(run.dir);
        return true;
    }

    /** Fontes registradas, com versao, licenca e se estao instaladas para o build. */
    public List<Map<String, Object>> sources(GenomeBuild build) {
        List<Map<String, Object>> out = new ArrayList<>();
        SourceRegistry.Context ctx = new SourceRegistry.Context(dataDir, build, new VariantNormalizer(null), null, null, true);
        for (String name : registry.names()) {
            Map<String, Object> m = new LinkedHashMap<>();
            AccessMode mode = registry.mode(name);
            m.put("name", name);
            m.put("mode", mode.name().toLowerCase(java.util.Locale.ROOT));
            m.put("online", mode == AccessMode.API);
            m.put("default", AnalysisRunner.DEFAULT_SOURCES.contains(name));
            if (mode == AccessMode.API) {
                m.put("installed", true);
            } else {
                try {
                    List<AnnotationSource> opened = registry.create(List.of(name), ctx);
                    SourceInfo info = opened.get(0).info();
                    m.put("installed", true);
                    m.put("version", info.version());
                    m.put("license", info.license());
                    for (AnnotationSource s : opened) s.close();
                } catch (Exception e) {
                    m.put("installed", false);
                }
            }
            out.add(m);
        }
        return out;
    }

    /** Ouvinte de eventos (progress/done) de uma execucao; devolve a acao que o remove. */
    public Runnable subscribe(Run run, Consumer<ObjectNode> l) {
        run.listeners.add(l);
        return () -> run.listeners.remove(l);
    }

    public ObjectNode json(Run r) {
        ObjectNode o = om.createObjectNode();
        o.put("id", r.id);
        o.put("state", r.state.name());
        o.put("created_at", r.created.toString());
        o.put("input_name", r.displayName);
        o.put("input_type", r.inputType);
        o.put("assembly", r.assembly);
        o.put("allow_online", r.allowOnline);
        if (r.dbRunId != null) o.put("run_id", r.dbRunId);
        o.put("variants", r.variants);
        o.put("stage", r.stage);
        o.put("variants_done", r.variantsDone);
        ObjectNode e = o.putObject("errors_by_source");
        r.errors.forEach(e::put);
        if (!r.message.isEmpty()) o.put("message", r.message);
        return o;
    }

    public ObjectNode event(Run r, String type) {
        ObjectNode o = om.createObjectNode();
        if (type.equals("done")) {
            o.put("status", r.state.name());
        } else {
            o.put("stage", r.stage);
            o.put("variants_done", r.variantsDone);
            ObjectNode e = o.putObject("errors_by_source");
            r.errors.forEach(e::put);
        }
        o.put("type", type);
        return o;
    }

    private void publish(Run r, String type) {
        ObjectNode ev = event(r, type);
        for (Consumer<ObjectNode> l : r.listeners) {
            try {
                l.accept(ev);
            } catch (RuntimeException e) {
                LOG.debug("ouvinte removido: {}", e.getMessage());
                r.listeners.remove(l);
            }
        }
    }

    private void save(Run r) throws IOException {
        if (!Files.isDirectory(r.dir)) return;
        Files.writeString(r.dir.resolve("run.json"), om.writeValueAsString(json(r)));
    }

    private void saveQuietly(Run r) {
        try {
            save(r);
        } catch (IOException e) {
            LOG.warn("nao gravei run.json de {}: {}", r.id, e.getMessage());
        }
    }

    /** Rele run.json de cada subdiretorio; o que estava ativo quando o servidor caiu vira FAILED. */
    private void load() throws IOException {
        try (Stream<Path> dirs = Files.list(workDir)) {
            for (Path d : (Iterable<Path>) dirs::iterator) {
                String id = d.getFileName().toString();
                Path js = d.resolve("run.json");
                if (!ID.matcher(id).matches() || !Files.isRegularFile(js)) continue;
                try {
                    var n = om.readTree(js.toFile());
                    Run r = new Run(id, d, Instant.parse(n.path("created_at").asText()), State.valueOf(n.path("state").asText()));
                    r.displayName = n.path("input_name").asText("");
                    r.inputType = n.path("input_type").asText("");
                    r.assembly = n.path("assembly").asText("");
                    r.allowOnline = n.path("allow_online").asBoolean(false);
                    if (n.hasNonNull("run_id")) r.dbRunId = n.get("run_id").asText();
                    r.variants = n.path("variants").asLong();
                    r.message = n.path("message").asText("");
                    Map<String, Long> err = new LinkedHashMap<>();
                    n.path("errors_by_source").fields().forEachRemaining(f -> err.put(f.getKey(), f.getValue().asLong()));
                    r.errors = Map.copyOf(err);
                    if (r.state.active()) {
                        r.state = State.FAILED;
                        r.message = "servidor encerrado durante a execucao";
                        save(r);
                    }
                    runs.put(id, r);
                } catch (IOException | RuntimeException e) {
                    LOG.warn("ignorando {}: {}", js, e.getMessage());
                }
            }
        }
    }

    private static void awaitQuietly(Future<?> f) {
        try {
            f.get(10, TimeUnit.SECONDS);
        } catch (java.util.concurrent.CancellationException e) {
            LOG.debug("execucao cancelada");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOG.debug("execucao terminou com {}", e.toString());
        }
    }

    static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) {
            List<Path> all = s.sorted(Comparator.reverseOrder()).toList();
            for (Path p : all) Files.deleteIfExists(p);
        }
    }

    @Override
    public void close() {
        exec.shutdownNow();
    }

    /** Ja existe uma execucao na fila ou rodando. */
    public static final class BusyException extends IllegalStateException {
        public BusyException(String activeId) { super("ja existe uma execucao ativa: " + activeId); }
    }
}
